package com.devflow.apiclient.execution;

import com.devflow.common.error.ApiException;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Replaces {{variable}} placeholders with environment values. Unknown variables are left as-is and reported. */
public final class VariableResolver {

    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.\\-]{1,100})\\s*}}");

    private VariableResolver() {
    }

    /** For the URL itself, which can't be built while a variable is missing: names the missing ones instead. */
    public static String resolveUrl(String url, Map<String, String> variables) {
        Set<String> missing = new TreeSet<>();
        String resolved = resolve(url, variables, missing);
        if (!missing.isEmpty()) {
            boolean one = missing.size() == 1;
            throw ApiException.badRequest((one ? "Undefined variable in the URL: " : "Undefined variables in the URL: ")
                    + missing.stream().map(name -> "{{" + name + "}}").collect(Collectors.joining(", "))
                    + ". Select an environment where " + (one ? "it is" : "they are") + " defined and switched on.");
        }
        return resolved;
    }

    public static String resolve(String text, Map<String, String> variables, Set<String> unresolved) {
        if (text == null || text.indexOf("{{") < 0) {
            return text;
        }
        Matcher m = VAR.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String value = variables.get(name);
            if (value == null) {
                unresolved.add(name);
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(value));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
