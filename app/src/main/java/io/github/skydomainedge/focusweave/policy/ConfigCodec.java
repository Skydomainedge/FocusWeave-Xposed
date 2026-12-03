// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.policy;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** String key "snapshot" in remote preferences "focusweave". Invalid input disables EVERYTHING. */
public final class ConfigCodec {
    private ConfigCodec() {}

    public static PolicySnapshot decode(String text) {
        if (text == null || text.length() == 0 || text.length() > PolicySnapshot.MAX_JSON_CHARS) return PolicySnapshot.DISABLED;
        if (!JsonSyntax.valid(text)) return PolicySnapshot.DISABLED;
        try {
            JSONTokener tokener = new JSONTokener(text);
            Object root = tokener.nextValue();
            if (!(root instanceof JSONObject) || tokener.nextClean() != 0) return PolicySnapshot.DISABLED;
            JSONObject obj = (JSONObject) root;
            keys(obj, "schema", "revision", "enabled", "experimental37", "rules");
            if (integer(obj.get("schema")) != PolicySnapshot.SCHEMA) return PolicySnapshot.DISABLED;
            long revision = integer(obj.get("revision"));
            boolean enabled = bool(obj, "enabled"), experimental = bool(obj, "experimental37");
            Object rawRules = obj.get("rules");
            if (!(rawRules instanceof JSONArray)) return PolicySnapshot.DISABLED;
            JSONArray array = (JSONArray) rawRules;
            if (array.length() > PolicySnapshot.MAX_RULES) return PolicySnapshot.DISABLED;
            List<PolicySnapshot.Rule> rules = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                Object item = array.get(i);
                if (!(item instanceof JSONObject)) return PolicySnapshot.DISABLED;
                JSONObject r = (JSONObject) item;
                keys(r, "packageName", "uid", "enabled", "ignoreGain", "ignoreTransient", "duck", "polite", "sources");
                long uid = integer(r.get("uid"));
                if (uid < 0 || uid > Integer.MAX_VALUE) return PolicySnapshot.DISABLED;
                List<String> sources = new ArrayList<>();
                if (r.has("sources")) {
                    Object rawSources = r.get("sources");
                    if (!(rawSources instanceof JSONArray)) return PolicySnapshot.DISABLED;
                    JSONArray a = (JSONArray) rawSources;
                    if (a.length() > PolicySnapshot.MAX_SOURCES) return PolicySnapshot.DISABLED;
                    for (int j = 0; j < a.length(); j++) sources.add(string(a.get(j)));
                }
                PolicySnapshot.Duck duck = r.has("duck") ? PolicySnapshot.Duck.valueOf(string(r.get("duck"))) : PolicySnapshot.Duck.SYSTEM;
                rules.add(new PolicySnapshot.Rule(string(r.get("packageName")), (int) uid,
                        bool(r, "enabled"), bool(r, "ignoreGain"), bool(r, "ignoreTransient"),
                        duck, bool(r, "polite"), sources));
            }
            return new PolicySnapshot(revision, enabled, experimental, rules);
        } catch (Exception invalid) {
            return PolicySnapshot.DISABLED;
        }
    }

    private static long integer(Object value) {
        if (!(value instanceof Integer) && !(value instanceof Long)) throw new IllegalArgumentException("integer required");
        return ((Number) value).longValue();
    }
    private static String string(Object value) {
        if (!(value instanceof String)) throw new IllegalArgumentException("string required");
        return (String) value;
    }
    private static boolean bool(JSONObject obj, String key) throws Exception {
        if (!obj.has(key)) return false;
        Object value = obj.get(key);
        if (!(value instanceof Boolean)) throw new IllegalArgumentException("boolean required");
        return (Boolean) value;
    }
    private static void keys(JSONObject obj, String... allowed) {
        Iterator<?> it = obj.keys();
        while (it.hasNext()) {
            String key = (String) it.next();
            boolean found = false;
            for (String a : allowed) if (a.equals(key)) { found = true; break; }
            if (!found) throw new IllegalArgumentException("unknown key");
        }
    }
}
