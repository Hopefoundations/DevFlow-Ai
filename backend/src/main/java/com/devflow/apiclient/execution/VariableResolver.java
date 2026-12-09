package com.devflow.apiclient.execution;

import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replaces {{variable}} placeholders with environment values. Unknown variables are left as-is and reported. */
public final class VariableResolver {

    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.\\-]{1,100})\\s*}}");

    private VariableResolver() {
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
