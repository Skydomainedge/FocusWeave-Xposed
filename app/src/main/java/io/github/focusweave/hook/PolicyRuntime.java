package io.github.focusweave.hook;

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
import io.github.focusweave.policy.ConfigCodec;
import io.github.focusweave.policy.FocusPolicy;
import io.github.focusweave.policy.PolicySnapshot;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One worker owns all remote preference, PackageManager and system-context I/O. */
final class PolicyRuntime {
    interface Preferences { SharedPreferences open(); }
    private static final long REFRESH_MS = 30000, MAX_AGE_MS = 60000;
    private static final int MAX_IDENTITIES = 8192, MAX_USERS = 16;
    private static final class Live {
        final FocusPolicy.Verified policy;
        final long at;
        Live(FocusPolicy.Verified policy, long at) { this.policy = policy; this.at = at; }
    }
    private final Object publicationLock = new Object();
    private volatile Live live = new Live(FocusPolicy.Verified.EMPTY, 0);
    private long generation;
    private final HandlerThread thread = new HandlerThread("FocusWeave-policy");
    private final Handler worker;
    private final Preferences source;
    private final FinalDiagnostics diagnostic;
    private volatile Status status = Status.MISSING;
    private FinalDiagnostics.Stage refreshStage = FinalDiagnostics.Stage.PREF;
    enum Status { MISSING, INVALID, DISABLED, READY, REFRESHING, FAILED, EXPIRED }
    private final ClassLoader loader;
    private SharedPreferences preferences;
    private Context system;
    private boolean receiverRegistered;
    // Strong references are deliberate: Android preferences keep weak listener references.
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key == null || "snapshot".equals(key)) requestReload();
    };
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { requestReload(); }
    };
    private final Runnable reload = this::reload;
    private final Runnable periodic = new Runnable() {
        @Override public void run() {
            requestReload();
            worker.postDelayed(this, REFRESH_MS);
        }
    };

    PolicyRuntime(ClassLoader loader, Preferences source, FinalDiagnostics diagnostic) {
        this.loader = loader; this.source = source; this.diagnostic = diagnostic;
        thread.start();
        worker = new Handler(thread.getLooper());
        requestReload();
        worker.postDelayed(periodic, REFRESH_MS);
    }
    FocusPolicy.Verified current() {
        Live value = live;
        long age = SystemClock.elapsedRealtime() - value.at;
        return age < 0 || age > MAX_AGE_MS ? FocusPolicy.Verified.EMPTY : value.policy;
    }
    Status status() {
        Live value = live;
        long age = SystemClock.elapsedRealtime() - value.at;
        return status == Status.REFRESHING ? Status.REFRESHING : age < 0 || age > MAX_AGE_MS ? Status.EXPIRED : status;
    }
    void requestReload() {
        synchronized (publicationLock) {
            generation++;
            status = Status.REFRESHING;
            live = new Live(FocusPolicy.Verified.EMPTY, 0);
        }
        worker.removeCallbacks(reload);
        worker.post(reload);
    }
    private void reload() {
        long expected;
        synchronized (publicationLock) { expected = generation; }
        FocusPolicy.Verified next = FocusPolicy.Verified.EMPTY;
        Status nextStatus = Status.FAILED;
        refreshStage = FinalDiagnostics.Stage.PREF;
        try {
            if (preferences == null) {
                SharedPreferences p = source.open();
                if (p == null) throw new IllegalStateException();
                p.registerOnSharedPreferenceChangeListener(listener);
                preferences = p;
            }
            String raw = preferences.getString("snapshot", null);
            if (raw == null) {
                nextStatus = Status.MISSING;
            } else {
                refreshStage = FinalDiagnostics.Stage.PARSE;
                PolicySnapshot snapshot = ConfigCodec.decode(raw);
                if (snapshot == PolicySnapshot.DISABLED) {
                    nextStatus = Status.INVALID;
                } else if (snapshot.enabled) {
                    refreshStage = FinalDiagnostics.Stage.CONTEXT;
                    ensureSystemContext();
                    refreshStage = FinalDiagnostics.Stage.PM_VERIFY;
                    next = verify(snapshot);
                    nextStatus = Status.READY;

                } else {
                    nextStatus = Status.DISABLED;
                }
            }
        } catch (Exception | LinkageError failure) {
            next = FocusPolicy.Verified.EMPTY;
            nextStatus = refreshStage == FinalDiagnostics.Stage.PARSE ? Status.INVALID : Status.FAILED;
            diagnostic.warn(refreshStage, failure);
            if (preferences != null) {
                try { preferences.unregisterOnSharedPreferenceChangeListener(listener); }
                catch (RuntimeException ignored) { }
                preferences = null;
            }
        }
        synchronized (publicationLock) {
            if (generation == expected) {
                live = new Live(next, SystemClock.elapsedRealtime()); status = nextStatus;
            }
        }
    }

    private void ensureSystemContext() throws Exception {
        if (system == null) {
            Class<?> at = Class.forName("android.app.ActivityThread", false, loader);
            Object activityThread = at.getDeclaredMethod("currentActivityThread").invoke(null);
            if (activityThread == null) throw new IllegalStateException("system context not ready");
            Context candidate = (Context) at.getDeclaredMethod("getSystemContext").invoke(activityThread);
            if (candidate == null || !"android".equals(candidate.getPackageName()))
                throw new IllegalStateException("not system context");
            system = candidate;
        }
        if (!receiverRegistered) {
            refreshStage = FinalDiagnostics.Stage.RECEIVER;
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
                register.invoke(system, packages, all, packageFilter, null, worker);
                register.invoke(system, packages, all, users, null, worker);
                receiverRegistered = true;
            } catch (Exception failed) {
                try { system.unregisterReceiver(packages); } catch (RuntimeException ignored) { }
                throw failed;
            }
        }
    }
    private FocusPolicy.Verified verify(PolicySnapshot snapshot) throws Exception {
        Set<Integer> users = new HashSet<>();
        for (PolicySnapshot.Rule r : snapshot.rules) if (r.enabled) users.add(r.uid / 100000);
        if (users.size() > MAX_USERS) throw new IllegalArgumentException("too many users");
        Map<Integer, String> identities = new HashMap<>();
        Method userOf = UserHandle.class.getDeclaredMethod("of", int.class);
        Method asUser = Context.class.getMethod("createContextAsUser", UserHandle.class, int.class);
        int count = 0;
        for (int userId : users) {
            UserHandle user = (UserHandle) userOf.invoke(null, userId);
            Context userContext = (Context) asUser.invoke(system, user, 0);
            PackageManager pm = userContext.getPackageManager();
            List<PackageInfo> installed = pm.getInstalledPackages(0);
            if (installed == null || installed.size() > MAX_IDENTITIES) throw new IllegalStateException("unbounded packages");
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
                if (previous != null && !previous.equals(info.packageName)) throw new IllegalStateException("ambiguous UID");
            }
        }
        return new FocusPolicy.Verified(snapshot, identities);
    }
}
