package com.schemaguard.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits a script on semicolons, ignoring those inside quotes, comments and $$ blocks. */
public final class StatementSplitter {

    private static final Pattern DOLLAR_TAG = Pattern.compile("\\$([A-Za-z_]\\w*)?\\$");

    private StatementSplitter() {
    }

    public static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        Matcher tag = DOLLAR_TAG.matcher(script);
        int i = 0;
        while (i < script.length()) {
            char c = script.charAt(i);
            if (script.startsWith("--", i)) {
                int end = script.indexOf('\n', i);
                i = end < 0 ? script.length() : end;
                current.append(' ');
            } else if (script.startsWith("/*", i)) {
                int end = script.indexOf("*/", i + 2);
                i = end < 0 ? script.length() : end + 2;
                current.append(' ');
            } else if (c == '\'' || c == '"') {
                int end = script.indexOf(c, i + 1);
                int next = end < 0 ? script.length() : end + 1;
                current.append(script, i, next);
                i = next;
            } else if (c == '$' && tag.region(i, script.length()).lookingAt()) {
                int end = script.indexOf(tag.group(), tag.end());
                int next = end < 0 ? script.length() : end + tag.group().length();
                current.append(script, i, next);
                i = next;
            } else if (c == ';') {
                add(statements, current);
                i++;
            } else {
                current.append(c);
                i++;
            }
        }
        add(statements, current);
        return statements;
    }

    private static void add(List<String> statements, StringBuilder current) {
        String sql = current.toString().strip();
        if (!sql.isEmpty()) statements.add(sql);
        current.setLength(0);
    }
}