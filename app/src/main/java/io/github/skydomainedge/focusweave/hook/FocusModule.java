// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.hook;

import android.os.Build;
import android.util.Log;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam;
import java.util.ArrayList;
import java.util.List;


/** Modern libxposed 102 entry. No legacy adapter, request hook, focus grant or volume override. */
public final class FocusModule extends XposedModule {
    private volatile boolean systemServer, armed;
    private FocusAccess access;
    private PolicyRuntime runtime;
    private final List<XposedInterface.HookHandle> handles = new ArrayList<>();
    private FinalDiagnostics diagnostic = new FinalDiagnostics((warning, line) -> {
        try { if (warning) Log.w("FocusWeave", line); else Log.i("FocusWeave", line); }
        catch (Throwable ignored) { }
        try { log(warning ? Log.WARN : Log.INFO, "FocusWeave", line); }
        catch (Throwable ignored) { }
    });
    private final ThreadLocal<Ticket> callback = new ThreadLocal<>();
    private static final class Ticket {
        final Object loser, winner;
        final FocusPolicy.Verified policy;
        Ticket(Object loser, Object winner, FocusPolicy.Verified policy) {
            this.loser = loser; this.winner = winner; this.policy = policy;
        }
    }

    public FocusModule() {}
    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        systemServer = param.isSystemServer();
    }
    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        if (!systemServer || armed || !handles.isEmpty()) return;
        FinalDiagnostics.Stage installing = FinalDiagnostics.Stage.ACCESS;
        try {
            access = new FocusAccess(param.getClassLoader(), Build.VERSION.SDK_INT);
            // PASSTHROUGH avoids framework recovery replaying an original chain that already threw.
            installing = FinalDiagnostics.Stage.HOOK_FROM_GAIN;
            handles.add(hook(access.fromGain).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(this::fromGain));
            installing = FinalDiagnostics.Stage.HOOK_FRAMEWORK_LOSS;
            handles.add(hook(access.frameworkLoss).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(this::frameworkLoss));
            installing = FinalDiagnostics.Stage.PREF;
            runtime = new PolicyRuntime(param.getClassLoader(), () -> getRemotePreferences("focusweave"), diagnostic);
            armed = true; // no modification is possible before EVERY necessary hook is installed.
            diagnostic.installed();
            if (FocusTelemetry.ENABLED) {
                FocusTelemetry.onHookInstall(true, access.profile, "INSTALLED", null);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            armed = false;
            for (XposedInterface.HookHandle handle : handles) {
                try { handle.unhook(); } catch (RuntimeException ignored) { /* disarmed is still transparent */ }
            }
            handles.clear();
            diagnostic.warn(installing, mismatch);
            if (FocusTelemetry.ENABLED) {
                FocusTelemetry.onHookInstall(false, access == null ? "" : access.profile, installing.name(), mismatch);
            }
        }
    }

    private Object fromGain(XposedInterface.Chain chain) throws Throwable {
        FocusPolicy.Action action = FocusPolicy.Action.SYSTEM;
        FocusPolicy.Verified state = null;
        Object loser = chain.getThisObject(), winner = chain.getArg(1);
        int gain = 0, loss = 0, limbo = 0;
        boolean forceDuck = false, externalPolicy = false, sdkAllowed = false, evaluated = false;
        FocusPolicy.Request loserRequest = null, winnerRequest = null;
        FocusPolicy.Decision decision = null;
        if (armed && runtime != null) {
            state = runtime.current();
            try {
                gain = (Integer) chain.getArg(0);
                forceDuck = (Boolean) chain.getArg(2);
                if (winner != null && loser != null) {
                    loss = access.loss.getInt(loser);
                    limbo = (access.limbo.getBoolean(loser) ? 1 : 0) | (access.limbo.getBoolean(winner) ? 2 : 0);
                    loserRequest = access.read(loser);
                    winnerRequest = access.read(winner);
                    externalPolicy = access.externalOrMismatched(loser, winner);
                    decision = FocusPolicy.evaluate(state, loserRequest, winnerRequest,
                            gain, forceDuck, externalPolicy);
                    sdkAllowed = allowedVersion(state);
                    evaluated = true;
                    if (sdkAllowed && loss == 0 && limbo == 0) action = decision.action;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
                disarm(FinalDiagnostics.Stage.FROM_GAIN, mismatch);
            }
        }
        if (action == FocusPolicy.Action.KEEP_LOSER) {
            // No LOSS was dispatched. AOSP initializes this flag true, and handleFocusGain
            // consults it before dispatching GAIN. Commit it only after KEEP_LOSER is decided;
            // leave gain handling (including restoreVShapedPlayers) entirely in the original chain.
            // This method runs under AOSP's audio focus lock; loss == NONE was checked above.
            try {
                access.lossWasNotified.setBoolean(loser, false);
                if (FocusTelemetry.ENABLED && evaluated) {
                    FocusTelemetry.onFocusEval(state.snapshot.revision, sdkAllowed, gain, forceDuck,
                            externalPolicy, loserRequest, loss, limbo, winnerRequest, decision, "KEEP_FALSE");
                }
                // AOSP removes definitive losers when this method returns true.
                return false;
            } catch (ReflectiveOperationException | RuntimeException mismatch) {
                disarm(FinalDiagnostics.Stage.FIELD_WRITE, mismatch);
                action = FocusPolicy.Action.SYSTEM;
                // A failed field write did not commit KEEP_LOSER. Proceed once below instead.
            }
        }
        if (action == FocusPolicy.Action.APP_CALLBACK) {
            if (FocusTelemetry.ENABLED && evaluated) {
                FocusTelemetry.onFocusEval(state.snapshot.revision, sdkAllowed, gain, forceDuck,
                        externalPolicy, loserRequest, loss, limbo, winnerRequest, decision, "CALLBACK_TICKET");
            }
            Ticket previous = callback.get();
            callback.set(new Ticket(loser, winner, state));
            try {
                return chain.proceed();
            } finally {
                if (previous == null) callback.remove(); else callback.set(previous);
            }
        }
        if (FocusTelemetry.ENABLED && evaluated) {
            FocusTelemetry.onFocusEval(state.snapshot.revision, sdkAllowed, gain, forceDuck,
                    externalPolicy, loserRequest, loss, limbo, winnerRequest, decision, "PROCEED");
        }
        // Never place proceed in a catch-and-retry block. Original exceptions propagate exactly once.
        return chain.proceed();
    }

    private Object frameworkLoss(XposedInterface.Chain chain) throws Throwable {
        Ticket ticket = callback.get();
        boolean useAppCallback = false, ticketMatched = false, forceDuckArg = false, external = false;
        int focusLossArg = 0, loserLoss = 0;
        if (armed && ticket != null && runtime != null && runtime.current() == ticket.policy
                && ticket.loser == chain.getThisObject() && ticket.winner == chain.getArg(1)) {
            ticketMatched = true;
            try {
                focusLossArg = (Integer) chain.getArg(0);
                forceDuckArg = (Boolean) chain.getArg(2);
                if (focusLossArg == -3 && !forceDuckArg) {
                    loserLoss = access.loss.getInt(ticket.loser);
                    if (loserLoss == -3) {
                        external = access.externalOrMismatched(ticket.loser, ticket.winner);
                        useAppCallback = !external;
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException mismatch) {
                disarm(FinalDiagnostics.Stage.FRAMEWORK_LOSS, mismatch);
            }
        }
        // Returning false here asks handleFocusLoss to dispatch the normal CAN_DUCK callback;
        // it does NOT promise the app will duck, nor does it suppress notifications itself.
        if (useAppCallback) {
            if (FocusTelemetry.ENABLED) {
                FocusTelemetry.onCallbackInner(true, focusLossArg, forceDuckArg, loserLoss, external, "BYPASS_DUCK_FALSE");
            }
            return false;
        }
        if (FocusTelemetry.ENABLED) {
            if (ticketMatched) {
                FocusTelemetry.onCallbackInner(true, focusLossArg, forceDuckArg, loserLoss, external, "PROCEED");
            } else if (armed) {
                Object rawLoss = chain.getArg(0);
                if (rawLoss instanceof Integer && ((Integer) rawLoss) == -3) {
                    FocusTelemetry.onCallbackInner(false, -3, Boolean.TRUE.equals(chain.getArg(2)), 0, false, "PROCEED");
                }
            }
        }
        return chain.proceed();
    }
    private boolean allowedVersion(FocusPolicy.Verified state) {
        return FocusPolicy.supportsSdk(state.snapshot, Build.VERSION.SDK_INT);
    }
    private void disarm(FinalDiagnostics.Stage member, Throwable failure) {
        armed = false;
        diagnostic.warn(member, failure);
        if (FocusTelemetry.ENABLED) {
            FocusTelemetry.onDisarm(member == null ? "" : member.name(), failure);
        }
    }
}
