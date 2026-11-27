package com.codex.juris.ui

import com.codex.juris.data.LawVersion
import com.codex.juris.data.VersionKind

enum class DiffKind { SAME, ADDED, REMOVED }

data class DiffToken(val text: String, val kind: DiffKind)

/**
 * Resultado do diff. [tokens] mantém a API antiga (lista simples); [limited]
 * avisa quando o texto excedeu o orçamento e apenas prefixo/sufixo comuns
 * foram comparados — o meio é mostrado como bloco alterado, nunca como
 * "tudo substituído" silencioso.
 */
data class DiffResult(val tokens: List<DiffToken>, val limited: Boolean)

/** Orçamento de segurança: acima disso o diff entra em modo limitado. */
const val MAX_DIFF_TOKENS: Int = 200_000

/**
 * Palavra com o espaço que a antecede (inclusive quebras de linha) ou um bloco
 * só de espaços. Concatenar todos os tokens reproduz o texto original byte a
 * byte: pontuação, numeração e parágrafos não são normalizados.
 */
private val TOKEN_REGEX = Regex("""\s*\S+|\s+""")

private fun tokenize(text: String): List<String> =
    TOKEN_REGEX.findAll(text).map { it.value }.toList()

/** API existente: continua devolvendo `List<DiffToken>`. */
fun diffWords(oldText: String, newText: String): List<DiffToken> =
    diffWordsResult(oldText, newText).tokens

/** API com sinalizador de truncamento para a UI avisar o usuário. */
fun diffWordsResult(oldText: String, newText: String): DiffResult {
    val a = tokenize(oldText)
    val b = tokenize(newText)
    if (a.isEmpty() && b.isEmpty()) return DiffResult(emptyList(), false)
    if (a.size.toLong() + b.size.toLong() > MAX_DIFF_TOKENS.toLong()) {
        return limitedDiff(a, b)
    }
    return DiffResult(myersDiff(a, b), false)
}

private fun limitedDiff(a: List<String>, b: List<String>): DiffResult {
    val budget = MAX_DIFF_TOKENS / 3
    val shortest = minOf(a.size, b.size)
    var prefix = 0
    while (prefix < shortest && prefix < budget && a[prefix] == b[prefix]) prefix++
    var suffix = 0
    while (
        prefix + suffix < shortest && suffix < budget &&
        a[a.lastIndex - suffix] == b[b.lastIndex - suffix]
    ) suffix++

    val out = ArrayList<DiffToken>(4)
    appendMerged(out, a.subList(0, prefix).joinToString(""), DiffKind.SAME)
    appendMerged(
        out,
        a.subList(prefix, a.size - suffix).joinToString(""),
        DiffKind.REMOVED
    )
    appendMerged(
        out,
        b.subList(prefix, b.size - suffix).joinToString(""),
        DiffKind.ADDED
    )
    appendMerged(out, b.subList(b.size - suffix, b.size).joinToString(""), DiffKind.SAME)
    return DiffResult(out, true)
}

private fun appendMerged(out: MutableList<DiffToken>, text: String, kind: DiffKind) {
    if (text.isEmpty()) return
    val last = out.lastOrNull()
    if (last?.kind == kind) {
        out[out.lastIndex] = last.copy(text = last.text + text)
    } else {
        out.add(DiffToken(text, kind))
    }
}

private interface DiffTask

private data class DiffRange(
    val aLo: Int, val aHi: Int, val bLo: Int, val bHi: Int
) : DiffTask

private data class DiffEmit(val text: String, val kind: DiffKind) : DiffTask

/**
 * Myers em espaço linear (divide-and-conquer com "middle snake").
 * Custo O((N+M)*D) no pior caso, sem matriz N*M.
 */
private fun myersDiff(a: List<String>, b: List<String>): List<DiffToken> {
    val out = ArrayList<DiffToken>()
    val stack = ArrayDeque<DiffTask>()
    stack.addLast(DiffRange(0, a.size, 0, b.size))

    while (stack.isNotEmpty()) {
        when (val task = stack.removeLast()) {
            is DiffEmit -> appendMerged(out, task.text, task.kind)
            is DiffRange -> {
                var alo = task.aLo
                var ahi = task.aHi
                var blo = task.bLo
                var bhi = task.bHi

                // Prefixo e sufixo comuns são "snakes" triviais: saem da fila
                // antes de qualquer edição e reduzem muito o D real.
                while (alo < ahi && blo < bhi && a[alo] == b[blo]) {
                    alo++
                    blo++
                }
                while (alo < ahi && blo < bhi && a[ahi - 1] == b[bhi - 1]) {
                    ahi--
                    bhi--
                }
                appendMerged(
                    out,
                    a.subList(task.aLo, alo).joinToString(""),
                    DiffKind.SAME
                )
                val tail = b.subList(bhi, task.bHi).joinToString("")

                when {
                    alo == ahi && blo == bhi -> {
                        appendMerged(out, tail, DiffKind.SAME)
                    }

                    alo == ahi -> {
                        appendMerged(out, b.subList(blo, bhi).joinToString(""), DiffKind.ADDED)
                        appendMerged(out, tail, DiffKind.SAME)
                    }

                    blo == bhi -> {
                        appendMerged(out, a.subList(alo, ahi).joinToString(""), DiffKind.REMOVED)
                        appendMerged(out, tail, DiffKind.SAME)
                    }

                    else -> {
                        // O ponto de divisão retornado é o mesmo do Myers clássico:
                        // recursamos nas duas metades; a snake comum reaparece
                        // como prefixo/sufixo e não é emitida duas vezes.
                        val (xSplit, ySplit) = middleSnake(a, b, alo, ahi, blo, bhi)
                        val noProgress = xSplit <= alo && ySplit <= blo ||
                            xSplit >= ahi && ySplit >= bhi
                        if (xSplit < alo || ySplit < blo || xSplit > ahi || ySplit > bhi || noProgress) {
                            appendMerged(
                                out,
                                a.subList(alo, ahi).joinToString(""),
                                DiffKind.REMOVED
                            )
                            appendMerged(
                                out,
                                b.subList(blo, bhi).joinToString(""),
                                DiffKind.ADDED
                            )
                            appendMerged(out, tail, DiffKind.SAME)
                            continue
                        }
                        // LIFO: prefixo da faixa, sufixo da faixa, sufixo comum.
                        if (tail.isNotEmpty()) stack.addLast(DiffEmit(tail, DiffKind.SAME))
                        stack.addLast(DiffRange(xSplit, ahi, ySplit, bhi))
                        stack.addLast(DiffRange(alo, xSplit, blo, ySplit))
                    }
                }
            }
        }
    }
    return out
}

/**
 * Myers em espaço linear: busca frente/costas e devolve o ponto de divisão
 * (coordenadas relativas à faixa) onde o caminho ótimo pode ser cortado.
 * Implementação inspirada em diff-match-patch (bisect), com a mesma lógica de
 * limites de diagonal para não avançar além da faixa.
 */
private fun middleSnake(
    a: List<String>, b: List<String>,
    aLo: Int, aHi: Int, bLo: Int, bHi: Int
): Pair<Int, Int> {
    val n = aHi - aLo
    val m = bHi - bLo
    val delta = n - m
    val odd = delta % 2 != 0
    val maxD = (n + m + 1) / 2
    val size = 2 * maxD + 2
    val offset = maxD
    val negative = Int.MIN_VALUE / 4
    val vf = IntArray(size) { negative }
    val vb = IntArray(size) { negative }
    vf[offset + 1] = 0
    vb[offset + 1] = 0
    var k1Start = 0
    var k1End = 0
    var k2Start = 0
    var k2End = 0

    for (d in 0 until maxD) {
        var k1 = -d + k1Start
        while (k1 <= d - k1End) {
            val idx = offset + k1
            var x = if (k1 == -d || (k1 != d && vf[idx - 1] < vf[idx + 1])) {
                vf[idx + 1]
            } else {
                vf[idx - 1] + 1
            }
            var y = x - k1
            while (x < n && y < m && a[aLo + x] == b[bLo + y]) {
                x++
                y++
            }
            vf[idx] = x
            if (x > n) {
                k1End += 2
            } else if (y > m) {
                k1Start += 2
            } else if (odd) {
                val k2Offset = offset + delta - k1
                if (k2Offset in 0 until size && vb[k2Offset] != negative &&
                    x + vb[k2Offset] >= n
                ) {
                    return x to y
                }
            }
            k1 += 2
        }

        var k2 = -d + k2Start
        while (k2 <= d - k2End) {
            val idx = offset + k2
            var u = if (k2 == -d || (k2 != d && vb[idx - 1] < vb[idx + 1])) {
                vb[idx + 1]
            } else {
                vb[idx - 1] + 1
            }
            var v = u - k2
            while (u < n && v < m && a[aHi - u - 1] == b[bHi - v - 1]) {
                u++
                v++
            }
            vb[idx] = u
            if (u > n) {
                k2End += 2
            } else if (v > m) {
                k2Start += 2
            } else if (!odd) {
                val kf = delta - k2
                val kfOffset = offset + kf
                if (kfOffset in 0 until size && vf[kfOffset] != negative &&
                    vf[kfOffset] + u >= n
                ) {
                    val forwardX = vf[kfOffset]
                    return forwardX to (forwardX - kf)
                }
            }
            k2 += 2
        }
    }
    return -1 to -1
}

/**
 * Sempre (mais antiga, mais nova). Para uma versão intermediária isso é
 * (anterior, selecionada) — nunca (próxima, selecionada).
 */
fun chronologicalPair(
    history: List<LawVersion>,
    selectedIndex: Int
): Pair<LawVersion?, LawVersion?> {
    if (history.isEmpty() || selectedIndex !in history.indices) return null to null
    return history.getOrNull(selectedIndex - 1) to history[selectedIndex]
}

private fun fieldValue(value: Any?, name: String): Any? {
    if (value == null) return null
    val cls = value.javaClass
    val capital = name.replaceFirstChar { if (it.isLowerCase()) it.uppercaseChar() else it }
    for (method in listOf("get$capital", "is$capital", name)) {
        runCatching { cls.getMethod(method).invoke(value) }.getOrNull()?.let { return it }
    }
    var current: Class<*>? = cls
    while (current != null) {
        val declaring = current
        runCatching {
            declaring.getDeclaredField(name).apply { isAccessible = true }.get(value)
        }.getOrNull()?.let { return it }
        current = declaring.superclass
    }
    return null
}

private fun stringValue(value: Any?, name: String): String? =
    fieldValue(value, name)?.toString()?.trim()?.takeIf { it.isNotBlank() }

private fun normalizedStatus(value: Any?): String? = when (value) {
    is Boolean -> if (value) "confirmada" else "não confirmada"
    is Enum<*> -> value.name
    is String -> value.trim().takeIf { it.isNotBlank() }
    is Number -> if (value.toInt() != 0) "confirmada" else "não confirmada"
    else -> null
}

private fun isNegativeStatus(status: String?): Boolean {
    if (status.isNullOrBlank()) return false
    val s = status.lowercase()
    return listOf(
        "unconfirmed", "not confirmed", "unverified", "inferred", "inferid",
        "estimad", "provis", "approx", "tentativ", "missing", "unknown",
        "nao confirmad", "não confirmad", "sem texto", "indireto", "indireta"
    ).any { s.contains(it) }
}

private fun isPositiveStatus(status: String?): Boolean {
    if (status.isNullOrBlank()) return false
    val s = status.lowercase()
    return listOf(
        "confirmed", "confirmad", "verified", "verificad", "oficial",
        "official", "high", "alta", "integral"
    ).any { s.contains(it) }
}

/** Texto recuperado e confirmado (não inferido) é pré-requisito para comparar. */
fun hasConfirmedText(version: LawVersion?): Boolean {
    if (version == null || version.text.isNullOrBlank()) return false

    // Quando o modelo 1.6 está presente, sua própria regra é a autoritativa.
    (fieldValue(version, "hasConfirmedText") as? Boolean)?.let { return it }

    val verification = fieldValue(version, "verification")
    val statuses = listOf(
        normalizedStatus(fieldValue(version, "recoveryStatus")),
        normalizedStatus(fieldValue(version, "confidence")),
        normalizedStatus(fieldValue(verification, "text")),
        normalizedStatus(stringValue(version, "verificationText"))
    )
    if (statuses.any { isNegativeStatus(it) }) return false
    if (statuses.any { isPositiveStatus(it) }) return true

    val source = listOf(
        stringValue(version, "source"),
        stringValue(version, "evidenceUrl"),
        stringValue(version, "verificationSource"),
        stringValue(verification, "source")
    ).firstOrNull { !it.isNullOrBlank() }
    if (!source.isNullOrBlank()) return true

    return version.kind == VersionKind.CURRENT && version.effectiveTo == null
}

/** Nunca compara redação compilada atual com histórico não confirmado. */
fun canCompareVersions(older: LawVersion?, newer: LawVersion?): Boolean =
    hasConfirmedText(older) && hasConfirmedText(newer)
