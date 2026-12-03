package io.github.skydomainedge.focusweave.hook;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/** Plain JVM checks of formal error diagnostics; no Android logging or worker/PM execution. */
public final class DiagnosticsTest {
    private static int assertions;
    private static void check(boolean condition, String name) {
        assertions++;
        if (!condition) throw new AssertionError(name);
    }
    public static void main(String[] args) {
        long[] now = {100};
        List<String> lines = new ArrayList<>();
        FinalDiagnostics d = new FinalDiagnostics(() -> now[0],
                (warning, line) -> lines.add((warning ? "WARN " : "INFO ") + line));
        d.installed(); d.installed();
        check(lines.size() == 1 && lines.get(0).equals("INFO Hooks installed"), "install info at most once");
        Throwable error = new InvocationTargetException(new NullPointerException("private client track com.private.player"));
        d.warn(FinalDiagnostics.Stage.RECEIVER, error);
        check(lines.size() == 2, "success cannot throttle independent failure");
        String line = lines.get(1);
        check(line.equals("WARN stage=RECEIVER class=java.lang.reflect.InvocationTargetException rootcauseClass=java.lang.NullPointerException"),
                "only stage and class/rootcauseClass emitted; arbitrary messages and payload excluded");
        d.warn(FinalDiagnostics.Stage.RECEIVER, error);
        check(lines.size() == 2, "same stage and class throttled");
        d.warn(FinalDiagnostics.Stage.PM_VERIFY, error);
        check(lines.size() == 3, "separate stage not throttled");
        d.warn(FinalDiagnostics.Stage.RECEIVER, new IllegalStateException("private"));
        check(lines.size() == 4, "separate class not throttled");
        now[0] += 59999;
        d.warn(FinalDiagnostics.Stage.RECEIVER, error);
        check(lines.size() == 4, "less than 60 seconds suppressed");
        now[0]++;
        d.warn(FinalDiagnostics.Stage.RECEIVER, error);
        check(lines.size() == 5, "60 second boundary emits error");
        now[0] = 0;
        d.warn(FinalDiagnostics.Stage.RECEIVER, error);
        check(lines.size() == 6, "clock rollback does not suppress indefinitely");
        d.warn(null, error); d.warn(FinalDiagnostics.Stage.PREF, null);
        check(lines.size() == 6, "absent diagnostic input is no-op");
        FinalDiagnostics brokenClock = new FinalDiagnostics(() -> { throw new AssertionError(); },
                (warning, text) -> { throw new AssertionError(); });
        brokenClock.warn(FinalDiagnostics.Stage.PREF, error);
        brokenClock.installed();
        check(true, "clock and sink failure never escape");
        int[] attempts = {0};
        FinalDiagnostics brokenSink = new FinalDiagnostics(() -> 0, (warning, text) -> {
            attempts[0]++; throw new LinkageError("sink missing");
        });
        brokenSink.installed(); brokenSink.installed();
        brokenSink.warn(FinalDiagnostics.Stage.PREF, error);
        brokenSink.warn(FinalDiagnostics.Stage.PREF, error);
        check(attempts[0] == 2, "broken sink install once plus independently throttled error once");
        Throwable hostile = new RuntimeException("not logged") {
            private static final long serialVersionUID = 1L;
            @Override public synchronized Throwable getCause() { throw new AssertionError("cause unavailable"); }
        };
        d.warn(FinalDiagnostics.Stage.PARSE, hostile);
        check(lines.size() == 6, "cause inspection failure degrades to no-op");
        RuntimeException cycle = new RuntimeException("private");
        RuntimeException other = new RuntimeException("private", cycle);
        cycle.initCause(other);
        d.warn(FinalDiagnostics.Stage.CONTEXT, cycle);
        check(lines.size() == 7 && lines.get(6).contains("rootcauseClass=java.lang.RuntimeException"),
                "cyclic cause chain bounded");
        System.out.println("PASS DiagnosticsTest: " + assertions + " assertions; no Android logging or PM worker execution");
    }
}
