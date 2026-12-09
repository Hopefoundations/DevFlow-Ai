package com.devflow.ai.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based (non-AI) explanations used when no LLM provider is configured. It recognises HTTP
 * status codes and common error signatures and returns curated guidance. Responses are always
 * labelled as built-in so nobody mistakes them for AI analysis.
 */
@Component
public class FallbackExplainer {

    private record Entry(String title, String meaning, List<String> steps) {
    }

    private record Rule(Pattern pattern, Entry entry) {
    }

    private static final Map<Integer, Entry> STATUS = new LinkedHashMap<>();
    private static final List<Rule> RULES = new ArrayList<>();
    private static final Pattern STATUS_CODE = Pattern.compile("\\b([1-5]\\d\\d)\\b");

    static {
        status(200, "OK", "The request succeeded.", "If the result looks wrong, inspect the response body and query parameters.");
        status(201, "Created", "A new resource was created.", "Check the Location header for the new resource URL.");
        status(204, "No Content", "Success with an intentionally empty body.", "Don't try to parse JSON from a 204 response.");
        status(301, "Moved Permanently", "The resource has a new permanent URL.", "Update your URL to the Location header value.");
        status(302, "Found (temporary redirect)", "The resource is temporarily elsewhere.", "Follow the Location header; check if you are being redirected to a login page.");
        status(304, "Not Modified", "Your cached copy is still valid (conditional request).", "Remove If-None-Match / If-Modified-Since headers to force a full response.");
        status(400, "Bad Request", "The server could not understand or validate the request.",
                "Validate the JSON body syntax", "Compare field names and types with the API documentation",
                "Check required query parameters and the Content-Type header", "Read the error body: it usually names the invalid field");
        status(401, "Unauthorized", "Authentication is missing or invalid.",
                "Make sure an Authorization header is present (e.g. `Bearer <token>`)", "Check that the token has not expired",
                "Verify you are using the key for the right environment (test vs live)", "Check for stray spaces or quotes in the key");
        status(403, "Forbidden", "You are authenticated but not allowed to do this.",
                "Check the token's scopes/permissions", "Confirm the account has access to this resource or organization",
                "Some APIs return 403 for IP allow-list or rate-limit violations");
        status(404, "Not Found", "The URL or resource does not exist (or is hidden from you).",
                "Check the base URL, path, API version prefix and trailing slashes", "Verify resource IDs",
                "Some APIs return 404 instead of 403 for resources you cannot access");
        status(405, "Method Not Allowed", "The endpoint exists but not for this HTTP method.", "Check whether it expects GET, POST, PUT, PATCH or DELETE; see the Allow header.");
        status(408, "Request Timeout", "The server gave up waiting for the request.", "Retry; check for slow uploads or large bodies.");
        status(409, "Conflict", "The request conflicts with the current state (duplicate, version mismatch).",
                "Check for an existing resource with the same unique key", "Re-fetch the latest version before updating", "Use idempotency keys for safe retries");
        status(413, "Payload Too Large", "The body exceeds the server's size limit.", "Reduce the payload, paginate, or upload in chunks.");
        status(415, "Unsupported Media Type", "The server doesn't accept the body's Content-Type.", "Set `Content-Type: application/json` (or what the API expects).");
        status(422, "Unprocessable Entity", "The body is well-formed but fails validation rules.", "Read the validation errors in the response and fix each field.");
        status(429, "Too Many Requests", "You hit a rate limit.",
                "Respect the Retry-After header", "Add exponential back-off with jitter", "Cache responses and batch requests");
        status(500, "Internal Server Error", "The server crashed or hit an unexpected error.",
                "Retry once; if it persists the problem is server-side", "Check whether specific input triggers it",
                "Collect the request ID / correlation ID header for the API provider");
        status(501, "Not Implemented", "The server doesn't support this functionality.", "Check API docs/version for support of this method or feature.");
        status(502, "Bad Gateway", "A proxy/gateway got an invalid response from the upstream server.",
                "The upstream service may be down or crashing", "Retry with back-off", "Check provider status pages");
        status(503, "Service Unavailable", "The server is overloaded or under maintenance.", "Retry later honoring Retry-After; check the status page.");
        status(504, "Gateway Timeout", "A proxy/gateway timed out waiting for the upstream.",
                "The operation may be too slow: reduce work per request or use async APIs", "Retry with back-off");

        rule("(?i)connection refused|ECONNREFUSED|HttpHostConnectException", "Connection refused",
                "Nothing is listening on that host/port, or a firewall rejected the connection.",
                "Check host and port", "Ensure the service is running", "In Docker, use the service name instead of localhost");
        rule("(?i)timed out|timeout|SocketTimeoutException|ETIMEDOUT", "Timeout",
                "The server did not respond in time.", "Check network reachability", "Increase the timeout only if the operation is legitimately slow",
                "Look for slow database queries or upstream calls on the server");
        rule("(?i)could not resolve host|UnknownHostException|ENOTFOUND|getaddrinfo", "DNS resolution failure",
                "The host name could not be resolved to an IP address.", "Check the spelling of the host", "Verify DNS / VPN settings");
        rule("(?i)SSL|TLS|certificate|PKIX|handshake", "TLS / certificate problem",
                "The secure connection could not be established.", "Check the certificate is valid and not expired",
                "Self-signed certs need to be trusted explicitly", "Ensure the client supports the server's TLS version");
        rule("(?i)CORS|Access-Control-Allow-Origin|preflight", "CORS error",
                "The browser blocked a cross-origin response because the server didn't allow your origin.",
                "Configure the server to return Access-Control-Allow-Origin for your origin", "Handle OPTIONS preflight requests",
                "Server-to-server calls (like DevFlow's API Workspace) are not affected by CORS");
        rule("NullPointerException", "NullPointerException (Java)",
                "Code dereferenced a null reference.", "Find the first stack frame in your own package", "Check which variable on that line can be null",
                "Validate inputs and use Optional or null checks");
        rule("OutOfMemoryError", "OutOfMemoryError (Java)", "The JVM ran out of heap memory.",
                "Look for unbounded collections or loading large data at once", "Increase -Xmx only after ruling out leaks", "Capture a heap dump");
        rule("StackOverflowError", "StackOverflowError (Java)", "Recursion went too deep.", "Look for recursion without a base case or cyclic object graphs (e.g. JSON serialization of bidirectional relations).");
        rule("ClassNotFoundException|NoClassDefFoundError", "Missing class (Java)", "A class was not on the classpath at runtime.",
                "Check dependency scopes and versions", "Rebuild after dependency changes");
        rule("(?i)duplicate key|unique constraint|UniqueViolation", "Unique constraint violation", "A row with the same unique value already exists.",
                "Check for existing records before inserting", "Use idempotency keys or upserts");
        rule("(?i)invalid signature|signature does not match", "Webhook signature mismatch", "The HMAC signature didn't match the payload.",
                "Use the exact raw request body (don't re-serialize JSON)", "Confirm the secret (no extra whitespace)", "Check the timestamp is current");
        rule("(?i)blocked destination", "Blocked destination", "DevFlow blocks requests to localhost, private networks and cloud metadata endpoints (SSRF protection).",
                "Use a publicly reachable URL", "For local testing, expose the service with a tunnel");
    }

    private static void status(int code, String title, String meaning, String... steps) {
        STATUS.put(code, new Entry(code + " " + title, meaning, List.of(steps)));
    }

    private static void rule(String regex, String title, String meaning, String... steps) {
        RULES.add(new Rule(Pattern.compile(regex), new Entry(title, meaning, List.of(steps))));
    }

    public String explain(String text) {
        String input = text == null ? "" : text;
        List<Entry> found = new ArrayList<>();
        for (Rule r : RULES) {
            if (r.pattern().matcher(input).find()) {
                found.add(r.entry());
            }
        }
        Matcher m = STATUS_CODE.matcher(input);
        while (m.find() && found.size() < 5) {
            Entry e = STATUS.get(Integer.parseInt(m.group(1)));
            if (e != null && !found.contains(e)) {
                found.add(e);
            }
        }
        StringBuilder sb = new StringBuilder();
        if (found.isEmpty()) {
            sb.append("I couldn't match this to a known HTTP status code or error pattern.\n\n")
                    .append("**General debugging checklist**\n")
                    .append("1. Reproduce the problem with the smallest possible request\n")
                    .append("2. Read the full error message and the response body\n")
                    .append("3. Compare the request with the API documentation (URL, method, headers, body)\n")
                    .append("4. Check authentication and environment (test vs production)\n")
                    .append("5. Look at server logs around the same timestamp\n");
        }
        for (Entry e : found) {
            sb.append("### ").append(e.title()).append("\n").append(e.meaning()).append("\n\n**What to check**\n");
            for (int i = 0; i < e.steps().size(); i++) {
                sb.append(i + 1).append(". ").append(e.steps().get(i)).append("\n");
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }
}
