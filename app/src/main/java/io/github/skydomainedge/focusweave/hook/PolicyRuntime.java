// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.hook;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.UserHandle;
import io.github.skydomainedge.focusweave.policy.ConfigCodec;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import io.github.skydomainedge.focusweave.policy.PolicySnapshot;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One worker owns all remote preference, PackageManager and system-context I/O. */
final class PolicyRuntime {
    interface Preferences { SharedPreferences open(); }
    interface Clock { long now(); }
    interface Scheduler {
        void post(Runnable task);
        void postDelayed(Runnable task, long delayMs);
        void removeCallbacks(Runnable task);
    }
    interface SystemBridge {
        boolean isReady();
        void ensureReceiverRegistered(Runnable onPackageOrUserChanged) throws Exception;
        Map<Integer, String> resolveIdentities(Set<Integer> userIds) throws Exception;
    }

    static final long REFRESH_MS = 30000, MAX_AGE_MS = 60000;
    static final long[] BOOT_RETRY_DELAYS_MS = { 1000L, 2000L, 4000L, 8000L, 16000L };
    static final int MAX_IDENTITIES = 8192, MAX_USERS = 16;

    private static final class Live {
        final FocusPolicy.Verified policy;
        final long at;
        Live(FocusPolicy.Verified policy, long at) { this.policy = policy; this.at = at; }
    }

    private final Object publicationLock = new Object();
    private volatile Live live = new Live(FocusPolicy.Verified.EMPTY, 0);
    private long generation;
    private volatile Status status = Status.MISSING;
    private Trigger pendingTrigger = Trigger.INVALIDATE;
    private final Preferences source;
    private final FinalDiagnostics diagnostic;
    private final Clock clock;
    private final Scheduler scheduler;
    private final SystemBridge bridge;
    private FinalDiagnostics.Stage refreshStage = FinalDiagnostics.Stage.PREF;
    enum Status { MISSING, INVALID, DISABLED, READY, REFRESHING, FAILED, EXPIRED }
    private enum Trigger { INVALIDATE, PERIODIC, BOOT_RETRY }
    private SharedPreferences preferences;
    private int bootRetryIndex;
    private boolean bootReadyReported;

    // Strong references are deliberate: Android preferences keep weak listener references.
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key == null || "snapshot".equals(key)) invalidateAndReload();
    };
    private final Runnable onPackageOrUserChanged = this::invalidateAndReload;
    private final Runnable reload = this::reload;
    private final Runnable bootRetry = this::bootRetryRefresh;
    private final Runnable periodic = new Runnable() {
        @Override public void run() {
            periodicRefresh();
            scheduler.postDelayed(this, REFRESH_MS);
        }
    };

    PolicyRuntime(ClassLoader loader, Preferences source, FinalDiagnostics diagnostic) {
        this(source, diagnostic, SystemClock::elapsedRealtime, startWorker(loader));
    }

    private static final class ProductionDeps {
        final Scheduler scheduler;
        final SystemBridge bridge;
        ProductionDeps(Scheduler scheduler, SystemBridge bridge) {
            this.scheduler = scheduler; this.bridge = bridge;
        }
    }

    private static ProductionDeps startWorker(ClassLoader loader) {
        HandlerThread thread = new HandlerThread("FocusWeave-policy");
        thread.start();
        Handler worker = new Handler(thread.getLooper());
        Scheduler scheduler = new Scheduler() {
            @Override public void post(Runnable task) { worker.post(task); }
            @Override public void postDelayed(Runnable task, long delayMs) { worker.postDelayed(task, delayMs); }
            @Override public void removeCallbacks(Runnable task) { worker.removeCallbacks(task); }
        };
        return new ProductionDeps(scheduler, new AndroidSystemBridge(loader, worker));
    }

    private PolicyRuntime(Preferences source, FinalDiagnostics diagnostic, Clock clock, ProductionDeps deps) {
        this(source, diagnostic, clock, deps.scheduler, deps.bridge);
    }

    PolicyRuntime(Preferences source, FinalDiagnostics diagnostic, Clock clock, Scheduler scheduler, SystemBridge bridge) {
        this.source = source;
        this.diagnostic = diagnostic;
        this.clock = clock;
        this.scheduler = scheduler;
        this.bridge = bridge;
        invalidateAndReload();
        scheduler.postDelayed(periodic, REFRESH_MS);
    }

    FocusPolicy.Verified current() {
        Live value = live;
        long age = clock.now() - value.at;
        return age < 0 || age > MAX_AGE_MS ? FocusPolicy.Verified.EMPTY : value.policy;
    }

    Status status() {
        Live value;
        Status currentStatus;
        synchronized (publicationLock) {
            value = live;
            currentStatus = status;
        }
        long age = clock.now() - value.at;
        return currentStatus == Status.REFRESHING ? Status.REFRESHING
                : age < 0 || age > MAX_AGE_MS ? Status.EXPIRED : currentStatus;
    }

    /** Immediately clears live policy for identity/preference changes, then reloads on the worker. */
    void invalidateAndReload() {
        synchronized (publicationLock) {
            generation++;
            pendingTrigger = Trigger.INVALIDATE;
            status = Status.REFRESHING;
            live = new Live(FocusPolicy.Verified.EMPTY, 0);
        }
        scheduler.removeCallbacks(bootRetry);
        scheduler.removeCallbacks(reload);
        scheduler.post(reload);
    }

    /** Keeps any unexpired verified snapshot live while refreshing in the background. */
    void periodicRefresh() {
        scheduleNonClearingRefresh(Trigger.PERIODIC);
    }

    private void bootRetryRefresh() {
        scheduleNonClearingRefresh(Trigger.BOOT_RETRY);
    }

    private void scheduleNonClearingRefresh(Trigger trigger) {
        synchronized (publicationLock) {
            generation++;
            pendingTrigger = trigger;
        }
        scheduler.removeCallbacks(reload);
        scheduler.post(reload);
    }

    /** Backward-compatible alias for invalidating reloads. */
    void requestReload() {
        invalidateAndReload();
    }

    private long scheduleBootRetry() {
        if (bootRetryIndex >= BOOT_RETRY_DELAYS_MS.length) return 0L;
        long delayMs = BOOT_RETRY_DELAYS_MS[bootRetryIndex++];
        scheduler.removeCallbacks(bootRetry);
        scheduler.postDelayed(bootRetry, delayMs);
        return delayMs;
    }

    private void reload() {
        long startMs = clock.now();
        long expected;
        Trigger trigger;
        boolean liveKept;
        synchronized (publicationLock) {
            expected = generation;
            trigger = pendingTrigger;
            long age = startMs - live.at;
            liveKept = live.policy != FocusPolicy.Verified.EMPTY && age >= 0 && age <= MAX_AGE_MS;
        }
        FocusPolicy.Verified next = FocusPolicy.Verified.EMPTY;
        Status nextStatus = Status.FAILED;
        long snapshotRev = -1L;
        boolean snapshotEnabled = false, snapshotExp37 = false;
        refreshStage = FinalDiagnostics.Stage.PREF;
        try {
            if (preferences == null) {
                SharedPreferences p = source.open();
                if (p == null) throw new IllegalStateException("remote preferences unavailable");
                p.registerOnSharedPreferenceChangeListener(listener);
                preferences = p;
            }
            String raw = preferences.getString("snapshot", null);
            if (raw == null) {
                bootRetryIndex = 0;
                scheduler.removeCallbacks(bootRetry);
                nextStatus = Status.MISSING;
            } else {
                refreshStage = FinalDiagnostics.Stage.PARSE;
                PolicySnapshot snapshot = ConfigCodec.decode(raw);
                if (snapshot == PolicySnapshot.DISABLED) {
                    bootRetryIndex = 0;
                    scheduler.removeCallbacks(bootRetry);
                    nextStatus = Status.INVALID;
                } else {
                    snapshotRev = snapshot.revision;
                    snapshotEnabled = snapshot.enabled;
                    snapshotExp37 = snapshot.experimental37;
                    if (snapshot.enabled) {
                        refreshStage = FinalDiagnostics.Stage.CONTEXT;
                        if (!bridge.isReady()) {
                            nextStatus = Status.FAILED;
                            int attemptIdx = bootRetryIndex;
                            long delayMs = 0L;
                            if (bootRetryIndex < BOOT_RETRY_DELAYS_MS.length) {
                                delayMs = scheduleBootRetry();
                            } else {
                                diagnostic.warn(FinalDiagnostics.Stage.CONTEXT,
                                        new IllegalStateException("system services not ready"));
                            }
                            if (FocusTelemetry.ENABLED) {
                                FocusTelemetry.onBootReadiness(false, attemptIdx, delayMs,
                                        preferences != null, FinalDiagnostics.Stage.CONTEXT.name(), null);
                            }
                        } else {
                            refreshStage = FinalDiagnostics.Stage.RECEIVER;
                            bridge.ensureReceiverRegistered(onPackageOrUserChanged);
                            if (!bootReadyReported) {
                                bootReadyReported = true;
                                if (FocusTelemetry.ENABLED) {
                                    FocusTelemetry.onBootReadiness(true, bootRetryIndex, 0L,
                                            preferences != null, FinalDiagnostics.Stage.RECEIVER.name(), null);
                                }
                            }
                            refreshStage = FinalDiagnostics.Stage.PM_VERIFY;
                            next = verify(snapshot);
                            nextStatus = Status.READY;
                            bootRetryIndex = 0;
                            scheduler.removeCallbacks(bootRetry);
                            if (next.skippedRuleCount() > 0) {
                                diagnostic.warn(FinalDiagnostics.Stage.RULE_ISOLATED,
                                        new IllegalStateException("skipped unverified rules"));
                                if (FocusTelemetry.ENABLED) {
                                    FocusTelemetry.onRuleIsolated(snapshot.revision,
                                            next.activeRuleCount(), next.skippedRuleCount());
                                }
                            }
                        }
                    } else {
                        bootRetryIndex = 0;
                        scheduler.removeCallbacks(bootRetry);
                        nextStatus = Status.DISABLED;
                    }
                }
            }
        } catch (Exception | LinkageError failure) {
            next = FocusPolicy.Verified.EMPTY;
            nextStatus = refreshStage == FinalDiagnostics.Stage.PARSE ? Status.INVALID : Status.FAILED;
            diagnostic.warn(refreshStage, failure);
            // Only reset preferences when preference access itself failed; keep listener intact across
            // parse, boot context/receiver readiness, or PM verification failures.
            if (refreshStage == FinalDiagnostics.Stage.PREF && preferences != null) {
                try { preferences.unregisterOnSharedPreferenceChangeListener(listener); }
                catch (RuntimeException ignored) { }
                preferences = null;
            }
            if (refreshStage == FinalDiagnostics.Stage.CONTEXT || refreshStage == FinalDiagnostics.Stage.RECEIVER) {
                int attemptIdx = bootRetryIndex;
                long delayMs = scheduleBootRetry();
                if (FocusTelemetry.ENABLED) {
                    FocusTelemetry.onBootReadiness(false, attemptIdx, delayMs,
                            preferences != null, refreshStage.name(), failure);
                }
            }
        }
        long endMs = clock.now();
        synchronized (publicationLock) {
            if (generation == expected) {
                live = new Live(next, endMs);
                status = nextStatus;
            }
        }
        if (FocusTelemetry.ENABLED) {
            FocusTelemetry.onPolicyRefresh(trigger.name(), nextStatus.name(), snapshotRev,
                    snapshotEnabled, snapshotExp37, next.identityCount(), next.activeRuleCount(),
                    next.skippedRuleCount(), Math.max(0L, endMs - startMs), liveKept);
        }
    }

    private FocusPolicy.Verified verify(PolicySnapshot snapshot) throws Exception {
        Set<Integer> users = new HashSet<>();
        for (PolicySnapshot.Rule r : snapshot.rules) {
            if (r.enabled) users.add(r.uid / 100000);
        }
        if (users.size() > MAX_USERS) throw new IllegalArgumentException("too many users");
        Map<Integer, String> identities = users.isEmpty()
                ? Collections.emptyMap()
                : bridge.resolveIdentities(users);
        return new FocusPolicy.Verified(snapshot, identities);
    }

    private static final class AndroidSystemBridge implements SystemBridge {
        private final ClassLoader loader;
        private final Handler worker;
        private Context system;
        private boolean receiverRegistered;
        private Runnable changeCallback;
        private final BroadcastReceiver packages = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Runnable callback = changeCallback;
                if (callback != null) callback.run();
            }
        };

        AndroidSystemBridge(ClassLoader loader, Handler worker) {
            this.loader = loader;
            this.worker = worker;
        }

        private Context resolveSystemContext() throws Exception {
            if (system != null) return system;
            Class<?> at = Class.forName("android.app.ActivityThread", false, loader);
            Object activityThread = at.getDeclaredMethod("currentActivityThread").invoke(null);
            if (activityThread == null) return null;
            Context candidate = (Context) at.getDeclaredMethod("getSystemContext").invoke(activityThread);
            if (candidate == null || !"android".equals(candidate.getPackageName())) return null;
            system = candidate;
            return system;
        }

        @Override
        public boolean isReady() {
            try {
                if (resolveSystemContext() == null) return false;
                try {
                    Class<?> sm = Class.forName("android.os.ServiceManager", false, loader);
                    Method checkService = sm.getMethod("checkService", String.class);
                    if (checkService.invoke(null, "activity") == null) return false;
                    if (checkService.invoke(null, "package") == null) return false;
                } catch (ReflectiveOperationException ignored) {
                    // If ServiceManager differs, fall through so receiver registration verifies readiness.
                }
                return true;
            } catch (Exception | LinkageError ignored) {
                return false;
            }
        }

        @Override
        public void ensureReceiverRegistered(Runnable onPackageOrUserChanged) throws Exception {
            if (receiverRegistered) return;
            Context ctx = resolveSystemContext();
            if (ctx == null) throw new IllegalStateException("system context not ready");
            this.changeCallback = onPackageOrUserChanged;
            // All users, not merely system-user package broadcasts. Never query PM on a focus thread.
            UserHandle all = (UserHandle) UserHandle.class.getField("ALL").get(null);
            Method register = Context.class.getMethod("registerReceiverAsUser", BroadcastReceiver.class,
                    UserHandle.class, IntentFilter.class, String.class, Handler.class);
            IntentFilter packageFilter = new IntentFilter();
            packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
            packageFilter.addDataScheme("package");
            IntentFilter users = new IntentFilter();
            users.addAction("android.intent.action.USER_REMOVED");
            users.addAction("android.intent.action.USER_STOPPED");
            users.addAction("android.intent.action.USER_UNLOCKED");
            try {
                register.invoke(ctx, packages, all, packageFilter, null, worker);
                register.invoke(ctx, packages, all, users, null, worker);
                receiverRegistered = true;
            } catch (Exception failed) {
                try { ctx.unregisterReceiver(packages); } catch (RuntimeException ignored) { }
                throw failed;
            }
        }

        @Override
        public Map<Integer, String> resolveIdentities(Set<Integer> userIds) throws Exception {
            Context ctx = resolveSystemContext();
            if (ctx == null) throw new IllegalStateException("system context not ready");
            Map<Integer, String> identities = new HashMap<>();
            Method userOf = UserHandle.class.getDeclaredMethod("of", int.class);
            Method asUser = Context.class.getMethod("createContextAsUser", UserHandle.class, int.class);
            int count = 0;
            for (int userId : userIds) {
                UserHandle user = (UserHandle) userOf.invoke(null, userId);
                Context userContext = (Context) asUser.invoke(ctx, user, 0);
                PackageManager pm = userContext.getPackageManager();
                List<PackageInfo> installed = pm.getInstalledPackages(0);
                if (installed == null || installed.size() > MAX_IDENTITIES) {
                    throw new IllegalStateException("unbounded packages");
                }
                for (PackageInfo info : installed) {
                    if (++count > MAX_IDENTITIES) throw new IllegalStateException("identity bound");
                    if (info.applicationInfo == null) continue;
                    int uid = info.applicationInfo.uid;
                    if (!PolicySnapshot.validUid(uid) || uid / 100000 != userId) continue;
                    String[] owners = pm.getPackagesForUid(uid);
                    // Includes disabled/unlisted members of a shared UID. An ambiguous source is also excluded.
                    if (owners == null || owners.length != 1 || !info.packageName.equals(owners[0])) continue;
                    if (!PolicySnapshot.validPackage(info.packageName)) continue;
                    String previous = identities.put(uid, info.packageName);
                    if (previous != null && !previous.equals(info.packageName)) {
                        throw new IllegalStateException("ambiguous UID");
                    }
                }
            }
            return identities;
        }
    }
}
