package com.codex.juris.data

import java.util.Locale

/**
 * Extrai a estrutura interna de um artigo (caput, §, incisos, alíneas e itens).
 *
 * A hierarquia faz parte da identidade: o inciso XXXII do art. 5º da CF não é
 * o mesmo dispositivo do inciso XXXII de outro diploma. A função é pura e não
 * depende de Android, o que permite testes de parsing e de colisão.
 */
internal object DeviceParser {

    private val paragraph = Regex(
        """^(\u00a7\s*(\d+)[^\n:]*|parágrafo\s+único)[\.:\s-]*""",
        RegexOption.IGNORE_CASE
    )
    private val inciso = Regex("""\b(?:inciso\s+)?([IVXLCDM]{1,10})\s*[-–]\s+""")
    private val incisoPorExtenso = Regex("""\binciso\s+([IVXLCDM]{1,10})\b""", RegexOption.IGNORE_CASE)
    private val alinea = Regex("""(?:^|[\s(])([a-z])\)\s+""")
    private val item = Regex("""(?:^|[\s(])(\d{1,3})\)\s+""")

    fun normalizeNumber(raw: String): String =
        NormIdentifiers.semAcentos(raw.trim().trimEnd('.', 'º', '°'))
            .uppercase(Locale.ROOT)
            .replace(Regex("""\s+"""), "")

    fun parse(article: Article): List<ParsedDevice> {
        val resultado = ArrayList<ParsedDevice>(8)
        val linhas = article.text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (linhas.isEmpty()) return resultado

        val primeiro = linhas.first()
        val inicioSub = linhas.indexOfFirst { paragraph.containsMatchIn(it) }
        val caputFim = if (inicioSub > 0) inicioSub else linhas.size
        resultado += ParsedDevice(
            kind = DeviceKind.ARTICLE,
            number = normalizeNumber(article.number),
            label = article.label,
            text = linhas.take(caputFim).joinToString(" ").ifBlank { primeiro },
            ord = 0,
            parentNumber = ""
        )

        var paragrafoAtual = ""
        linhas.forEachIndexed { indice, linha ->
            val pm = paragraph.find(linha)
            if (pm != null) {
                paragrafoAtual = if (pm.groupValues[2].isNotBlank()) {
                    normalizeNumber(pm.groupValues[2])
                } else {
                    "UNICO"
                }
                resultado += ParsedDevice(
                    kind = if (paragrafoAtual == "UNICO") DeviceKind.PARAGRAPH_UNIQUE else DeviceKind.PARAGRAPH,
                    number = paragrafoAtual,
                    label = if (paragrafoAtual == "UNICO") "Parágrafo único" else "§ ${pm.groupValues[2]}",
                    text = linha,
                    ord = indice + 1,
                    parentNumber = normalizeNumber(article.number)
                )
            }

            val incisos = inciso.findAll(linha).toList().ifEmpty {
                incisoPorExtenso.findAll(linha).toList()
            }
            incisos.forEach { m ->
                val numero = normalizeNumber(m.groupValues[1])
                resultado += ParsedDevice(
                    kind = DeviceKind.INCISO,
                    number = numero,
                    label = "Inciso $numero",
                    text = trecho(linha, m.range.first),
                    ord = indice + 1,
                    parentNumber = paragrafoAtual.ifBlank { normalizeNumber(article.number) }
                )
            }

            alinea.findAll(linha).forEach { m ->
                val numero = m.groupValues[1].lowercase(Locale.ROOT)
                resultado += ParsedDevice(
                    kind = DeviceKind.ALINEA,
                    number = numero,
                    label = "Alínea $numero",
                    text = trecho(linha, m.range.first),
                    ord = indice + 1,
                    parentNumber = paragrafoAtual.ifBlank { normalizeNumber(article.number) }
                )
            }

            item.findAll(linha).forEach { m ->
                val numero = m.groupValues[1]
                resultado += ParsedDevice(
                    kind = DeviceKind.ITEM,
                    number = numero,
                    label = "Item $numero",
                    text = trecho(linha, m.range.first),
                    ord = indice + 1,
                    parentNumber = paragrafoAtual.ifBlank { normalizeNumber(article.number) }
                )
            }
        }
        return resultado.distinctBy { "${it.kind}|${it.number}|${it.parentNumber}|${it.text}" }
    }

    private fun trecho(linha: String, inicio: Int): String {
        val fim = (inicio + 220).coerceAtMost(linha.length)
        return linha.substring(inicio, fim).trim()
    }

    /** UID determinístico — a mesma referência nunca gera duas identidades. */
    fun uid(articleUid: String, device: ParsedDevice): String = buildString {
        append(articleUid)
        append('#').append(device.kind.name.lowercase(Locale.ROOT))
        append('-').append(device.number)
        if (device.parentNumber.isNotBlank() && device.kind != DeviceKind.ARTICLE) {
            append("-p").append(device.parentNumber)
        }
    }
}
