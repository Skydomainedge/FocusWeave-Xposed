// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.data

import io.github.skydomainedge.focusweave.policy.PolicySnapshot

/** Pure domain rules extracted from FocusRepository so client validation is testable on plain JVM. */
internal object RepositoryRules {
    const val ACTION_PACKAGE_ADDED = "android.intent.action.PACKAGE_ADDED"
    const val ACTION_PACKAGE_REMOVED = "android.intent.action.PACKAGE_REMOVED"
    const val ACTION_PACKAGE_REPLACED = "android.intent.action.PACKAGE_REPLACED"

    data class ScannedApp(
        val packageName: String,
        val uid: Int,
        val label: String,
        val targetSdk: Int,
        val enabled: Boolean,
        val system: Boolean
    )

    sealed interface CleanupEvent {
        data class RemovedUnavailable(val packageName: String) : CleanupEvent
        data class RemovedUidChanged(val packageName: String) : CleanupEvent
        data class RemovedUidInvalid(val packageName: String) : CleanupEvent
        data class DisabledBlocked(val packageName: String, val reason: BlockReason) : CleanupEvent
    }

    data class RuleReconciliation(
        val safeRules: List<Rule>,
        val events: List<CleanupEvent>
    )

    sealed interface RuleUpdateResult {
        data object AppUnavailable : RuleUpdateResult
        data class SaveBlocked(val reason: BlockReason) : RuleUpdateResult
        data object SourceLimitExceeded : RuleUpdateResult
        data object SourceInvalid : RuleUpdateResult
        data class Updated(val nextSnapshot: Snapshot) : RuleUpdateResult
    }

    enum class ScopeStatus { SYSTEM_SELECTED, ANDROID_ONLY, SYSTEM_MISSING }

    /** Groups installed packages by UID in a single O(N) pass to populate shared-UID membership. */
    fun buildInstalledApps(raw: List<ScannedApp>): List<InstalledApp> {
        val packagesByUid = raw.groupBy({ it.uid }, { it.packageName })
        return raw.map { info ->
            InstalledApp(
                packageName = info.packageName,
                uid = info.uid,
                label = info.label,
                targetSdk = info.targetSdk,
                enabled = info.enabled,
                system = info.system,
                uidPackages = packagesByUid[info.uid].orEmpty()
            )
        }.sortedWith(compareBy<InstalledApp, String>(String.CASE_INSENSITIVE_ORDER) { it.label }
            .thenBy { it.packageName })
    }

    /** Reconciles persisted rules against the latest installed package inventory. */
    fun reconcileRules(rules: List<Rule>, apps: List<InstalledApp>): RuleReconciliation {
        val byPackage = apps.associateBy { it.packageName }
        val events = mutableListOf<CleanupEvent>()
        val safeRules = rules.mapNotNull { r ->
            val installed = byPackage[r.packageName]
            when {
                installed == null -> {
                    events += CleanupEvent.RemovedUnavailable(r.packageName)
                    null
                }
                installed.uid != r.uid -> {
                    events += CleanupEvent.RemovedUidChanged(r.packageName)
                    null
                }
                !installed.ordinaryUid -> {
                    events += CleanupEvent.RemovedUidInvalid(r.packageName)
                    null
                }
                installed.blockedReason != null && r.enabled -> {
                    events += CleanupEvent.DisabledBlocked(r.packageName, installed.blockedReason!!)
                    r.copy(enabled = false).takeIf { it.customized }
                }
                !r.customized -> null
                else -> r
            }
        }
        return RuleReconciliation(safeRules, events)
    }

    /** Validates and plans a rule edit using live app/source identities. */
    fun planRuleUpdate(
        snapshot: Snapshot,
        packageName: String,
        current: InstalledApp?,
        transform: (Rule) -> Rule,
        loadSource: (String) -> InstalledApp?
    ): RuleUpdateResult {
        if (current == null) return RuleUpdateResult.AppUnavailable
        val old = snapshot.rules.find { it.packageName == packageName && it.uid == current.uid }
            ?: Rule(packageName, current.uid)
        val next = transform(old).copy(packageName = packageName, uid = current.uid)
        if (!current.ordinaryUid || (next.enabled && current.blockedReason != null)) {
            return RuleUpdateResult.SaveBlocked(current.blockedReason ?: BlockReason.NON_ORDINARY_UID)
        }
        if (next.sources.size > PolicySnapshot.MAX_SOURCES) {
            return RuleUpdateResult.SourceLimitExceeded
        }
        val newSources = next.sources - old.sources.toSet()
        if (newSources.any { pkg ->
            val source = loadSource(pkg)
            source == null || !source.ordinaryUid || source.uid == current.uid || source.sharedUid
        }) {
            return RuleUpdateResult.SourceInvalid
        }
        val nextRules = snapshot.rules.filterNot { it.packageName == packageName } +
            if (next.customized) listOf(next) else emptyList()
        return RuleUpdateResult.Updated(snapshot.copy(rules = nextRules))
    }

    fun formatError(error: Throwable, resolveSnapshotError: (SnapshotError) -> String): String = when (error) {
        is SnapshotValidationException -> resolveSnapshotError(error.error)
        else -> error.message ?: error.javaClass.simpleName
    }

    fun classifyScope(selected: Collection<String>): ScopeStatus = when {
        "system" in selected -> ScopeStatus.SYSTEM_SELECTED
        "android" in selected -> ScopeStatus.ANDROID_ONLY
        else -> ScopeStatus.SYSTEM_MISSING
    }

    fun shouldEvictIcon(action: String?, replacing: Boolean): Boolean = when (action) {
        ACTION_PACKAGE_REPLACED, ACTION_PACKAGE_ADDED -> true
        ACTION_PACKAGE_REMOVED -> !replacing
        else -> false
    }
}
