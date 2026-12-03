// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.skydomainedge.focusweave.R
import io.github.skydomainedge.focusweave.ui.components.AppIconCache
import io.github.skydomainedge.focusweave.ui.debug.DEBUG_TELEMETRY_UI_ENABLED
import io.github.skydomainedge.focusweave.ui.debug.DebugClientLog
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Local private preferences are authoritative. All PM, Binder and commit work runs on IO. */
class FocusRepository private constructor(context: Context) {
    private val app = context.applicationContext
    private val local = app.getSharedPreferences("focusweave_local", Context.MODE_PRIVATE)
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    @Volatile private var service: XposedService? = null
    private val mutable = MutableStateFlow(UiState().copy(
        framework = app.getString(R.string.dt_framework_disconnected),
        scope = app.getString(R.string.dt_scope_unknown),
        sync = app.getString(R.string.dt_sync_waiting)))
    val state = mutable.asStateFlow()
    private var localReady = false

    init {
        worker.launch { lock.withLock {
            try {
                val text = local.getString("snapshot", null)
                val snapshot = text?.let(Snapshot::decode) ?: Snapshot()
                val encoded = snapshot.encode()
                commitLocalLocked(encoded)
                mutable.update { it.copy(snapshot = snapshot) }
                localReady = true
                if (DEBUG_TELEMETRY_UI_ENABLED) {
                    DebugClientLog.record("LOCAL_INIT", "rev=${snapshot.revision} rules=${snapshot.rules.size}")
                }
            } catch (e: Exception) {
                if (DEBUG_TELEMETRY_UI_ENABLED) {
                    DebugClientLog.record("LOCAL_INIT_ERR", e.javaClass.simpleName)
                }
                mutable.update { it.copy(localError = app.getString(R.string.dt_local_unavailable, formatError(e))) }
            }
        }; refresh() }
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(bound: XposedService) { service = bound; refresh() }
            override fun onServiceDied(dead: XposedService) {
                if (service === dead) {
                    service = null
                    mutable.update { it.copy(connected = false, api = null, framework = app.getString(R.string.dt_connection_lost),
                        scope = app.getString(R.string.dt_scope_service_lost),
                        sync = app.getString(R.string.dt_sync_disconnected), syncedRevision = null) }
                }
            }
        })
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package")
        }
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action
                val replacing = intent?.getBooleanExtra(Intent.EXTRA_REPLACING, false) == true
                // A replacement emits removal before installation; wait for the added/replaced event.
                if (action == Intent.ACTION_PACKAGE_REMOVED && replacing) return
                val pkg = intent?.data?.schemeSpecificPart
                if (pkg != null && RepositoryRules.shouldEvictIcon(action, replacing)) {
                    AppIconCache.evictPackage(pkg)
                    if (DEBUG_TELEMETRY_UI_ENABLED) {
                        DebugClientLog.record("ICON_EVICT", "action=${action?.substringAfterLast('.')} pkg=$pkg")
                    }
                }
                refresh()
            }
        }, filter, if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_EXPORTED else 0)
    }

    fun refresh() { worker.launch { lock.withLock {
        scanLocked()
        inspectAndSyncLocked()
    } } }

    fun updateGlobal(enabled: Boolean? = null, experimental: Boolean? = null) = mutate {
        it.copy(enabled = enabled ?: it.enabled, experimental37 = experimental ?: it.experimental37)
    }

    fun updateRule(packageName: String, transform: (Rule) -> Rule) { worker.launch { lock.withLock {
        if (!localReady) return@withLock
        // Recheck live identity before any rule edit, not just the cached list.
        val current = try { loadApp(packageName) } catch (_: Exception) { null }
        when (val result = RepositoryRules.planRuleUpdate(
            snapshot = mutable.value.snapshot,
            packageName = packageName,
            current = current,
            transform = transform,
            loadSource = { pkg -> runCatching { loadApp(pkg) }.getOrNull() }
        )) {
            RepositoryRules.RuleUpdateResult.AppUnavailable -> {
                mutable.update { it.copy(localError = app.getString(R.string.dt_app_unavailable)) }
                scanLocked(); inspectAndSyncLocked()
            }
            is RepositoryRules.RuleUpdateResult.SaveBlocked -> {
                mutable.update { it.copy(localError = app.getString(R.string.dt_save_blocked, blockedReasonText(result.reason))) }
            }
            RepositoryRules.RuleUpdateResult.SourceLimitExceeded -> {
                mutable.update { it.copy(localError = app.getString(R.string.dt_source_limit)) }
            }
            RepositoryRules.RuleUpdateResult.SourceInvalid -> {
                mutable.update { it.copy(localError = app.getString(R.string.dt_source_invalid)) }
            }
            is RepositoryRules.RuleUpdateResult.Updated -> {
                saveLocked(result.nextSnapshot)
                inspectAndSyncLocked()
            }
        }
    } } }

    private fun mutate(transform: (Snapshot) -> Snapshot) { worker.launch { lock.withLock {
        if (localReady) { saveLocked(transform(mutable.value.snapshot)); inspectAndSyncLocked() }
    } } }

    private fun commitLocalLocked(text: String) {
        // Always rewrite the authoritative snapshot, including retries after a failed commit
        // may have mutated SharedPreferences' in-process cache. Never clear user preferences.
        check(local.edit().putString("snapshot", text).commit()) { app.getString(R.string.dt_local_commit_failed) }
        // This reads the in-process cache, not independent disk durability.
        check(local.getString("snapshot", null) == text) { app.getString(R.string.dt_local_cache_mismatch) }
    }

    private fun saveLocked(next: Snapshot): Boolean {
        if (!localReady) return false
        return try {
            val snapshot = next.copy(revision = Math.addExact(mutable.value.snapshot.revision, 1L),
                rules = next.rules.filter { it.customized })
            val text = snapshot.encode()
            commitLocalLocked(text)
            mutable.update { it.copy(snapshot = snapshot, localError = null,
                sync = app.getString(R.string.dt_sync_pending, snapshot.revision), syncedRevision = null) }
            if (DEBUG_TELEMETRY_UI_ENABLED) {
                DebugClientLog.record("LOCAL_SAVE", "rev=${snapshot.revision} enabled=${snapshot.enabled} rules=${snapshot.rules.size}")
            }
            true
        } catch (e: Exception) {
            mutable.update { it.copy(localError = app.getString(R.string.dt_local_save_failed, formatError(e)),
                sync = app.getString(R.string.dt_sync_local_failed), syncedRevision = null) }; false
        }
    }

    private fun formatError(error: Throwable): String =
        RepositoryRules.formatError(error) { app.getString(snapshotErrorRes(it)) }

    private fun blockedReasonText(reason: BlockReason?): String = when (reason) {
        BlockReason.NON_ORDINARY_UID -> app.getString(R.string.dt_blocked_uid)
        BlockReason.SHARED_UID -> app.getString(R.string.dt_blocked_shared_uid)
        BlockReason.APP_DISABLED -> app.getString(R.string.dt_blocked_disabled)
        null -> app.getString(R.string.dt_blocked_uid)
    }

    private fun loadApp(pkg: String): InstalledApp {
        val pm = app.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        return describe(pm, info, pm.getPackagesForUid(info.uid)?.toList().orEmpty())
    }

    private fun describe(pm: PackageManager, info: ApplicationInfo, uidPackages: List<String>): InstalledApp =
        InstalledApp(
            info.packageName, info.uid,
            runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName),
            info.targetSdkVersion, info.enabled, info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            uidPackages
        )

    private fun scanLocked() {
        mutable.update { it.copy(loading = true, scanError = null) }
        try {
            val pm = app.packageManager
            val installed = if (Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            // Group by UID in one O(N) pass to avoid N per-app getPackagesForUid IPCs; live checks
            // still query getPackagesForUid directly during updateRule() and pre-sync validation.
            val scanned = installed.map { info ->
                RepositoryRules.ScannedApp(
                    packageName = info.packageName,
                    uid = info.uid,
                    label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName),
                    targetSdk = info.targetSdkVersion,
                    enabled = info.enabled,
                    system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
                )
            }
            val apps = RepositoryRules.buildInstalledApps(scanned)
            val notices = mutable.value.notices.toMutableList()
            val reconciled = RepositoryRules.reconcileRules(mutable.value.snapshot.rules, apps)
            reconciled.events.forEach { event ->
                notices += when (event) {
                    is RepositoryRules.CleanupEvent.RemovedUnavailable ->
                        app.getString(R.string.dt_rule_removed_unavailable, event.packageName)
                    is RepositoryRules.CleanupEvent.RemovedUidChanged ->
                        app.getString(R.string.dt_rule_removed_uid_changed, event.packageName)
                    is RepositoryRules.CleanupEvent.RemovedUidInvalid ->
                        app.getString(R.string.dt_rule_removed_uid_invalid, event.packageName)
                    is RepositoryRules.CleanupEvent.DisabledBlocked ->
                        app.getString(R.string.dt_rule_disabled, event.packageName, blockedReasonText(event.reason))
                }
            }
            val safeRules = reconciled.safeRules
            if (safeRules != mutable.value.snapshot.rules && localReady) {
                if (!saveLocked(mutable.value.snapshot.copy(rules = safeRules))) {
                    // Do not claim removal succeeded if local commit failed.
                    notices.clear()
                    notices.addAll(mutable.value.notices)
                    notices += app.getString(R.string.dt_cleanup_failed)
                    mutable.update { it.copy(sync = app.getString(R.string.dt_sync_cleanup_failed)) }
                }
            }
            mutable.update { it.copy(apps = apps, notices = notices.distinct().takeLast(30), loading = false) }
            if (DEBUG_TELEMETRY_UI_ENABLED) {
                DebugClientLog.record("SCAN_OK", "apps=${apps.size} rules=${safeRules.size} events=${reconciled.events.size}")
            }
        } catch (e: Exception) {
            if (DEBUG_TELEMETRY_UI_ENABLED) {
                DebugClientLog.record("SCAN_ERR", e.javaClass.simpleName)
            }
            mutable.update { it.copy(loading = false, scanError = app.getString(R.string.dt_scan_failed, formatError(e))) }
        }
    }

    private fun inspectAndSyncLocked() {
        val bound = service ?: return
        val api = runCatching { bound.apiVersion }.getOrNull()
        val framework = runCatching { "${bound.frameworkName} ${bound.frameworkVersion}" }.getOrDefault(app.getString(R.string.dt_version_unknown))
        val scope = runCatching {
            when (RepositoryRules.classifyScope(bound.scope)) {
                RepositoryRules.ScopeStatus.SYSTEM_SELECTED -> app.getString(R.string.dt_scope_system_selected)
                RepositoryRules.ScopeStatus.ANDROID_ONLY -> app.getString(R.string.dt_scope_android_only)
                RepositoryRules.ScopeStatus.SYSTEM_MISSING -> app.getString(R.string.dt_scope_system_missing)
            }
        }
            .getOrElse { app.getString(R.string.dt_scope_read_failed, it.javaClass.simpleName) }
        if (service !== bound) return
        mutable.update { it.copy(connected = true, api = api, framework = framework, scope = scope) }
        if (api == null || api < 102 || !localReady || mutable.value.localError != null) {
            mutable.update { it.copy(sync = app.getString(R.string.dt_sync_requirements), syncedRevision = null) }; return
        }
        try {
            // Before sending, verify every enabled identity against current PackageManager state.
            mutable.value.snapshot.rules.filter { it.enabled }.forEach { r ->
                val info = loadApp(r.packageName)
                check(info.uid == r.uid && info.blockedReason == null) { app.getString(R.string.dt_app_uid_invalid) }
            }
            val snapshot = mutable.value.snapshot
            val text = snapshot.encode()
            val remote = bound.getRemotePreferences("focusweave")
            check(remote.edit().putString("snapshot", text).commit()) { app.getString(R.string.dt_remote_commit_failed) }
            // RemotePreferences.getString reads its interface-local cache, not independent IPC readback.
            // This only checks cache consistency; neither it nor commit acknowledges system_server / Hook receipt.
            check(remote.getString("snapshot", null) == text) { app.getString(R.string.dt_framework_cache_mismatch) }
            check(service === bound) { app.getString(R.string.dt_connection_changed) }
            mutable.update { it.copy(sync = app.getString(R.string.dt_sync_submitted, snapshot.revision), syncedRevision = snapshot.revision) }
            if (DEBUG_TELEMETRY_UI_ENABLED) {
                DebugClientLog.record("REMOTE_SYNC", "rev=${snapshot.revision} api=$api")
            }
        } catch (e: Exception) {
            if (DEBUG_TELEMETRY_UI_ENABLED) {
                DebugClientLog.record("REMOTE_SYNC_ERR", e.javaClass.simpleName)
            }
            mutable.update { it.copy(sync = app.getString(R.string.dt_sync_failed, formatError(e)), syncedRevision = null) }
        }
    }

    companion object {
        @Volatile private var instance: FocusRepository? = null
        fun get(context: Context): FocusRepository = instance ?: synchronized(this) {
            instance ?: FocusRepository(context).also { instance = it }
        }

        internal fun snapshotErrorRes(error: SnapshotError): Int = when (error) {
            SnapshotError.RULE_LIMIT -> R.string.dt_err_rule_limit
            SnapshotError.SOURCE_LIMIT -> R.string.dt_err_source_limit
            SnapshotError.DUPLICATE_SOURCES -> R.string.dt_err_duplicate_sources
            SnapshotError.JSON_LIMIT -> R.string.dt_err_json_limit
            SnapshotError.ROUND_TRIP_MISMATCH -> R.string.dt_err_round_trip
            SnapshotError.STRICT_DECODE_FAILED -> R.string.dt_err_strict_decode
        }
    }
}
