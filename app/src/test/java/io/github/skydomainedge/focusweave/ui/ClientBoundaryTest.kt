// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import io.github.skydomainedge.focusweave.ui.components.AppIconCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClientBoundaryTest {

    private fun fakeBitmap(tag: Int): ImageBitmap = object : ImageBitmap {
        override val width: Int = tag
        override val height: Int = tag
        override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha: Boolean = true
        override fun readPixels(
            buffer: IntArray,
            startX: Int,
            startY: Int,
            width: Int,
            height: Int,
            bufferOffset: Int,
            stride: Int
        ) = Unit

        override fun prepareToDraw() = Unit
    }

    @Before
    fun setUp() {
        AppIconCache.clearForTest()
    }

    @After
    fun tearDown() {
        AppIconCache.clearForTest()
    }

    @Test
    fun appIconCacheEvictsByExactPackageAndRejectsStaleDecodes() {
        val bmpFoo1 = fakeBitmap(1)
        val bmpFoo2 = fakeBitmap(2)
        val bmpFooBar = fakeBitmap(3)
        val keyFooPrimary = AppIconCache.key("com.foo", 10101)
        val keyFooSecondary = AppIconCache.key("com.foo", 110101)
        val keyFooBar = AppIconCache.key("com.foo.bar", 10102)

        val initialEpoch = AppIconCache.currentEpoch("com.foo")
        assertTrue(AppIconCache.putIfCurrent("com.foo", keyFooPrimary, initialEpoch, bmpFoo1))
        AppIconCache.put(keyFooSecondary, bmpFoo1)
        AppIconCache.put(keyFooBar, bmpFooBar)

        AppIconCache.evictPackage("com.foo")

        assertNull(AppIconCache.get(keyFooPrimary))
        assertNull(AppIconCache.get(keyFooSecondary))
        assertSame(bmpFooBar, AppIconCache.get(keyFooBar))
        assertTrue(AppIconCache.currentEpoch("com.foo") > initialEpoch)

        // Stale IO load captured before eviction must not repopulate cache.
        assertFalse(AppIconCache.putIfCurrent("com.foo", keyFooPrimary, initialEpoch, bmpFoo1))
        assertNull(AppIconCache.get(keyFooPrimary))

        // Fresh load for current epoch succeeds.
        val currentEpoch = AppIconCache.currentEpoch("com.foo")
        assertTrue(AppIconCache.putIfCurrent("com.foo", keyFooPrimary, currentEpoch, bmpFoo2))
        assertSame(bmpFoo2, AppIconCache.get(keyFooPrimary))
    }

    @Test
    fun appIconCacheEnforcesBoundedLruCapacity() {
        for (i in 1..(AppIconCache.MAX_ENTRIES + 20)) {
            AppIconCache.put(AppIconCache.key("com.pkg.$i", 10000 + i), fakeBitmap(i))
        }
        assertEquals(AppIconCache.MAX_ENTRIES, AppIconCache.sizeForTest())
        assertNull(AppIconCache.get(AppIconCache.key("com.pkg.1", 10001)))
        assertNotNull(AppIconCache.get(AppIconCache.key("com.pkg.${AppIconCache.MAX_ENTRIES + 20}", 10000 + AppIconCache.MAX_ENTRIES + 20)))
    }

    @Test
    fun boundedAppMemoryMapEnforcesLruOrderAndSaveCap() {
        val map = createBoundedLruMap<String, Int>(MAX_APP_MEMORIES)
        for (i in 1..MAX_APP_MEMORIES) {
            map["com.app.$i"] = i
        }
        // Touch oldest entry so it becomes most-recently-used.
        assertEquals(1, map["com.app.1"])

        // Insert 10 more entries -> 2..11 should be evicted, while 1 stays.
        for (i in (MAX_APP_MEMORIES + 1)..(MAX_APP_MEMORIES + 10)) {
            map["com.app.$i"] = i
        }
        assertEquals(MAX_APP_MEMORIES, map.size)
        assertTrue("com.app.1" in map)
        for (evicted in 2..11) {
            assertFalse("com.app.$evicted" in map)
        }
        assertTrue("com.app.${MAX_APP_MEMORIES + 10}" in map)

        // capLruEntries also enforces cap on arbitrary maps keeping newest entries.
        val oversized = linkedMapOf<String, Int>()
        for (i in 1..70) oversized["pkg.$i"] = i
        val capped = capLruEntries(oversized, MAX_APP_MEMORIES)
        assertEquals(MAX_APP_MEMORIES, capped.size)
        assertEquals("pkg.23", capped.first().key)
        assertEquals("pkg.70", capped.last().key)
    }
}
