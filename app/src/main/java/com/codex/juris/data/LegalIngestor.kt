package com.codex.juris.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** Estado persistido de um asset no esquema v8. */
internal data class EstadoAsset(
    val path: String,
    val sha256: String,
    val rows: Int,
    val status: String
)

internal data class PlanoIngestao(
    val reproduzir: List<String>,
    val inalterados: Int
) {
    val vazio: Boolean get() = reproduzir.isEmpty()
}

/**
 * Planejador puro (sem Android) da ingestão incremental.
 *
 * Um asset só é reprocessado se ainda não existe, se o hash mudou ou se a
 * última tentativa terminou em falha/interrupção. Assim uma interrupção nunca
 * deixa o banco parcial: o estado fica EM_ANDAMENTO e a próxima execução refaz
 * aquele asset por completo dentro de uma transação.
 */
internal object LegalIngestPlanner {
    const val OK = "OK"
    const val EM_ANDAMENTO = "EM_ANDAMENTO"
    const val FALHA = "FALHA"

    fun planejar(
        estados: List<EstadoAsset>,
        disponiveis: Map<String, String>
    ): PlanoIngestao {
        val porPath = estados.associateBy { it.path }
        val reproduzir = disponiveis.keys.sorted().filter { path ->
            val estado = porPath[path]
            estado == null || estado.sha256 != disponiveis[path] || estado.status != OK
        }
        return PlanoIngestao(
            reproduzir = reproduzir,
            inalterados = disponiveis.size - reproduzir.size
        )
    }
}

/** Alteração extraída de uma versão, sem inventar vigência nem efeito. */
internal data class AlteracaoExtraida(
    val id: String,
    val normaCausa: String,
    val operacao: String,
    val nota: String,
    val publicadaEm: String,
    val eventoEm: String,
    val vigencia: String,
    val url: String,
    val fonte: String,
    val status: String,
    val artigoUid: String,
    val alvoChave: String,
    val alvoRotulo: String,
    val textoAnterior: String,
    val textoNovo: String
)

/** Planejador puro de alterações a partir do histórico já validado no asset. */
internal object AlteracaoPlanner {
    fun extrair(historico: List<ArticleHistory>): List<AlteracaoExtraida> {
        val out = ArrayList<AlteracaoExtraida>()
        historico.forEach { entrada ->
            entrada.versions.forEach { versao ->
                val causa = versao.normCausa?.trim().orEmpty()
                if (causa.isEmpty()) return@forEach
                val nota = versao.note?.trim().orEmpty()
                val operacao = when {
                    versao.isRevocation -> "REVOGACAO"
                    nota.contains("inclu", true) || versao.operation?.name?.contains("INCLUSAO") == true -> "INCLUSAO"
                    nota.contains("reda", true) || versao.operation?.name?.contains("REDACAO") == true -> "REDACAO"
                    else -> "ALTERACAO"
                }
                // Sem URL e sem data de publicação, a relação existe mas não
                // pode ser afirmada como verificada: fica pendente.
                val verificado = versao.evidenceUrl?.isNotBlank() == true ||
                    versao.publishedAt?.isNotBlank() == true ||
                    versao.verification != null
                val chave = NormIdentifiers.parse(causa)?.canonical ?: causa
                val id = LegalHash.sha256(
                    listOf(entrada.articleUid, chave, operacao, nota).joinToString("\u001f")
                )
                out += AlteracaoExtraida(
                    id = id,
                    normaCausa = causa,
                    operacao = operacao,
                    nota = nota,
                    publicadaEm = versao.publishedAt.orEmpty(),
                    eventoEm = versao.eventDate.orEmpty(),
                    // Somente o que veio explicitamente no asset: nunca inferido.
                    vigencia = versao.effectiveFrom.orEmpty(),
                    url = versao.evidenceUrl.orEmpty(),
                    fonte = versao.source.orEmpty(),
                    status = if (verificado) LegalSchema.STATUS_CONFIRMADA else LegalSchema.STATUS_PENDENTE,
                    artigoUid = entrada.articleUid,
                    alvoChave = versao.targetKey.orEmpty(),
                    alvoRotulo = versao.targetLabel.orEmpty(),
                    textoAnterior = versao.previousText.orEmpty(),
                    textoNovo = versao.nextText.orEmpty()
                )
            }
        }
        return out.distinctBy { it.id }
    }

    /** Normas causadoras citadas mas ausentes do catálogo local. */
    fun normasCausadosForaDoCatalogo(
        alteracoes: List<AlteracaoExtraida>,
        chavesCatalogo: Set<String>
    ): Set<String> = alteracoes.map { it.normaCausa }
        .filter { causa ->
            val chave = NormIdentifiers.parse(causa)?.canonical ?: causa
            chave !in chavesCatalogo
        }
        .toSet()
}

/**
 * Aplica o plano ao banco. Toda a escrita acontece dentro da transação que o
 * chamador já abriu; nenhuma tabela legada é alterada ou removida.
 */
internal class LegalIngestor(
    private val assetVersion: String = ""
) {

    data class Resultado(
        val processados: Int = 0,
        val inalterados: Int = 0,
        val devices: Int = 0,
        val remissoes: Int = 0,
        val alteracoes: Int = 0
    )

    fun ingestar(
        db: SQLiteDatabase,
        normas: List<ParsedNorm>,
        hashes: Map<String, String>,
        estadosAtuais: List<EstadoAsset>,
        historico: List<ArticleHistory>,
        hashHistorico: String
    ): Resultado {
        val normasPorUid = normas.associateBy { it.uid }
        val artigos = normas.flatMap { norma ->
            norma.articles.map { article ->
                Article(article.uid, norma.uid, article.label, article.number, article.ord,
                    article.divisionPath, article.text)
            }
        }
        val dispositivos = normas.flatMap { norma ->
            norma.articles.flatMap { article ->
                DeviceParser.parse(
                    Article(article.uid, norma.uid, article.label, article.number, article.ord,
                        article.divisionPath, article.text)
                ).map { DeviceParser.uid(article.uid, it) to it }
            }
        }.map { (uid, device) ->
            DeviceIdentity(uid, "", null, null, device.kind, device.number, device.label, device.ord)
        }

        val planoNormas = LegalIngestPlanner.planejar(
            estadosAtuais,
            hashes.filterKeys { key -> key.startsWith("laws/") }
        )
        val planoHistorico = LegalIngestPlanner.planejar(
            estadosAtuais,
            mapOf("lawversions/history.json" to hashHistorico)
        )

        var dispositivosEscritos = 0
        var remissoesEscritas = 0
        planoNormas.reproduzir.forEach { path ->
            val nome = path.removePrefix("laws/")
            val norma = normas.firstOrNull { it.fileName == nome }
                ?: throw IllegalStateException("Norma não encontrada para $path")
            marcar(db, path, hashes.getValue(path), norma.articles.size, LegalIngestPlanner.EM_ANDAMENTO)
            gravarNorma(db, norma)
            dispositivosEscritos += gravarDispositivos(db, norma, dispositivos)
            marcar(db, path, hashes.getValue(path), norma.articles.size, LegalIngestPlanner.OK)
        }

        // As remissões usam o catálogo completo. Quando qualquer norma muda,
        // todos os dispositivos são recriados; por isso todas as remissões são
        // recalculadas, inclusive as originadas em normas inalteradas, para não
        // perder referências que apontavam para o diploma reprocessado.
        if (planoNormas.reproduzir.isNotEmpty()) {
            val resolvedor = RemissaoResolver(normas.map { normaParaModelo(it) }, artigos,
                dispositivos = dispositivos, assetVersion = assetVersion)
            normas.forEach { norma ->
                db.delete("legal_remission", "source_norm_uid = ?", arrayOf(norma.uid))
                norma.articles.forEach { article ->
                    resolvedor.resolver(norma.uid, article.uid, article.text).forEach { remissao ->
                        gravarRemissao(db, remissao)
                        remissoesEscritas += 1
                    }
                }
            }
        }

        var alteracoesEscritas = 0
        if ("lawversions/history.json" in planoHistorico.reproduzir) {
            marcar(db, "lawversions/history.json", hashHistorico, historico.size,
                LegalIngestPlanner.EM_ANDAMENTO)
            val alteracoes = AlteracaoPlanner.extrair(historico)
            db.delete("legal_amendment_target", "amendment_id IN (SELECT id FROM legal_amendment)", null)
            db.delete("legal_amendment", "source = ?", arrayOf("assets/lawversions/history.json"))
            alteracoes.forEach { alteracao ->
                val normaCausa = normasPorUid.values.firstOrNull { norma ->
                    NormIdentifiers.parse(alteracao.normaCausa)?.let { chave ->
                        NormIdentifiers.chavesDaNorma(normaParaModelo(norma)).contains(chave.canonical)
                    } == true
                }
                val valores = ContentValues().apply {
                    put("id", alteracao.id)
                    put("altering_norm_uid", normaCausa?.uid)
                    put("altered_norm_uid", alteracao.artigoUid.substringBeforeLast('#'))
                    put("operation", alteracao.operacao)
                    put("raw_note", alteracao.nota)
                    put("published_at", alteracao.publicadaEm)
                    put("event_date", alteracao.eventoEm)
                    put("effective_from", alteracao.vigencia)
                    put("evidence_url", alteracao.url)
                    put("source", "assets/lawversions/history.json")
                    put("status", alteracao.status)
                    put("content_sha256", alteracao.id)
                }
                db.insertWithOnConflict("legal_amendment", null, valores, SQLiteDatabase.CONFLICT_REPLACE)
                val alvo = ContentValues().apply {
                    put("id", LegalHash.sha256(alteracao.id + "|alvo"))
                    put("amendment_id", alteracao.id)
                    put("device_uid", alteracao.artigoUid.takeIf { uidExiste(db, it) })
                    put("target_key", alteracao.alvoChave)
                    put("target_label", alteracao.alvoRotulo)
                    put("previous_text", alteracao.textoAnterior)
                    put("new_text", alteracao.textoNovo)
                    put("status", alteracao.status)
                }
                db.insertWithOnConflict("legal_amendment_target", null, alvo,
                    SQLiteDatabase.CONFLICT_REPLACE)
                alteracoesEscritas += 1
            }
            marcar(db, "lawversions/history.json", hashHistorico, alteracoes.size,
                LegalIngestPlanner.OK)
        }

        return Resultado(
            processados = planoNormas.reproduzir.size,
            inalterados = planoNormas.inalterados,
            devices = dispositivosEscritos,
            remissoes = remissoesEscritas,
            alteracoes = alteracoesEscritas
        )
    }

    private fun uidExiste(db: SQLiteDatabase, uid: String): Boolean =
        db.rawQuery("SELECT 1 FROM legal_device WHERE uid = ? LIMIT 1", arrayOf(uid))
            .use { it.moveToFirst() }

    private fun normaParaModelo(norma: ParsedNorm) = Norm(
        uid = norma.uid,
        title = norma.title,
        shortName = norma.shortName,
        type = norma.type,
        date = norma.date,
        status = norma.status,
        ementa = norma.ementa,
        source = norma.source,
        citation = norma.citation,
        retrieved = norma.retrieved,
        articleCount = norma.articles.size
    )

    private fun marcar(
        db: SQLiteDatabase, path: String, hash: String, rows: Int, status: String
    ) {
        val valores = ContentValues().apply {
            put("asset_path", path)
            put("sha256", hash)
            put("rows", rows)
            put("ingested_at", System.currentTimeMillis().toString())
            put("status", status)
        }
        db.insertWithOnConflict("legal_ingest_state", null, valores, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun gravarNorma(db: SQLiteDatabase, norma: ParsedNorm) {
        val chave = NormIdentifiers.parse(norma.citation) ?: NormIdentifiers.parse(norma.title)
        val valores = ContentValues().apply {
            put("uid", norma.uid)
            put("title", norma.title)
            put("short_name", norma.shortName)
            put("kind", NormIdentifiers.tipoDe(norma.type))
            put("number", chave?.number.orEmpty())
            put("year", chave?.year.orEmpty())
            put("publication_date", norma.date)
            put("status", norma.status)
            put("ementa", norma.ementa)
            put("citation", norma.citation)
            put("source_url", norma.source)
            put("retrieved", norma.retrieved)
            put("file_name", norma.fileName)
            put("content_sha256", LegalHash.sha256(norma.articles.joinToString("\n") { it.text }))
            put("is_transitional", 0)
        }
        // UPDATE evita o DELETE implícito do CONFLICT_REPLACE, que cascatearia
        // e anularia FKs de alterações apontando para esta norma.
        val uidNorma = norma.uid
        val existe = db.rawQuery("SELECT 1 FROM legal_norm WHERE uid = ?", arrayOf(uidNorma))
            .use { it.moveToFirst() }
        if (existe) db.update("legal_norm", valores, "uid = ?", arrayOf(uidNorma))
        else db.insert("legal_norm", null, valores)
        db.delete("legal_norm_identifier", "norm_uid = ?", arrayOf(norma.uid))
        NormIdentifiers.chavesDaNorma(normaParaModelo(norma)).forEach { chaveCanonica ->
            val partes = chaveCanonica.split('|')
            val id = ContentValues().apply {
                put("id", LegalHash.sha256(norma.uid + chaveCanonica))
                put("norm_uid", norma.uid)
                put("kind", partes.getOrNull(0).orEmpty())
                put("value", partes.getOrNull(1).orEmpty())
                put("raw", norma.citation)
                put("source", "frontmatter + citação oficial")
            }
            db.insertWithOnConflict("legal_norm_identifier", null, id, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun gravarDispositivos(
        db: SQLiteDatabase,
        norma: ParsedNorm,
        dispositivos: List<DeviceIdentity>
    ): Int {
        val uidNorma = norma.uid
        db.delete("legal_fts", "norm_uid = ?", arrayOf(uidNorma))
        db.delete("legal_device", "norm_uid = ?", arrayOf(uidNorma))
        db.delete("legal_division", "norm_uid = ?", arrayOf(uidNorma))

        norma.articles.forEach { article ->
            var caminho = ""
            article.divisionPath.split(" › ").filter { it.isNotBlank() }.forEach { parte ->
                val caminhoPai = caminho
                caminho = if (caminhoPai.isEmpty()) parte else "$caminhoPai › $parte"
                val uid = LegalHash.divisaoUid(uidNorma, caminho) ?: return@forEach
                val pai = LegalHash.divisaoUid(uidNorma, caminhoPai)
                val valores = ContentValues().apply {
                    put("uid", uid)
                    put("norm_uid", uidNorma)
                    put("parent_uid", pai)
                    put("kind", "DIVISAO")
                    put("label", parte)
                    put("ord", 0)
                    put("path", caminho)
                }
                db.insertWithOnConflict("legal_division", null, valores, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }

        var total = 0
        norma.articles.forEach { article ->
            val artigo = Article(article.uid, uidNorma, article.label, article.number,
                article.ord, article.divisionPath, article.text)
            val divisaoUid = LegalHash.divisaoUid(uidNorma, article.divisionPath)
            val textoHash = LegalHash.sha256(article.text)
            val artigoValores = ContentValues().apply {
                put("uid", article.uid)
                put("norm_uid", uidNorma)
                put("division_uid", divisaoUid)
                put("kind", DeviceKind.ARTICLE.name)
                put("number", DeviceParser.normalizeNumber(article.number))
                put("label", article.label)
                put("ord", article.ord)
                put("text", article.text)
                put("text_sha256", textoHash)
                put("source", "assets/laws/${norma.fileName}")
            }
            db.insertWithOnConflict("legal_device", null, artigoValores, SQLiteDatabase.CONFLICT_REPLACE)
            total += 1

            DeviceParser.parse(artigo).forEach { parsed ->
                val uid = DeviceParser.uid(article.uid, parsed)
                val valores = ContentValues().apply {
                    put("uid", uid)
                    put("norm_uid", uidNorma)
                    put("division_uid", divisaoUid)
                    put("parent_uid", article.uid)
                    put("kind", parsed.kind.name)
                    put("number", parsed.number)
                    put("label", parsed.label)
                    put("ord", parsed.ord)
                    put("text", parsed.text)
                    put("text_sha256", LegalHash.sha256(parsed.text))
                    put("source", "assets/laws/${norma.fileName}")
                }
                db.insertWithOnConflict("legal_device", null, valores, SQLiteDatabase.CONFLICT_REPLACE)
                total += 1
            }

            val fts = ContentValues().apply {
                put("label", article.label)
                put("search_text", article.searchText)
                put("norm_uid", uidNorma)
                put("device_uid", article.uid)
            }
            db.insert("legal_fts", null, fts)
        }
        return total
    }

    private fun gravarRemissao(db: SQLiteDatabase, remissao: RemissionRecord) {
        val valores = ContentValues().apply {
            put("id", remissao.id)
            put("source_norm_uid", remissao.sourceNormUid)
            put("source_device_uid", remissao.sourceDeviceUid)
            put("target_norm_uid", remissao.targetNormUid)
            put("target_device_uid", remissao.targetDeviceUid)
            put("target_division_uid", remissao.targetDivisionUid)
            put("device_kind", remissao.deviceKind)
            put("qualifier", remissao.qualifier)
            put("raw_text", remissao.rawText)
            put("matched_text", remissao.matchedText)
            put("classification", remissao.classification)
            put("status", remissao.status.name)
            put("confidence", remissao.confidence)
            put("method", remissao.method)
            put("source", remissao.source)
            put("evidence_url", remissao.evidenceUrl)
            put("asset_version", remissao.assetVersion)
            put("content_sha256", remissao.contentSha256)
            put("validated_at", remissao.validatedAt)
            put("note", remissao.note)
        }
        db.insertWithOnConflict("legal_remission", null, valores, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
