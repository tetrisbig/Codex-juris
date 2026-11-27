package com.codex.juris.ui

import com.codex.juris.data.Article
import com.codex.juris.data.Norm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BR = Locale("pt", "BR")

fun formatDateTime(timestamp: Long): String =
    SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", BR).format(Date(timestamp))

fun formatIsoDate(iso: String): String {
    if (iso.length < 10) return iso
    val parts = iso.take(10).split('-')
    if (parts.size != 3) return iso
    return "${parts[2]}/${parts[1]}/${parts[0]}"
}

fun abntCitation(norm: Norm, article: Article, accessedAt: Long = System.currentTimeMillis()): String {
    val accessed = SimpleDateFormat("dd/MM/yyyy", BR).format(Date(accessedAt))
    val title = norm.title.trim().trimEnd('.')
    val citation = norm.citation.trim().trimEnd('.')
    return "BRASIL. $title. $citation. ${article.label}. Texto compilado. " +
        "Disponível em: ${norm.source}. Acesso em: $accessed."
}

fun normalizeArticleNumber(input: String): String =
    input.trim()
        .replace(Regex("""(?i)^arts?\.?\s*"""), "")
        .replace("º", "")
        .replace("°", "")
        .trim()
        .trimEnd('.')
        .trim()
