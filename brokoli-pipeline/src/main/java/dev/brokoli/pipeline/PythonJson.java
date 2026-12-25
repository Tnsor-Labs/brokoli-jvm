package dev.brokoli.pipeline;

import dev.brokoli.bundle.internal.Utf8;
import dev.brokoli.task.internal.JsonNumbers;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class PythonJson {

    private static final char EXPONENT = 'e';
    private static final char POINT = '.';
    private static final char FIRST_PRINTABLE = ' ';
    private static final char LAST_PRINTABLE = '~';
    private static final int SMALLEST_PLAIN_POINT = -3;
    private static final int LARGEST_PLAIN_POINT = 16;

    private PythonJson() {
    }

    static String dumps(JsonNode value) {
        return dumps(value, ",", ":");
    }

    static String dumpsSpaced(JsonNode value) {
        return dumps(value, ", ", ": ");
    }

    private static String dumps(JsonNode value, String comma, String colon) {
        StringBuilder json = new StringBuilder();
        write(value, json, comma, colon);
        return json.toString();
    }

    static String repr(double value) {
        if (value == 0) {
            return Double.doubleToRawLongBits(value) < 0 ? "-0.0" : "0.0";
        }
        if (value < 0) {
            return "-" + repr(-value);
        }
        String shortest = JsonNumbers.format(value);
        int exponentAt = shortest.indexOf(EXPONENT);
        String mantissa = exponentAt < 0 ? shortest : shortest.substring(0, exponentAt);
        int exponent = exponentAt < 0 ? 0 : Integer.parseInt(shortest.substring(exponentAt + 1));
        int pointAt = mantissa.indexOf(POINT);
        String whole = pointAt < 0 ? mantissa : mantissa.substring(0, pointAt);
        String digits = pointAt < 0 ? whole : whole + mantissa.substring(pointAt + 1);
        int point = whole.length() + exponent;
        int leadingZeros = 0;
        while (digits.charAt(leadingZeros) == '0') {
            leadingZeros++;
        }
        digits = digits.substring(leadingZeros).replaceFirst("0+$", "");
        point -= leadingZeros;
        return layout(digits, point);
    }

    private static String layout(String digits, int point) {
        if (point < SMALLEST_PLAIN_POINT || point > LARGEST_PLAIN_POINT) {
            String fraction = digits.length() == 1 ? "" : POINT + digits.substring(1);
            int exponent = point - 1;
            return digits.charAt(0) + fraction + EXPONENT + (exponent < 0 ? "-" : "+")
                    + String.format(Locale.ROOT, "%02d", Math.abs(exponent));
        }
        if (point <= 0) {
            return "0" + POINT + "0".repeat(-point) + digits;
        }
        if (point < digits.length()) {
            return digits.substring(0, point) + POINT + digits.substring(point);
        }
        return digits + "0".repeat(point - digits.length()) + POINT + "0";
    }

    private static void write(JsonNode value, StringBuilder json, String comma, String colon) {
        if (value.isObject()) {
            List<Map.Entry<String, JsonNode>> properties = new ArrayList<>(value.properties());
            properties.sort(Map.Entry.comparingByKey(Utf8.ORDER));
            json.append('{');
            for (int i = 0; i < properties.size(); i++) {
                json.append(i == 0 ? "" : comma);
                string(properties.get(i).getKey(), json);
                json.append(colon);
                write(properties.get(i).getValue(), json, comma, colon);
            }
            json.append('}');
        } else if (value.isArray()) {
            json.append('[');
            int i = 0;
            for (JsonNode item : value.values()) {
                json.append(i++ == 0 ? "" : comma);
                write(item, json, comma, colon);
            }
            json.append(']');
        } else if (value.isString()) {
            string(value.stringValue(), json);
        } else if (value.isIntegralNumber()) {
            json.append(value.bigIntegerValue());
        } else if (value.isFloatingPointNumber()) {
            json.append(repr(value.doubleValue()));
        } else if (value.isBoolean()) {
            json.append(value.booleanValue());
        } else {
            json.append("null");
        }
    }

    private static void string(String text, StringBuilder json) {
        json.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (c < FIRST_PRINTABLE || c > LAST_PRINTABLE) {
                        json.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        json.append(c);
                    }
                }
            }
        }
        json.append('"');
    }
}
