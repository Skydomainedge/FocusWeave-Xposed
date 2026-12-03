// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.data

import io.github.skydomainedge.focusweave.policy.PolicySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ModelsTest {

    private fun expectSnapshotError(expected: SnapshotError, block: () -> Unit) {
        try {
            block()
            fail("Expected SnapshotValidationException($expected)")
        } catch (e: SnapshotValidationException) {
            assertEquals(expected, e.error)
            assertEquals(expected.name, e.message)
        }
    }

    @Test
    fun snapshotEncodeDecodeRoundTripPreservesCanonicalState() {
        val disabledDefault = Snapshot()
        val encodedDefault = disabledDefault.encode()
        assertEquals(disabledDefault, Snapshot.decode(encodedDefault))

        val raw = Snapshot(
            revision = 42L,
            enabled = true,
            experimental37 = true,
            rules = listOf(
                Rule(
                    packageName = "com.zeta.player",
                    uid = 10202,
                    enabled = true,
                    ignoreGain = true,
                    ignoreTransient = false,
                    duck = Duck.APP_CALLBACK,
                    polite = false,
                    sources = listOf("com.source.b", "com.source.a")
                ),
                Rule(
                    packageName = "com.alpha.music",
                    uid = 110101, // Secondary user ordinary UID
                    enabled = false,
                    ignoreGain = false,
                    ignoreTransient = true,
                    duck = Duck.IGNORE,
                    polite = true,
                    sources = emptyList()
                )
            )
        )
        val encoded = raw.encode()
        val decoded = Snapshot.decode(encoded)

        val expectedCanonical = raw.copy(
            rules = listOf(
                raw.rules[1],
                raw.rules[0].copy(sources = listOf("com.source.a", "com.source.b"))
            )
        )
        assertEquals(expectedCanonical, decoded)
    }

    @Test
    fun snapshotValidationErrorsCoverAllSixErrorCodes() {
        // 1. RULE_LIMIT: negative revision & > 128 rules
        expectSnapshotError(SnapshotError.RULE_LIMIT) {
            Snapshot(revision = -1L).encode()
        }
        val tooManyRules = (1..(PolicySnapshot.MAX_RULES + 1)).map { i ->
            Rule(packageName = "com.example.app$i", uid = 10000 + i, enabled = true)
        }
        expectSnapshotError(SnapshotError.RULE_LIMIT) {
            Snapshot(revision = 1L, enabled = true, rules = tooManyRules).encode()
        }

        // 2. SOURCE_LIMIT: > 32 sources on a rule
        val tooManySources = (1..(PolicySnapshot.MAX_SOURCES + 1)).map { i -> "com.src.app$i" }
        expectSnapshotError(SnapshotError.SOURCE_LIMIT) {
            Snapshot(
                revision = 1L,
                rules = listOf(Rule("com.example.target", 10101, sources = tooManySources))
            ).encode()
        }

        // 3. DUPLICATE_SOURCES
        expectSnapshotError(SnapshotError.DUPLICATE_SOURCES) {
            Snapshot(
                revision = 1L,
                rules = listOf(Rule("com.example.target", 10101, sources = listOf("com.a.one", "com.a.one")))
            ).encode()
        }

        // 4. JSON_LIMIT: encode & decode length caps
        val longSources = (1..PolicySnapshot.MAX_SOURCES).map { i ->
            "com.longsource.segment.alpha.beta.app$i"
        }
        val bloatedRules = (1..80).map { i ->
            Rule(
                packageName = "com.longtarget.segment.gamma.delta.app$i",
                uid = 10100 + i,
                enabled = true,
                sources = longSources
            )
        }
        expectSnapshotError(SnapshotError.JSON_LIMIT) {
            Snapshot(revision = 1L, enabled = true, rules = bloatedRules).encode()
        }
        expectSnapshotError(SnapshotError.JSON_LIMIT) {
            Snapshot.decode("a".repeat(PolicySnapshot.MAX_JSON_CHARS + 1))
        }

        // 5. STRICT_DECODE_FAILED: invalid syntax, unknown key, invalid schema, invalid UID
        expectSnapshotError(SnapshotError.STRICT_DECODE_FAILED) { Snapshot.decode("{bad") }
        expectSnapshotError(SnapshotError.STRICT_DECODE_FAILED) { Snapshot.decode("") }
        expectSnapshotError(SnapshotError.STRICT_DECODE_FAILED) {
            Snapshot.decode("""{"schema":2,"revision":0,"enabled":false,"experimental37":false,"rules":[]}""")
        }
        expectSnapshotError(SnapshotError.STRICT_DECODE_FAILED) {
            Snapshot.decode("""{"schema":1,"revision":0,"enabled":false,"experimental37":false,"rules":[],"extra":1}""")
        }
        expectSnapshotError(SnapshotError.STRICT_DECODE_FAILED) {
            Snapshot(revision = 1L, rules = listOf(Rule("com.example.sys", uid = 1000, enabled = true))).encode()
        }

        // 6. ROUND_TRIP_MISMATCH: verify structured exception & exhaustive enum cardinality
        val mismatch = SnapshotValidationException(SnapshotError.ROUND_TRIP_MISMATCH)
        assertEquals(SnapshotError.ROUND_TRIP_MISMATCH, mismatch.error)
        assertEquals("ROUND_TRIP_MISMATCH", mismatch.message)
        assertEquals(6, SnapshotError.entries.size)
    }

    @Test
    fun installedAppBlockedReasonFollowsStrictPriorityOrder() {
        // NON_ORDINARY_UID takes priority over SHARED_UID and APP_DISABLED
        val systemSharedDisabled = InstalledApp(
            packageName = "android.uid.system",
            uid = 1000,
            label = "System",
            targetSdk = 36,
            enabled = false,
            system = true,
            uidPackages = listOf("android.uid.system", "com.android.settings")
        )
        assertFalse(systemSharedDisabled.ordinaryUid)
        assertTrue(systemSharedDisabled.sharedUid)
        assertEquals(BlockReason.NON_ORDINARY_UID, systemSharedDisabled.blockedReason)

        // Isolated & SDK sandbox UIDs are non-ordinary
        assertEquals(
            BlockReason.NON_ORDINARY_UID,
            InstalledApp("com.example.iso", 99000, "Iso", 36, true, false, listOf("com.example.iso")).blockedReason
        )
        assertEquals(
            BlockReason.NON_ORDINARY_UID,
            InstalledApp("com.example.sdk", 20001, "Sdk", 36, true, false, listOf("com.example.sdk")).blockedReason
        )
        assertEquals(
            BlockReason.NON_ORDINARY_UID,
            InstalledApp("com.example.neg", -1, "Neg", 36, true, false, listOf("com.example.neg")).blockedReason
        )

        // SHARED_UID takes priority over APP_DISABLED
        val sharedDisabled = InstalledApp(
            packageName = "com.shared.a",
            uid = 10150,
            label = "Shared A",
            targetSdk = 35,
            enabled = false,
            system = false,
            uidPackages = listOf("com.shared.a", "com.shared.b")
        )
        assertTrue(sharedDisabled.ordinaryUid)
        assertTrue(sharedDisabled.sharedUid)
        assertEquals(BlockReason.SHARED_UID, sharedDisabled.blockedReason)

        // APP_DISABLED when ordinary and unshared
        val disabledApp = InstalledApp(
            packageName = "com.example.off",
            uid = 10151,
            label = "Off",
            targetSdk = 35,
            enabled = false,
            system = false,
            uidPackages = listOf("com.example.off")
        )
        assertEquals(BlockReason.APP_DISABLED, disabledApp.blockedReason)

        // Healthy ordinary app (primary & secondary user) has null blockedReason
        val healthyPrimary = InstalledApp(
            packageName = "com.example.ok",
            uid = 10152,
            label = "Ok",
            targetSdk = 36,
            enabled = true,
            system = false,
            uidPackages = listOf("com.example.ok")
        )
        val healthySecondary = healthyPrimary.copy(uid = 110152)
        assertNull(healthyPrimary.blockedReason)
        assertNull(healthySecondary.blockedReason)
    }

    @Test
    fun ruleCustomizedReflectsEveryNonDefaultField() {
        val base = Rule(packageName = "com.example.player", uid = 10101)
        assertFalse(base.customized)
        assertTrue(base.copy(enabled = true).customized)
        assertTrue(base.copy(ignoreGain = true).customized)
        assertTrue(base.copy(ignoreTransient = true).customized)
        assertTrue(base.copy(duck = Duck.IGNORE).customized)
        assertTrue(base.copy(duck = Duck.APP_CALLBACK).customized)
        assertTrue(base.copy(polite = true).customized)
        assertTrue(base.copy(sources = listOf("com.example.src")).customized)
    }
}
