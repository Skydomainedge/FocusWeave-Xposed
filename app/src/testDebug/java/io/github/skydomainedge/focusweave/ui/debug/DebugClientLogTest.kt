// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.debug

import io.github.skydomainedge.focusweave.data.Duck
import io.github.skydomainedge.focusweave.data.Rule
import io.github.skydomainedge.focusweave.data.Snapshot
import io.github.skydomainedge.focusweave.data.UiState
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DebugClientLogTest {

    @Before
    fun setUp() {
        DebugClientLog.clearForTest()
    }

    @After
    fun tearDown() {
        DebugClientLog.clearForTest()
    }

    @Test
    fun clientLogRingBufferCapsAtMaxEventsWithMonotonicSeq() {
        for (i in 1..(DebugClientLog.MAX_EVENTS + 15)) {
            DebugClientLog.record("EVT_$i", "detail=$i")
        }
        val list = DebugClientLog.events.value
        assertEquals(DebugClientLog.MAX_EVENTS, list.size)
        assertEquals(16L, list.first().seq)
        assertEquals((DebugClientLog.MAX_EVENTS + 15).toLong(), list.last().seq)
    }

    @Test
    fun diagnosticJsonContainsSanitizedMetadataWithoutLocalizedProseOrPii() {
        DebugClientLog.record("LOCAL_SAVE", "rev=3 enabled=true rules=1")
        val state = UiState(
            snapshot = Snapshot(
                revision = 3L,
                enabled = true,
                experimental37 = false,
                rules = listOf(
                    Rule(
                        packageName = "com.example.player",
                        uid = 10101,
                        enabled = true,
                        ignoreGain = true,
                        duck = Duck.APP_CALLBACK,
                        sources = listOf("com.example.source")
                    )
                )
            ),
            connected = true,
            api = 102,
            framework = "LSPosed 1.10",
            scope = "system selected",
            sync = "Submitted rev 3",
            syncedRevision = 3L
        )

        val jsonText = DebugClientLog.formatDiagnosticJson(
            state = state,
            sdkInt = 36,
            release = "16",
            abis = listOf("arm64-v8a"),
            versionName = "2.0.0",
            versionCode = 20008,
            recentEvents = DebugClientLog.events.value
        )

        val root = JSONObject(jsonText)
        assertEquals("p0-client-snapshot/v1", root.getString("schema"))
        assertEquals("debug", root.getString("buildType"))
        assertEquals("FocusWeaveP0", root.getString("logcatTag"))
        assertEquals("FW_P0_V1", root.getString("eventPrefix"))
        assertEquals(36, root.getJSONObject("device").getInt("sdk"))
        assertEquals("API35_36_RETAINS_TOP_FGS_ELIGIBILITY", root.getJSONObject("device").getString("route"))
        assertTrue(root.getJSONObject("framework").getBoolean("connected"))
        assertEquals(102, root.getJSONObject("framework").getInt("api"))

        val snap = root.getJSONObject("snapshot")
        assertEquals(3L, snap.getLong("revision"))
        assertEquals(3L, snap.getLong("syncedRevision"))
        assertEquals(1, snap.getInt("activeRules"))
        assertEquals(1, snap.getJSONArray("rules").length())
        assertEquals(1, snap.getJSONArray("rules").getJSONObject(0).getInt("sourceCount"))
        assertEquals(1, root.getJSONArray("clientEvents").length())
        assertFalse(jsonText.contains("Submitted rev 3"))
    }
}
