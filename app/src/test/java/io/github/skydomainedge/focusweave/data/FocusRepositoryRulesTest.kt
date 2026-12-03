// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.data

import io.github.skydomainedge.focusweave.policy.PolicySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusRepositoryRulesTest {

    private fun app(
        pkg: String,
        uid: Int,
        label: String = pkg,
        enabled: Boolean = true,
        system: Boolean = false,
        uidPackages: List<String> = listOf(pkg)
    ) = InstalledApp(pkg, uid, label, 36, enabled, system, uidPackages)

    @Test
    fun formatErrorMapsAllSnapshotErrorsAndFallsBackSafely() {
        val mappedRes = SnapshotError.entries.map { FocusRepository.snapshotErrorRes(it) }
        assertEquals(SnapshotError.entries.size, mappedRes.toSet().size)
        assertTrue(mappedRes.all { it != 0 })

        for (err in SnapshotError.entries) {
            val formatted = RepositoryRules.formatError(SnapshotValidationException(err)) { "res:${it.name}" }
            assertEquals("res:${err.name}", formatted)
        }
        assertEquals(
            "custom boom",
            RepositoryRules.formatError(IllegalStateException("custom boom")) { it.name }
        )
        assertEquals(
            "IllegalStateException",
            RepositoryRules.formatError(IllegalStateException()) { it.name }
        )
    }

    @Test
    fun planRuleUpdateRejectsUnavailableBlockedOverLimitAndInvalidSources() {
        val target = app("com.example.player", 10101)
        val sameUidPeer = app("com.example.sameuid", 10101, uidPackages = listOf("com.example.player", "com.example.sameuid"))
        val sharedSrc = app("com.shared.src", 10200, uidPackages = listOf("com.shared.src", "com.shared.other"))
        val sysSrc = app("com.android.sys", 1000, system = true)
        val validSources = (1..33).associate { i ->
            "com.src.app$i" to app("com.src.app$i", 10300 + i)
        }
        val inventory = mapOf(
            target.packageName to target,
            sameUidPeer.packageName to sameUidPeer,
            sharedSrc.packageName to sharedSrc,
            sysSrc.packageName to sysSrc
        ) + validSources

        // Unavailable target
        assertEquals(
            RepositoryRules.RuleUpdateResult.AppUnavailable,
            RepositoryRules.planRuleUpdate(Snapshot(), target.packageName, null, { it.copy(enabled = true) }, inventory::get)
        )

        // Blocked targets: non-ordinary UID cannot even edit disabled fields
        val sysTarget = app("com.android.sys", 1000, system = true)
        assertEquals(
            RepositoryRules.RuleUpdateResult.SaveBlocked(BlockReason.NON_ORDINARY_UID),
            RepositoryRules.planRuleUpdate(Snapshot(), sysTarget.packageName, sysTarget, { it.copy(ignoreGain = true) }, inventory::get)
        )

        // Shared-UID target cannot be enabled, but disabled customization is permitted
        val sharedTarget = app("com.shared.a", 10200, uidPackages = listOf("com.shared.a", "com.shared.b"))
        assertEquals(
            RepositoryRules.RuleUpdateResult.SaveBlocked(BlockReason.SHARED_UID),
            RepositoryRules.planRuleUpdate(Snapshot(), sharedTarget.packageName, sharedTarget, { it.copy(enabled = true) }, inventory::get)
        )
        val sharedDisabledEdit = RepositoryRules.planRuleUpdate(
            Snapshot(), sharedTarget.packageName, sharedTarget, { it.copy(ignoreGain = true) }, inventory::get
        )
        assertTrue(sharedDisabledEdit is RepositoryRules.RuleUpdateResult.Updated)

        // Disabled target cannot be enabled
        val disabledTarget = app("com.disabled.app", 10205, enabled = false)
        assertEquals(
            RepositoryRules.RuleUpdateResult.SaveBlocked(BlockReason.APP_DISABLED),
            RepositoryRules.planRuleUpdate(Snapshot(), disabledTarget.packageName, disabledTarget, { it.copy(enabled = true) }, inventory::get)
        )

        // > 32 sources rejected; exactly 32 valid sources accepted
        val thirtyThree = (1..(PolicySnapshot.MAX_SOURCES + 1)).map { "com.src.app$it" }
        assertEquals(
            RepositoryRules.RuleUpdateResult.SourceLimitExceeded,
            RepositoryRules.planRuleUpdate(Snapshot(), target.packageName, target, { it.copy(sources = thirtyThree) }, inventory::get)
        )
        val thirtyTwo = (1..PolicySnapshot.MAX_SOURCES).map { "com.src.app$it" }
        val ok32 = RepositoryRules.planRuleUpdate(Snapshot(), target.packageName, target, { it.copy(sources = thirtyTwo) }, inventory::get)
        assertTrue(ok32 is RepositoryRules.RuleUpdateResult.Updated)
        assertEquals(32, (ok32 as RepositoryRules.RuleUpdateResult.Updated).nextSnapshot.rules.single().sources.size)

        // Shared UID, same UID, system UID, and missing sources all rejected on addition
        for (badSource in listOf(sharedSrc.packageName, sameUidPeer.packageName, target.packageName, sysSrc.packageName, "com.missing.app")) {
            assertEquals(
                "Expected SourceInvalid for $badSource",
                RepositoryRules.RuleUpdateResult.SourceInvalid,
                RepositoryRules.planRuleUpdate(Snapshot(), target.packageName, target, { it.copy(sources = listOf(badSource)) }, inventory::get)
            )
        }

        // Pre-existing unavailable/shared saved sources remain removable and do not block unrelated edits
        val existingRule = Rule(
            packageName = target.packageName,
            uid = target.uid,
            enabled = true,
            sources = listOf("com.gone.legacy", sharedSrc.packageName, "com.src.app1")
        )
        val snapshotWithLegacy = Snapshot(revision = 5, rules = listOf(existingRule))
        val removedLegacy = RepositoryRules.planRuleUpdate(
            snapshotWithLegacy,
            target.packageName,
            target,
            { it.copy(sources = it.sources - "com.gone.legacy", ignoreGain = true) },
            inventory::get
        )
        assertTrue(removedLegacy is RepositoryRules.RuleUpdateResult.Updated)
        val updatedRule = (removedLegacy as RepositoryRules.RuleUpdateResult.Updated).nextSnapshot.rules.single()
        assertEquals(listOf(sharedSrc.packageName, "com.src.app1"), updatedRule.sources)
        assertTrue(updatedRule.ignoreGain)

        // Reverting rule back to default drops it from snapshot.rules
        val uncustomized = RepositoryRules.planRuleUpdate(
            snapshotWithLegacy,
            target.packageName,
            target,
            { Rule(it.packageName, it.uid) },
            inventory::get
        )
        assertTrue(uncustomized is RepositoryRules.RuleUpdateResult.Updated)
        assertTrue((uncustomized as RepositoryRules.RuleUpdateResult.Updated).nextSnapshot.rules.isEmpty())
    }

    @Test
    fun buildInstalledAppsGroupsSharedUidsInSinglePassAndSortsDeterministically() {
        val raw = listOf(
            RepositoryRules.ScannedApp("com.zeta.one", 10100, "zeta", 36, true, false),
            RepositoryRules.ScannedApp("com.shared.b", 10200, "Beta", 35, true, false),
            RepositoryRules.ScannedApp("com.shared.a", 10200, "beta", 35, true, false),
            RepositoryRules.ScannedApp("com.alpha.one", 10101, "Alpha", 36, true, false)
        )
        val apps = RepositoryRules.buildInstalledApps(raw)
        assertEquals(
            listOf("com.alpha.one", "com.shared.a", "com.shared.b", "com.zeta.one"),
            apps.map { it.packageName }
        )
        val byPkg = apps.associateBy { it.packageName }
        assertFalse(byPkg.getValue("com.alpha.one").sharedUid)
        assertEquals(listOf("com.alpha.one"), byPkg.getValue("com.alpha.one").uidPackages)
        assertTrue(byPkg.getValue("com.shared.a").sharedUid)
        assertTrue(byPkg.getValue("com.shared.b").sharedUid)
        assertEquals(setOf("com.shared.a", "com.shared.b"), byPkg.getValue("com.shared.a").uidPackages.toSet())
    }

    @Test
    fun reconcileRulesCleansUninstalledUidChangedInvalidAndDisablesBlocked() {
        val apps = listOf(
            app("com.reinstalled.app", 10999),
            app("com.became.system", 1000, system = true),
            app("com.became.shared.keep", 10200, uidPackages = listOf("com.became.shared.keep", "com.became.shared.peer")),
            app("com.became.disabled.drop", 10201, enabled = false),
            app("com.healthy.app", 10202)
        )
        val rules = listOf(
            Rule("com.uninstalled.app", 10101, enabled = true),
            Rule("com.reinstalled.app", 10102, enabled = true),
            Rule("com.became.system", 1000, enabled = true),
            Rule("com.became.shared.keep", 10200, enabled = true, ignoreGain = true),
            Rule("com.became.disabled.drop", 10201, enabled = true), // enabled is only customization -> dropped
            Rule("com.healthy.app", 10202, enabled = false), // uncustomized -> silently dropped
            Rule("com.healthy.app", 10202, enabled = true, ignoreTransient = true)
        )

        val result = RepositoryRules.reconcileRules(rules, apps)
        assertEquals(
            listOf(
                Rule("com.became.shared.keep", 10200, enabled = false, ignoreGain = true),
                Rule("com.healthy.app", 10202, enabled = true, ignoreTransient = true)
            ),
            result.safeRules
        )
        assertEquals(
            listOf(
                RepositoryRules.CleanupEvent.RemovedUnavailable("com.uninstalled.app"),
                RepositoryRules.CleanupEvent.RemovedUidChanged("com.reinstalled.app"),
                RepositoryRules.CleanupEvent.RemovedUidInvalid("com.became.system"),
                RepositoryRules.CleanupEvent.DisabledBlocked("com.became.shared.keep", BlockReason.SHARED_UID),
                RepositoryRules.CleanupEvent.DisabledBlocked("com.became.disabled.drop", BlockReason.APP_DISABLED)
            ),
            result.events
        )
    }

    @Test
    fun scopeClassificationAndIconEvictionTriggerRules() {
        assertEquals(RepositoryRules.ScopeStatus.SYSTEM_SELECTED, RepositoryRules.classifyScope(listOf("system")))
        assertEquals(RepositoryRules.ScopeStatus.SYSTEM_SELECTED, RepositoryRules.classifyScope(listOf("android", "system")))
        assertEquals(RepositoryRules.ScopeStatus.ANDROID_ONLY, RepositoryRules.classifyScope(listOf("android")))
        assertEquals(RepositoryRules.ScopeStatus.SYSTEM_MISSING, RepositoryRules.classifyScope(emptyList()))
        assertEquals(RepositoryRules.ScopeStatus.SYSTEM_MISSING, RepositoryRules.classifyScope(listOf("com.other")))

        assertTrue(RepositoryRules.shouldEvictIcon(RepositoryRules.ACTION_PACKAGE_REPLACED, replacing = true))
        assertTrue(RepositoryRules.shouldEvictIcon(RepositoryRules.ACTION_PACKAGE_ADDED, replacing = false))
        assertTrue(RepositoryRules.shouldEvictIcon(RepositoryRules.ACTION_PACKAGE_REMOVED, replacing = false))
        assertFalse(RepositoryRules.shouldEvictIcon(RepositoryRules.ACTION_PACKAGE_REMOVED, replacing = true))
        assertFalse(RepositoryRules.shouldEvictIcon("android.intent.action.LOCALE_CHANGED", replacing = false))
        assertFalse(RepositoryRules.shouldEvictIcon(null, replacing = false))
    }
}
