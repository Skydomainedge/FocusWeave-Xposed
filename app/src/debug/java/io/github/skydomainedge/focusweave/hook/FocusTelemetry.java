// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.hook;

import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Debug-only passive P0 telemetry observer (compile-time isolated in src/debug).
 *
 * Hot-path callers only enqueue an immutable record into a bounded non-blocking queue (cap=512).
 * All JSONL formatting and Log.d output runs off-thread on a low-priority daemon worker so audio
 * focus lock threads never perform I/O or block.
 */
final class FocusTelemetry {
    static final boolean ENABLED = true;
    static final String TAG = "FocusWeaveP0";
    static final String PREFIX = "FW_P0_V1 ";
    static final int SCHEMA_VERSION = 1;
    static final int QUEUE_CAPACITY = 512;
    private static final int MAX_STRING_LEN = 256;

    interface Sink { void emit(String tag, String line); }
    interface Clock { long nowMs(); }

    private static final Sink DEFAULT_SINK = (tag, line) -> {
        try { Log.d(tag, line); } catch (Throwable ignored) { }
    };
    private static final Clock DEFAULT_CLOCK = () -> {
        try { return SystemClock.elapsedRealtime(); } catch (Throwable ignored) { return 0L; }
    };

    private static volatile Sink sink = DEFAULT_SINK;
    private static volatile Clock clock = DEFAULT_CLOCK;
    private static volatile int sdkOverride = -1;

    private static final ArrayBlockingQueue<Object> QUEUE = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final AtomicLong DROPPED = new AtomicLong();
    private static final AtomicLong EMITTED_SEQ = new AtomicLong();
    private static final AtomicBoolean WORKER_STARTED = new AtomicBoolean();

    private FocusTelemetry() {}

    static void onHookInstall(boolean ok, String profile, String stage, Throwable failure) {
        enqueue(new HookInstallEvent(
                nowMs(), sdkInt(), ok, nonNull(profile), nonNull(stage),
                errClass(failure), rootCauseClass(failure)));
    }

    static void onBootReadiness(boolean ready, int retryIdx, long delayMs, boolean prefsKept,
                                String stage, Throwable failure) {
        enqueue(new BootReadinessEvent(
                nowMs(), sdkInt(), ready, retryIdx, delayMs, prefsKept,
                nonNull(stage), errClass(failure)));
    }

    static void onPolicyRefresh(String trigger, String status, long rev, boolean enabled,
                                boolean exp37, int identities, int activeRules, int skippedRules,
                                long durationMs, boolean liveKept) {
        enqueue(new PolicyRefreshEvent(
                nowMs(), sdkInt(), nonNull(trigger), nonNull(status), rev, enabled, exp37,
                identities, activeRules, skippedRules, Math.max(0L, durationMs), liveKept));
    }

    static void onRuleIsolated(long rev, int activeRules, int skippedRules) {
        enqueue(new RuleIsolatedEvent(nowMs(), sdkInt(), rev, activeRules, skippedRules));
    }

    static void onFocusEval(long rev, boolean sdkAllowed, int incomingGain, boolean forceDuck,
                            boolean externalPolicy, FocusPolicy.Request loser, int loserLoss,
                            int limbo, FocusPolicy.Request winner, FocusPolicy.Decision decision,
                            String outcome) {
        enqueue(new FocusEvalEvent(
                nowMs(), sdkInt(), rev, sdkAllowed, incomingGain, forceDuck, externalPolicy,
                loser, loserLoss, limbo, winner, decision, nonNull(outcome)));
    }

    static void onCallbackInner(boolean ticketMatched, int focusLoss, boolean forceDuck,
                                int loserLoss, boolean external, String outcome) {
        enqueue(new CallbackInnerEvent(
                nowMs(), sdkInt(), ticketMatched, focusLoss, forceDuck, loserLoss,
                external, nonNull(outcome)));
    }

    static void onDisarm(String stage, Throwable failure) {
        enqueue(new DisarmEvent(
                nowMs(), sdkInt(), nonNull(stage), errClass(failure), rootCauseClass(failure)));
    }

    private static void enqueue(Event event) {
        try {
            ensureWorkerStarted();
            if (!QUEUE.offer(event)) {
                DROPPED.incrementAndGet();
            }
        } catch (Throwable ignored) {
            // Passive telemetry can never affect system_server or focus decisions.
        }
    }

    private static void ensureWorkerStarted() {
        if (WORKER_STARTED.get()) return;
        if (!WORKER_STARTED.compareAndSet(false, true)) return;
        Thread worker = new Thread(FocusTelemetry::drainLoop, "FocusWeave-p0log");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    private static void drainLoop() {
        while (true) {
            try {
                Object item = QUEUE.take();
                if (item instanceof CountDownLatch) {
                    ((CountDownLatch) item).countDown();
                    continue;
                }
                if (item instanceof Event) {
                    Event event = (Event) item;
                    long seq = EMITTED_SEQ.incrementAndGet();
                    long dropped = DROPPED.get();
                    String line = formatLine(event, seq, dropped);
                    try {
                        sink.emit(TAG, line);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (InterruptedException ignored) {
                // Keep daemon alive across spurious interrupts.
            } catch (Throwable ignored) {
            }
        }
    }

    private static long nowMs() {
        try { return clock.nowMs(); } catch (Throwable ignored) { return 0L; }
    }

    private static int sdkInt() {
        int override = sdkOverride;
        if (override >= 0) return override;
        try { return Build.VERSION.SDK_INT; } catch (Throwable ignored) { return 0; }
    }

    private static String nonNull(String s) { return s == null ? "" : s; }

    private static String errClass(Throwable t) {
        return t == null ? "" : t.getClass().getName();
    }

    private static String rootCauseClass(Throwable t) {
        if (t == null) return "";
        Throwable root = t;
        for (int i = 0; i < 8; i++) {
            Throwable cause = root.getCause();
            if (cause == null || cause == root) break;
            root = cause;
        }
        return root.getClass().getName();
    }

    static String formatLine(Event event, long seq, long dropped) {
        StringBuilder sb = new StringBuilder(256);
        sb.append(PREFIX).append("{\"v\":").append(SCHEMA_VERSION)
                .append(",\"seq\":").append(seq)
                .append(",\"monoMs\":").append(event.monoMs)
                .append(",\"sdk\":").append(event.sdk)
                .append(",\"event\":");
        appendJsonString(sb, event.type);
        sb.append(",\"dropped\":").append(dropped);
        event.appendFields(sb);
        sb.append('}');
        return sb.toString();
    }

    private static void appendField(StringBuilder sb, String key, String value) {
        sb.append(",\"").append(key).append("\":");
        appendJsonString(sb, value);
    }

    private static void appendField(StringBuilder sb, String key, long value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }

    private static void appendField(StringBuilder sb, String key, boolean value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }

    private static void appendRequest(StringBuilder sb, String key, FocusPolicy.Request req,
                                      boolean includeLossLimbo, int loss, int limbo) {
        sb.append(",\"").append(key).append("\":");
        if (req == null) {
            sb.append("null");
            return;
        }
        sb.append("{\"pkg\":");
        appendJsonString(sb, req.packageName);
        sb.append(",\"uid\":").append(req.uid)
                .append(",\"usage\":").append(req.usage)
                .append(",\"ct\":").append(req.contentType)
                .append(",\"gain\":").append(req.gain)
                .append(",\"flags\":").append(req.flags)
                .append(",\"aFlags\":").append(req.attributeFlags);
        if (includeLossLimbo) {
            sb.append(",\"loss\":").append(loss)
                    .append(",\"limbo\":").append(limbo);
        }
        sb.append('}');
    }

    static void appendJsonString(StringBuilder sb, String raw) {
        sb.append('"');
        if (raw != null) {
            int len = Math.min(raw.length(), MAX_STRING_LEN);
            for (int i = 0; i < len; i++) {
                char c = raw.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            sb.append("\\u00");
                            char hi = Character.forDigit((c >> 4) & 0xF, 16);
                            char lo = Character.forDigit(c & 0xF, 16);
                            sb.append(hi).append(lo);
                        } else {
                            sb.append(c);
                        }
                        break;
                }
            }
        }
        sb.append('"');
    }

    // Package-private test seams for deterministic JVM unit tests.
    static void setTestHooks(Sink testSink, Clock testClock, int testSdk) {
        sink = testSink == null ? DEFAULT_SINK : testSink;
        clock = testClock == null ? DEFAULT_CLOCK : testClock;
        sdkOverride = testSdk;
    }

    static void resetForTest() {
        QUEUE.clear();
        DROPPED.set(0L);
        EMITTED_SEQ.set(0L);
        sink = DEFAULT_SINK;
        clock = DEFAULT_CLOCK;
        sdkOverride = -1;
    }

    static long droppedCountForTest() {
        return DROPPED.get();
    }

    static boolean flushForTest(long timeoutMs) throws InterruptedException {
        ensureWorkerStarted();
        CountDownLatch latch = new CountDownLatch(1);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (!QUEUE.offer(latch)) {
            if (System.nanoTime() >= deadline) return false;
            Thread.sleep(1L);
        }
        long remainNs = Math.max(1L, deadline - System.nanoTime());
        return latch.await(remainNs, TimeUnit.NANOSECONDS);
    }

    abstract static class Event {
        final long monoMs;
        final int sdk;
        final String type;

        Event(long monoMs, int sdk, String type) {
            this.monoMs = monoMs;
            this.sdk = sdk;
            this.type = type;
        }

        abstract void appendFields(StringBuilder sb);
    }

    private static final class HookInstallEvent extends Event {
        final boolean ok;
        final String profile, stage, errClass, rootCause;

        HookInstallEvent(long monoMs, int sdk, boolean ok, String profile, String stage,
                         String errClass, String rootCause) {
            super(monoMs, sdk, "HOOK_INSTALL");
            this.ok = ok;
            this.profile = profile;
            this.stage = stage;
            this.errClass = errClass;
            this.rootCause = rootCause;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "ok", ok);
            appendField(sb, "profile", profile);
            appendField(sb, "stage", stage);
            appendField(sb, "errClass", errClass);
            appendField(sb, "rootCause", rootCause);
        }
    }

    private static final class BootReadinessEvent extends Event {
        final boolean ready, prefsKept;
        final int retryIdx;
        final long delayMs;
        final String stage, errClass;

        BootReadinessEvent(long monoMs, int sdk, boolean ready, int retryIdx, long delayMs,
                           boolean prefsKept, String stage, String errClass) {
            super(monoMs, sdk, "BOOT_READINESS");
            this.ready = ready;
            this.retryIdx = retryIdx;
            this.delayMs = delayMs;
            this.prefsKept = prefsKept;
            this.stage = stage;
            this.errClass = errClass;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "ready", ready);
            appendField(sb, "retryIdx", retryIdx);
            appendField(sb, "delayMs", delayMs);
            appendField(sb, "prefsKept", prefsKept);
            appendField(sb, "stage", stage);
            appendField(sb, "errClass", errClass);
        }
    }

    private static final class PolicyRefreshEvent extends Event {
        final String trigger, status;
        final long rev, durationMs;
        final boolean enabled, exp37, liveKept;
        final int identities, activeRules, skippedRules;

        PolicyRefreshEvent(long monoMs, int sdk, String trigger, String status, long rev,
                           boolean enabled, boolean exp37, int identities, int activeRules,
                           int skippedRules, long durationMs, boolean liveKept) {
            super(monoMs, sdk, "POLICY_REFRESH");
            this.trigger = trigger;
            this.status = status;
            this.rev = rev;
            this.enabled = enabled;
            this.exp37 = exp37;
            this.identities = identities;
            this.activeRules = activeRules;
            this.skippedRules = skippedRules;
            this.durationMs = durationMs;
            this.liveKept = liveKept;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "trigger", trigger);
            appendField(sb, "status", status);
            appendField(sb, "rev", rev);
            appendField(sb, "enabled", enabled);
            appendField(sb, "exp37", exp37);
            appendField(sb, "identities", identities);
            appendField(sb, "activeRules", activeRules);
            appendField(sb, "skippedRules", skippedRules);
            appendField(sb, "durationMs", durationMs);
            appendField(sb, "liveKept", liveKept);
        }
    }

    private static final class RuleIsolatedEvent extends Event {
        final long rev;
        final int activeRules, skippedRules;

        RuleIsolatedEvent(long monoMs, int sdk, long rev, int activeRules, int skippedRules) {
            super(monoMs, sdk, "RULE_ISOLATED");
            this.rev = rev;
            this.activeRules = activeRules;
            this.skippedRules = skippedRules;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "rev", rev);
            appendField(sb, "activeRules", activeRules);
            appendField(sb, "skippedRules", skippedRules);
        }
    }

    private static final class FocusEvalEvent extends Event {
        final long rev;
        final boolean sdkAllowed, forceDuck, externalPolicy;
        final int incomingGain, loserLoss, limbo;
        final FocusPolicy.Request loser, winner;
        final FocusPolicy.Decision decision;
        final String outcome;

        FocusEvalEvent(long monoMs, int sdk, long rev, boolean sdkAllowed, int incomingGain,
                       boolean forceDuck, boolean externalPolicy, FocusPolicy.Request loser,
                       int loserLoss, int limbo, FocusPolicy.Request winner,
                       FocusPolicy.Decision decision, String outcome) {
            super(monoMs, sdk, "FOCUS_EVAL");
            this.rev = rev;
            this.sdkAllowed = sdkAllowed;
            this.incomingGain = incomingGain;
            this.forceDuck = forceDuck;
            this.externalPolicy = externalPolicy;
            this.loser = loser;
            this.loserLoss = loserLoss;
            this.limbo = limbo;
            this.winner = winner;
            this.decision = decision;
            this.outcome = outcome;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "rev", rev);
            appendField(sb, "sdkAllowed", sdkAllowed);
            appendField(sb, "incomingGain", incomingGain);
            appendField(sb, "forceDuck", forceDuck);
            appendField(sb, "externalPolicy", externalPolicy);
            appendRequest(sb, "loser", loser, true, loserLoss, limbo);
            appendRequest(sb, "winner", winner, false, 0, 0);
            appendField(sb, "action", decision == null ? "SYSTEM" : decision.action.name());
            appendField(sb, "reason", decision == null ? "IDENTITY_UNKNOWN" : decision.reason.name());
            appendField(sb, "outcome", outcome);
        }
    }

    private static final class CallbackInnerEvent extends Event {
        final boolean ticketMatched, forceDuck, external;
        final int focusLoss, loserLoss;
        final String outcome;

        CallbackInnerEvent(long monoMs, int sdk, boolean ticketMatched, int focusLoss,
                           boolean forceDuck, int loserLoss, boolean external, String outcome) {
            super(monoMs, sdk, "CALLBACK_INNER");
            this.ticketMatched = ticketMatched;
            this.focusLoss = focusLoss;
            this.forceDuck = forceDuck;
            this.loserLoss = loserLoss;
            this.external = external;
            this.outcome = outcome;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "ticketMatched", ticketMatched);
            appendField(sb, "focusLoss", focusLoss);
            appendField(sb, "forceDuck", forceDuck);
            appendField(sb, "loserLoss", loserLoss);
            appendField(sb, "external", external);
            appendField(sb, "outcome", outcome);
        }
    }

    private static final class DisarmEvent extends Event {
        final String stage, errClass, rootCause;

        DisarmEvent(long monoMs, int sdk, String stage, String errClass, String rootCause) {
            super(monoMs, sdk, "DISARM");
            this.stage = stage;
            this.errClass = errClass;
            this.rootCause = rootCause;
        }

        @Override void appendFields(StringBuilder sb) {
            appendField(sb, "stage", stage);
            appendField(sb, "errClass", errClass);
            appendField(sb, "rootCause", rootCause);
        }
    }
}
