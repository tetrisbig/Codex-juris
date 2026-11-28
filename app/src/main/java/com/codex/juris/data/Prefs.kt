package com.codex.juris.data

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    companion object {
        /** C-03: host público decidido pelo dono; o app não inventa endpoint. */
        const val UPDATE_BASE_URL_PADRAO = "https://tetrisbig.github.io/Codex-juris/"
    }

    private val sp: SharedPreferences =
        context.getSharedPreferences("codex_juris", Context.MODE_PRIVATE)

    var fontSize: Int
        get() = sp.getInt("font_size", 17).coerceIn(15, 23)
        set(value) = sp.edit().putInt("font_size", value.coerceIn(15, 23)).apply()

    var serif: Boolean
        get() = sp.getBoolean("serif", true)
        set(value) = sp.edit().putBoolean("serif", value).apply()

    var history: List<String>
        get() = sp.getString("history", "").orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        set(value) = sp.edit().putString("history", value.take(12).joinToString("\n")).apply()

    /** G3: canal padrão é o Pages do dono; vazio força modo 100% offline. */
    var updateBaseUrl: String
        get() = sp.getString("update_base_url", UPDATE_BASE_URL_PADRAO).orEmpty()
        set(value) = sp.edit().putString("update_base_url", value.trim()).apply()

    var dataVersion: String
        get() = sp.getString("data_version", "").orEmpty()
        set(value) = sp.edit().putString("data_version", value).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(value) = sp.edit().putLong("last_update_check", value).apply()

    var lastUpdateResult: String
        get() = sp.getString("last_update_result", "").orEmpty()
        set(value) = sp.edit().putString("last_update_result", value).apply()

    /** F1: última data de andamento vista por processo (aviso local best-effort). */
    var jurisSeen: String
        get() = sp.getString("juris_seen", "").orEmpty()
        set(value) = sp.edit().putString("juris_seen", value).apply()

    fun pushHistory(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        history = (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) })
    }
}
