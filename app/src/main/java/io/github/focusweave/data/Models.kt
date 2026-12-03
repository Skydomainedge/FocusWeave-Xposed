package io.github.focusweave.data

import android.graphics.drawable.Drawable
import org.json.JSONArray
import org.json.JSONObject
import io.github.focusweave.policy.ConfigCodec
import io.github.focusweave.policy.PolicySnapshot

enum class Duck { SYSTEM, IGNORE, APP_CALLBACK }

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
        require(revision >= 0 && rules.size <= PolicySnapshot.MAX_RULES) { "配置超限：最多 128 条规则，revision 不可为负" }
        require(rules.all { it.sources.size <= PolicySnapshot.MAX_SOURCES }) { "来源超限：每条规则最多 32 个来源" }
        require(rules.all { it.sources.distinct().size == it.sources.size }) { "来源不可重复" }
        val text = JSONObject().put("schema", 1).put("revision", revision)
        .put("enabled", enabled).put("experimental37", experimental37)
        .put("rules", JSONArray().also { array -> rules.sortedBy { it.packageName }.forEach { r ->
            array.put(JSONObject().put("packageName", r.packageName).put("uid", r.uid)
                .put("enabled", r.enabled).put("ignoreGain", r.ignoreGain)
                .put("ignoreTransient", r.ignoreTransient).put("duck", r.duck.name)
                .put("polite", r.polite).put("sources", JSONArray(r.sources.distinct().sorted())))
        } }).toString()
        require(text.length <= PolicySnapshot.MAX_JSON_CHARS) { "JSON 超限：最多 65536 字符" }
        val decoded = decode(text)
        require(decoded == copy(rules = rules.sortedBy { it.packageName }.map { it.copy(sources = it.sources.distinct().sorted()) })) { "共享后端校验不一致" }
        return text
    }

    companion object {
        fun decode(text: String): Snapshot {
            require(text.length <= PolicySnapshot.MAX_JSON_CHARS) { "JSON 超限：最多 65536 字符" }
            val parsed = ConfigCodec.decode(text)
            // Invalid input returns this exact singleton; a valid disabled snapshot is a NEW object.
            require(parsed !== PolicySnapshot.DISABLED) { "配置未通过共享后端严格校验（schema / 类型 / UID / 数量 / JSON 语法）" }
            return Snapshot(parsed.revision, parsed.enabled, parsed.experimental37, parsed.rules.map { r ->
                Rule(r.packageName, r.uid, r.enabled, r.ignoreGain, r.ignoreTransient,
                    Duck.valueOf(r.duck.name), r.polite, r.sources.toList())
            })
        }
    }
}

data class InstalledApp(
    val packageName: String, val uid: Int, val label: String, val targetSdk: Int,
    val enabled: Boolean, val system: Boolean, val uidPackages: List<String>, val icon: Drawable?
) {
    val sharedUid: Boolean get() = uidPackages.size > 1
    val ordinaryUid: Boolean get() = PolicySnapshot.validUid(uid)
    val blockedReason: String? get() = when {
        !ordinaryUid -> "系统 / 非普通应用 UID：仅 appId 10000–19999 可配置"
        sharedUid -> "共享 UID 无法独立控制，拒绝启用"
        !enabled -> "应用已停用，不可启用规则"
        else -> null
    }
}

data class UiState(
    val snapshot: Snapshot = Snapshot(), val apps: List<InstalledApp> = emptyList(),
    val loading: Boolean = true, val scanError: String? = null,
    val localError: String? = null, val notices: List<String> = emptyList(),
    val connected: Boolean = false, val api: Int? = null,
    val framework: String = "未连接", val scope: String = "未知",
    val sync: String = "未同步：等待框架连接", val syncedRevision: Long? = null
)
