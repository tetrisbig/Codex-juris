package com.codex.juris.data

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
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

    fun pushHistory(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        history = (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) })
    }
}
