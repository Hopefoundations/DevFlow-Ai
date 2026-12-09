package com.devflow.webhook.service;

import com.devflow.config.DevFlowProperties;
import com.devflow.webhook.domain.WebhookEndpoint;
import com.devflow.webhook.domain.WebhookEvent;
import com.devflow.webhook.repository.WebhookEndpointRepository;
import com.devflow.webhook.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Runs the handler for an event and records the outcome. Failures are retried automatically with
 * exponential back-off (1, 2, 4, 8 ... minutes) up to {@code devflow.webhooks.max-attempts}.
 */
@Service
public class WebhookProcessor {

    private static final Logger log = LoggerFactory.getLogger(WebhookProcessor.class);

    private final WebhookEventRepository events;
    private final WebhookEndpointRepository endpoints;
    private final WebhookEventHandler handler;
    private final DevFlowProperties.Webhooks cfg;
    private final TransactionTemplate tx;

    public WebhookProcessor(WebhookEventRepository events, WebhookEndpointRepository endpoints,
                            WebhookEventHandler handler, DevFlowProperties properties,
                            org.springframework.transaction.PlatformTransactionManager txManager) {
        this.events = events;
        this.endpoints = endpoints;
        this.handler = handler;
        this.cfg = properties.webhooks();
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(Propagation.REQUIRES_NEW.value());
    }

    /** Processes one event in its own transaction. Returns the resulting status. */
    public WebhookEvent.Status process(UUID eventId) {
        // Mark PROCESSING first (separate tx) so concurrent retries can see it.
        Boolean claimed = tx.execute(s -> {
            WebhookEvent e = events.findById(eventId).orElse(null);
            if (e == null || e.getStatus() == WebhookEvent.Status.PROCESSED || e.getStatus() == WebhookEvent.Status.REJECTED
                    || e.getStatus() == WebhookEvent.Status.PROCESSING) {
                return false;
            }
            e.setStatus(WebhookEvent.Status.PROCESSING);
            e.setAttempts(e.getAttempts() + 1);
            return true;
        });
        if (!Boolean.TRUE.equals(claimed)) {
            return events.findById(eventId).map(WebhookEvent::getStatus).orElse(null);
        }

        String error = null;
        try {
            tx.executeWithoutResult(s -> {
                WebhookEvent e = events.findById(eventId).orElseThrow();
                WebhookEndpoint ep = endpoints.findById(e.getEndpointId()).orElseThrow();
                handler.handle(ep, e);
            });
        } catch (WebhookEventHandler.ProcessingException ex) {
            error = ex.getMessage();
        } catch (RuntimeException ex) {
            log.warn("Webhook event {} processing failed", eventId, ex);
            error = "Unexpected processing error: " + ex.getClass().getSimpleName();
        }

        final String finalError = error;
        return tx.execute(s -> {
            WebhookEvent e = events.findById(eventId).orElseThrow();
            Instant now = Instant.now();
            if (finalError == null) {
                e.setStatus(WebhookEvent.Status.PROCESSED);
                e.setProcessedAt(now);
                e.setLastError(null);
                e.setNextRetryAt(null);
            } else {
                e.setStatus(WebhookEvent.Status.FAILED);
                e.setLastError(finalError.length() > 1000 ? finalError.substring(0, 1000) : finalError);
                e.setNextRetryAt(e.getAttempts() < cfg.maxAttempts()
                        ? now.plus(Duration.ofMinutes(1L << Math.min(e.getAttempts() - 1, 10)))
                        : null);
            }
            return e.getStatus();
        });
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    @Transactional(propagation = Propagation.NEVER)
    public void retryDueEvents() {
        if (!cfg.autoRetryEnabled()) {
            return;
        }
        List<UUID> due = events.findDueForRetry(Instant.now(), PageRequest.of(0, 50));
        for (UUID id : due) {
            WebhookEvent.Status status = process(id);
            log.info("Automatic webhook retry for event {} -> {}", id, status);
        }
    }
}
