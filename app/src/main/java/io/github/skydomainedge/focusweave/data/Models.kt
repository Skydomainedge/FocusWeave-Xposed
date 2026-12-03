// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.data

import org.json.JSONArray
import org.json.JSONObject
import io.github.skydomainedge.focusweave.policy.ConfigCodec
import io.github.skydomainedge.focusweave.policy.PolicySnapshot

enum class Duck { SYSTEM, IGNORE, APP_CALLBACK }

enum class BlockReason { NON_ORDINARY_UID, SHARED_UID, APP_DISABLED }

enum class SnapshotError {
    RULE_LIMIT,
    SOURCE_LIMIT,
    DUPLICATE_SOURCES,
    JSON_LIMIT,
    ROUND_TRIP_MISMATCH,
    STRICT_DECODE_FAILED
}

class SnapshotValidationException(val error: SnapshotError) : IllegalArgumentException(error.name)

data class Rule(
    val packageName: String, val uid: Int, val enabled: Boolean = false,
    val ignoreGain: Boolean = false, val ignoreTransient: Boolean = false,
    val duck: Duck = Duck.SYSTEM, val polite: Boolean = false,
    val sources: List<String> = emptyList()
) {
    val customized: Boolean get() = enabled || ignoreGain || ignoreTransient || duck != Duck.SYSTEM || polite || sources.isNotEmpty()
}

data class Snapshot(
    val revision: Long = 0, val enabled: Boolean = false,
    val experimental37: Boolean = false, val rules: List<Rule> = emptyList()
) {
    fun encode(): String {
        if (revision < 0 || rules.size > PolicySnapshot.MAX_RULES) throw SnapshotValidationException(SnapshotError.RULE_LIMIT)
        if (!rules.all { it.sources.size <= PolicySnapshot.MAX_SOURCES }) throw SnapshotValidationException(SnapshotError.SOURCE_LIMIT)
        if (!rules.all { it.sources.distinct().size == it.sources.size }) throw SnapshotValidationException(SnapshotError.DUPLICATE_SOURCES)
        val text = JSONObject().put("schema", 1).put("revision", revision)
            .put("enabled", enabled).put("experimental37", experimental37)
            .put("rules", JSONArray().also { array -> rules.sortedBy { it.packageName }.forEach { r ->
                array.put(JSONObject().put("packageName", r.packageName).put("uid", r.uid)
                    .put("enabled", r.enabled).put("ignoreGain", r.ignoreGain)
                    .put("ignoreTransient", r.ignoreTransient).put("duck", r.duck.name)
                    .put("polite", r.polite).put("sources", JSONArray(r.sources.distinct().sorted())))
            } }).toString()
        if (text.length > PolicySnapshot.MAX_JSON_CHARS) throw SnapshotValidationException(SnapshotError.JSON_LIMIT)
        val decoded = decode(text)
        if (decoded != copy(rules = rules.sortedBy { it.packageName }.map { it.copy(sources = it.sources.distinct().sorted()) })) {
            throw SnapshotValidationException(SnapshotError.ROUND_TRIP_MISMATCH)
        }
        return text
    }

    companion object {
        fun decode(text: String): Snapshot {
            if (text.length > PolicySnapshot.MAX_JSON_CHARS) throw SnapshotValidationException(SnapshotError.JSON_LIMIT)
            val parsed = ConfigCodec.decode(text)
            // Invalid input returns this exact singleton; a valid disabled snapshot is a NEW object.
            if (parsed === PolicySnapshot.DISABLED) throw SnapshotValidationException(SnapshotError.STRICT_DECODE_FAILED)
            return Snapshot(parsed.revision, parsed.enabled, parsed.experimental37, parsed.rules.map { r ->
                Rule(r.packageName, r.uid, r.enabled, r.ignoreGain, r.ignoreTransient,
                    Duck.valueOf(r.duck.name), r.polite, r.sources.toList())
            })
        }
    }
}

data class InstalledApp(
    val packageName: String, val uid: Int, val label: String, val targetSdk: Int,
    val enabled: Boolean, val system: Boolean, val uidPackages: List<String>
) {
    val sharedUid: Boolean get() = uidPackages.size > 1
    val ordinaryUid: Boolean get() = PolicySnapshot.validUid(uid)
    val blockedReason: BlockReason? get() = when {
        !ordinaryUid -> BlockReason.NON_ORDINARY_UID
        sharedUid -> BlockReason.SHARED_UID
        !enabled -> BlockReason.APP_DISABLED
        else -> null
    }
}

data class UiState(
    val snapshot: Snapshot = Snapshot(), val apps: List<InstalledApp> = emptyList(),
    val loading: Boolean = true, val scanError: String? = null,
    val localError: String? = null, val notices: List<String> = emptyList(),
    val connected: Boolean = false, val api: Int? = null,
    val framework: String = "", val scope: String = "",
    val sync: String = "", val syncedRevision: Long? = null
)
