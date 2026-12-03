// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.policy;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Pure, bounded decision path. No Android I/O and no request/grant manipulation. */
public final class FocusPolicy {
    private FocusPolicy() {}
    public enum Action { SYSTEM, KEEP_LOSER, APP_CALLBACK }
    public static final String PHONE_CLIENT = "AudioFocus_For_Phone_Ring_And_Calls";

    /** Only unique UID/package identities verified by the system PM may enter this map. */
    public static final class Verified {
        public static final Verified EMPTY = new Verified(PolicySnapshot.DISABLED, Collections.emptyMap());
        public final PolicySnapshot snapshot;
        private final Map<Integer, String> identities;
        private final Map<Integer, PolicySnapshot.Rule> rules;
        private final int skippedRules;
        public Verified(PolicySnapshot snapshot, Map<Integer, String> identities) {
            if (snapshot == null || identities == null) throw new IllegalArgumentException("null verified state");
            this.snapshot = snapshot;
            this.identities = Collections.unmodifiableMap(new HashMap<>(identities));
            Map<Integer, PolicySnapshot.Rule> indexed = new HashMap<>();
            int skipped = 0;
            for (PolicySnapshot.Rule r : snapshot.rules) {
                if (!r.enabled) continue;
                // Isolate individual rules whose (uid, packageName) cannot be verified (uninstalled,
                // reinstalled with a new UID, or shared UID excluded by the resolver) so other valid
                // rules remain active without weakening identity verification.
                if (!r.packageName.equals(this.identities.get(r.uid)) || indexed.containsKey(r.uid)) {
                    skipped++;
                    continue;
                }
                indexed.put(r.uid, r);
            }
            this.rules = Collections.unmodifiableMap(indexed);
            this.skippedRules = skipped;
        }
        public int identityCount() { return identities.size(); }
        public int activeRuleCount() { return rules.size(); }
        public int skippedRuleCount() { return skippedRules; }
        private boolean owns(Request r) { return r.packageName != null && r.packageName.equals(identities.get(r.uid)); }
    }

    public static final class Request {
        public final String packageName, clientId;
        public final int uid, usage, contentType, gain, flags, attributeFlags;
        public Request(String packageName, int uid, String clientId, int usage, int contentType,
                       int gain, int flags, int attributeFlags) {
            this.packageName = packageName; this.uid = uid; this.clientId = clientId;
            this.usage = usage; this.contentType = contentType; this.gain = gain;
            this.flags = flags; this.attributeFlags = attributeFlags;
        }
    }

    public static Action decide(Verified state, Request loser, Request winner, int incomingGain,
                                boolean forceDuck, boolean externalPolicy) {
        return evaluate(state, loser, winner, incomingGain, forceDuck, externalPolicy).action;
    }
    public enum Reason {
        DISABLED_EMPTY, INVALID_GAIN_EXCLUSIVE, SAME_UID, CROSS_USER, UNSAFE_SPEECH_USAGE_FLAGS,
        IDENTITY_UNKNOWN, SOURCE_MISMATCH, RULE_NOT_ENABLED, POLICY_DEFAULT,
        INCOMING_KEEP, OUTGOING_KEEP, APP_CALLBACK, FORCE_DUCK, EXTERNAL_POLICY
    }
    public static final class Decision {
        public final Action action;
        public final Reason reason;
        private Decision(Action action, Reason reason) { this.action = action; this.reason = reason; }
    }
    private static Decision system(Reason reason) { return new Decision(Action.SYSTEM, reason); }
    public static Decision evaluate(Verified state, Request loser, Request winner, int incomingGain,
                                    boolean forceDuck, boolean externalPolicy) {
        if (state == null || !state.snapshot.enabled) return system(Reason.DISABLED_EMPTY);
        if (loser == null || winner == null) return system(Reason.IDENTITY_UNKNOWN);
        if (forceDuck) return system(Reason.FORCE_DUCK);
        if (externalPolicy) return system(Reason.EXTERNAL_POLICY);
        if (incomingGain < 1 || incomingGain > 3 || incomingGain != winner.gain
                || loser.gain < 1 || loser.gain > 3 || winner.gain < 1 || winner.gain > 3)
            return system(Reason.INVALID_GAIN_EXCLUSIVE);
        if (!safe(loser) || !safe(winner) || !media(loser.usage)
                || !(media(winner.usage) || winner.usage == 5)) return system(Reason.UNSAFE_SPEECH_USAGE_FLAGS);
        if (loser.uid == winner.uid) return system(Reason.SAME_UID);
        if (loser.uid / 100000 != winner.uid / 100000) return system(Reason.CROSS_USER);
        if (!state.owns(loser) || !state.owns(winner)) return system(Reason.IDENTITY_UNKNOWN);
        PolicySnapshot.Rule outgoing = state.rules.get(winner.uid);
        if (outgoing != null && outgoing.polite) return new Decision(Action.KEEP_LOSER, Reason.OUTGOING_KEEP);
        PolicySnapshot.Rule incoming = state.rules.get(loser.uid);
        if (incoming == null) return system(Reason.RULE_NOT_ENABLED);
        if (!incoming.sources.isEmpty() && !incoming.sources.contains(winner.packageName)) return system(Reason.SOURCE_MISMATCH);
        if ((incomingGain == 1 && incoming.ignoreGain) || (incomingGain == 2 && incoming.ignoreTransient)
                || (incomingGain == 3 && incoming.duck == PolicySnapshot.Duck.IGNORE))
            return new Decision(Action.KEEP_LOSER, Reason.INCOMING_KEEP);
        if (incomingGain == 3 && incoming.duck == PolicySnapshot.Duck.APP_CALLBACK)
            return new Decision(Action.APP_CALLBACK, Reason.APP_CALLBACK);
        return system(Reason.POLICY_DEFAULT);
    }

    /** Signature validation is an additional requirement; 37 remains unverified even when opted in. */
    public static boolean supportsSdk(PolicySnapshot snapshot, int sdk) {
        return snapshot != null && snapshot.enabled && sdk >= 32 && sdk <= 37
                && (sdk != 37 || snapshot.experimental37);
    }

    private static boolean media(int usage) { return usage == 1 || usage == 14; }
    private static boolean safe(Request r) {
        return PolicySnapshot.validUid(r.uid) && r.clientId != null && !r.clientId.isEmpty()
                && !PHONE_CLIENT.equals(r.clientId) && r.gain >= 1 && r.gain <= 3
                && (r.flags & ~3) == 0 && r.attributeFlags == 0
                && r.contentType >= 0 && r.contentType <= 4 && r.contentType != 1;
    }
}
