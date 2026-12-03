package io.github.skydomainedge.focusweave.hook;

import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import io.github.skydomainedge.focusweave.policy.PolicySnapshot;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Pure JVM unit tests for the src/debug FocusTelemetry bounded queue and JSONL encoder. */
public final class FocusTelemetryTest {
    private static int assertions;

    private static void check(boolean condition, String name) {
        assertions++;
        if (!condition) throw new AssertionError(name);
    }

    private static JSONObject parseTelemetryLine(String line) throws Exception {
        check(line.startsWith(FocusTelemetry.PREFIX), "line has FW_P0_V1 prefix: " + line);
        String body = line.substring(FocusTelemetry.PREFIX.length());
        check(body.indexOf('\n') < 0 && body.indexOf('\r') < 0, "single-line JSONL output");
        return new JSONObject(body);
    }

    private static void testAllSevenWhitelistedEvents() throws Exception {
        FocusTelemetry.resetForTest();
        List<String> tags = new CopyOnWriteArrayList<>();
        List<String> lines = new CopyOnWriteArrayList<>();
        long[] clockMs = { 5000L };
        FocusTelemetry.setTestHooks((tag, line) -> {
            tags.add(tag);
            lines.add(line);
        }, () -> clockMs[0], 36);

        // 1. HOOK_INSTALL (ok + error)
        FocusTelemetry.onHookInstall(true, "API35_36_RETAINS_TOP_FGS_ELIGIBILITY", "INSTALLED", null);
        FocusTelemetry.onHookInstall(false, "", "ACCESS",
                new InvocationTargetException(new NoSuchMethodException("secret message must not leak")));

        // 2. BOOT_READINESS
        clockMs[0] = 6000L;
        FocusTelemetry.onBootReadiness(false, 0, 1000L, true, "CONTEXT", null);
        FocusTelemetry.onBootReadiness(true, 1, 0L, true, "RECEIVER", null);

        // 3. POLICY_REFRESH
        clockMs[0] = 36000L;
        FocusTelemetry.onPolicyRefresh("PERIODIC", "READY", 7L, true, false, 120, 3, 1, 14L, true);

        // 4. RULE_ISOLATED
        FocusTelemetry.onRuleIsolated(7L, 3, 1);

        // 5. FOCUS_EVAL
        FocusPolicy.Request loser = new FocusPolicy.Request("com.example.music", 10101, "secret-client", 1, 2, 1, 0, 0);
        FocusPolicy.Request winner = new FocusPolicy.Request("com.example.video", 10102, "secret-win", 1, 3, 1, 0, 0);
        PolicySnapshot.Rule rule = new PolicySnapshot.Rule("com.example.music", 10101, true, true, false,
                PolicySnapshot.Duck.SYSTEM, false, Collections.emptyList());
        FocusPolicy.Verified verified = new FocusPolicy.Verified(
                new PolicySnapshot(7L, true, false, Collections.singletonList(rule)),
                Map.of(10101, "com.example.music", 10102, "com.example.video"));
        FocusPolicy.Decision decision = FocusPolicy.evaluate(verified, loser, winner, 1, false, false);
        FocusTelemetry.onFocusEval(7L, true, 1, false, false, loser, 0, 0, winner, decision, "KEEP_FALSE");

        // 6. CALLBACK_INNER
        FocusTelemetry.onCallbackInner(true, -3, false, -3, false, "BYPASS_DUCK_FALSE");

        // 7. DISARM
        FocusTelemetry.onDisarm("FIELD_WRITE", new IllegalAccessException("field msg omitted"));

        check(FocusTelemetry.flushForTest(5000L), "flush completes within 5s");
        check(lines.size() == 9, "9 events emitted, got " + lines.size());
        for (String t : tags) {
            check(FocusTelemetry.TAG.equals(t), "logcat tag is FocusWeaveP0");
        }

        // Verify strictly monotonic seq & schema version 1
        List<JSONObject> objs = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            JSONObject o = parseTelemetryLine(lines.get(i));
            check(o.getInt("v") == 1, "schema v=1");
            check(o.getLong("seq") == i + 1L, "monotonic seq " + (i + 1));
            check(o.getInt("sdk") == 36, "sdk=36");
            check(o.getLong("dropped") == 0L, "dropped=0");
            objs.add(o);
        }

        // Check HOOK_INSTALL fields and ensure exception message did NOT leak
        check("HOOK_INSTALL".equals(objs.get(0).getString("event")), "event 0 HOOK_INSTALL");
        check(objs.get(0).getBoolean("ok"), "install ok=true");
        check("HOOK_INSTALL".equals(objs.get(1).getString("event")), "event 1 HOOK_INSTALL");
        check(!objs.get(1).getBoolean("ok"), "install ok=false");
        check("java.lang.NoSuchMethodException".equals(objs.get(1).getString("rootCause")), "rootCause class extracted");
        check(!lines.get(1).contains("secret message"), "exception message never emitted");

        // Check BOOT_READINESS
        check("BOOT_READINESS".equals(objs.get(2).getString("event")), "BOOT_READINESS false");
        check(!objs.get(2).getBoolean("ready") && objs.get(2).getLong("delayMs") == 1000L
                && objs.get(2).getBoolean("prefsKept"), "BOOT_READINESS backoff payload");
        check("BOOT_READINESS".equals(objs.get(3).getString("event")) && objs.get(3).getBoolean("ready"),
                "BOOT_READINESS recovered");

        // Check POLICY_REFRESH
        JSONObject refresh = objs.get(4);
        check("POLICY_REFRESH".equals(refresh.getString("event")), "POLICY_REFRESH event");
        check("PERIODIC".equals(refresh.getString("trigger")) && "READY".equals(refresh.getString("status"))
                && refresh.getLong("rev") == 7L && refresh.getBoolean("liveKept")
                && refresh.getInt("skippedRules") == 1 && refresh.getLong("durationMs") == 14L,
                "POLICY_REFRESH fields match");

        // Check RULE_ISOLATED
        JSONObject isolated = objs.get(5);
        check("RULE_ISOLATED".equals(isolated.getString("event"))
                && isolated.getInt("activeRules") == 3 && isolated.getInt("skippedRules") == 1,
                "RULE_ISOLATED counts match");

        // Check FOCUS_EVAL whitelist & ensure clientId is never logged
        JSONObject eval = objs.get(6);
        check("FOCUS_EVAL".equals(eval.getString("event")), "FOCUS_EVAL event");
        check("KEEP_LOSER".equals(eval.getString("action"))
                && "INCOMING_KEEP".equals(eval.getString("reason"))
                && "KEEP_FALSE".equals(eval.getString("outcome")), "FOCUS_EVAL decision fields");
        JSONObject loserObj = eval.getJSONObject("loser");
        JSONObject winnerObj = eval.getJSONObject("winner");
        check("com.example.music".equals(loserObj.getString("pkg")) && loserObj.getInt("uid") == 10101
                && loserObj.getInt("loss") == 0 && loserObj.getInt("limbo") == 0, "loser object fields");
        check("com.example.video".equals(winnerObj.getString("pkg")) && !winnerObj.has("loss"),
                "winner object fields");
        check(!lines.get(6).contains("secret-client") && !lines.get(6).contains("secret-win"),
                "clientId excluded from privacy whitelist");

        // Check CALLBACK_INNER
        JSONObject cb = objs.get(7);
        check("CALLBACK_INNER".equals(cb.getString("event")) && cb.getBoolean("ticketMatched")
                && cb.getInt("focusLoss") == -3 && "BYPASS_DUCK_FALSE".equals(cb.getString("outcome")),
                "CALLBACK_INNER fields match");

        // Check DISARM
        JSONObject disarm = objs.get(8);
        check("DISARM".equals(disarm.getString("event")) && "FIELD_WRITE".equals(disarm.getString("stage"))
                && "java.lang.IllegalAccessException".equals(disarm.getString("errClass")),
                "DISARM fields match");
        check(!lines.get(8).contains("field msg omitted"), "DISARM omits exception message");
    }

    private static void testJsonEscapingAndSinkFailureIsolation() throws Exception {
        FocusTelemetry.resetForTest();
        List<String> captured = new CopyOnWriteArrayList<>();
        boolean[] throwFirst = { true };
        FocusTelemetry.setTestHooks((tag, line) -> {
            if (throwFirst[0]) {
                throwFirst[0] = false;
                throw new RuntimeException("simulated logcat failure");
            }
            captured.add(line);
        }, () -> 123L, 35);

        FocusTelemetry.onHookInstall(true, "broken-sink-event", "INSTALLED", null);
        FocusTelemetry.onHookInstall(true, "quote\"slash\\nl\nctrl\u0007", "STAGE", null);
        check(FocusTelemetry.flushForTest(5000L), "worker survives sink exception and flushes");
        check(captured.size() == 1, "second event delivered after first sink throw");
        JSONObject parsed = parseTelemetryLine(captured.get(0));
        check("quote\"slash\\nl\nctrl\u0007".equals(parsed.getString("profile")), "RFC 8259 string escaping round-trips");
    }

    private static void testBoundedQueueOverflowDropsWithoutBlocking() throws Exception {
        FocusTelemetry.resetForTest();
        CountDownLatch sinkStarted = new CountDownLatch(1);
        CountDownLatch releaseSink = new CountDownLatch(1);
        List<String> delivered = new CopyOnWriteArrayList<>();

        FocusTelemetry.setTestHooks((tag, line) -> {
            sinkStarted.countDown();
            try {
                releaseSink.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            delivered.add(line);
        }, () -> 999L, 36);

        // First event enters sink and blocks the background worker.
        FocusTelemetry.onRuleIsolated(1L, 1, 1);
        check(sinkStarted.await(5, TimeUnit.SECONDS), "worker picked up first event");

        // Flood QUEUE_CAPACITY + 64 events on caller thread; must never block!
        int flood = FocusTelemetry.QUEUE_CAPACITY + 64;
        for (int i = 0; i < flood; i++) {
            FocusTelemetry.onRuleIsolated(i, 1, 1);
        }
        check(FocusTelemetry.droppedCountForTest() >= 64L,
                "overflow increments dropped without blocking, dropped=" + FocusTelemetry.droppedCountForTest());

        releaseSink.countDown();
        check(FocusTelemetry.flushForTest(5000L), "queue drains cleanly after sink unblocks");
        check(delivered.size() == FocusTelemetry.QUEUE_CAPACITY + 1,
                "delivered count equals 1 in-flight + QUEUE_CAPACITY, got " + delivered.size());

        JSONObject last = parseTelemetryLine(delivered.get(delivered.size() - 1));
        check(last.getLong("dropped") >= 64L, "subsequent event reports non-zero dropped count");
    }

    public static void main(String[] args) throws Exception {
        testAllSevenWhitelistedEvents();
        testJsonEscapingAndSinkFailureIsolation();
        testBoundedQueueOverflowDropsWithoutBlocking();
        FocusTelemetry.resetForTest();
        System.out.println("PASS FocusTelemetryTest: " + assertions
                + " assertions; Debug P0 JSONL schema, privacy filter & bounded non-blocking queue verified");
    }
}
