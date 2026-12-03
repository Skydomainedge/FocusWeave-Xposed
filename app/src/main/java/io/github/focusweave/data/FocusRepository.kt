package io.github.focusweave.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.focusweave.R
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
            } catch (e: Exception) {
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
                // A replacement emits removal before installation; wait for the added/replaced event.
                if (intent?.action == Intent.ACTION_PACKAGE_REMOVED &&
                    intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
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
        if (current == null) {
            mutable.update { it.copy(localError = app.getString(R.string.dt_app_unavailable)) }
            scanLocked(); inspectAndSyncLocked(); return@withLock
        }
        val old = mutable.value.snapshot.rules.find { it.packageName == packageName && it.uid == current.uid }
            ?: Rule(packageName, current.uid)
        val next = transform(old).copy(packageName = packageName, uid = current.uid)
        if (!current.ordinaryUid || (next.enabled && current.blockedReason != null)) {
            mutable.update { it.copy(localError = app.getString(R.string.dt_save_blocked, blockedReasonText(current))) }
            return@withLock
        }
        if (next.sources.size > 32) {
            mutable.update { it.copy(localError = app.getString(R.string.dt_source_limit)) }
            return@withLock
        }
        val newSources = next.sources - old.sources.toSet()
        if (newSources.any { pkg ->
            val source = runCatching { loadApp(pkg) }.getOrNull()
            source == null || !source.ordinaryUid || source.uid == current.uid || source.sharedUid
        }) {
            mutable.update { it.copy(localError = app.getString(R.string.dt_source_invalid)) }
            return@withLock
        }
        val snapshot = mutable.value.snapshot
        saveLocked(snapshot.copy(rules = snapshot.rules.filterNot { it.packageName == packageName } +
            if (next.customized) listOf(next) else emptyList()))
        inspectAndSyncLocked()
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
            true
        } catch (e: Exception) {
            mutable.update { it.copy(localError = app.getString(R.string.dt_local_save_failed, formatError(e)),
                sync = app.getString(R.string.dt_sync_local_failed), syncedRevision = null) }; false
        }
    }

    private fun formatError(error: Throwable): String = when (error) {
        is SnapshotValidationException -> app.getString(when (error.error) {
            SnapshotError.RULE_LIMIT -> R.string.dt_err_rule_limit
            SnapshotError.SOURCE_LIMIT -> R.string.dt_err_source_limit
            SnapshotError.DUPLICATE_SOURCES -> R.string.dt_err_duplicate_sources
            SnapshotError.JSON_LIMIT -> R.string.dt_err_json_limit
            SnapshotError.ROUND_TRIP_MISMATCH -> R.string.dt_err_round_trip
            SnapshotError.STRICT_DECODE_FAILED -> R.string.dt_err_strict_decode
        })
        else -> error.message ?: error.javaClass.simpleName
    }

    private fun blockedReasonText(installed: InstalledApp): String = when (installed.blockedReason) {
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
            val packagesByUid = installed.groupBy({ it.uid }, { it.packageName })
            val apps = installed.map { info ->
                describe(pm, info, packagesByUid[info.uid].orEmpty())
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            val byPackage = apps.associateBy { it.packageName }
            val notices = mutable.value.notices.toMutableList()
            val safeRules = mutable.value.snapshot.rules.mapNotNull { r ->
                val installed = byPackage[r.packageName]
                when {
                    installed == null -> { notices += app.getString(R.string.dt_rule_removed_unavailable, r.packageName); null }
                    installed.uid != r.uid -> { notices += app.getString(R.string.dt_rule_removed_uid_changed, r.packageName); null }
                    !installed.ordinaryUid -> { notices += app.getString(R.string.dt_rule_removed_uid_invalid, r.packageName); null }
                    installed.blockedReason != null && r.enabled -> {
                        notices += app.getString(R.string.dt_rule_disabled, r.packageName, blockedReasonText(installed))
                        r.copy(enabled = false).takeIf { it.customized }
                    }
                    !r.customized -> null
                    else -> r
                }
            }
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
        } catch (e: Exception) {
            mutable.update { it.copy(loading = false, scanError = app.getString(R.string.dt_scan_failed, formatError(e))) }
        }
    }

    private fun inspectAndSyncLocked() {
        val bound = service ?: return
        val api = runCatching { bound.apiVersion }.getOrNull()
        val framework = runCatching { "${bound.frameworkName} ${bound.frameworkVersion}" }.getOrDefault(app.getString(R.string.dt_version_unknown))
        val scope = runCatching {
            val selected = bound.scope
            when {
                "system" in selected -> app.getString(R.string.dt_scope_system_selected)
                "android" in selected -> app.getString(R.string.dt_scope_android_only)
                else -> app.getString(R.string.dt_scope_system_missing)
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
        } catch (e: Exception) {
            mutable.update { it.copy(sync = app.getString(R.string.dt_sync_failed, formatError(e)), syncedRevision = null) }
        }
    }

    companion object {
        @Volatile private var instance: FocusRepository? = null
        fun get(context: Context): FocusRepository = instance ?: synchronized(this) {
            instance ?: FocusRepository(context).also { instance = it }
        }
    }
}
