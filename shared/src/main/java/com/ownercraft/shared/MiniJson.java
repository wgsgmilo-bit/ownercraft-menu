package com.ownercraft.shared;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Small dependency-free JSON reader and writer.
 * Supports objects, arrays, strings, numbers, booleans, and null.
 */
public final class MiniJson {
    private static final int MAX_DEPTH = 32;

    private MiniJson() {
    }

    public static String stringify(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out, 0);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("JSON is too deep.");
        }
        if (value == null) {
            out.append("null");
        } else if (value instanceof String) {
            writeString((String) value, out);
        } else if (value instanceof Boolean) {
            out.append(value.toString());
        } else if (value instanceof Number) {
            if (value instanceof Double || value instanceof Float) {
                double number = ((Number) value).doubleValue();
                if (Double.isNaN(number) || Double.isInfinite(number)) {
                    out.append("null");
                    return;
                }
            }
            out.append(value.toString());
        } else if (value instanceof Map<?, ?>) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                writeString(String.valueOf(entry.getKey()), out);
                out.append(':');
                write(entry.getValue(), out, depth + 1);
            }
            out.append('}');
        } else if (value instanceof Iterable<?>) {
            out.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) value) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                write(item, out, depth + 1);
            }
            out.append(']');
        } else {
            writeString(String.valueOf(value), out);
        }
    }

    private static void writeString(String text, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
    }

    public static Object parse(String text) {
        if (text == null) {
            throw new JsonException("JSON is empty.");
        }
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        Object value = parser.readValue(0);
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw new JsonException("Unexpected text after JSON.");
        }
        return value;
    }

    public static Map<String, Object> parseObject(String text) {
        Object value = parse(text);
        if (!(value instanceof Map<?, ?>)) {
            throw new JsonException("JSON object expected.");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) value;
        return map;
    }

    public static final class JsonException extends RuntimeException {
        public JsonException(String message) {
            super(message);
        }
    }

    private static final class Parser {
        private final String source;
        private final int length;
        private int index;

        Parser(String source) {
            this.source = source;
            this.length = source.length();
        }

        boolean atEnd() {
            return index >= length;
        }

        void skipWhitespace() {
            while (index < length) {
                char c = source.charAt(index);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    index++;
                } else {
                    break;
                }
            }
        }

        Object readValue(int depth) {
            if (depth > MAX_DEPTH) {
                throw error("JSON is too deep.");
            }
            skipWhitespace();
            if (index >= length) {
                throw error("Unexpected end of JSON.");
            }
            char c = source.charAt(index);
            switch (c) {
                case '{':
                    return readObject(depth + 1);
                case '[':
                    return readArray(depth + 1);
                case '"':
                    return readString();
                case 't':
                    expect("true");
                    return Boolean.TRUE;
                case 'f':
                    expect("false");
                    return Boolean.FALSE;
                case 'n':
                    expect("null");
                    return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return readNumber();
                    }
                    throw error("Unexpected character in JSON.");
            }
        }

        private Map<String, Object> readObject(int depth) {
            index++;
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (index < length && source.charAt(index) == '}') {
                index++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (index >= length || source.charAt(index) != '"') {
                    throw error("Object key must be a string.");
                }
                String key = readString();
                skipWhitespace();
                if (index >= length || source.charAt(index) != ':') {
                    throw error("Expected ':' after object key.");
                }
                index++;
                Object value = readValue(depth);
                map.put(key, value);
                skipWhitespace();
                if (index >= length) {
                    throw error("Unclosed object.");
                }
                char c = source.charAt(index++);
                if (c == '}') {
                    return map;
                }
                if (c != ',') {
                    throw error("Expected ',' or '}'.");
                }
            }
        }

        private List<Object> readArray(int depth) {
            index++;
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (index < length && source.charAt(index) == ']') {
                index++;
                return list;
            }
            while (true) {
                list.add(readValue(depth));
                skipWhitespace();
                if (index >= length) {
                    throw error("Unclosed array.");
                }
                char c = source.charAt(index++);
                if (c == ']') {
                    return list;
                }
                if (c != ',') {
                    throw error("Expected ',' or ']'.");
                }
            }
        }

        private String readString() {
            index++;
            StringBuilder out = new StringBuilder();
            while (true) {
                if (index >= length) {
                    throw error("Unclosed string.");
                }
                char c = source.charAt(index++);
                if (c == '"') {
                    return out.toString();
                }
                if (c == '\\') {
                    if (index >= length) {
                        throw error("Unclosed escape sequence.");
                    }
                    char escape = source.charAt(index++);
                    switch (escape) {
                        case '"':
                            out.append('"');
                            break;
                        case '\\':
                            out.append('\\');
                            break;
                        case '/':
                            out.append('/');
                            break;
                        case 'b':
                            out.append('\b');
                            break;
                        case 'f':
                            out.append('\f');
                            break;
                        case 'n':
                            out.append('\n');
                            break;
                        case 'r':
                            out.append('\r');
                            break;
                        case 't':
                            out.append('\t');
                            break;
                        case 'u':
                            if (index + 4 > length) {
                                throw error("Bad unicode escape.");
                            }
                            int code = 0;
                            for (int i = 0; i < 4; i++) {
                                int hex = hexValue(source.charAt(index++));
                                if (hex < 0) {
                                    throw error("Bad unicode escape.");
                                }
                                code = (code << 4) | hex;
                            }
                            out.append((char) code);
                            break;
                        default:
                            throw error("Bad escape sequence.");
                    }
                } else {
                    if (c < 0x20) {
                        throw error("Control character in string.");
                    }
                    out.append(c);
                }
            }
        }

        private Object readNumber() {
            int start = index;
            if (source.charAt(index) == '-') {
                index++;
            }
            if (index >= length) {
                throw error("Bad number.");
            }
            char first = source.charAt(index);
            if (first == '0') {
                index++;
                if (index < length && isDigit(source.charAt(index))) {
                    throw error("Bad number.");
                }
            } else if (first >= '1' && first <= '9') {
                while (index < length && isDigit(source.charAt(index))) {
                    index++;
                }
            } else {
                throw error("Bad number.");
            }
            boolean fractional = false;
            if (index < length && source.charAt(index) == '.') {
                fractional = true;
                index++;
                if (index >= length || !isDigit(source.charAt(index))) {
                    throw error("Bad number.");
                }
                while (index < length && isDigit(source.charAt(index))) {
                    index++;
                }
            }
            if (index < length && (source.charAt(index) == 'e' || source.charAt(index) == 'E')) {
                fractional = true;
                index++;
                if (index < length && (source.charAt(index) == '+' || source.charAt(index) == '-')) {
                    index++;
                }
                if (index >= length || !isDigit(source.charAt(index))) {
                    throw error("Bad number.");
                }
                while (index < length && isDigit(source.charAt(index))) {
                    index++;
                }
            }
            String raw = source.substring(start, index);
            try {
                if (!fractional) {
                    try {
                        return Long.valueOf(raw);
                    } catch (NumberFormatException ignored) {
                        return Double.valueOf(raw);
                    }
                }
                return Double.valueOf(raw);
            } catch (NumberFormatException e) {
                throw error("Bad number.");
            }
        }

        private void expect(String word) {
            if (!source.startsWith(word, index)) {
                throw error("Unexpected token in JSON.");
            }
            index += word.length();
        }

        private JsonException error(String message) {
            return new JsonException(message + " (at position " + index + ")");
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private static int hexValue(char c) {
            if (c >= '0' && c <= '9') {
                return c - '0';
            }
            if (c >= 'a' && c <= 'f') {
                return c - 'a' + 10;
            }
            if (c >= 'A' && c <= 'F') {
                return c - 'A' + 10;
            }
            return -1;
        }
    }
}
