package dev.brokoli.pipeline;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SqlReferences {

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{(param|item)\\.[^}]*\\}");
    private static final String LINE_COMMENT = "--";
    private static final String COMMENT_START = "/*";
    private static final String COMMENT_END = "*/";

    private SqlReferences() {
    }

    static void requireBindable(String node, String query) {
        int position = 0;
        while (position < query.length()) {
            position = endOfPart(node, query, position);
        }
    }

    private static int endOfPart(String node, String query, int start) {
        if (query.startsWith(LINE_COMMENT, start)) {
            int lineEnd = query.indexOf('\n', start);
            return lineEnd < 0 ? query.length() : lineEnd;
        }
        if (query.startsWith(COMMENT_START, start)) {
            int commentEnd = query.indexOf(COMMENT_END, start + COMMENT_START.length());
            return commentEnd < 0 ? query.length() : commentEnd + COMMENT_END.length();
        }
        return switch (query.charAt(start)) {
            case '\'', '"' -> endOfLiteral(node, query, start);
            case '`' -> endOfName(node, query, start);
            default -> endOfReference(query, start, start + 1);
        };
    }

    private static int endOfLiteral(String node, String query, int start) {
        int referenceEnd = endOfReference(query, start + 1, query.length());
        if (referenceEnd < query.length() && query.charAt(referenceEnd) == query.charAt(start)) {
            return referenceEnd + 1;
        }
        int end = endOfQuoted(query, start);
        Matcher reference = REFERENCE.matcher(query).region(start, end);
        if (reference.find()) {
            throw new PipelineException(node + ": the query has " + reference.group() + " inside a longer literal,"
                    + " where its value cannot be bound; build the value outside the literal, such as CONCAT('%', '"
                    + reference.group() + "', '%')");
        }
        return end;
    }

    private static int endOfName(String node, String query, int start) {
        int end = endOfQuoted(query, start);
        Matcher reference = REFERENCE.matcher(query).region(start, end);
        if (reference.find()) {
            throw new PipelineException(node + ": the query has " + reference.group() + " as a name in backticks, and"
                    + " a database cannot bind a table or column name; write a fixed name, or a workspace variable"
                    + " such as ${var.table}");
        }
        return end;
    }

    private static int endOfReference(String query, int start, int otherwise) {
        Matcher reference = REFERENCE.matcher(query).region(start, query.length());
        return reference.lookingAt() ? reference.end() : otherwise;
    }

    private static int endOfQuoted(String query, int start) {
        char quote = query.charAt(start);
        int position = start + 1;
        while (position < query.length()) {
            if (query.charAt(position) != quote) {
                position++;
            } else if (position + 1 < query.length() && query.charAt(position + 1) == quote) {
                position += 2;
            } else {
                return position + 1;
            }
        }
        return query.length();
    }
}
