package com.devflow.common.security;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes credentials from text before it is logged, stored in history or sent to an LLM.
 * It is intentionally conservative: redacting a harmless value is better than leaking a secret.
 */
public final class SensitiveDataRedactor {

    public static final String REDACTED = "[REDACTED]";

    private static final Set<String> SENSITIVE_HEADER_NAMES = Set.of(
            "authorization", "proxy-authorization", "cookie", "set-cookie", "x-api-key", "api-key", "apikey",
            "x-auth-token", "x-access-token", "x-csrf-token", "x-xsrf-token", "x-amz-security-token",
            "x-hub-signature", "x-hub-signature-256", "x-devflow-signature", "anthropic-api-key", "openai-api-key");

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(pass(word|wd)?|secret|token|api[_-]?key|apikey|access[_-]?key|private[_-]?key|credential|session|auth|signature|client[_-]?secret|refresh)");

    /** JSON "key": "value" pairs whose key looks sensitive. */
    private static final Pattern JSON_PAIR = Pattern.compile(
            "(\"([^\"\\\\]{1,80})\"\\s*:\\s*)\"((?:[^\"\\\\]|\\\\.)*)\"");

    /** key=value pairs (query strings, form bodies, env-style text). */
    private static final Pattern KV_PAIR = Pattern.compile("(?i)\\b([a-z0-9_.-]{1,60})=([^&\\s\"',;]+)");

    /** Well-known token formats and auth schemes. */
    private static final Pattern[] TOKEN_PATTERNS = {
            Pattern.compile("(?i)\\b(Bearer|Basic|Token)\\s+[A-Za-z0-9._~+/=-]{8,}"),
            Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}"),                       // OpenAI / Anthropic style keys
            Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{20,}"),                  // GitHub tokens
            Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{20,}"),
            Pattern.compile("\\bxox[abpr]-[A-Za-z0-9-]{10,}"),                // Slack
            Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),                         // AWS access key id
            Pattern.compile("\\bwhsec_[A-Za-z0-9_-]{16,}"),                    // webhook secrets
            Pattern.compile("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"), // JWTs
            Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----")
    };

    private SensitiveDataRedactor() {
    }

    public static boolean isSensitiveHeader(String name) {
        return name != null && SENSITIVE_HEADER_NAMES.contains(name.toLowerCase(Locale.ROOT));
    }

    public static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEY.matcher(key).find();
    }

    /** Redacts a header value if the header name is sensitive. */
    public static String redactHeaderValue(String name, String value) {
        return isSensitiveHeader(name) || isSensitiveKey(name) ? REDACTED : value;
    }

    /** Redacts credentials inside free text (JSON, logs, stack traces, query strings). */
    public static String redactText(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = text;
        for (Pattern p : TOKEN_PATTERNS) {
            result = p.matcher(result).replaceAll(REDACTED);
        }
        result = replace(JSON_PAIR, result, m -> isSensitiveKey(m.group(2))
                ? m.group(1) + "\"" + REDACTED + "\"" : m.group(0));
        result = replace(KV_PAIR, result, m -> isSensitiveKey(m.group(1))
                ? m.group(1) + "=" + REDACTED : m.group(0));
        return result;
    }

    private static String replace(Pattern pattern, String input, java.util.function.Function<Matcher, String> fn) {
        Matcher m = pattern.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(fn.apply(m)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
