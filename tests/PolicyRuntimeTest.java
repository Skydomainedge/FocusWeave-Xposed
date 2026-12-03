package io.github.skydomainedge.focusweave.hook;

import android.content.SharedPreferences;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import io.github.skydomainedge.focusweave.policy.PolicySnapshot;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** Deterministic JVM unit tests exercising the REAL production PolicyRuntime state machine. */
public final class PolicyRuntimeTest {
    private static int assertions;

    private static void check(boolean condition, String name) {
        assertions++;
        if (!condition) throw new AssertionError(name);
    }

    private static final String PKG_A = "com.example.player";
    private static final String PKG_B = "com.example.source";
    private static final String PKG_C = "com.example.other";
    private static final int UID_A = 10101;
    private static final int UID_B = 10102;
    private static final int UID_C = 10103;

    private static String snapshotJson(long rev, boolean enabled, String rulesJson) {
        return "{\"schema\":1,\"revision\":" + rev + ",\"enabled\":" + enabled
                + ",\"experimental37\":false,\"rules\":[" + rulesJson + "]}";
    }

    private static String ruleJson(String pkg, int uid, boolean enabled, boolean ignoreGain) {
        return "{\"packageName\":\"" + pkg + "\",\"uid\":" + uid + ",\"enabled\":" + enabled
                + ",\"ignoreGain\":" + ignoreGain + ",\"ignoreTransient\":false,"
                + "\"duck\":\"SYSTEM\",\"polite\":false,\"sources\":[]}";
    }

    private static FocusPolicy.Request req(String pkg, int uid) {
        return new FocusPolicy.Request(pkg, uid, "client-" + pkg, 1, 2, 1, 0, 0);
    }

    private static final class FakePrefs implements SharedPreferences {
        final List<OnSharedPreferenceChangeListener> listeners = new CopyOnWriteArrayList<>();
        String snapshot;
        int registerCalls, unregisterCalls;
        RuntimeException failOnRead;

        void setSnapshot(String value, boolean notify) {
            this.snapshot = value;
            if (notify) {
                for (OnSharedPreferenceChangeListener l : listeners) {
                    l.onSharedPreferenceChanged(this, "snapshot");
                }
            }
        }

        void fireKey(String key) {
            for (OnSharedPreferenceChangeListener l : listeners) {
                l.onSharedPreferenceChanged(this, key);
            }
        }

        @Override public Map<String, ?> getAll() { return Collections.emptyMap(); }
        @Override public String getString(String key, String defValue) {
            if (failOnRead != null) throw failOnRead;
            return "snapshot".equals(key) && snapshot != null ? snapshot : defValue;
        }
        @Override public Set<String> getStringSet(String key, Set<String> defValues) { return defValues; }
        @Override public int getInt(String key, int defValue) { return defValue; }
        @Override public long getLong(String key, long defValue) { return defValue; }
        @Override public float getFloat(String key, float defValue) { return defValue; }
        @Override public boolean getBoolean(String key, boolean defValue) { return defValue; }
        @Override public boolean contains(String key) { return "snapshot".equals(key) && snapshot != null; }
        @Override public Editor edit() { throw new UnsupportedOperationException(); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
            registerCalls++;
            listeners.add(l);
        }
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
            unregisterCalls++;
            listeners.remove(l);
        }
    }

    private static final class FakeScheduler implements PolicyRuntime.Scheduler {
        static final class Scheduled {
            final Runnable task;
            final long runAt;
            final long seq;
            Scheduled(Runnable task, long runAt, long seq) {
                this.task = task; this.runAt = runAt; this.seq = seq;
            }
        }

        long now = 1000L;
        long seq;
        final List<Scheduled> queue = new ArrayList<>();
        final List<Long> recordedDelays = new ArrayList<>();

        @Override public void post(Runnable task) {
            queue.add(new Scheduled(task, now, seq++));
        }

        @Override public void postDelayed(Runnable task, long delayMs) {
            recordedDelays.add(delayMs);
            queue.add(new Scheduled(task, now + delayMs, seq++));
        }

        @Override public void removeCallbacks(Runnable task) {
            queue.removeIf(item -> item.task == task);
        }

        boolean runDue() {
            boolean ranAny = false;
            while (true) {
                Scheduled next = null;
                for (Scheduled item : queue) {
                    if (item.runAt <= now) {
                        if (next == null || item.runAt < next.runAt
                                || (item.runAt == next.runAt && item.seq < next.seq)) {
                            next = item;
                        }
                    }
                }
                if (next == null) return ranAny;
                queue.remove(next);
                next.task.run();
                ranAny = true;
            }
        }

        boolean runNextOneDue() {
            Scheduled next = null;
            for (Scheduled item : queue) {
                if (item.runAt <= now) {
                    if (next == null || item.runAt < next.runAt
                            || (item.runAt == next.runAt && item.seq < next.seq)) {
                        next = item;
                    }
                }
            }
            if (next == null) return false;
            queue.remove(next);
            next.task.run();
            return true;
        }

        void advanceBy(long deltaMs) {
            now += deltaMs;
            runDue();
        }

        void advanceWithoutRunning(long deltaMs) {
            now += deltaMs;
        }

        List<Long> pendingDelays() {
            List<Scheduled> copy = new ArrayList<>(queue);
            copy.sort(Comparator.comparingLong((Scheduled s) -> s.runAt).thenComparingLong(s -> s.seq));
            List<Long> result = new ArrayList<>();
            for (Scheduled s : copy) result.add(s.runAt - now);
            return result;
        }
    }

    private static final class FakeBridge implements PolicyRuntime.SystemBridge {
        boolean ready = true;
        boolean receiverRegistered;
        int receiverAttempts;
        int resolveCalls;
        Exception receiverError;
        Exception resolveError;
        Runnable changeCallback;
        Runnable onResolveHook;
        Map<Integer, String> identities = new HashMap<>();

        FakeBridge() {
            identities.put(UID_A, PKG_A);
            identities.put(UID_B, PKG_B);
            identities.put(UID_C, PKG_C);
        }

        @Override public boolean isReady() { return ready; }

        @Override public void ensureReceiverRegistered(Runnable onPackageOrUserChanged) throws Exception {
            receiverAttempts++;
            if (receiverRegistered) return;
            if (receiverError != null) throw receiverError;
            this.changeCallback = onPackageOrUserChanged;
            receiverRegistered = true;
        }

        @Override public Map<Integer, String> resolveIdentities(Set<Integer> userIds) throws Exception {
            resolveCalls++;
            if (onResolveHook != null) {
                Runnable hook = onResolveHook;
                onResolveHook = null;
                hook.run();
            }
            if (resolveError != null) throw resolveError;
            return new HashMap<>(identities);
        }
    }

    private static void testBootNotReadyBackoffAndRecovery() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true, ruleJson(PKG_A, UID_A, true, true));
        FakeBridge bridge = new FakeBridge();
        bridge.ready = false;
        List<String> logs = new ArrayList<>();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> logs.add((w ? "WARN " : "INFO ") + l));
        int[] openCalls = {0};

        PolicyRuntime rt = new PolicyRuntime(() -> { openCalls[0]++; return prefs; }, diag, () -> sched.now, sched, bridge);
        check(rt.status() == PolicyRuntime.Status.REFRESHING, "initial status is REFRESHING before worker runs");
        check(rt.current() == FocusPolicy.Verified.EMPTY, "initial live policy is EMPTY");

        // Attempt 0 (t=1000): not ready -> schedules 1000ms retry, keeps preferences open, no noisy early WARN.
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.FAILED, "boot not ready sets FAILED");
        check(openCalls[0] == 1 && prefs.unregisterCalls == 0, "boot not ready keeps preferences listener registered");
        check(logs.isEmpty(), "transient boot not-ready does not spam WARN during backoff");
        check(sched.recordedDelays.contains(1000L), "first boot retry scheduled at 1000ms");

        // Attempt 1 (t=2000): still not ready -> schedules 2000ms retry.
        sched.advanceBy(1000L);
        check(sched.recordedDelays.contains(2000L), "second boot retry scheduled at 2000ms");
        check(openCalls[0] == 1 && prefs.unregisterCalls == 0, "preferences still untouched across retries");
        check(logs.isEmpty(), "still no premature WARN on second backoff");

        // Attempt 2 (t=4000): system services become ready -> recovers in 3s total (not 30s!).
        bridge.ready = true;
        sched.advanceBy(2000L);
        check(rt.status() == PolicyRuntime.Status.READY, "recovers to READY as soon as services ready");
        check(bridge.receiverRegistered, "receiver registered on recovery");
        check(FocusPolicy.decide(rt.current(), req(PKG_A, UID_A), req(PKG_B, UID_B), 1, false, false)
                == FocusPolicy.Action.KEEP_LOSER, "policy active immediately after boot recovery");
        check(logs.isEmpty(), "clean boot recovery emits zero error warnings");
    }

    private static void testBootBackoffExhaustionEmitsWarning() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true, ruleJson(PKG_A, UID_A, true, true));
        FakeBridge bridge = new FakeBridge();
        bridge.ready = false;
        List<String> logs = new ArrayList<>();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> logs.add((w ? "WARN " : "INFO ") + l));

        PolicyRuntime rt = new PolicyRuntime(() -> prefs, diag, () -> sched.now, sched, bridge);
        sched.runDue(); // attempt 0 -> +1000
        sched.advanceBy(1000L); // attempt 1 -> +2000
        sched.advanceBy(2000L); // attempt 2 -> +4000
        sched.advanceBy(4000L); // attempt 3 -> +8000
        sched.advanceBy(8000L); // attempt 4 -> +16000 (5th backoff scheduled)
        check(logs.isEmpty(), "no warning until backoff sequence exhausted");
        // Advance past 30s periodic (15000ms elapsed so far; next due at +15000 periodic / +16000 bootRetry)
        sched.advanceBy(16000L);
        check(logs.size() == 1 && logs.get(0).contains("stage=CONTEXT"),
                "exhausted boot backoff emits throttled CONTEXT warning");
        check(rt.status() == PolicyRuntime.Status.FAILED, "remains FAILED while not ready");
        check(prefs.unregisterCalls == 0, "preferences remain registered even after exhaustion");
    }

    private static void testEarlyReceiverNpeDoesNotResetPrefsAndRetries() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true, ruleJson(PKG_A, UID_A, true, true));
        FakeBridge bridge = new FakeBridge();
        bridge.receiverError = new InvocationTargetException(new NullPointerException("AMS not ready"));
        List<String> logs = new ArrayList<>();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> logs.add((w ? "WARN " : "INFO ") + l));
        int[] openCalls = {0};

        PolicyRuntime rt = new PolicyRuntime(() -> { openCalls[0]++; return prefs; }, diag, () -> sched.now, sched, bridge);
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.FAILED, "receiver NPE fails reload");
        check(openCalls[0] == 1 && prefs.unregisterCalls == 0, "receiver NPE must NOT unregister/reset preferences");
        check(logs.size() == 1 && logs.get(0).contains("stage=RECEIVER")
                && logs.get(0).contains("rootcauseClass=java.lang.NullPointerException"),
                "receiver NPE emits bounded diagnostic");
        check(sched.recordedDelays.contains(1000L), "receiver NPE schedules 1s backoff retry");

        bridge.receiverError = null;
        sched.advanceBy(1000L);
        check(rt.status() == PolicyRuntime.Status.READY && bridge.receiverRegistered,
                "recovers on 1s retry without waiting 30s");
        check(openCalls[0] == 1, "preferences were never reopened");
    }

    private static void testPeriodicRefreshZeroFlickerAndAtomicSwap() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true, ruleJson(PKG_A, UID_A, true, true));
        FakeBridge bridge = new FakeBridge();
        List<String> logs = new ArrayList<>();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> logs.add((w ? "WARN " : "INFO ") + l));

        PolicyRuntime rt = new PolicyRuntime(() -> prefs, diag, () -> sched.now, sched, bridge);
        sched.runDue();
        FocusPolicy.Verified first = rt.current();
        check(rt.status() == PolicyRuntime.Status.READY && first != FocusPolicy.Verified.EMPTY, "initial READY");

        // Advance to 30s periodic tick, run ONLY the periodic task (which queues reload), NOT reload yet.
        sched.advanceWithoutRunning(PolicyRuntime.REFRESH_MS);
        check(sched.runNextOneDue(), "periodic tick executed");
        // CRITICAL (B1): while periodic reload is queued/in-flight, current() MUST remain live!
        check(rt.current() == first, "periodic refresh preserves unexpired live policy before worker completes");
        check(rt.status() == PolicyRuntime.Status.READY, "periodic refresh does not flicker status to REFRESHING");

        // Also assert mid-execution inside resolveIdentities, current() is STILL the previous verified policy!
        FocusPolicy.Verified[] observedDuringPm = new FocusPolicy.Verified[1];
        bridge.onResolveHook = () -> observedDuringPm[0] = rt.current();
        prefs.snapshot = snapshotJson(2, true, ruleJson(PKG_A, UID_A, true, true));
        sched.runDue();
        check(observedDuringPm[0] == first, "live policy stays active throughout PM enumeration during periodic refresh");
        check(rt.current() != first && rt.current().snapshot.revision == 2,
                "periodic refresh atomically swaps to updated Verified snapshot");
        check(rt.status() == PolicyRuntime.Status.READY, "status remains READY after swap");

        // Periodic refresh failure still fails safe to EMPTY upon completion.
        bridge.resolveError = new IllegalStateException("pm unavailable");
        sched.advanceBy(PolicyRuntime.REFRESH_MS);
        check(rt.current() == FocusPolicy.Verified.EMPTY && rt.status() == PolicyRuntime.Status.FAILED,
                "failed periodic refresh downgrades safely to EMPTY/FAILED");
        bridge.resolveError = null;
    }

    private static void testInvalidationClearsImmediatelyAndBeatsStalePeriodic() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true, ruleJson(PKG_A, UID_A, true, true));
        FakeBridge bridge = new FakeBridge();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> {});

        PolicyRuntime rt = new PolicyRuntime(() -> prefs, diag, () -> sched.now, sched, bridge);
        sched.runDue();
        FocusPolicy.Verified initial = rt.current();
        check(initial != FocusPolicy.Verified.EMPTY, "ready before invalidation test");

        // Unrelated preference key does NOT invalidate.
        prefs.fireKey("unrelated_key");
        check(rt.current() == initial && rt.status() == PolicyRuntime.Status.READY,
                "unrelated preference key does not invalidate live policy");

        // Package broadcast invalidates IMMEDIATELY before worker runs.
        bridge.changeCallback.run();
        check(rt.current() == FocusPolicy.Verified.EMPTY && rt.status() == PolicyRuntime.Status.REFRESHING,
                "package broadcast immediately clears live policy");
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.READY, "reloads cleanly after broadcast");

        // Preference change invalidates IMMEDIATELY.
        prefs.setSnapshot(snapshotJson(2, true, ruleJson(PKG_A, UID_A, true, true)), true);
        check(rt.current() == FocusPolicy.Verified.EMPTY && rt.status() == PolicyRuntime.Status.REFRESHING,
                "snapshot preference change immediately clears live policy");
        sched.runDue();
        check(rt.current().snapshot.revision == 2, "revision 2 loaded");

        // Race: periodic reload in flight gets superseded by invalidateAndReload() mid-PM-verify!
        bridge.onResolveHook = () -> {
            // Simulate preference change arriving mid-flight with disabled snapshot.
            prefs.setSnapshot(snapshotJson(3, false, ""), true);
        };
        rt.periodicRefresh();
        check(sched.runNextOneDue(), "stale periodic reload executes and sees mid-flight invalidation");
        // Stale periodic (gen N) MUST NOT overwrite the mid-flight invalidation (gen N+1)!
        check(rt.current() == FocusPolicy.Verified.EMPTY && rt.status() == PolicyRuntime.Status.REFRESHING,
                "stale generation cannot overwrite newer invalidation");
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.DISABLED && rt.current() == FocusPolicy.Verified.EMPTY,
                "newer generation publishes DISABLED cleanly");
    }

    private static void testExpiryAndClockRollback() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true, ruleJson(PKG_A, UID_A, true, true));
        FakeBridge bridge = new FakeBridge();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> {});

        PolicyRuntime rt = new PolicyRuntime(() -> prefs, diag, () -> sched.now, sched, bridge);
        sched.runDue();
        FocusPolicy.Verified active = rt.current();
        check(active != FocusPolicy.Verified.EMPTY, "active at t=1000");

        sched.advanceWithoutRunning(PolicyRuntime.MAX_AGE_MS);
        check(rt.current() == active && rt.status() == PolicyRuntime.Status.READY, "valid exactly at MAX_AGE_MS boundary");

        sched.advanceWithoutRunning(1L);
        check(rt.current() == FocusPolicy.Verified.EMPTY && rt.status() == PolicyRuntime.Status.EXPIRED,
                "expired at MAX_AGE_MS + 1");

        // Clock rollback protection.
        sched.now = 500L;
        check(rt.current() == FocusPolicy.Verified.EMPTY && rt.status() == PolicyRuntime.Status.EXPIRED,
                "clock rollback returns EMPTY/EXPIRED");
    }

    private static void testSingleRuleIsolationAndDiagnostic() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        prefs.snapshot = snapshotJson(1, true,
                ruleJson(PKG_A, UID_A, true, true) + "," + ruleJson(PKG_B, UID_B, true, true));
        FakeBridge bridge = new FakeBridge();
        bridge.identities.remove(UID_A); // PKG_A uninstalled or became shared UID.
        List<String> logs = new ArrayList<>();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> logs.add((w ? "WARN " : "INFO ") + l));

        PolicyRuntime rt = new PolicyRuntime(() -> prefs, diag, () -> sched.now, sched, bridge);
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.READY, "snapshot stays READY when single rule is isolated");
        check(rt.current().activeRuleCount() == 1 && rt.current().skippedRuleCount() == 1,
                "one active rule and one skipped rule");
        check(FocusPolicy.decide(rt.current(), req(PKG_A, UID_A), req(PKG_C, UID_C), 1, false, false)
                == FocusPolicy.Action.SYSTEM, "unverified rule A isolated to SYSTEM");
        check(FocusPolicy.decide(rt.current(), req(PKG_B, UID_B), req(PKG_C, UID_C), 1, false, false)
                == FocusPolicy.Action.KEEP_LOSER, "valid rule B keeps working");
        check(logs.size() == 1 && logs.get(0).contains("stage=RULE_ISOLATED"),
                "single-rule isolation emits throttled RULE_ISOLATED warning");
    }

    private static void testPrefResetVsParseKeepListenerAndEmptyStates() {
        FakeScheduler sched = new FakeScheduler();
        FakePrefs prefs = new FakePrefs();
        FakeBridge bridge = new FakeBridge();
        List<String> logs = new ArrayList<>();
        FinalDiagnostics diag = new FinalDiagnostics(() -> sched.now, (w, l) -> logs.add((w ? "WARN " : "INFO ") + l));
        int[] openCalls = {0};

        // Missing snapshot -> MISSING, does not touch SystemBridge.
        PolicyRuntime rt = new PolicyRuntime(() -> { openCalls[0]++; return prefs; }, diag, () -> sched.now, sched, bridge);
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.MISSING && bridge.resolveCalls == 0,
                "missing snapshot skips SystemBridge");

        // Malformed JSON -> INVALID, keeps preferences listener alive!
        prefs.setSnapshot("{broken json", true);
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.INVALID && rt.current() == FocusPolicy.Verified.EMPTY,
                "malformed JSON yields INVALID/EMPTY");
        check(prefs.unregisterCalls == 0 && openCalls[0] == 1,
                "PARSE failure keeps preferences listener registered");

        // Subsequent valid snapshot notifies existing listener immediately.
        prefs.setSnapshot(snapshotJson(2, true, ruleJson(PKG_A, UID_A, true, true)), true);
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.READY && openCalls[0] == 1,
                "recovery from INVALID uses retained preferences listener");

        // Genuine PREF read failure DOES unregister and reopen preferences on next reload.
        prefs.failOnRead = new RuntimeException("remote prefs died");
        rt.invalidateAndReload();
        sched.runDue();
        check(rt.status() == PolicyRuntime.Status.FAILED && prefs.unregisterCalls == 1,
                "PREF failure unregisters broken preferences");
        prefs.failOnRead = null;
        sched.advanceBy(PolicyRuntime.REFRESH_MS);
        check(rt.status() == PolicyRuntime.Status.READY && openCalls[0] == 2,
                "PREF recovery reopens preferences on periodic refresh");
    }

    public static void main(String[] args) {
        testBootNotReadyBackoffAndRecovery();
        testBootBackoffExhaustionEmitsWarning();
        testEarlyReceiverNpeDoesNotResetPrefsAndRetries();
        testPeriodicRefreshZeroFlickerAndAtomicSwap();
        testInvalidationClearsImmediatelyAndBeatsStalePeriodic();
        testExpiryAndClockRollback();
        testSingleRuleIsolationAndDiagnostic();
        testPrefResetVsParseKeepListenerAndEmptyStates();
        System.out.println("PASS PolicyRuntimeTest: " + assertions
                + " assertions; production PolicyRuntime state machine verified (fake clock/scheduler/bridge)");
    }
}
