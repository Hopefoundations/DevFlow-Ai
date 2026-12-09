package com.devflow.apiclient.execution;

import com.devflow.common.web.KeyValue;
import com.devflow.config.DevFlowProperties;
import jakarta.annotation.PreDestroy;
import org.apache.hc.client5.http.CircularRedirectException;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.HttpHostConnectException;
import org.apache.hc.client5.http.RedirectException;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.DefaultRedirectStrategy;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ClientProtocolException;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Performs the actual outbound HTTP call for the API Workspace.
 *
 * <p>Safety controls: SSRF-safe DNS resolution at connect time, connect + read timeouts, a hard
 * total deadline (cancels slow-drip responses), a response-size cap, bounded redirects, no cookies,
 * no automatic retries and no system proxy.
 */
@Component
public class HttpExecutor {

    private static final Logger log = LoggerFactory.getLogger(HttpExecutor.class);

    /** Result of one HTTP exchange. statusCode is null when no response was received. */
    public record HttpResult(Integer statusCode, String reasonPhrase, List<KeyValue> headers, byte[] body,
                             long sizeBytes, boolean truncated, String contentType, long durationMs,
                             String errorMessage) {
    }

    private final CloseableHttpClient client;
    private final ScheduledExecutorService deadlineScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "http-deadline");
        t.setDaemon(true);
        return t;
    });
    private final int maxResponseBytes;

    public HttpExecutor(DevFlowProperties properties) {
        DevFlowProperties.HttpClient cfg = properties.httpClient();
        this.maxResponseBytes = cfg.maxResponseBytes();
        PoolingHttpClientConnectionManager cm = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new SafeDnsResolver(cfg.allowPrivateNetworks()))
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.of(cfg.connectTimeout()))
                        .setSocketTimeout(Timeout.of(cfg.maxTimeout()))
                        .build())
                .setMaxConnTotal(50)
                .setMaxConnPerRoute(10)
                .build();
        this.client = HttpClients.custom()
                .setConnectionManager(cm)
                .setRedirectStrategy(DefaultRedirectStrategy.INSTANCE)
                .disableCookieManagement()
                .disableAuthCaching()
                .disableAutomaticRetries()
                .setUserAgent("DevFlow-AI/0.1 (+api-workspace)")
                .build();
    }

    public HttpResult execute(String method, URI uri, List<KeyValue> headers, String body, ContentType bodyType,
                              Duration timeout) {
        HttpUriRequestBase request = new HttpUriRequestBase(method, uri);
        request.setConfig(RequestConfig.custom()
                .setResponseTimeout(Timeout.of(timeout))
                .setConnectionRequestTimeout(Timeout.ofSeconds(5))
                .setRedirectsEnabled(true)
                .setMaxRedirects(5)
                .build());
        for (KeyValue h : headers) {
            request.addHeader(h.key(), h.value());
        }
        if (body != null && !body.isEmpty()) {
            request.setEntity(new StringEntity(body, bodyType));
        }

        AtomicBoolean deadlineHit = new AtomicBoolean(false);
        ScheduledFuture<?> deadline = deadlineScheduler.schedule(() -> {
            deadlineHit.set(true);
            request.cancel();
        }, timeout.toMillis(), TimeUnit.MILLISECONDS);

        long start = System.nanoTime();
        try {
            return client.execute(request, response -> {
                List<KeyValue> respHeaders = new ArrayList<>();
                for (Header h : response.getHeaders()) {
                    respHeaders.add(new KeyValue(h.getName(), h.getValue(), true));
                }
                HttpEntity entity = response.getEntity();
                byte[] data = new byte[0];
                boolean truncated = false;
                long size = 0;
                String contentType = null;
                if (entity != null) {
                    contentType = entity.getContentType();
                    try (InputStream in = entity.getContent()) {
                        data = in.readNBytes(maxResponseBytes + 1);
                        truncated = data.length > maxResponseBytes;
                        if (truncated) {
                            data = java.util.Arrays.copyOf(data, maxResponseBytes);
                            size = entity.getContentLength() > 0 ? entity.getContentLength() : data.length;
                        } else {
                            size = data.length;
                        }
                    }
                }
                long ms = (System.nanoTime() - start) / 1_000_000;
                return new HttpResult(response.getCode(), response.getReasonPhrase(), respHeaders, data, size,
                        truncated, contentType, ms, null);
            });
        } catch (IOException e) {
            long ms = (System.nanoTime() - start) / 1_000_000;
            String msg = deadlineHit.get()
                    ? "Request exceeded the time limit of " + timeout.toMillis() + " ms"
                    : describe(e, timeout);
            log.debug("Outbound request to host {} failed: {}", uri.getHost(), msg);
            return new HttpResult(null, null, List.of(), new byte[0], 0, false, null, ms, msg);
        } finally {
            deadline.cancel(false);
        }
    }

    static String describe(IOException e, Duration timeout) {
        if (e instanceof NetworkPolicy.BlockedDestinationException
                || (e.getCause() instanceof NetworkPolicy.BlockedDestinationException)) {
            return "Blocked destination: the request (or a redirect) pointed to a private, loopback or reserved address";
        }
        if (e instanceof UnknownHostException) {
            return "Could not resolve host: " + e.getMessage();
        }
        if (e instanceof ConnectTimeoutException) {
            return "Connection timed out";
        }
        if (e instanceof SocketTimeoutException) {
            return "No response within " + timeout.toMillis() + " ms (read timeout)";
        }
        if (e instanceof HttpHostConnectException) {
            return "Connection refused by the server";
        }
        if (e instanceof SSLException) {
            return "TLS/SSL error: " + safe(e.getMessage());
        }
        if (e instanceof ClientProtocolException && e.getCause() instanceof CircularRedirectException) {
            return "Circular redirect detected";
        }
        if (e instanceof ClientProtocolException && e.getCause() instanceof RedirectException) {
            return "Too many redirects (maximum 5)";
        }
        if (e instanceof InterruptedIOException) {
            return "Request was interrupted";
        }
        return "Request failed: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " - " + safe(e.getMessage()));
    }

    private static String safe(String s) {
        return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) : s);
    }

    /** Decodes the body as text using the response charset (UTF-8 by default). */
    public static String bodyAsText(byte[] body, String contentType) {
        Charset cs = StandardCharsets.UTF_8;
        if (contentType != null) {
            try {
                ContentType ct = ContentType.parse(contentType);
                if (ct.getCharset() != null) {
                    cs = ct.getCharset();
                }
            } catch (Exception ignored) {
                // keep UTF-8
            }
        }
        return new String(body, cs);
    }

    public static boolean isProbablyText(String contentType) {
        if (contentType == null) {
            return true;
        }
        String ct = contentType.toLowerCase(Locale.ROOT);
        return ct.startsWith("text/") || ct.contains("json") || ct.contains("xml") || ct.contains("javascript")
                || ct.contains("x-www-form-urlencoded") || ct.contains("graphql") || ct.contains("yaml")
                || ct.contains("csv");
    }

    @PreDestroy
    void close() throws IOException {
        deadlineScheduler.shutdownNow();
        client.close();
    }
}
