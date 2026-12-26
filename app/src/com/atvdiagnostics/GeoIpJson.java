package com.atvdiagnostics;

import org.json.JSONObject;
import org.json.JSONTokener;
import java.util.HashSet;
import java.util.Set;

/** Adapted from Presto's GeoIpJson (Apache-2.0). Validate strict JSON before Android's permissive decoder. */
final class GeoIpJson {
    private final String text;
    private int index;
    private GeoIpJson(String text) { this.text = text; }

    static JSONObject parse(String text) {
        try {
            GeoIpJson syntax = new GeoIpJson(text);
            if (!syntax.take('{') || !syntax.members('}', 1, true)) return null;
            syntax.whitespace();
            return syntax.index == text.length() ? new JSONObject(text) : null;
        } catch (Exception ignored) { return null; }
    }
    private boolean value(int depth) throws Exception {
        if (depth > 32) return false;
        switch (whitespace()) {
            case '{': index++; return members('}', depth, true);
            case '[': index++; return members(']', depth, false);
            case '"': index++; return stringBody();
            case 't': return literal("true");
            case 'f': return literal("false");
            case 'n': return literal("null");
            default: return number();
        }
    }
    private boolean members(char end, int depth, boolean named) throws Exception {
        if (take(end)) return true;
        Set<String> names = named ? new HashSet<>() : null;
        do {
            if (names != null) {
                if (!take('"')) return false;
                int start = index - 1;
                if (!stringBody()) return false;
                String name = (String) new JSONTokener(text.substring(start, index)).nextValue();
                if (!names.add(name) || !take(':')) return false;
            }
            if (!value(depth + 1)) return false;
        } while (take(','));
        return take(end);
    }
    private boolean stringBody() {
        while (index < text.length()) {
            char c = text.charAt(index++);
            if (c == '"') return true;
            if (c < ' ') return false;
            if (c == '\\') {
                if (index == text.length()) return false;
                char escape = text.charAt(index++);
                if (escape == 'u') {
                    for (int i = 0; i < 4; i++) {
                        if (index == text.length() || "0123456789abcdefABCDEF".indexOf(text.charAt(index++)) < 0) return false;
                    }
                } else if ("\"\\/bfnrt".indexOf(escape) < 0) return false;
            }
        }
        return false;
    }
    private boolean literal(String token) {
        if (!text.startsWith(token, index)) return false;
        index += token.length();
        return true;
    }
    private boolean number() {
        consume('-');
        if (!consume('0') && !digits()) return false;
        if (consume('.') && !digits()) return false;
        if (consume('e') || consume('E')) {
            if (!consume('+')) consume('-');
            if (!digits()) return false;
        }
        return true;
    }
    private boolean digits() {
        int start = index;
        while (index < text.length() && text.charAt(index) >= '0' && text.charAt(index) <= '9') index++;
        return index > start;
    }
    private boolean take(char c) { whitespace(); return consume(c); }
    private boolean consume(char c) {
        if (index == text.length() || text.charAt(index) != c) return false;
        index++;
        return true;
    }
    private char whitespace() {
        while (index < text.length() && " \t\r\n".indexOf(text.charAt(index)) >= 0) index++;
        return index == text.length() ? 0 : text.charAt(index);
    }
}
