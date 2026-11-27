package com.codex.juris.data

import java.util.Locale

/**
 * Traduz a consulta digitada para a sintaxe do FTS4.
 *
 * - `E` / `OU` / `NÃO` (e AND/OR/NOT) viram operadores;
 * - `"..."` preserva a expressão exata;
 * - termos soltos usam prefixo (`*`) para achar radicais: `usucapi` → `usucapi*`;
 * - acentos e pontuação são removidos, como o tokenizer `unicode61` espera.
 */
internal object FtsQuery {

    fun build(input: String, exact: Boolean): String? {
        if (exact) {
            val clean = sanitize(input)
            return if (clean.isBlank()) null else "\"$clean\""
        }

        val sb = StringBuilder()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c == '"' -> {
                    val end = input.indexOf('"', i + 1)
                    val phrase = if (end > i) input.substring(i + 1, end) else input.substring(i + 1)
                    val clean = sanitize(phrase)
                    if (clean.isNotBlank()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append('"').append(clean).append('"')
                    }
                    i = if (end > i) end + 1 else input.length
                }

                c.isWhitespace() -> i++

                else -> {
                    var j = i
                    while (j < input.length && !input[j].isWhitespace() && input[j] != '"') j++
                    val token = input.substring(i, j)
                    i = j
                    val op = when (token.uppercase(Locale.ROOT)) {
                        "E", "AND", "&&" -> "AND"
                        "OU", "OR", "||" -> "OR"
                        "NAO", "NÃO", "NOT", "!" -> "NOT"
                        else -> null
                    }
                    if (op != null) {
                        if (sb.isNotEmpty() && !sb.endsWith(" ")) sb.append(' ')
                        sb.append(op).append(' ')
                    } else {
                        val clean = sanitize(token)
                        if (clean.isNotBlank()) {
                            if (sb.isNotEmpty() && !sb.endsWith(" ")) sb.append(' ')
                            sb.append(clean).append('*')
                        }
                    }
                }
            }
        }

        var out = sb.toString().trim().replace(Regex("""\s+"""), " ")
        out = out.replace(Regex("""^(?:(?:AND|OR|NOT)\s+)+"""), "")
        out = out.replace(Regex("""(?:\s+(?:AND|OR|NOT))+$"""), "")
        return out.trim().ifBlank { null }
    }

    private fun sanitize(text: String): String =
        text.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
