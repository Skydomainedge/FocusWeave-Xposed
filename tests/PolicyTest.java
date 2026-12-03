package io.github.skydomainedge.focusweave.policy;

import java.util.*;
import static io.github.skydomainedge.focusweave.policy.FocusPolicy.Action.*;

/** Run with a plain JDK; this compilation does not include android.jar or org.json. */
public final class PolicyTest {
    static int assertions;
    static final String A = "com.example.player", B = "com.example.source", C = "com.example.other";
    static final int UA = 10101, UB = 10102, UC = 10103;
    static final Map<Integer, String> IDENTITIES = new HashMap<>();
    static { IDENTITIES.put(UA, A); IDENTITIES.put(UB, B); IDENTITIES.put(UC, C); IDENTITIES.put(1010101, A); IDENTITIES.put(1010102, B); }
    static void check(boolean ok, String name) {
        assertions++;
        if (!ok) throw new AssertionError(name);
    }
    static void rejected(Runnable r, String name) {
        boolean failed = false;
        try { r.run(); } catch (IllegalArgumentException expected) { failed = true; }
        check(failed, name);
    }
    static PolicySnapshot.Rule rule(String name, int uid, boolean enabled, boolean gain, boolean transientLoss,
                                    PolicySnapshot.Duck duck, boolean polite, String... sources) {
        return new PolicySnapshot.Rule(name, uid, enabled, gain, transientLoss, duck, polite, Arrays.asList(sources));
    }
    static PolicySnapshot.Rule all() { return rule(A, UA, true, true, true, PolicySnapshot.Duck.IGNORE, false); }
    static FocusPolicy.Verified state(PolicySnapshot.Rule... rules) {
        return new FocusPolicy.Verified(new PolicySnapshot(1, true, false, Arrays.asList(rules)), IDENTITIES);
    }
    static FocusPolicy.Request request(String name, int uid, int usage, int content, int gain, int flags, String client, int aaFlags) {
        return new FocusPolicy.Request(name, uid, client, usage, content, gain, flags, aaFlags);
    }
    static FocusPolicy.Request player() { return request(A, UA, 1, 2, 1, 0, "player", 0); }
    static FocusPolicy.Request winner(int gain) { return request(B, UB, 1, 2, gain, 0, "winner", 0); }
    static FocusPolicy.Action decide(FocusPolicy.Verified s, FocusPolicy.Request l, FocusPolicy.Request w, int gain) {
        return FocusPolicy.decide(s, l, w, gain, false, false);
    }
    static void reason(FocusPolicy.Reason reason, FocusPolicy.Action action, FocusPolicy.Verified state,
                       FocusPolicy.Request loser, FocusPolicy.Request winner, int gain, boolean force, boolean external) {
        FocusPolicy.Decision d = FocusPolicy.evaluate(state, loser, winner, gain, force, external);
        check(d.reason == reason && d.action == action, "reason/action " + reason);
        check(FocusPolicy.decide(state, loser, winner, gain, force, external) == d.action, "single decision path " + reason);
    }
    public static void main(String[] args) {
        for (int gain = 1; gain <= 3; gain++) {
            check(decide(state(all()), player(), winner(gain), gain) == KEEP_LOSER, "gain " + gain);
            check(decide(state(), player(), winner(gain), gain) == SYSTEM, "unselected " + gain);
            check(decide(state(rule(A, UA, false, true, true, PolicySnapshot.Duck.IGNORE, true)), player(), winner(gain), gain) == SYSTEM, "rule disabled");
            check(FocusPolicy.decide(state(all()), player(), winner(gain), gain, true, false) == SYSTEM, "forced duck");
            check(FocusPolicy.decide(state(all()), player(), winner(gain), gain, false, true) == SYSTEM, "external policy");
        }
        check(decide(state(rule(A, UA, true, false, false, PolicySnapshot.Duck.SYSTEM, false)), player(), winner(1), 1) == SYSTEM, "default gain");
        check(decide(state(rule(A, UA, true, false, false, PolicySnapshot.Duck.SYSTEM, false)), player(), winner(2), 2) == SYSTEM, "default transient");
        check(decide(state(rule(A, UA, true, false, false, PolicySnapshot.Duck.SYSTEM, false)), player(), winner(3), 3) == SYSTEM, "system duck");
        check(decide(state(rule(A, UA, true, false, false, PolicySnapshot.Duck.APP_CALLBACK, false)), player(), winner(3), 3) == APP_CALLBACK, "callback duck");
        check(decide(state(rule(A, UA, true, false, false, PolicySnapshot.Duck.APP_CALLBACK, false)), player(), winner(1), 1) == SYSTEM, "callback not permanent");
        check(decide(state(rule(A, UA, true, true, false, PolicySnapshot.Duck.SYSTEM, false)), player(), winner(2), 2) == SYSTEM, "gain flag not transient");
        check(decide(state(rule(A, UA, true, false, true, PolicySnapshot.Duck.SYSTEM, false)), player(), winner(1), 1) == SYSTEM, "transient flag not gain");
        check(decide(state(rule(A, UA, true, true, true, PolicySnapshot.Duck.IGNORE, false, B)), player(), winner(1), 1) == KEEP_LOSER, "source allowed");
        check(decide(state(rule(A, UA, true, true, true, PolicySnapshot.Duck.IGNORE, false, C)), player(), winner(1), 1) == SYSTEM, "source denied");
        check(decide(state(rule(B, UB, true, false, false, PolicySnapshot.Duck.SYSTEM, true, C)), player(), winner(1), 1) == KEEP_LOSER, "polite outgoing ignores sources");
        check(decide(state(rule(A, UA, true, false, false, PolicySnapshot.Duck.SYSTEM, true)), player(), winner(1), 1) == SYSTEM, "polite not incoming");
        check(decide(state(all()), player(), request(A, UA, 1, 2, 1, 0, "another-client", 0), 1) == SYSTEM, "same UID");
        check(decide(state(all()), player(), request(B, 1010102, 1, 2, 1, 0, "winner", 0), 1) == SYSTEM, "cross user");
        check(decide(state(rule(A, 1010101, true, true, true, PolicySnapshot.Duck.IGNORE, false)),
                request(A, 1010101, 1, 2, 1, 0, "player", 0), request(B, 1010102, 1, 2, 1, 0, "winner", 0), 1) == KEEP_LOSER, "same secondary user");
        check(decide(state(all()), player(), request(C, UB, 1, 2, 1, 0, "spoof", 0), 1) == SYSTEM, "spoof source package");
        check(decide(state(all()), request(C, UA, 1, 2, 1, 0, "spoof", 0), winner(1), 1) == SYSTEM, "spoof target package");
        check(decide(state(all()), player(), request(B, 10999, 1, 2, 1, 0, "unknown", 0), 1) == SYSTEM, "uncached source");
        Map<Integer, String> sharedUid = new HashMap<>(IDENTITIES); sharedUid.remove(UA);
        FocusPolicy.Verified isolatedOnly = new FocusPolicy.Verified(new PolicySnapshot(1, true, false, Arrays.asList(all())), sharedUid);
        check(isolatedOnly.activeRuleCount() == 0 && isolatedOnly.skippedRuleCount() == 1, "shared/uninstalled rule isolated");
        check(decide(isolatedOnly, player(), winner(1), 1) == SYSTEM, "isolated rule falls back to SYSTEM");
        PolicySnapshot.Rule validB = rule(B, UB, true, true, true, PolicySnapshot.Duck.IGNORE, false);
        FocusPolicy.Verified mixed = new FocusPolicy.Verified(new PolicySnapshot(1, true, false, Arrays.asList(all(), validB)), sharedUid);
        check(mixed.activeRuleCount() == 1 && mixed.skippedRuleCount() == 1, "unverified rule isolated without disabling valid rules");
        check(decide(mixed, player(), winner(1), 1) == SYSTEM, "isolated player rule stays inactive");
        check(decide(mixed, request(B, UB, 1, 2, 1, 0, "b-player", 0), request(C, UC, 1, 2, 1, 0, "c-win", 0), 1) == KEEP_LOSER,
                "other valid rule remains active when sibling rule is isolated");
        Map<Integer, String> reassignedUid = new HashMap<>(IDENTITIES); reassignedUid.put(UA, C);
        FocusPolicy.Verified reassigned = new FocusPolicy.Verified(new PolicySnapshot(1, true, false, Arrays.asList(all())), reassignedUid);
        check(reassigned.activeRuleCount() == 0 && reassigned.skippedRuleCount() == 1, "reassigned UID rule isolated");
        check(decide(reassigned, request(C, UA, 1, 2, 1, 0, "new-owner", 0), winner(1), 1) == SYSTEM,
                "new package reusing old UID never inherits old rule");
        FocusPolicy.Verified disabledMissing = new FocusPolicy.Verified(
                new PolicySnapshot(1, true, false, Arrays.asList(rule(A, UA, false, true, true, PolicySnapshot.Duck.IGNORE, false))), sharedUid);
        check(disabledMissing.activeRuleCount() == 0 && disabledMissing.skippedRuleCount() == 0,
                "disabled missing rule does not count as skipped");
        for (int usage : new int[]{0, 2, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 15, 16, 17, 1000, -1}) {
            check(decide(state(all()), player(), request(B, UB, usage, 2, 1, 0, "winner", 0), 1) == SYSTEM, "safe winner usage " + usage);
            check(decide(state(all()), request(A, UA, usage, 2, 1, 0, "player", 0), winner(1), 1) == SYSTEM, "safe loser usage " + usage);
        }
        check(decide(state(all()), player(), request(B, UB, 5, 4, 1, 0, "notification", 0), 1) == KEEP_LOSER, "nonringtone notification");
        check(decide(state(all()), request(A, UA, 14, 2, 1, 0, "game", 0), request(B, UB, 14, 2, 1, 0, "game", 0), 1) == KEEP_LOSER, "game");
        for (boolean onWinner : new boolean[]{false, true}) {
            FocusPolicy.Request speech = request(onWinner ? B : A, onWinner ? UB : UA, 1, 1, 1, 0, "speech", 0);
            check(decide(state(all()), onWinner ? player() : speech, onWinner ? speech : winner(1), 1) == SYSTEM, "speech");
            FocusPolicy.Request phone = request(onWinner ? B : A, onWinner ? UB : UA, 1, 2, 1, 0, FocusPolicy.PHONE_CLIENT, 0);
            check(decide(state(all()), onWinner ? player() : phone, onWinner ? phone : winner(1), 1) == SYSTEM, "phone client");
            FocusPolicy.Request locked = request(onWinner ? B : A, onWinner ? UB : UA, 1, 2, 1, 4, "locked", 0);
            check(decide(state(all()), onWinner ? player() : locked, onWinner ? locked : winner(1), 1) == SYSTEM, "focus lock");
        }
        for (int gain : new int[]{-10, -3, -1, 0, 4, 5, Integer.MAX_VALUE})
            check(decide(state(all()), player(), winner(gain), gain) == SYSTEM, "invalid/exclusive gain " + gain);
        check(decide(state(all()), player(), winner(3), 1) == SYSTEM, "mismatched gain");
        check(decide(state(all()), request(A, UA, 1, 2, 4, 0, "exclusive", 0), winner(1), 1) == SYSTEM, "exclusive loser");
        check(decide(state(all()), player(), request(B, 1000, 1, 2, 1, 0, "system", 0), 1) == SYSTEM, "system UID");
        check(decide(state(all()), player(), request(B, 99001, 1, 2, 1, 0, "isolated", 0), 1) == SYSTEM, "isolated UID");
        check(decide(state(all()), player(), request(B, UB, 1, 2, 1, 8, "test", 0), 1) == SYSTEM, "unknown grant flags");
        check(decide(state(all()), player(), request(B, UB, 1, 2, 1, 0, "enforced", 1), 1) == SYSTEM, "attribute flags");
        check(decide(state(all()), player(), request(B, UB, 1, 2, 1, 0, null, 0), 1) == SYSTEM, "null client");
        check(decide(state(all()), null, winner(1), 1) == SYSTEM, "null loser");
        check(decide(state(all()), player(), null, 1) == SYSTEM, "null winner");
        check(decide(null, player(), winner(1), 1) == SYSTEM, "null state");
        check(decide(FocusPolicy.Verified.EMPTY, player(), winner(1), 1) == SYSTEM, "disabled state");
        PolicySnapshot normal = state(all()).snapshot;
        for (int sdk = 32; sdk <= 36; sdk++) check(FocusPolicy.supportsSdk(normal, sdk), "supported SDK " + sdk);
        check(!FocusPolicy.supportsSdk(normal, 37), "37 opt-in required");
        check(FocusPolicy.supportsSdk(new PolicySnapshot(1, true, true, Arrays.asList(all())), 37), "37 explicit experimental");
        for (int sdk : new int[]{31, 38, -1}) check(!FocusPolicy.supportsSdk(normal, sdk), "unsupported SDK");
        rejected(() -> rule(A, -1, true, true, true, PolicySnapshot.Duck.SYSTEM, false), "negative UID");
        rejected(() -> rule("bad..package", UA, true, true, true, PolicySnapshot.Duck.SYSTEM, false), "bad package");
        rejected(() -> rule(A, UA, true, true, true, null, false), "null duck");
        rejected(() -> rule(A, UA, true, true, true, PolicySnapshot.Duck.SYSTEM, false, B, B), "duplicate sources");
        rejected(() -> new PolicySnapshot(-1, true, false, Collections.emptyList()), "negative revision");
        rejected(() -> new PolicySnapshot(1, true, false, Arrays.asList(all(), all())), "duplicate rules");
        rejected(() -> new PolicySnapshot(1, true, false, Collections.nCopies(129, all())), "too many rules");
        List<String> mutableSources = new ArrayList<>(Arrays.asList(B));
        PolicySnapshot.Rule r = new PolicySnapshot.Rule(A, UA, true, true, true, PolicySnapshot.Duck.IGNORE, false, mutableSources);
        mutableSources.clear(); check(r.sources.size() == 1, "defensive source copy");
        List<PolicySnapshot.Rule> mutableRules = new ArrayList<>(Arrays.asList(r));
        PolicySnapshot immutable = new PolicySnapshot(1, true, false, mutableRules);
        mutableRules.clear(); check(immutable.rules.size() == 1, "defensive rules copy");
        boolean immutableList = false;
        try { immutable.rules.clear(); } catch (UnsupportedOperationException expected) { immutableList = true; }
        check(immutableList, "unmodifiable rules");
        check(JsonSyntax.valid("{\"escaped\\u006bey\": [true, false, null, -1, 1.3e-2]}"), "strict valid JSON");
        for (String s : Arrays.asList("{a:1}", "{'a':1}", "{\"a\":1,\"a\":2}", "{\"a\":1,\"\\u0061\":2}", "[1,]", "01", "NaN", "+1", "1.", "1e", "/*x*/{}", "{}{}", "\"bad\n\"", "[".repeat(10) + "0" + "]".repeat(10)))
            check(!JsonSyntax.valid(s), "strict invalid JSON " + s);
        reason(FocusPolicy.Reason.DISABLED_EMPTY, SYSTEM, FocusPolicy.Verified.EMPTY, player(), winner(1), 1, false, false);
        reason(FocusPolicy.Reason.IDENTITY_UNKNOWN, SYSTEM, state(all()), null, winner(1), 1, false, false);
        reason(FocusPolicy.Reason.INVALID_GAIN_EXCLUSIVE, SYSTEM, state(all()), player(), winner(4), 4, false, false);
        reason(FocusPolicy.Reason.SAME_UID, SYSTEM, state(all()), player(), player(), 1, false, false);
        reason(FocusPolicy.Reason.CROSS_USER, SYSTEM, state(all()), player(), request(B,1010102,1,2,1,0,"x",0), 1, false, false);
        reason(FocusPolicy.Reason.UNSAFE_SPEECH_USAGE_FLAGS, SYSTEM, state(all()), player(), request(B,UB,1,1,1,0,"x",0), 1, false, false);
        reason(FocusPolicy.Reason.IDENTITY_UNKNOWN, SYSTEM, state(all()), player(), request(C,UB,1,2,1,0,"x",0), 1, false, false);
        reason(FocusPolicy.Reason.FORCE_DUCK, SYSTEM, state(all()), player(), winner(1), 1, true, false);
        reason(FocusPolicy.Reason.EXTERNAL_POLICY, SYSTEM, state(all()), player(), winner(1), 1, false, true);
        reason(FocusPolicy.Reason.SOURCE_MISMATCH, SYSTEM, state(rule(A,UA,true,true,true,PolicySnapshot.Duck.IGNORE,false,C)), player(), winner(1), 1, false, false);
        reason(FocusPolicy.Reason.RULE_NOT_ENABLED, SYSTEM, state(), player(), winner(1), 1, false, false);
        reason(FocusPolicy.Reason.POLICY_DEFAULT, SYSTEM, state(rule(A,UA,true,false,false,PolicySnapshot.Duck.SYSTEM,false)), player(), winner(1), 1, false, false);
        reason(FocusPolicy.Reason.INCOMING_KEEP, KEEP_LOSER, state(all()), player(), winner(1), 1, false, false);
        reason(FocusPolicy.Reason.OUTGOING_KEEP, KEEP_LOSER, state(rule(B,UB,true,false,false,PolicySnapshot.Duck.SYSTEM,true)), player(), winner(1), 1, false, false);
        reason(FocusPolicy.Reason.APP_CALLBACK, APP_CALLBACK, state(rule(A,UA,true,false,false,PolicySnapshot.Duck.APP_CALLBACK,false)), player(), winner(3), 3, false, false);
        System.out.println("PASS PolicyTest: " + assertions + " assertions; pure JDK, no Android/org.json");
    }
}
