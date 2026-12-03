// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.policy;

import java.util.HashSet;
import java.util.Set;

/** Android JSONTokener accepts comments/unquoted names/duplicates; the wire format does not. */
final class JsonSyntax {
    private final String text;
    private int at, tokens;
    private JsonSyntax(String text) { this.text = text; }
    static boolean valid(String text) {
        try {
            JsonSyntax p = new JsonSyntax(text);
            p.value(0);
            p.space();
            return p.at == text.length();
        } catch (IllegalArgumentException invalid) { return false; }
    }
    private void value(int depth) {
        if (depth > 8 || ++tokens > 16384) bad();
        space();
        char c = peek();
        if (c == '{') {
            at++;
            Set<String> keys = new HashSet<>();
            space();
            if (take('}')) return;
            do {
                space();
                if (peek() != '"' || !keys.add(string())) bad();
                space(); require(':');
                value(depth + 1); space();
                if (take('}')) return;
                require(',');
            } while (true);
        } else if (c == '[') {
            at++; space();
            if (take(']')) return;
            do {
                value(depth + 1); space();
                if (take(']')) return;
                require(',');
            } while (true);
        } else if (c == '"') string();
        else if (c == 't') literal("true");
        else if (c == 'f') literal("false");
        else if (c == 'n') literal("null");
        else number();
    }
    private String string() {
        require('"');
        StringBuilder out = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at++);
            if (c == '"') return out.toString();
            if (c < 32) bad();
            if (c == '\\') {
                c = peek(); at++;
                switch (c) {
                    case '"': case '\\': case '/': break;
                    case 'b': c = '\b'; break;
                    case 'f': c = '\f'; break;
                    case 'n': c = '\n'; break;
                    case 'r': c = '\r'; break;
                    case 't': c = '\t'; break;
                    case 'u':
                        if (at + 4 > text.length()) bad();
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            char hex = text.charAt(at++);
                            int d = hex >= '0' && hex <= '9' ? hex - '0'
                                    : hex >= 'a' && hex <= 'f' ? hex - 'a' + 10
                                    : hex >= 'A' && hex <= 'F' ? hex - 'A' + 10 : -1;
                            if (d < 0) bad();
                            code = (code << 4) | d;
                        }
                        c = (char) code; break;
                    default: bad();
                }
            }
            out.append(c);
        }
        bad(); return "";
    }
    private void number() {
        take('-');
        if (!take('0')) {
            if (peek() < '1' || peek() > '9') bad();
            digits();
        }
        if (take('.')) { int before = at; digits(); if (before == at) bad(); }
        if (take('e') || take('E')) {
            if (!take('+')) take('-');
            int before = at; digits(); if (before == at) bad();
        }
    }
    private void digits() { while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++; }
    private void literal(String word) {
        if (!text.startsWith(word, at)) bad();
        at += word.length();
    }
    private char peek() { if (at >= text.length()) bad(); return text.charAt(at); }
    private void space() {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n') return;
            at++;
        }
    }
    private boolean take(char c) {
        if (at < text.length() && text.charAt(at) == c) { at++; return true; }
        return false;
    }
    private void require(char c) { if (!take(c)) bad(); }
    private static void bad() { throw new IllegalArgumentException("invalid JSON syntax"); }
}
