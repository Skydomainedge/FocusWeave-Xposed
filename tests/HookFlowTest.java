package io.github.skydomainedge.focusweave.hook;

import android.os.Build;
import com.android.server.audio.FocusRequester;
import com.android.server.audio.MediaFocusControl;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import io.github.skydomainedge.focusweave.policy.PolicySnapshot;
import io.github.libxposed.api.*;
import java.lang.reflect.*;
import java.util.*;

/** Simulated interception/metadata, not an Android or LSPosed integration test. */
public final class HookFlowTest {
    static int assertions;
    static void check(boolean ok, String name) { assertions++; if (!ok) throw new AssertionError(name); }
    interface Body { Object run() throws Throwable; }
    static final class Chain implements XposedInterface.Chain {
        final Executable executable; final Object self; final List<Object> args; final Body body;
        int calls;
        Chain(Executable executable, Object self, List<Object> args, Body body) {
            this.executable = executable; this.self = self; this.args = args; this.body = body;
        }
        public Executable getExecutable() { return executable; }
        public Object getThisObject() { return self; }
        public List<Object> getArgs() { return args; }
        public Object getArg(int i) { return args.get(i); }
        public Object proceed() throws Throwable { calls++; return body.run(); }
        public Object proceed(Object[] args) throws Throwable { return proceed(); }
        public Object proceedWith(Object self) throws Throwable { return proceed(); }
        public Object proceedWith(Object self, Object[] args) throws Throwable { return proceed(); }
    }
    static final class Framework implements InvocationHandler {
        final Map<String, XposedInterface.Hooker> hooks = new HashMap<>();
        final Map<String, Executable> methods = new HashMap<>();
        final List<XposedInterface.ExceptionMode> modes = new ArrayList<>();
        int installs, unhooks; boolean failSecond;
        FocusModule module;
        XposedInterface base() { return (XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{XposedInterface.class}, this); }
        public Object invoke(Object proxy, Method method, Object[] args) {
            if (method.getName().equals("hook")) {
                Executable target = (Executable) args[0];
                return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{XposedInterface.HookBuilder.class}, (builder, m, a) -> {
                    if (m.getName().equals("setExceptionMode")) modes.add((XposedInterface.ExceptionMode) a[0]);
                    if (m.getName().equals("intercept")) {
                        installs++;
                        if (failSecond && installs == 2) throw new IllegalStateException("fixture registration failure");
                        hooks.put(target.getName(), (XposedInterface.Hooker) a[0]); methods.put(target.getName(), target);
                        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{XposedInterface.HookHandle.class}, (handle, hm, ha) -> {
                            if (hm.getName().equals("unhook")) unhooks++;
                            return null;
                        });
                    }
                    return builder;
                });
            }
            if (method.getReturnType() == int.class) return 102;
            if (method.getReturnType() == long.class) return 0L;
            if (method.getReturnType() == boolean.class) return false;
            return null;
        }
    }
    static Framework install(boolean system, int sdk, boolean failure) {
        Build.VERSION.SDK_INT = sdk;
        Framework framework = new Framework(); framework.failSecond = failure;
        FocusModule module = new FocusModule(); framework.module = module; module.attachFramework(framework.base(), () -> {});
        module.onModuleLoaded(new XposedModuleInterface.ModuleLoadedParam() {
            public boolean isSystemServer() { return system; }
            public String getProcessName() { return system ? "system_server" : "other"; }
        });
        module.onSystemServerStarting(() -> HookFlowTest.class.getClassLoader());
        return framework;
    }
    static FocusPolicy.Verified policy(PolicySnapshot.Duck duck, boolean gain, boolean experimental) {
        PolicySnapshot.Rule rule = new PolicySnapshot.Rule("com.example.player", 10101, true, gain, true, duck, false, Collections.emptyList());
        return new FocusPolicy.Verified(new PolicySnapshot(1, true, experimental, Arrays.asList(rule)),
                Map.of(10101, "com.example.player", 10102, "com.example.source"));
    }
    static Chain incoming(Framework f, FocusRequester loser, FocusRequester winner, int gain, Body body) {
        return new Chain(f.methods.get("handleFocusLossFromGain"), loser, Arrays.asList(gain, winner, false), body);
    }
    static void diagnostics(Framework f, FinalDiagnostics diagnostics) throws Exception {
        Field field = FocusModule.class.getDeclaredField("diagnostic"); field.setAccessible(true);
        field.set(f.module, diagnostics);
    }
    static List<String> capture(Framework f) throws Exception {
        List<String> lines = new ArrayList<>();
        diagnostics(f, new FinalDiagnostics(() -> 0, (warning, line) -> lines.add(line)));
        return lines;
    }
    static Object run(Framework f, Chain c) throws Throwable { return f.hooks.get("handleFocusLossFromGain").intercept(c); }
    public static void main(String[] args) throws Throwable {
        check(install(false, 36, false).installs == 0, "only system server");
        check(install(true, 31, false).installs == 0, "unsupported SDK transparent");
        check(install(true, 38, false).installs == 0, "future SDK transparent");
        for (int sdk = 32; sdk <= 37; sdk++) {
            Framework f = install(true, sdk, false);
            check(f.installs == 2 && f.hooks.size() == 2, "two exact hooks " + sdk);
            check(f.modes.equals(Arrays.asList(XposedInterface.ExceptionMode.PASSTHROUGH, XposedInterface.ExceptionMode.PASSTHROUGH)), "no protective replay");
        }
        Framework f = install(true, 36, false);
        List<String> observed = capture(f);
        MediaFocusControl ctl = new MediaFocusControl();
        FocusRequester loser = new FocusRequester("com.example.player", 10101, 1, ctl);
        FocusRequester winner = new FocusRequester("com.example.source", 10102, 1, ctl);
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, false);
        Chain c = incoming(f, loser, winner, 1, () -> true);
        check(Boolean.FALSE.equals(run(f, c)) && c.calls == 0, "co-play returns false, original loss never runs");
        check(observed.isEmpty(), "KEEP has no diagnostic event or success log");
        check(!loser.lossWasNotified(), "KEEP commits no-loss notification state");
        loser.handleFocusGain(1); // Simulate winner abandon reaching the untouched AOSP gain chain.
        check(loser.dispatchedGains == 0 && loser.dispatchedLosses == 0 && loser.restores == 1,
                "winner abandon: no unpaired GAIN, restore still runs");
        // An actual later loss must rearm AOSP's normal notification pairing.
        PolicyRuntime.state = FocusPolicy.Verified.EMPTY;
        Chain realLoss = incoming(f, loser, winner, 2, () -> { loser.dispatchLoss(-2); return false; });
        check(Boolean.FALSE.equals(run(f, realLoss)) && realLoss.calls == 1
                && loser.lossWasNotified() && loser.dispatchedLosses == 1, "real subsequent LOSS re-arms notification");
        loser.handleFocusGain(1);
        check(loser.dispatchedGains == 1 && loser.restores == 2, "real LOSS followed by normal GAIN and restore");
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, false);
        check(f.hooks.size() == 2 && !f.hooks.containsKey("handleFocusGain"), "gain never globally hooked");

        loser.loss(-2); c = incoming(f, loser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(f, c)) && c.calls == 1, "preexisting loss transparent"); loser.loss(0);
        loser.limbo(true); c = incoming(f, loser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(f, c)) && c.calls == 1, "fade limbo transparent"); loser.limbo(false);
        ctl.external(true); c = incoming(f, loser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(f, c)) && c.calls == 1, "external focus policy transparent"); ctl.external(false);
        ctl.externalDuck(true); c = incoming(f, loser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(f, c)) && c.calls == 1, "external duck policy transparent"); ctl.externalDuck(false);
        PolicyRuntime.state = FocusPolicy.Verified.EMPTY;
        RuntimeException marker = new RuntimeException("original failure");
        c = incoming(f, loser, winner, 1, () -> { throw marker; });
        Throwable caught = null;
        try { run(f, c); } catch (Throwable t) { caught = t; }
        check(caught == marker && c.calls == 1, "original failure propagates once, never replayed");
        // In the simulation, the normal handleFocusLoss body calls the installed framework hook.
        FocusRequester duckWinner = new FocusRequester("com.example.source", 10102, 3, ctl);
        PolicyRuntime.state = policy(PolicySnapshot.Duck.APP_CALLBACK, false, false);
        Chain inner = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser, Arrays.asList(-3, duckWinner, false), () -> true);
        c = incoming(f, loser, duckWinner, 3, () -> { loser.loss(-3); return f.hooks.get("frameworkHandleFocusLoss").intercept(inner); });
        check(Boolean.FALSE.equals(run(f, c)) && c.calls == 1 && inner.calls == 0, "APP_CALLBACK retains outer original, bypasses only framework duck");
        check(observed.isEmpty(), "callback and original exceptions have no periodic/event logging");
        // ThreadLocal authorization has been removed; direct/delayed calls are not changed.
        Chain direct = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser, Arrays.asList(-3, duckWinner, false), () -> true);
        check(Boolean.TRUE.equals(f.hooks.get("frameworkHandleFocusLoss").intercept(direct)) && direct.calls == 1, "direct loss has no callback ticket");
        loser.loss(0);
        Chain throwing = incoming(f, loser, duckWinner, 3, () -> { throw marker; });
        caught = null; try { run(f, throwing); } catch (Throwable t) { caught = t; }
        check(caught == marker && throwing.calls == 1, "callback outer failure once");
        direct = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser, Arrays.asList(-3, duckWinner, false), () -> true);
        check(Boolean.TRUE.equals(f.hooks.get("frameworkHandleFocusLoss").intercept(direct)), "ticket cleaned on thrown original");
        // Revoke access to the exact reflected private field to force a real setBoolean failure.
        Framework writeFailure = install(true, 36, false);
        List<String> failedObserved = capture(writeFailure);
        Field accessField = FocusModule.class.getDeclaredField("access"); accessField.setAccessible(true);
        FocusAccess brokenAccess = (FocusAccess) accessField.get(writeFailure.module);
        brokenAccess.lossWasNotified.setAccessible(false);
        FocusRequester failedLoser = new FocusRequester("com.example.player", 10101, 1, ctl);
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, false);
        Chain failedWrite = incoming(writeFailure, failedLoser, winner, 1,
                () -> { failedLoser.dispatchLoss(-1); return true; });
        check(Boolean.TRUE.equals(run(writeFailure, failedWrite)) && failedWrite.calls == 1
                && failedLoser.lossWasNotified() && failedLoser.dispatchedLosses == 1,
                "failed notification-field write: original executes exactly once, no partial suppression");
        check(failedObserved.size() == 1 && failedObserved.get(0).contains("stage=FIELD_WRITE class=java.lang.IllegalAccessException"),
                "failed write reports only bounded formal error, no success claim");
        brokenAccess.lossWasNotified.setAccessible(true);
        failedLoser.handleFocusGain(1);
        check(failedLoser.dispatchedGains == 1 && failedLoser.restores == 1, "failed-write original LOSS/GAIN pairing intact");
        Chain afterWriteFailure = incoming(writeFailure, failedLoser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(writeFailure, afterWriteFailure)) && afterWriteFailure.calls == 1,
                "failed field write permanently disarms even after access restored");
        Framework failed = install(true, 36, true);
        check(failed.installs == 2 && failed.unhooks == 1, "partial installation rolls back");
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, false);
        c = incoming(failed, loser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(failed, c)) && c.calls == 1, "residual failed hook remains disarmed");
        Framework experimental = install(true, 37, false);
        c = incoming(experimental, loser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(experimental, c)) && c.calls == 1, "37 default disabled");
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, true);
        c = incoming(experimental, loser, winner, 1, () -> true);
        check(Boolean.FALSE.equals(run(experimental, c)) && c.calls == 0, "37 opt-in exact fixture only, still not validated on Android");
        // An optional diagnostic failure must not change KEEP, callback, disarm or original throws.
        Framework silent = install(true, 36, false);
        diagnostics(silent, new FinalDiagnostics(() -> { throw new AssertionError("clock unavailable"); },
                (warning, line) -> { throw new AssertionError("sink unavailable"); }));
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, false);
        FocusRequester silentLoser = new FocusRequester("com.example.player", 10101, 1, ctl);
        Chain silentKeep = incoming(silent, silentLoser, winner, 1, () -> true);
        check(Boolean.FALSE.equals(run(silent, silentKeep)) && silentKeep.calls == 0 && !silentLoser.lossWasNotified(),
                "broken diagnostics leave KEEP semantics intact");
        PolicyRuntime.state = policy(PolicySnapshot.Duck.APP_CALLBACK, false, false);
        Chain silentInner = new Chain(silent.methods.get("frameworkHandleFocusLoss"), silentLoser,
                Arrays.asList(-3, duckWinner, false), () -> true);
        Chain silentOuter = incoming(silent, silentLoser, duckWinner, 3,
                () -> { silentLoser.loss(-3); return silent.hooks.get("frameworkHandleFocusLoss").intercept(silentInner); });
        check(Boolean.FALSE.equals(run(silent, silentOuter)) && silentOuter.calls == 1 && silentInner.calls == 0,
                "broken diagnostics leave callback ticket intact");
        silentLoser.loss(0);
        FocusAccess silentAccess = (FocusAccess) accessField.get(silent.module);
        silentAccess.loss.setAccessible(false);
        Chain brokenRead = incoming(silent, silentLoser, winner, 1, () -> { throw marker; });
        caught = null; try { run(silent, brokenRead); } catch (Throwable t) { caught = t; }
        check(caught == marker && brokenRead.calls == 1, "read disarm with broken diagnostics preserves original throwable once");
        silentAccess.loss.setAccessible(true);
        PolicyRuntime.state = policy(PolicySnapshot.Duck.IGNORE, true, false);
        Chain afterReadFailure = incoming(silent, silentLoser, winner, 1, () -> true);
        check(Boolean.TRUE.equals(run(silent, afterReadFailure)) && afterReadFailure.calls == 1,
                "read disarm remains fail-open after reflection restored");

        // Winner and snapshot identity must match the currently scoped callback ticket.
        PolicyRuntime.state = policy(PolicySnapshot.Duck.APP_CALLBACK, false, false);
        loser.loss(0);
        Chain mismatched = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser,
                Arrays.asList(-3, winner, false), () -> true);
        Chain mismatchOuter = incoming(f, loser, duckWinner, 3,
                () -> { loser.loss(-3); return f.hooks.get("frameworkHandleFocusLoss").intercept(mismatched); });
        check(Boolean.TRUE.equals(run(f, mismatchOuter)) && mismatchOuter.calls == 1 && mismatched.calls == 1,
                "winner mismatch passes original exactly once");
        loser.loss(0);
        Chain changed = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser,
                Arrays.asList(-3, duckWinner, false), () -> true);
        Chain changedOuter = incoming(f, loser, duckWinner, 3, () -> {
            loser.loss(-3); PolicyRuntime.state = policy(PolicySnapshot.Duck.APP_CALLBACK, false, false);
            return f.hooks.get("frameworkHandleFocusLoss").intercept(changed);
        });
        check(Boolean.TRUE.equals(run(f, changedOuter)) && changedOuter.calls == 1 && changed.calls == 1,
                "snapshot replacement revokes callback ticket");
        PolicyRuntime.state = policy(PolicySnapshot.Duck.APP_CALLBACK, false, false);
        loser.loss(0);
        Chain crossThread = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser,
                Arrays.asList(-3, duckWinner, false), () -> true);
        Object[] threadResult = new Object[1];
        Throwable[] threadError = new Throwable[1];
        Chain threadOuter = incoming(f, loser, duckWinner, 3, () -> {
            loser.loss(-3);
            Thread thread = new Thread(() -> {
                try { threadResult[0] = f.hooks.get("frameworkHandleFocusLoss").intercept(crossThread); }
                catch (Throwable failure) { threadError[0] = failure; }
            });
            thread.start(); thread.join(2000);
            check(!thread.isAlive(), "cross-thread fixture completes");
            return threadResult[0];
        });
        check(Boolean.TRUE.equals(run(f, threadOuter)) && threadError[0] == null
                && threadOuter.calls == 1 && crossThread.calls == 1, "callback ticket never leaks across threads");

        loser.loss(0);
        FocusRequester nestedLoser = new FocusRequester("com.example.player", 10101, 1, ctl);
        Chain nestedInner = new Chain(f.methods.get("frameworkHandleFocusLoss"), nestedLoser,
                Arrays.asList(-3, duckWinner, false), () -> true);
        Chain nestedOuter = incoming(f, nestedLoser, duckWinner, 3, () -> {
            nestedLoser.loss(-3); return f.hooks.get("frameworkHandleFocusLoss").intercept(nestedInner);
        });
        Chain restoredInner = new Chain(f.methods.get("frameworkHandleFocusLoss"), loser,
                Arrays.asList(-3, duckWinner, false), () -> true);
        Chain restoredOuter = incoming(f, loser, duckWinner, 3, () -> {
            check(Boolean.FALSE.equals(run(f, nestedOuter)), "nested callback ticket selects inner requester");
            loser.loss(-3); return f.hooks.get("frameworkHandleFocusLoss").intercept(restoredInner);
        });
        check(Boolean.FALSE.equals(run(f, restoredOuter)) && restoredOuter.calls == 1
                && nestedOuter.calls == 1 && restoredInner.calls == 0 && nestedInner.calls == 0,
                "nested callback restores previous ticket within outer original chain");
        System.out.println("PASS HookFlowTest: " + assertions + " assertions; simulated chain/rollback only (worker/Android untested)");
    }
}
