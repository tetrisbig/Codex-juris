package com.codex.juris.data

/**
 * Parser da base LawCodex/br: Markdown com frontmatter YAML.
 *
 * Dois formatos de artigo aparecem no repositório:
 *  - inline, usado nos códigos: `**Art. 1.228.** Texto...`
 *  - como heading, usado na Constituição: `###### Art. 5º` seguido dos parágrafos
 *
 * As divisões (Parte, Livro, Título, Capítulo, Seção) são headings comuns; a
 * hierarquia é dada pelo nível do heading, que varia de norma para norma.
 */
object LawParser {

    private val boldLine = Regex("""^\*\*\s*(Art\.[^*]*)\*\*\s*(.*)$""")
    private val articleLabel = Regex(
        """^Art\.\s*(\d[\d.]*[º°]?(?:-[A-Z])?\.?)"""
    )
    private val headingArticle = Regex(
        """^Art\.\s*\d[\d.]*[º°]?(?:-[A-Z])?\.?$"""
    )
    private val divisionHeading = Regex(
        """^(PARTE|LIVRO|T[ÍI]TULO|CAP[ÍI]TULO|SE[ÇC][ÃA]O|SUBSE[ÇC][ÃA]O|ADCT|ATO DAS DISPOSI[ÇC][ÕO]ES|DISPOSI[ÇC][ÕO]ES|ANEXO|PRE[ÂA]MBULO)\b.*""",
        RegexOption.IGNORE_CASE
    )

    private val shortNames = mapOf(
        "constituicao-1988.md" to "CF/88",
        "codigo-civil-lei-10406-2002.md" to "CC",
        "codigo-de-processo-civil-lei-13105-2015.md" to "CPC",
        "codigo-de-processo-civil-lei-5869-1973.md" to "CPC/73",
        "codigo-penal-del-2848-1940.md" to "CP",
        "codigo-de-defesa-do-consumidor-lei-8078-1990.md" to "CDC",
        "consolidacao-das-leis-do-trabalho-clt-del-5452-1943.md" to "CLT",
        "codigo-tributario-nacional-lei-5172-1966.md" to "CTN",
        "estatuto-da-crianca-e-do-adolescente-lei-8069-1990.md" to "ECA",
        "codigo-de-processo-penal-del-3689-1941.md" to "CPP",
        "codigo-eleitoral-lei-4737-1965.md" to "CE",
        "codigo-de-transito-brasileiro-lei-9503-1997.md" to "CTB",
        "codigo-florestal-lei-12651-2012.md" to "CFlo",
        "codigo-comercial-lei-556-1850.md" to "CCom",
        "del-4657-1942.md" to "LINDB",
        "lei-13709-2018.md" to "LGPD",
        "lei-8429-1992.md" to "LIA",
        "lei-14133-2021.md" to "NLL",
        "lei-7210-1984.md" to "LEP",
        "lei-10741-2003.md" to "EPI",
        "lei-11340-2006.md" to "LMP",
        "lei-12527-2011.md" to "LAI",
        "lei-9099-1995.md" to "LJE",
        "lei-11343-2006.md" to "LD"
    )

    fun parse(fileName: String, raw: String): ParsedNorm {
        val meta = LinkedHashMap<String, String>()
        var body = raw

        if (raw.startsWith("---")) {
            val end = raw.indexOf("\n---", 3)
            if (end > 0) {
                raw.substring(3, end).lineSequence().forEach { line ->
                    val i = line.indexOf(':')
                    if (i > 0) {
                        val key = line.substring(0, i).trim()
                        var value = line.substring(i + 1).trim()
                        if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                            value = value.substring(1, value.length - 1)
                        }
                        meta[key] = value
                    }
                }
                body = raw.substring(end + 4)
            }
        }

        val uid = meta["identifier"].orEmpty().ifBlank { "urn:lex:br:file:$fileName" }
        val title = meta["title"].orEmpty().ifBlank { fileName.removeSuffix(".md") }
        val type = meta["type"].orEmpty().ifBlank { "act" }
        val date = meta["date"].orEmpty()
        val status = meta["status"].orEmpty().ifBlank { "in_force" }

        val articles = ArrayList<ParsedArticle>(2048)
        val usedUids = HashSet<String>()
        val stack = ArrayList<Pair<Int, String>>()

        var current: Acc? = null
        var ord = 0

        fun path(): String = stack.joinToString(" › ") { it.second }

        fun flush() {
            val acc = current ?: return
            current = null
            val text = acc.lines.joinToString("\n").trim()
            if (text.isEmpty()) return
            var articleUid = "$uid#art-${acc.number}"
            if (!usedUids.add(articleUid)) {
                articleUid = "$uid#art-${acc.number}-${acc.ord}"
                usedUids.add(articleUid)
            }
            articles.add(
                ParsedArticle(
                    uid = articleUid,
                    label = acc.label,
                    number = acc.number,
                    ord = acc.ord,
                    divisionPath = acc.divisionPath,
                    text = text,
                    searchText = normalizeForSearch("${acc.label} $text")
                )
            )
        }

        body.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (line.startsWith("#")) {
                val level = line.takeWhile { it == '#' }.length
                val heading = line.drop(level).trim()
                if (heading.isEmpty()) return@forEach

                // A Constituição e parte dos códigos usam artigos como heading.
                // O negrito do Planalto às vezes "vaza" para o heading: `###### Art. 27. O`.
                val labelMatch = articleLabel.find(heading)
                if (labelMatch != null && headingArticle.matches(heading)) {
                    flush()
                    ord += 1
                    val label = heading.trimEnd('.')
                    current = Acc(label, numberFrom(label), ord, path())
                } else if (labelMatch != null && labelMatch.range.first == 0) {
                    flush()
                    ord += 1
                    val rawLabel = labelMatch.value.trim()
                    val label = rawLabel.trimEnd('.')
                    val leftover = heading.removePrefix(rawLabel).trim()
                    current = Acc(
                        label = label,
                        number = numberFrom(label),
                        ord = ord,
                        divisionPath = path(),
                        prefix = leftover.ifBlank { null }
                    )
                } else if (divisionHeading.matches(heading)) {
                    flush()
                    while (stack.isNotEmpty() && stack.last().first >= level) stack.removeAt(stack.lastIndex)
                    stack.add(level to heading)
                }
                return@forEach
            }

            val inline = boldLine.find(line)
            if (inline != null) {
                // Alguns artigos vêm com o negrito "vazando": **Art. 2.039. O** regime...
                val inner = inline.groupValues[1].trim()
                val labelMatch = articleLabel.find(inner)
                if (labelMatch != null) {
                    flush()
                    ord += 1
                    val rawLabel = labelMatch.value.trim()
                    val label = rawLabel.trimEnd('.')
                    val leftover = inner.removePrefix(rawLabel).trim()
                    current = Acc(
                        label = label,
                        number = numberFrom(label),
                        ord = ord,
                        divisionPath = path(),
                        prefix = leftover.ifBlank { null }
                    )
                    val rest = inline.groupValues[2].trim()
                    if (rest.isNotEmpty()) current?.addLine(rest)
                    return@forEach
                }
            }

            current?.addLine(line)
        }
        flush()

        val citation = buildCitation(meta, uid, type, date)
        val shortName = shortNames[fileName] ?: deriveShortName(meta, title)

        return ParsedNorm(
            uid = uid,
            title = title,
            shortName = shortName,
            type = type,
            date = date,
            status = status,
            ementa = meta["ementa"].orEmpty(),
            source = meta["source"].orEmpty(),
            citation = citation,
            retrieved = meta["retrieved"].orEmpty(),
            fileName = fileName,
            articles = articles
        )
    }

    private class Acc(
        val label: String,
        val number: String,
        val ord: Int,
        val divisionPath: String,
        var prefix: String? = null
    ) {
        val lines = ArrayList<String>(16)

        /** Junta o resto de frase que vazou no rótulo com a primeira linha real. */
        fun addLine(line: String) {
            val pre = prefix
            if (pre.isNullOrBlank()) {
                lines.add(line)
            } else {
                prefix = null
                lines.add("$pre $line")
            }
        }
    }

    private fun numberFrom(label: String): String =
        label.removePrefix("Art.").trim()
            .trimEnd('.')
            .replace("º", "")
            .replace("°", "")
            .trim()

    private fun normalizeForSearch(text: String): String =
        text.replace("**", "")
            .replace("*", "")
            .replace("__", "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun buildCitation(
        meta: Map<String, String>,
        uid: String,
        type: String,
        date: String
    ): String {
        meta["act"]?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        val title = meta["title"].orEmpty()
        if (Regex("""^Lei\b""", RegexOption.IGNORE_CASE).containsMatchIn(title)) return title

        val parts = uid.split(':', ';')
        val number = parts.lastOrNull()?.takeIf { it.all(Char::isDigit) }
        val kind = when (type) {
            "constitution" -> return "Constituição Federal de 1988"
            "constitutional_amendment" -> "Emenda Constitucional"
            "complementary_law" -> "Lei Complementar"
            "decree_law" -> "Decreto-Lei"
            "delegated_law" -> "Lei Delegada"
            "provisional_measure" -> "Medida Provisória"
            else -> "Lei"
        }
        if (number != null) {
            val year = date.take(4)
            return "$kind nº ${formatNumber(number)}${if (year.isNotBlank()) "/$year" else ""}"
        }
        return title
    }

    private fun formatNumber(raw: String): String {
        if (raw.length <= 3) return raw
        val sb = StringBuilder()
        raw.reversed().forEachIndexed { i, c ->
            if (i > 0 && i % 3 == 0) sb.append('.')
            sb.append(c)
        }
        return sb.reverse().toString()
    }

    private fun deriveShortName(meta: Map<String, String>, title: String): String {
        if (title.contains("Constituição", ignoreCase = true)) return "CF/88"
        val initials = title.split(' ')
            .filter { it.isNotBlank() && it.first().isUpperCase() }
            .take(4)
            .map { it.first() }
            .joinToString("")
        return initials.ifBlank { "LEI" }
    }
}
