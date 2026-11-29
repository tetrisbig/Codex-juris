package com.codex.juris.data

import java.util.Locale

/**
 * Parser de remissões jurídicas.
 *
 * Não é uma regex única: há um lexer com classes gramaticais e uma máquina de
 * estados que agrupa referências compartilhadas, qualificadores e o diploma
 * citado no fim do período. O diploma é propagado para trás dentro do mesmo
 * grupo e para frente entre grupos ("suas Disposições Transitórias").
 *
 * Referência sem diploma explícito fica com `normHint` vazia — a resolução
 * decide depois se há contexto suficiente. Nunca é atribuída ao diploma de
 * origem por proximidade.
 */
internal object RemissaoParser {

    private enum class K {
        ARTICULO, ARTICULO_PLURAL, PARAGRAFO, INCISO_MARK, ALINEA_MARK, ITEM_MARK,
        NUM, ROMANO, LETRA, CONJUNCAO, SEPARADOR, PREPOSICAO, NORMA, LEI_NUMERADA,
        TRANSITORIAS, INTERVALO, OUTRO
    }

    private data class Tok(val k: K, val text: String, val start: Int, val end: Int)

    private class Ref {
        var articleNumber: String = ""
        var paragraph: String = ""
        var inciso: String = ""
        var alinea: String = ""
        var item: String = ""
        var start: Int = 0
        var end: Int = 0
        var isRange: Boolean = false
        var rangeEnd: String = ""
        var normHint: String = ""
        var divisionHint: String = ""
        var possessive: Boolean = false
        var sameNorm: Boolean = false
        var method: String = "GRAMATICA"

        fun build(text: String) = ReferenceCandidate(
            raw = text.substring(start.coerceAtLeast(0), end.coerceAtMost(text.length)).trim(),
            start = start, end = end,
            articleNumber = articleNumber, paragraph = paragraph, inciso = inciso,
            alinea = alinea, item = item, isRange = isRange, rangeEnd = rangeEnd,
            normHint = normHint, divisionHint = divisionHint, possessive = possessive,
            sameNorm = sameNorm, method = method
        )
    }

    private val reArtigo = Regex("""(?i)\barts?\.""")
    private val reArtigoPalavra = Regex("""(?i)\bartigos?\b""")
    private val reParagrafo = Regex("""(?i)(\u00a7\s*\d*[º°.]?|parágrafo\s+único)\b""")
    private val reIncisoMark = Regex("""(?i)\bincisos?\b""")
    private val reAlineaMark = Regex("""(?i)\bal[íi]neas?\b""")
    private val reItemMark = Regex("""(?i)\bitem(?:s)?\b""")
    private val reNum = Regex("""(\d[\d.]*[º°]?(?:-[A-Za-z])?)""")
    private val reRomano = Regex("""([IVXLCDM]{1,10})(?=\b|[,\s-])""")
    private val reLetra = Regex("""([a-zA-Z])(?=\)|[,\s])""")
    private val reConj = Regex("""(?i)(e|ou)\b""")
    private val reSep = Regex("""[,;:]""")
    private val rePrep = Regex("""(?i)(da|do|das|dos|de|desta|deste|nesta|neste|suas|seus|respectivo)\b""")
    private val reLeiNumerada = Regex(
        """(?i)(lei(?:\s+complementar)?|decreto[- ]lei|decreto|medida\s+provisoria|emenda\s+constitucional)\s*(?:n[ºo]?\.?\s*)?\d[\d.]*(?:\s*[,/]\s*(?:de\s*)?\d{4})?"""
    )
    private val reTransitorias = Regex("""(?i)(disposicoes\s+transitorias|adct)\b""")
    private val reIntervalo = Regex("""(?i)(a|ao|ate)\b""")

    private val aliasNorm: List<Pair<String, String>> = listOf(
        "código de defesa do consumidor" to "Código de Defesa do Consumidor",
        "estatuto da criança e do adolescente" to "Estatuto da Criança e do Adolescente",
        "constituição da república" to "Constituição Federal",
        "constituição federal" to "Constituição Federal",
        "constituição de 1988" to "Constituição Federal",
        "código de processo penal" to "Código de Processo Penal",
        "código de processo civil" to "Código de Processo Civil",
        "lei dos crimes hediondos" to "Lei dos Crimes Hediondos",
        "cf/88" to "Constituição Federal",
        "código penal" to "Código Penal",
        "código civil" to "Código Civil",
        "cdc" to "Código de Defesa do Consumidor",
        "eca" to "Estatuto da Criança e do Adolescente",
        "cpp" to "Código de Processo Penal",
        "cp" to "Código Penal"
    ).map { (nome, valor) -> NormIdentifiers.semAcentos(nome) to valor }
        .sortedByDescending { it.first.length }

    /** Analisa um texto e devolve as referências, com o texto original intacto. */
    fun parse(textoOriginal: String): List<ReferenceCandidate> {
        val texto = NormIdentifiers.semAcentos(textoOriginal)
        val tokens = lex(texto)
        val referencias = ArrayList<ReferenceCandidate>()
        val grupo = ArrayList<Ref>()
        var normaGrupo = ""
        var divisaoGrupo = ""
        var ultimaNorma = ""
        var ultima: Ref? = null
        var inicioGrupo = 0
        var esperaArtigo = false
        var compartilhado = false
        var esperaInciso = false
        var esperaAlinea = false
        var esperaItem = false
        var esperaParagrafo = false
        var esperaIntervalo = false

        fun encerrarGrupo() {
            if (grupo.isEmpty()) return
            grupo.forEach { ref ->
                var norma = ref.normHint.ifBlank { normaGrupo }
                val divisao = ref.divisionHint.ifBlank { divisaoGrupo }
                if (norma.isBlank() && divisao == "ADCT") norma = "Constituição Federal"
                referencias += ref.apply {
                    normHint = norma
                    divisionHint = divisao
                }.build(textoOriginal)
            }
            if (normaGrupo.isNotBlank()) ultimaNorma = normaGrupo
            grupo.clear()
            normaGrupo = ""
            divisaoGrupo = ""
            ultima = null
            esperaIntervalo = false
            esperaParagrafo = false
        }

        tokens.forEachIndexed { indice, tok ->
            when (tok.k) {
                K.ARTICULO, K.ARTICULO_PLURAL -> {
                    encerrarGrupo()
                    compartilhado = tok.k == K.ARTICULO_PLURAL ||
                        tok.text.replace(".", "").equals("arts", true)
                    esperaArtigo = true
                    inicioGrupo = tok.start
                    ultima = null
                    esperaIntervalo = false
                }

                K.NUM -> when {
                    esperaIntervalo && ultima != null -> {
                        ultima!!.isRange = true
                        ultima!!.rangeEnd = DeviceParser.normalizeNumber(tok.text)
                        ultima!!.end = tok.end
                        esperaIntervalo = false
                    }
                    esperaArtigo || compartilhado -> {
                        val ref = Ref().apply {
                            articleNumber = DeviceParser.normalizeNumber(tok.text)
                            start = inicioGrupo
                            end = tok.end
                            method = if (compartilhado) "GRAMATICA_COMPARTILHADA" else "GRAMATICA_ARTIGO"
                        }
                        grupo += ref
                        ultima = ref
                        esperaArtigo = false
                    }
                    esperaInciso && ultima != null -> {
                        ultima!!.inciso = DeviceParser.normalizeNumber(tok.text)
                        ultima!!.end = tok.end
                        esperaInciso = false
                    }
                    esperaItem && ultima != null -> {
                        ultima!!.item = tok.text.trim('.', ',')
                        ultima!!.end = tok.end
                        esperaItem = false
                    }
                    esperaParagrafo && ultima != null -> {
                        ultima!!.paragraph = DeviceParser.normalizeNumber(tok.text)
                        ultima!!.end = tok.end
                        esperaParagrafo = false
                    }
                }

                K.ROMANO -> if (esperaInciso && ultima != null) {
                    ultima!!.inciso = DeviceParser.normalizeNumber(tok.text)
                    ultima!!.end = tok.end
                    esperaInciso = false
                }

                K.LETRA -> if (esperaAlinea && ultima != null) {
                    ultima!!.alinea = tok.text.lowercase(Locale.ROOT)
                    ultima!!.end = tok.end
                    esperaAlinea = false
                }

                K.PARAGRAFO -> {
                    if (grupo.isEmpty()) {
                        val ref = Ref().apply { start = tok.start; end = tok.end }
                        grupo += ref
                        ultima = ref
                    }
                    // O número do § vem dentro do próprio token ("§ 1º").
                    val numero = Regex("""(\d+)""").find(tok.text)?.groupValues?.get(1)
                    when {
                        numero != null -> {
                            ultima?.paragraph = DeviceParser.normalizeNumber(numero)
                            esperaParagrafo = false
                        }
                        tok.text.contains("unico", true) -> {
                            ultima?.paragraph = "UNICO"
                            esperaParagrafo = false
                        }
                        else -> esperaParagrafo = true
                    }
                    ultima?.end = tok.end
                }

                K.INCISO_MARK -> esperaInciso = true
                K.ALINEA_MARK -> esperaAlinea = true
                K.ITEM_MARK -> esperaItem = true

                K.PREPOSICAO -> when {
                    tok.text in setOf("suas", "seus") -> ultima?.possessive = true
                    tok.text in setOf("desta", "deste", "nesta", "neste", "respectivo") -> {
                        ultima?.sameNorm = true
                    }
                }

                K.NORMA, K.LEI_NUMERADA -> {
                    normaGrupo = tok.text
                    grupo.forEach { it.end = tok.end }
                    if (tok.text == "Lei dos Crimes Hediondos") {
                        normaGrupo = "Lei nº 8.072, de 1990"
                    }
                }

                K.TRANSITORIAS -> {
                    divisaoGrupo = "ADCT"
                    grupo.forEach { it.end = tok.end }
                    if (normaGrupo.isBlank() && ultimaNorma.isNotBlank()) {
                        normaGrupo = ultimaNorma
                    }
                }

                K.CONJUNCAO -> {
                    val proximo = tokens.getOrNull(indice + 1)
                    if (proximo?.k == K.ARTICULO || proximo?.k == K.ARTICULO_PLURAL) {
                        encerrarGrupo()
                    }
                }

                // "a" é preposição comum em prosa: só é intervalo dentro de um
                // grupo de referência já iniciado.
                K.INTERVALO -> if (grupo.isNotEmpty() && ultima != null) esperaIntervalo = true
                K.SEPARADOR, K.OUTRO -> Unit
            }
        }
        encerrarGrupo()
        return referencias
    }

    private fun lex(texto: String): List<Tok> {
        val tokens = ArrayList<Tok>()
        var i = 0
        while (i < texto.length) {
            if (texto[i].isWhitespace()) { i++; continue }

            val lei = match(reLeiNumerada, texto, i)
            if (lei != null) {
                tokens += Tok(K.LEI_NUMERADA, lei.value.trim(), i, lei.range.last + 1)
                i = lei.range.last + 1
                continue
            }
            val trans = match(reTransitorias, texto, i)
            if (trans != null) {
                tokens += Tok(K.TRANSITORIAS, "Disposições Transitórias", i, trans.range.last + 1)
                i = trans.range.last + 1
                continue
            }
            val alias = aliasNorm.firstOrNull { (nome, _) ->
                texto.startsWith(nome, i, ignoreCase = true) && limite(texto, i + nome.length)
            }
            if (alias != null) {
                tokens += Tok(K.NORMA, alias.second, i, i + alias.first.length)
                i += alias.first.length
                continue
            }
            val artigo = match(reArtigo, texto, i)
            if (artigo != null) {
                tokens += Tok(K.ARTICULO, artigo.value, i, artigo.range.last + 1)
                i = artigo.range.last + 1
                continue
            }
            val artigoPalavra = match(reArtigoPalavra, texto, i)
            if (artigoPalavra != null) {
                tokens += Tok(
                    if (artigoPalavra.value.endsWith("s")) K.ARTICULO_PLURAL else K.ARTICULO,
                    artigoPalavra.value, i, artigoPalavra.range.last + 1
                )
                i = artigoPalavra.range.last + 1
                continue
            }
            val par = match(reParagrafo, texto, i)
            if (par != null) {
                val inicio = par.range.first + par.groupValues[1].length
                tokens += Tok(K.PARAGRAFO, par.value, inicio, par.range.last + 1)
                i = par.range.last + 1
                continue
            }
            val markInciso = match(reIncisoMark, texto, i)
            if (markInciso != null) {
                tokens += Tok(K.INCISO_MARK, markInciso.value, i, markInciso.range.last + 1)
                i = markInciso.range.last + 1
                continue
            }
            val markAlinea = match(reAlineaMark, texto, i)
            if (markAlinea != null) {
                tokens += Tok(K.ALINEA_MARK, markAlinea.value, i, markAlinea.range.last + 1)
                i = markAlinea.range.last + 1
                continue
            }
            val markItem = match(reItemMark, texto, i)
            if (markItem != null) {
                tokens += Tok(K.ITEM_MARK, markItem.value, i, markItem.range.last + 1)
                i = markItem.range.last + 1
                continue
            }
            val numero = match(reNum, texto, i)
            if (numero != null) {
                tokens += Tok(K.NUM, numero.value, i, numero.range.last + 1)
                i = numero.range.last + 1
                continue
            }
            val conj = match(reConj, texto, i)
            if (conj != null) {
                tokens += Tok(K.CONJUNCAO, conj.value, i, conj.range.last + 1)
                i = conj.range.last + 1
                continue
            }
            val sep = match(reSep, texto, i)
            if (sep != null) {
                tokens += Tok(K.SEPARADOR, sep.value, i, sep.range.last + 1)
                i = sep.range.last + 1
                continue
            }
            val prep = match(rePrep, texto, i)
            if (prep != null) {
                tokens += Tok(K.PREPOSICAO, prep.value, i, prep.range.last + 1)
                i = prep.range.last + 1
                continue
            }
            val intervalo = match(reIntervalo, texto, i)
            if (intervalo != null) {
                tokens += Tok(K.INTERVALO, intervalo.value, i, intervalo.range.last + 1)
                i = intervalo.range.last + 1
                continue
            }
            // Romano/letra só são interpretados após o marcador correspondente,
            // evitando confundir letras de palavras comuns com alíneas.
            val romano = match(reRomano, texto, i)
            if (romano != null && tokens.lastOrNull()?.k == K.INCISO_MARK) {
                tokens += Tok(K.ROMANO, romano.value, i, romano.range.last + 1)
                i = romano.range.last + 1
                continue
            }
            val letra = match(reLetra, texto, i)
            if (letra != null && tokens.lastOrNull()?.k == K.ALINEA_MARK) {
                tokens += Tok(K.LETRA, letra.value, i, letra.range.last + 1)
                i = letra.range.last + 1
                continue
            }
            tokens += Tok(K.OUTRO, texto[i].toString(), i, i + 1)
            i++
        }
        return tokens
    }

    internal fun tokenDebug(textoOriginal: String): List<String> =
        lex(NormIdentifiers.semAcentos(textoOriginal)).map { "${it.k}:${it.text}" }

    private fun match(regex: Regex, texto: String, pos: Int): MatchResult? {
        val m = regex.find(texto, pos) ?: return null
        return if (m.range.first == pos) m else null
    }

    private fun limite(texto: String, pos: Int): Boolean =
        pos >= texto.length || !texto[pos].isLetterOrDigit()
}
