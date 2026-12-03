// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Bounded in-memory LRU cache for decoded application icons.
 *
 * Supports package-level eviction (independent of UID) with monotonic per-package epochs so
 * in-place upgrades keeping the same UID immediately invalidate and reload visible avatars.
 */
object AppIconCache {
    internal const val MAX_ENTRIES = 96
    private const val MAX_EPOCH_TRACKING = 256

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_ENTRIES
    }
    private val epochs = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_EPOCH_TRACKING
    }
    private var nextEpoch = 0L
    private val epochSnapshot = MutableStateFlow<Map<String, Long>>(emptyMap())

    fun key(packageName: String, uid: Int): String = "$packageName:$uid"

    fun currentEpoch(packageName: String): Long = synchronized(lock) { epochs[packageName] ?: 0L }

    fun epochFor(packageName: String): Flow<Long> =
        epochSnapshot.map { it[packageName] ?: 0L }.distinctUntilChanged()

    fun get(key: String): ImageBitmap? = synchronized(lock) { cache[key] }

    fun put(key: String, bitmap: ImageBitmap) {
        synchronized(lock) { cache[key] = bitmap }
    }

    /** Inserts [bitmap] only if [packageName] has not been evicted since [expectedEpoch]. */
    fun putIfCurrent(packageName: String, key: String, expectedEpoch: Long, bitmap: ImageBitmap): Boolean =
        synchronized(lock) {
            if ((epochs[packageName] ?: 0L) != expectedEpoch) return false
            cache[key] = bitmap
            true
        }

    /** Evicts all cached icons for [packageName] across any UID and advances its epoch. */
    fun evictPackage(packageName: String) {
        if (packageName.isBlank()) return
        val prefix = "$packageName:"
        val snapshot: Map<String, Long>
        synchronized(lock) {
            val iterator = cache.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().key.startsWith(prefix)) iterator.remove()
            }
            nextEpoch += 1L
            epochs[packageName] = nextEpoch
            snapshot = LinkedHashMap(epochs)
        }
        epochSnapshot.value = snapshot
    }

    internal fun sizeForTest(): Int = synchronized(lock) { cache.size }

    internal fun clearForTest() {
        synchronized(lock) {
            cache.clear()
            epochs.clear()
            nextEpoch = 0L
        }
        epochSnapshot.value = emptyMap()
    }
}
