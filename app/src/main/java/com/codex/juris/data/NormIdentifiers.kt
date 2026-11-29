package com.codex.juris.data

import java.util.Locale

/**
 * Normalização de identificadores legislativos.
 *
 * A normalização não altera o texto mostrado ao usuário: esta camada produz
 * apenas uma chave canônica (tipo, número, ano) usada em consultas e junções.
 * Número de lei e número de artigo são domínios distintos — `Art. 5º` nunca
 * vira `Lei 5`.
 */
internal object NormIdentifiers {

    private val generos: List<Pair<Regex, String>> = listOf(
        Regex("""\b(lei\s+complementar|lei\s+org[âa]nica|lei\s+delegada)\b""") to "LEI_COMPLEMENTAR",
        Regex("""\b(emenda\s+constitucional)\b""") to "EMENDA_CONSTITUCIONAL",
        Regex("""\b(medida\s+provis[óo]ria)\b""") to "MEDIDA_PROVISORIA",
        Regex("""\b(decreto[- ]lei|del)\b""") to "DECRETO_LEI",
        Regex("""\b(decreto)\b""") to "DECRETO",
        Regex("""\b(lei)\b""") to "LEI"
    )

    /** Apelidos oficiais/consagrados que identificam a norma sem número. */
    private val conhecidos: List<Pair<String, NormKey>> = listOf(
        "constituição federal" to NormKey("CONSTITUICAO", "1988", "1988"),
        "constituição da república" to NormKey("CONSTITUICAO", "1988", "1988"),
        "constituição de 1988" to NormKey("CONSTITUICAO", "1988", "1988"),
        "cf/88" to NormKey("CONSTITUICAO", "1988", "1988"),
        "código civil" to NormKey("LEI", "10406", "2002"),
        "código penal" to NormKey("DECRETO_LEI", "2848", "1940"),
        "código de processo penal" to NormKey("DECRETO_LEI", "3689", "1941"),
        "código de defesa do consumidor" to NormKey("LEI", "8078", "1990"),
        "cdc" to NormKey("LEI", "8078", "1990"),
        "estatuto da criança e do adolescente" to NormKey("LEI", "8069", "1990"),
        "eca" to NormKey("LEI", "8069", "1990"),
        "código de processo civil" to NormKey("LEI", "13105", "2015"),
        "lei dos crimes hediondos" to NormKey("LEI", "8072", "1990"),
        "lei de combate ao crime organizado" to NormKey("LEI", "12850", "2013"),
        "consolidação das leis do trabalho" to NormKey("DECRETO_LEI", "5452", "1943"),
        "clt" to NormKey("DECRETO_LEI", "5452", "1943")
    )

    /** Normaliza `15.487` → `15487` sem alterar a apresentação original. */
    fun apenasDigitos(texto: String): String = texto.filter { it.isDigit() }

    fun tipoDe(frontmatterType: String): String = when (frontmatterType.lowercase(Locale.ROOT)) {
        "constitution" -> "CONSTITUICAO"
        "complementary_law" -> "LEI_COMPLEMENTAR"
        "decree_law" -> "DECRETO_LEI"
        "delegated_law" -> "LEI_COMPLEMENTAR"
        "provisional_measure" -> "MEDIDA_PROVISORIA"
        "constitutional_amendment" -> "EMENDA_CONSTITUCIONAL"
        "decree" -> "DECRETO"
        else -> "LEI"
    }

    /**
     * Interpreta uma consulta ou uma menção como identificador de norma.
     * Retorna null para consultas que são claramente de dispositivo (`Art. 5º`)
     * ou que não trazem elementos suficientes para identificar uma norma.
     */
    fun parse(input: String): NormKey? {
        val texto = semAcentos(input.trim()).lowercase(Locale.ROOT)
        if (texto.isBlank()) return null

        // Referência de dispositivo não é identificador de norma.
        if (Regex("""^(art(igo)?s?\.|§|paragrafo|inciso|alinea|item)\b""").containsMatchIn(texto)) {
            return null
        }

        conhecidos.firstOrNull { (alias, _) ->
            Regex("""\b${Regex.escape(alias)}\b""").containsMatchIn(texto)
        }?.let { return it.second }

        val genero = generos.firstOrNull { (regex, _) -> regex.containsMatchIn(texto) }
        val numeroMatch = Regex("""(?:n[ºo]?\.?\s*)?(\d{1,3}(?:\.\d{3})+|\d{4,6})(?:\s*[,/]?\s*(?:de\s*)?(\d{4}))?""")
            .find(texto) ?: return null
        val numero = apenasDigitos(numeroMatch.groupValues[1])
        if (numero.length < 2) return null

        val data = Regex("""(\d{1,2})/(\d{1,2})/(\d{4})""").find(texto)
        val ano = numeroMatch.groupValues[2]
            .takeIf { it.length == 4 }
            ?: data?.groupValues?.get(3)
            ?: return null

        val kind = genero?.second ?: "LEI"
        return NormKey(
            kind = kind,
            number = numero,
            year = ano,
            publicationDate = data?.let { "${it.groupValues[1]}/${it.groupValues[2]}/${it.groupValues[3]}" }
                .orEmpty()
        )
    }

    /** Chaves de busca para uma norma já ingested, derivadas de metadados reais. */
    fun chavesDaNorma(norm: Norm): Set<String> {
        val out = linkedSetOf<String>()
        val chave = NormKey(
            kind = tipoDe(norm.type),
            number = apenasDigitos(norm.uid.substringAfterLast(';', "")).ifBlank { "" },
            year = norm.date.take(4)
        )
        if (chave.number.isNotBlank() && chave.year.isNotBlank()) out += chave.canonical
        if (chave.number.isNotBlank()) out += "${chave.kind}|${chave.number}|"
        // O título e a sigla são fontes oficiais: "Código Penal", por exemplo,
        // produz DECRETO_LEI|2848|1940 mesmo quando o frontmatter diz "code".
        listOf(norm.title, norm.shortName, norm.citation).forEach { texto ->
            if (texto.isNotBlank()) parse(texto)?.let { out += it.canonical }
        }
        return out
    }

    fun mesmaNorma(a: NormKey, b: NormKey): Boolean =
        a.kind == b.kind && a.number == b.number && a.year == b.year

    fun semAcentos(texto: String): String {
        val mapa = mapOf(
            'á' to 'a', 'à' to 'a', 'ã' to 'a', 'â' to 'a', 'ä' to 'a',
            'é' to 'e', 'è' to 'e', 'ê' to 'e', 'ë' to 'e',
            'í' to 'i', 'ì' to 'i', 'î' to 'i', 'ï' to 'i',
            'ó' to 'o', 'ò' to 'o', 'õ' to 'o', 'ô' to 'o', 'ö' to 'o',
            'ú' to 'u', 'ù' to 'u', 'û' to 'u', 'ü' to 'u',
            'ç' to 'c', 'ñ' to 'n'
        )
        val sb = StringBuilder(texto.length)
        texto.forEach { sb.append(mapa[it.lowercaseChar()] ?: it) }
        return sb.toString()
    }
}
