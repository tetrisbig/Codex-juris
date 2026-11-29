package com.codex.juris.data

import java.util.Locale

/**
 * Resolução contextual e validação de remissões.
 *
 * Entradas são apenas catálogo local (normas/artigos/dispositivos já ingested).
 * Nenhuma inferência por similaridade e nenhuma associação automática ao
 * diploma de origem. Quando faltam elementos, o resultado é PENDENTE com
 * justificativa — nunca um destino inventado.
 */
internal class RemissaoResolver(
    normas: List<Norm>,
    artigos: List<Article>,
    private val dispositivos: List<DeviceIdentity> = emptyList(),
    private val assetVersion: String = ""
) {
    private val normasPorId = normas.associateBy { it.uid }
    private val chaves = HashMap<String, MutableSet<String>>()
    private val alcunhas = HashMap<String, String>()
    private val artigosPorNormaNumero = HashMap<Pair<String, String>, MutableList<Article>>()
    private val divisoesAdct = HashSet<String>()

    init {
        normas.forEach { norma ->
            val uidNorma = norma.uid
            NormIdentifiers.chavesDaNorma(norma).forEach { chave ->
                chaves.getOrPut(chave) { LinkedHashSet() } += uidNorma
            }
            listOf(norma.shortName, norma.title).forEach { nome ->
                if (nome.isNotBlank()) {
                    alcunhas[chaveAlias(nome)] = uidNorma
                }
            }
            if (norma.type.equals("constitution", true) ||
                norma.title.contains("Constituição", true)
            ) {
                alcunhas[chaveAlias("Constituição Federal")] = uidNorma
                alcunhas[chaveAlias("Constituição da República")] = uidNorma
            }
        }
        artigos.forEach { artigo ->
            artigosPorNormaNumero.getOrPut(artigo.normUid to DeviceParser.normalizeNumber(artigo.number)) {
                ArrayList()
            } += artigo
            if (ehAdct(artigo)) divisoesAdct += artigo.normUid
        }
    }

    fun resolver(
        normaOrigemUid: String,
        artigoOrigemUid: String,
        texto: String
    ): List<RemissionRecord> {
        val candidatos = RemissaoParser.parse(texto)
        val origem = normasPorId[normaOrigemUid]
        return candidatos.map { candidato ->
            val (normaDestinoUid, method) = resolverNorma(candidato, origem)
            val destino = resolverDispositivo(candidato, normaDestinoUid)
            val qualificador = qualificador(candidato)
            val (status, confianca, nota) = when {
                normaDestinoUid == null -> Triple(
                    RemissionStatus.PENDENTE, "BAIXA",
                    "Diploma de destino não identificado com segurança; sem atribuição automática."
                )
                destino == null -> Triple(
                    RemissionStatus.PENDENTE, "MEDIA",
                    "Diploma identificado, mas o dispositivo citado não foi localizado no catálogo local."
                )
                !qualificadorValido(destino, candidato) -> Triple(
                    RemissionStatus.PENDENTE, "MEDIA",
                    "Artigo existe, mas §/inciso/alínea citado não foi confirmado no texto do dispositivo."
                )
                else -> Triple(
                    RemissionStatus.CONFIRMADA, "ALTA",
                    "Diploma e dispositivo confirmados no catálogo local ($method)."
                )
            }

            val id = LegalHash.sha256(
                listOf(
                    normaOrigemUid, artigoOrigemUid, candidato.raw,
                    normaDestinoUid.orEmpty(), destino?.uid.orEmpty(), qualificador
                ).joinToString("\u001f")
            )
            RemissionRecord(
                id = id,
                sourceNormUid = normaOrigemUid,
                sourceDeviceUid = artigoOrigemUid,
                targetNormUid = normaDestinoUid,
                targetDeviceUid = destino?.uid,
                targetDivisionUid = destino?.let { LegalHash.divisaoUid(it.normUid, it.divisionPath) },
                deviceKind = DeviceKind.ARTICLE.name,
                qualifier = qualificador,
                rawText = candidato.raw,
                matchedText = destino?.label.orEmpty(),
                classification = classificacao(candidato, normaDestinoUid, origem),
                status = status,
                confidence = confianca,
                method = candidato.method + if (method.isNotBlank()) "+$method" else "",
                source = "assets/laws (texto compilado)",
                evidenceUrl = destino?.let { normasPorId[it.normUid]?.source }.orEmpty(),
                assetVersion = assetVersion,
                contentSha256 = LegalHash.sha256(candidato.raw),
                // Confirmação automática não é validação humana: o campo fica
                // vazio e a rastreabilidade fica em method/confidence/source.
                validatedAt = "",
                note = nota
            )
        }
    }

    private fun resolverNorma(
        candidato: ReferenceCandidate,
        origem: Norm?
    ): Pair<String?, String> {
        if (candidato.sameNorm && origem != null) return origem.uid to "DIPLOMA_PROPRIO"

        val hint = candidato.normHint
        if (hint.isNotBlank()) {
            val chave = NormIdentifiers.parse(hint)
            if (chave != null) {
                val encontradas = chaves[chave.canonical].orEmpty()
                if (encontradas.size == 1) return encontradas.first() to "IDENTIFICADOR_OFICIAL"
                if (encontradas.size > 1) return null to "AMBIGUO"
            }
            alcunhas[chaveAlias(hint)]?.let { return it to "ALCUNHA" }
            // "Lei nº X" fora do catálogo: norma citada, mas sem dados locais.
            if (chave != null) return null to "NORMA_CITADA_FORA_DO_CATALOGO"
        }

        if (candidato.divisionHint == "ADCT") {
            val constitucional = divisoesAdct.firstOrNull()
                ?: chaves["CONSTITUICAO|1988|1988"]?.firstOrNull()
            if (constitucional != null) return constitucional to "DIVISAO_ADCT"
        }
        return null to "SEM_DIPLOMA_EXPLICITO"
    }

    private fun resolverDispositivo(
        candidato: ReferenceCandidate,
        normaUid: String?
    ): Article? {
        if (normaUid == null || candidato.articleNumber.isBlank()) return null
        val numero = DeviceParser.normalizeNumber(candidato.articleNumber)
        var candidatos = artigosPorNormaNumero[normaUid to numero].orEmpty()
        if (candidatos.isEmpty()) return null

        if (candidato.divisionHint == "ADCT") {
            val doAdct = candidatos.filter { ehAdct(it) }
            if (doAdct.isNotEmpty()) candidatos = doAdct
        }
        // Mesmo número em divisões diferentes (ex.: CF art. 5º e ADCT art. 5º)
        // só é resolvido com evidência textual do qualificador citado.
        val comQualificador = candidatos.filter { possuiQualificador(it, candidato) }
        if (comQualificador.isNotEmpty()) candidatos = comQualificador
        return candidatos.singleOrNull()
    }

    private fun ehAdct(artigo: Article): Boolean {
        val caminho = NormIdentifiers.semAcentos(artigo.divisionPath).lowercase(Locale.ROOT)
        return caminho.contains("adct") || caminho.contains("transitorias")
    }

    /** Verifica presença literal do rótulo citado — nunca similaridade. */
    private fun possuiQualificador(artigo: Article, candidato: ReferenceCandidate): Boolean {
        val texto = NormIdentifiers.semAcentos(artigo.text)
        val incisoOk = candidato.inciso.isBlank() ||
            Regex("""(?i)\b${Regex.escape(candidato.inciso)}\s*[-–]""").containsMatchIn(texto)
        val alineaOk = candidato.alinea.isBlank() ||
            Regex("""(?i)\b${Regex.escape(candidato.alinea)}[\)]""").containsMatchIn(texto)
        val itemOk = candidato.item.isBlank() ||
            Regex("""(?i)\b${Regex.escape(candidato.item)}[\)]""").containsMatchIn(texto)
        val paragrafoOk = candidato.paragraph.isBlank() ||
            Regex("""(?i)(paragrafo\s+${Regex.escape(candidato.paragraph)}\b|paragrafo\s+unico)""")
                .containsMatchIn(texto) ||
            (candidato.paragraph == "UNICO" && texto.contains("Parágrafo único", true))
        return incisoOk && alineaOk && itemOk && paragrafoOk
    }

    private fun qualificador(candidato: ReferenceCandidate): String = buildList {
        if (candidato.paragraph.isNotBlank()) {
            add(if (candidato.paragraph == "UNICO") "Parágrafo único" else "§ ${candidato.paragraph}")
        }
        if (candidato.inciso.isNotBlank()) add("inciso ${candidato.inciso}")
        if (candidato.alinea.isNotBlank()) add("alínea ${candidato.alinea}")
        if (candidato.item.isNotBlank()) add("item ${candidato.item}")
    }.joinToString(", ")

    private fun qualificadorValido(artigo: Article, candidato: ReferenceCandidate): Boolean {
        val indices = hashSetOf<String>()
        val letras = hashSetOf<String>()
        val itens = hashSetOf<String>()
        val paragrafos = hashSetOf<String>()
        dispositivos.filter { it.uid.startsWith(artigo.uid + "#") }.forEach { device ->
            when (device.kind) {
                DeviceKind.INCISO -> indices += device.number
                DeviceKind.ALINEA -> letras += device.number
                DeviceKind.ITEM -> itens += device.number
                DeviceKind.PARAGRAPH, DeviceKind.PARAGRAPH_UNIQUE -> paragrafos += device.number
                else -> Unit
            }
        }
        // Sem índice de subdivisões, a checagem recai sobre o texto do artigo:
        // nunca é similaridade, é presença literal do rótulo citado.
        val texto = NormIdentifiers.semAcentos(artigo.text).uppercase(Locale.ROOT)
        val incisoOk = candidato.inciso.isBlank() ||
            candidato.inciso in indices || texto.contains(candidato.inciso)
        val alineaOk = candidato.alinea.isBlank() ||
            candidato.alinea.uppercase(Locale.ROOT) in letras ||
            Regex("""\b${Regex.escape(candidato.alinea)}\)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(artigo.text)
        val itemOk = candidato.item.isBlank() ||
            candidato.item in itens ||
            Regex("""\b${Regex.escape(candidato.item)}\)""").containsMatchIn(artigo.text)
        val paragrafoOk = candidato.paragraph.isBlank() ||
            candidato.paragraph in paragrafos ||
            texto.contains("PARAGRAFO UNICO") && candidato.paragraph == "UNICO"
        return incisoOk && alineaOk && itemOk && paragrafoOk
    }

    private fun classificacao(
        candidato: ReferenceCandidate,
        normaUid: String?,
        origem: Norm?
    ): String = when {
        candidato.sameNorm -> "DIPLOMA_PROPRIO_EXPLICITO"
        candidato.divisionHint == "ADCT" -> "DISPOSICAO_TRANSITORIA"
        normaUid == origem?.uid && candidato.normHint.isNotBlank() -> "DIPLOMA_EXPLICITO"
        normaUid == null -> "SEM_DIPLOMA"
        else -> "DIPLOMA_EXPLICITO"
    }

    private fun chaveAlias(nome: String): String =
        NormIdentifiers.semAcentos(nome).lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), " ").trim()
}
