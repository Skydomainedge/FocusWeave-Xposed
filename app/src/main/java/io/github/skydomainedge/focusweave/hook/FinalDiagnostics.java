// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.hook;

import android.os.SystemClock;
import java.util.HashMap;
import java.util.Map;

/** Bounded failure diagnostics plus one installation notice. No payloads, event tracing or worker.
 * Normal focus decisions perform no log I/O; contract failures use this best-effort synchronous sink. */
final class FinalDiagnostics {
    enum Stage { ACCESS, HOOK_FROM_GAIN, HOOK_FRAMEWORK_LOSS, PREF, PARSE, CONTEXT,
        PM_VERIFY, RULE_ISOLATED, RECEIVER, FROM_GAIN, FIELD_WRITE, FRAMEWORK_LOSS }
    interface Clock { long now(); }
    interface Sink { void write(boolean warning, String line); }
    private static final long INTERVAL_MS = 60000;
    private static final int MAX_KEYS = 64;
    private final Map<String, Long> last = new HashMap<>();
    private final Clock clock;
    private final Sink sink;
    private boolean installed;
    FinalDiagnostics(Sink sink) { this(SystemClock::elapsedRealtime, sink); }
    FinalDiagnostics(Clock clock, Sink sink) { this.clock = clock; this.sink = sink; }

    // Callers never depend on diagnostics, including a broken clock/sink or reflective cause chain.
    synchronized void warn(Stage stage, Throwable failure) {
        try {
            if (failure == null || stage == null) return;
            String type = failure.getClass().getName();
            String key = stage.name() + ':' + type;
            long now = clock.now();
            Long previous = last.get(key);
            if (previous != null && now >= previous && now - previous < INTERVAL_MS) return;
            if (previous == null && last.size() >= MAX_KEYS) return;
            last.put(key, now);
            Throwable root = failure;
            for (int i = 0; i < 8; i++) {
                Throwable cause = root.getCause();
                if (cause == null || cause == root) break;
                root = cause;
            }
            sink.write(true, "stage=" + stage.name() + " class=" + type
                    + " rootcauseClass=" + root.getClass().getName());
        } catch (Throwable ignored) { /* Optional diagnostics cannot affect the host. */ }
    }
    synchronized void installed() {
        try {
            if (installed) return;
            installed = true;
            sink.write(false, "Hooks installed");
        } catch (Throwable ignored) { }
    }
}
