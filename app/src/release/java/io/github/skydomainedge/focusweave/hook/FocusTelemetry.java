// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.hook;

import io.github.skydomainedge.focusweave.policy.FocusPolicy;

/**
 * Release compile-time no-op stub.
 *
 * ENABLED is a compile-time constant false so javac eliminates all guarded call sites and
 * R8 strips this class completely from Release DEX artifacts.
 */
final class FocusTelemetry {
    static final boolean ENABLED = false;

    private FocusTelemetry() {}

    static void onHookInstall(boolean ok, String profile, String stage, Throwable failure) {}

    static void onBootReadiness(boolean ready, int retryIdx, long delayMs, boolean prefsKept,
                                String stage, Throwable failure) {}

    static void onPolicyRefresh(String trigger, String status, long rev, boolean enabled,
                                boolean exp37, int identities, int activeRules, int skippedRules,
                                long durationMs, boolean liveKept) {}

    static void onRuleIsolated(long rev, int activeRules, int skippedRules) {}

    static void onFocusEval(long rev, boolean sdkAllowed, int incomingGain, boolean forceDuck,
                            boolean externalPolicy, FocusPolicy.Request loser, int loserLoss,
                            int limbo, FocusPolicy.Request winner, FocusPolicy.Decision decision,
                            String outcome) {}

    static void onCallbackInner(boolean ticketMatched, int focusLoss, boolean forceDuck,
                                int loserLoss, boolean external, String outcome) {}

    static void onDisarm(String stage, Throwable failure) {}
}
