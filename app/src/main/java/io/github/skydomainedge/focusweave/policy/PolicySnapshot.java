// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.policy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Immutable wire-model. No Android dependencies; UID includes the Android user id. */
public final class PolicySnapshot {
    public static final int SCHEMA = 1;
    public static final int MAX_JSON_CHARS = 65536;
    public static final int MAX_RULES = 128;
    public static final int MAX_SOURCES = 32;
    public static final PolicySnapshot DISABLED = new PolicySnapshot(0, false, false, Collections.emptyList());
    public final long revision;
    public final boolean enabled;
    public final boolean experimental37;
    public final List<Rule> rules;

    public PolicySnapshot(long revision, boolean enabled, boolean experimental37, List<Rule> rules) {
        if (revision < 0 || rules == null || rules.size() > MAX_RULES) throw new IllegalArgumentException("snapshot bounds");
        List<Rule> copy = new ArrayList<>(rules);
        Set<String> seen = new HashSet<>();
        for (Rule r : copy) {
            if (r == null || !seen.add(r.uid + ":" + r.packageName)) throw new IllegalArgumentException("duplicate/null rule");
        }
        this.revision = revision;
        this.enabled = enabled;
        this.experimental37 = experimental37;
        this.rules = Collections.unmodifiableList(copy);
    }

    public enum Duck { SYSTEM, IGNORE, APP_CALLBACK }

    public static boolean validPackage(String name) {
        return name != null && name.length() <= 255
                && name.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+");
    }

    /** Ordinary installed application UID (including secondary users); excludes isolated/SDK sandbox. */
    public static boolean validUid(int uid) {
        int appId = uid % 100000;
        return uid >= 0 && appId >= 10000 && appId <= 19999;
    }

    public static final class Rule {
        public final String packageName;
        public final int uid;
        public final boolean enabled;
        public final boolean ignoreGain;
        public final boolean ignoreTransient;
        public final Duck duck;
        public final boolean polite;
        public final List<String> sources;

        public Rule(String packageName, int uid, boolean enabled, boolean ignoreGain,
                    boolean ignoreTransient, Duck duck, boolean polite, List<String> sources) {
            if (!validPackage(packageName) || !validUid(uid) || duck == null || sources == null
                    || sources.size() > MAX_SOURCES) throw new IllegalArgumentException("rule bounds");
            List<String> copy = new ArrayList<>(sources);
            Set<String> seen = new HashSet<>();
            for (String source : copy) {
                if (!validPackage(source) || !seen.add(source)) throw new IllegalArgumentException("invalid/duplicate source");
            }
            this.packageName = packageName;
            this.uid = uid;
            this.enabled = enabled;
            this.ignoreGain = ignoreGain;
            this.ignoreTransient = ignoreTransient;
            this.duck = duck;
            this.polite = polite;
            this.sources = Collections.unmodifiableList(copy);
        }
    }
}
