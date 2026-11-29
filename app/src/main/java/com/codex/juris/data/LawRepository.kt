package com.codex.juris.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.codex.juris.data.update.UpdateJson
import com.codex.juris.data.update.UpdateVersions
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class IngestState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val done: Boolean = false,
    val error: String? = null,
    val norms: Int = 0,
    val articles: Int = 0
)

/** Ponte testável entre o estado da ingestão e o resultado exigido pela OTA. */
internal object ResultadoIngestao {
    fun de(estado: IngestState): Result<Unit> = if (estado.error.isNullOrBlank()) {
        Result.success(Unit)
    } else {
        Result.failure(IllegalStateException(estado.error))
    }
}

class LawRepository private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var instance: LawRepository? = null

        fun get(context: Context): LawRepository =
            instance ?: synchronized(this) {
                instance ?: LawRepository(context.applicationContext).also { instance = it }
            }
    }

    private val db = LawDatabase(context)
    private val mutex = Mutex()
    private val _ingest = MutableStateFlow(IngestState())
    val ingest: StateFlow<IngestState> = _ingest.asStateFlow()

    // ---------------------------------------------------------------- ingestão

    suspend fun ensureIngested() = withContext(Dispatchers.IO) {
        // Instalação que já tinha normas antes da v5 precisa ingerir o novo
        // asset de proposições uma vez; sem isso as tabelas E ficariam vazias.
        val precisaIngerirE = propositionCount() == 0 && assetTemProposicoes()
        val precisaIngerirF = jurisCount() == 0 && assetTemJuris()
        if (normCount() > 0 && !precisaIngerirE && !precisaIngerirF) {
            _ingest.value = IngestState(done = true)
            return@withContext
        }
        mutex.withLock {
            if (normCount() > 0 &&
                !(propositionCount() == 0 && assetTemProposicoes()) &&
                !(jurisCount() == 0 && assetTemJuris())
            ) {
                _ingest.value = IngestState(done = true)
                return@withLock
            }
            ingestInternal()
        }
    }

    private fun propositionCount(): Int = db.readableDatabase.rawQuery(
        "SELECT count(*) FROM proposition", null
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun assetTemProposicoes(): Boolean {
        val bruto = readData("proposicoes/proposicoes.json") ?: return false
        return runCatching {
            (JSONObject(bruto).optJSONArray("propositions")?.length() ?: 0) > 0
        }.getOrDefault(false)
    }

    private fun jurisCount(): Int = db.readableDatabase.rawQuery(
        "SELECT count(*) FROM juris_ref", null
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun assetTemJuris(): Boolean {
        val bruto = readData("juris/processos.json") ?: return false
        return runCatching {
            (JSONObject(bruto).optJSONArray("processes")?.length() ?: 0) > 0
        }.getOrDefault(false)
    }

    /**
     * Reingestão completa. `silencioso=true` é usado pela OTA: a atualização
     * acontece em background e não volta a mostrar a tela inicial de ingestão.
     */
    suspend fun reingest(silencioso: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val erro = try {
                // Não apaga artigos nem versões: notas e favoritos continuam válidos,
                // e cada redação alterada vira uma nova linha em article_version.
                LawVersions.clearCache()
                SenadoTimeline.clearCache()
                ingestInternal(publicarEstado = !silencioso)
            } catch (t: Throwable) {
                t.message ?: t.javaClass.simpleName
            }
            if (erro == null) Result.success(Unit)
            else Result.failure(IllegalStateException(erro))
        }
    }

    /**
     * Caminho rápido da OTA: o job diário muda somente `senado/timeline.json`.
     * Reingere apenas os eventos da timeline, sem reler os 21 MB de history.json
     * nem repetir ~50 mil escritas no SQLite.
     */
    suspend fun reingestTimelineOnly(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                SenadoTimeline.clearCache()
                val writable = db.writableDatabase
                writable.beginTransaction()
                try {
                    ingestTimeline(writable)
                    writable.setTransactionSuccessful()
                } finally {
                    if (writable.inTransaction()) writable.endTransaction()
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    private fun ingestInternal(publicarEstado: Boolean = true): String? {
        val names = listData("laws")
        if (names.isEmpty()) {
            val mensagem = "Nenhuma norma encontrada nos assets."
            if (publicarEstado) _ingest.value = IngestState(done = true, error = mensagem)
            return mensagem
        }

        if (publicarEstado) _ingest.value = IngestState(running = true, progress = 0f)
        val started = System.currentTimeMillis()
        var writable: SQLiteDatabase? = null
        var totalArticles = 0
        var insertedNorms = 0
        var erro: String? = null
        val normasParsed = ArrayList<ParsedNorm>()

        try {
            writable = db.writableDatabase
            writable.beginTransaction()
            names.forEachIndexed { index, name ->
                val raw = readData("laws/$name")
                    ?: throw IllegalStateException("Norma indisponível: $name")
                val norm = LawParser.parse(name, raw)
                normasParsed += norm
                insertNorm(writable, norm)
                insertArticles(writable, norm)
                insertedNorms += 1
                totalArticles += norm.articles.size
                if (publicarEstado) {
                    _ingest.value = IngestState(
                        running = true,
                        progress = (index + 1f) / names.size,
                        norms = insertedNorms,
                        articles = totalArticles
                    )
                }
            }
            ingestHistory(writable)
            ingestPropositions(writable)
            ingestJuris(writable)
            // Esquema v8: gravação incremental, transacional e por hash.
            // Falha aqui também desfaz toda a ingestão legada na mesma transação.
            ingestarEsquemaV8(writable, normasParsed)
            writable.setTransactionSuccessful()
        } catch (t: Throwable) {
            erro = t.message ?: t.javaClass.simpleName
        } finally {
            writable?.let { if (it.inTransaction()) it.endTransaction() }
        }

        if (erro == null && writable == null) erro = "Banco de dados indisponível"
        if (erro == null) {
            val banco = writable!!
            try {
                banco.insert(
                    "sync_log", null,
                    ContentValues().apply {
                        put("source", "assets/laws")
                        put("started_at", started)
                        put("finished_at", System.currentTimeMillis())
                        put("norms", insertedNorms)
                        put("articles", totalArticles)
                        put("ok", 1)
                    }
                )
            } catch (_: Throwable) {
                // Log de sincronização é opcional; não invalida a base.
            }
            if (publicarEstado) {
                _ingest.value = IngestState(
                    running = false,
                    progress = 1f,
                    done = true,
                    norms = insertedNorms,
                    articles = totalArticles
                )
            }
        } else if (publicarEstado) {
            // Estado sempre terminal: nunca deixa o spinner preso em running=true.
            _ingest.value = IngestState(running = false, done = false, error = erro)
        }
        return erro
    }

    private fun insertNorm(db: SQLiteDatabase, norm: ParsedNorm) {
        val values = ContentValues().apply {
            put("uid", norm.uid)
            put("title", norm.title)
            put("short_name", norm.shortName)
            put("type", norm.type)
            put("date", norm.date)
            put("status", norm.status)
            put("ementa", norm.ementa)
            put("source", norm.source)
            put("citation", norm.citation)
            put("retrieved", norm.retrieved)
            put("file_name", norm.fileName)
            put("article_count", norm.articles.size)
        }
        db.insertWithOnConflict("norm", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun insertArticles(db: SQLiteDatabase, norm: ParsedNorm) {
        val now = System.currentTimeMillis()
        // Reingestão: os documentos da FTS são recriados para esta norma.
        db.delete("article_fts", "norm_uid = ?", arrayOf(norm.uid))

        norm.articles.forEach { article ->
            val values = ContentValues().apply {
                put("uid", article.uid)
                put("norm_uid", norm.uid)
                put("label", article.label)
                put("number", article.number)
                put("ord", article.ord)
                put("division_path", article.divisionPath)
                put("text", article.text)
            }
            db.insertWithOnConflict("article", null, values, SQLiteDatabase.CONFLICT_REPLACE)

            val fts = ContentValues().apply {
                put("label", article.label)
                put("search_text", article.searchText)
                put("norm_uid", norm.uid)
                put("article_uid", article.uid)
            }
            db.insert("article_fts", null, fts)

            // Só registra versão quando a redação muda de fato. É isso que
            // torna o comparativo real após uma reingestão.
            val hash = sha1(article.text)
            if (latestHash(db, article.uid) != hash) {
                val version = ContentValues().apply {
                    put("article_uid", article.uid)
                    put("text", article.text)
                    put("hash", hash)
                    put("captured_at", now)
                }
                db.insert("article_version", null, version)
            }
        }
    }

    private fun latestHash(db: SQLiteDatabase, articleUid: String): String? =
        db.rawQuery(
            "SELECT hash FROM article_version WHERE article_uid = ? ORDER BY id DESC LIMIT 1",
            arrayOf(articleUid)
        ).use { if (it.moveToFirst()) it.getString(0) else null }

    // -------------------------------------------------- esquema estruturado v8

    /**
     * Preenche as tabelas normalizadas dentro da transação de ingestão.
     * O hash de cada asset decide o que precisa ser reprocessado; estados
     * EM_ANDAMENTO/FALHA são refeitos, garantindo recuperação após interrupção.
     */
    private fun ingestarEsquemaV8(
        banco: SQLiteDatabase,
        normas: List<ParsedNorm>
    ) {
        val hashes = LinkedHashMap<String, String>()
        normas.forEach { norma ->
            val raw = readData("laws/${norma.fileName}") ?: return@forEach
            hashes["laws/${norma.fileName}"] = LegalHash.sha256(raw)
        }
        val historyRaw = readData("lawversions/history.json").orEmpty()
        val hashHistorico = LegalHash.sha256(historyRaw)
        hashes["lawversions/history.json"] = hashHistorico

        val estados = banco.rawQuery(
            "SELECT asset_path, sha256, rows, status FROM legal_ingest_state", null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        EstadoAsset(
                            path = cursor.getString(0),
                            sha256 = cursor.getString(1),
                            rows = cursor.getInt(2),
                            status = cursor.getString(3)
                        )
                    )
                }
            }
        }

        val versaoAsset = LegalHash.sha256(normas.map { it.fileName }.sorted().joinToString("|"))
        val historico = LawVersions.parseRaw(historyRaw).values.toList()
        LegalIngestor(assetVersion = versaoAsset).ingestar(
            db = banco,
            normas = normas,
            hashes = hashes,
            estadosAtuais = estados,
            historico = historico,
            hashHistorico = hashHistorico
        )
    }

    // -------------------------------------------------- histórico legal 1.6

    /**
     * Histórico de redações + linha do tempo oficiais (assets gerados em tempo de build).
     * Toda a ingestão é idempotente: chaves estáveis + CONFLICT_REPLACE/UPSERT.
     * `article_version` (capturas locais) nunca é tocada aqui.
     */
    private fun ingestHistory(db: SQLiteDatabase) {
        val historyRaw = readData("lawversions/history.json")
        if (historyRaw != null) {
            try {
                val entries = JSONObject(historyRaw).optJSONObject("entries")
                if (entries != null) {
                    val keys = entries.keys()
                    while (keys.hasNext()) {
                        val articleUid = keys.next()
                        val entry = entries.optJSONObject(articleUid) ?: continue
                        val normUid = entry.optText("normUid")
                            ?: articleUid.substringBeforeLast('#', "").nullIfBlank()
                            ?: ""
                        val entryNumber = entry.optText("number")
                        val entryLabel = entry.optText("label")
                        val versions = entry.optJSONArray("versions") ?: continue
                        for (index in 0 until versions.length()) {
                            val json = versions.optJSONObject(index) ?: continue
                            val version = runCatching { json.toLawVersion() }.getOrNull() ?: continue
                            ingestVersion(db, articleUid, normUid, entryNumber, entryLabel, version)
                        }
                    }
                }
            } catch (_: Exception) {
                // Histórico é complementar: falhas não invalidam a base de leis.
            }
        }

        // Eventos oficiais também alimentam legal_event, mesmo sem history.json.
        try {
            ingestTimeline(db)
        } catch (_: Exception) {
            // Linha do tempo é complementar.
        }
    }

    /**
     * Fase E: ingestão idempotente de proposições com impacto detectado (E3).
     * Só grava quando há ao menos um alvo no catálogo; nenhum texto legal,
     * vigência ou `recovery_status` é alterado aqui.
     */
    private fun ingestPropositions(db: SQLiteDatabase) {
        val raw = readData("proposicoes/proposicoes.json") ?: return
        val raiz = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }
        val checkedAt = raiz.optText("checkedAt") ?: return
        val janela = raiz.optJSONObject("janela")
        val desde = janela?.optText("desde").nullIfBlank()
        val ate = janela?.optText("ate").nullIfBlank()
        val propositions = raiz.optJSONArray("propositions") ?: return

        for (index in 0 until propositions.length()) {
            val prop = propositions.optJSONObject(index) ?: continue
            val id = prop.optText("id")?.takeIf { it.isNotBlank() } ?: continue
            val alvos = prop.optJSONArray("targets")
            if (alvos == null || alvos.length() == 0) continue

            val lacunas = prop.optJSONArray("lacunas")?.let { array ->
                JSONArray().also { copia ->
                    for (i in 0 until array.length()) copia.put(array.optString(i))
                }
            }?.toString()

            upsert(db, "proposition", ContentValues().apply {
                put("id", id)
                put("sigla", prop.optText("sigla").orEmpty())
                put("numero", prop.optText("numero").orEmpty())
                put("ano", prop.optText("ano").orEmpty())
                putNullable("ementa", prop.optText("ementa").nullIfBlank())
                putNullable("situacao", prop.optText("situacao").nullIfBlank())
                put(
                    "situacao_tramitacao",
                    prop.optText("situacaoTramitacao") ?: "DESCONHECIDA"
                )
                putNullable("cod_situacao", prop.optText("codSituacao").nullIfBlank())
                putNullable("data_situacao", prop.optText("dataSituacao").nullIfBlank())
                putNullable("data_atualizacao", prop.optText("dataAtualizacao").nullIfBlank())
                putNullable("url", prop.optText("url").nullIfBlank())
                put("checked_at", checkedAt)
                putNullable("janela_desde", desde)
                putNullable("janela_ate", ate)
                putNullable("lacunas", lacunas)
            }, "id", id)

            val fontes = prop.optJSONArray("fontes")
            if (fontes != null) {
                for (i in 0 until fontes.length()) {
                    val fonte = fontes.optJSONObject(i) ?: continue
                    val casa = fonte.optText("casa").orEmpty()
                    val sourceId = fonte.optText("id").orEmpty()
                    if (casa.isBlank() || sourceId.isBlank()) continue
                    val linhaId = "$id|$casa|$sourceId"
                    upsert(db, "proposition_source", ContentValues().apply {
                        put("id", linhaId)
                        put("proposition_id", id)
                        put("casa", casa)
                        put("source_id", sourceId)
                        putNullable("url", fonte.optText("url").nullIfBlank())
                        putNullable("situacao", fonte.optText("situacao").nullIfBlank())
                    }, "id", linhaId)
                }
            }

            for (i in 0 until alvos.length()) {
                val alvo = alvos.optJSONObject(i) ?: continue
                val normUid = alvo.optText("normUid")?.takeIf { it.isNotBlank() } ?: continue
                // FK: nunca grava relação com norma fora do catálogo local.
                val existe = db.rawQuery(
                    "SELECT 1 FROM norm WHERE uid = ?", arrayOf(normUid)
                ).use { it.moveToFirst() }
                if (!existe) continue
                val numeros = alvo.optJSONArray("articleNumbers")
                val artigos = JSONArray().also { copia ->
                    if (numeros != null) {
                        for (n in 0 until numeros.length()) copia.put(numeros.optString(n))
                    }
                }.toString()
                val alvoId = "$id|$normUid"
                val status = alvo.optText("reviewStatus")?.takeIf {
                    it in setOf("PENDENTE", "CONFIRMADO", "REJEITADO")
                } ?: "PENDENTE"
                upsert(db, "proposition_target", ContentValues().apply {
                    put("id", alvoId)
                    put("proposition_id", id)
                    put("norm_uid", normUid)
                    put("article_numbers", artigos)
                    put("method", alvo.optText("method").orEmpty())
                    put("evidence", alvo.optText("evidence").orEmpty())
                    put("confidence", alvo.optText("confidence").orEmpty())
                    put("detected_at", checkedAt)
                    put("review_status", status)
                    putNullable("reviewed_by", alvo.optText("reviewedBy").nullIfBlank())
                    putNullable("reviewed_at", alvo.optText("reviewedAt").nullIfBlank())
                    putNullable("evidence_url", alvo.optText("evidenceUrl").nullIfBlank())
                    putNullable("review_note", alvo.optText("reviewNote").nullIfBlank())
                    putNullable("target_key", alvo.optText("targetKey").nullIfBlank())
                }, "id", alvoId)
            }

            val situacao = prop.optText("situacao").nullIfBlank()
            if (situacao != null) {
                val dataSituacao = prop.optText("dataSituacao").nullIfBlank()
                val logId = "$id|$dataSituacao|$situacao"
                upsert(db, "proposition_status_log", ContentValues().apply {
                    put("id", logId)
                    put("proposition_id", id)
                    put("situacao", situacao)
                    putNullable("cod_situacao", prop.optText("codSituacao").nullIfBlank())
                    putNullable("data_situacao", dataSituacao)
                    put("detected_at", checkedAt)
                }, "id", logId)
            }
        }
    }

    /**
     * F1: ingestão idempotente de capas e vínculos explícitos. Só grava
     * metadado já confirmado no snapshot; nenhuma tese/ementa é gravada e
     * nenhuma relação é criada semnorma local e citação literal no asset.
     */
    private fun ingestJuris(db: SQLiteDatabase) {
        val raw = readData("juris/processos.json") ?: return
        val raiz = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }
        val checkedAt = raiz.optText("checkedAt") ?: return
        val processos = raiz.optJSONArray("processes") ?: return
        val statusPermitidos = setOf("PENDENTE", "CONFIRMADO", "REJEITADO")
        val badgesPermitidos = setOf("OFICIAL", "CURADO")

        for (index in 0 until processos.length()) {
            val processo = processos.optJSONObject(index) ?: continue
            val badge = processo.optText("badge")?.takeIf { it in badgesPermitidos } ?: continue
            val evidenceUrl = processo.optText("evidenceUrl")?.takeIf { it.isNotBlank() } ?: continue
            val jurisRef = processo.optText("jurisRef")?.takeIf { it.isNotBlank() } ?: continue
            val tribunal = processo.optText("tribunal")?.takeIf { it.isNotBlank() } ?: continue
            val movimentos = JSONArray().also { copia ->
                processo.optJSONArray("movimentos")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val movimento = arr.optJSONObject(i) ?: continue
                        if (movimento.optText("data").isNullOrBlank()) continue
                        if (movimento.optText("descricao").isNullOrBlank()) continue
                        copia.put(movimento)
                    }
                }
            }.toString()
            val assuntos = JSONArray().also { copia ->
                processo.optJSONArray("assuntos")?.let { arr ->
                    for (i in 0 until arr.length()) copia.put(arr.optString(i))
                }
            }.toString()

            for (i in 0 until (processo.optJSONArray("targets")?.length() ?: 0)) {
                val alvo = processo.optJSONArray("targets")?.optJSONObject(i) ?: continue
                val refId = alvo.optText("refId")?.takeIf { it.isNotBlank() } ?: continue
                val normUid = alvo.optText("normUid")?.takeIf { it.isNotBlank() } ?: continue
                val articleUid = alvo.optText("articleUid")?.takeIf { it.isNotBlank() } ?: continue
                val method = alvo.optText("method")?.takeIf { it.isNotBlank() } ?: continue
                val evidence = alvo.optText("evidence")?.takeIf { it.isNotBlank() } ?: continue
                val status = alvo.optText("reviewStatus")?.takeIf {
                    it in statusPermitidos
                } ?: "PENDENTE"
                // FK: nunca cria vínculo com norma ausente do catálogo local.
                val existe = db.rawQuery(
                    "SELECT 1 FROM norm WHERE uid = ?", arrayOf(normUid)
                ).use { it.moveToFirst() }
                if (!existe) continue
                upsert(db, "juris_ref", ContentValues().apply {
                    put("ref_id", refId)
                    put("norm_uid", normUid)
                    put("article_uid", articleUid)
                    put("article_number", alvo.optText("articleNumber").orEmpty())
                    put("juris_ref", jurisRef)
                    put("citation_text", evidence)
                    put("badge", badge)
                    put("source", processo.optText("source").orEmpty())
                    putNullable("process_number", processo.optText("numeroProcesso").nullIfBlank())
                    put("tribunal", tribunal)
                    putNullable("classe", processo.optText("classe").nullIfBlank())
                    putNullable("orgao_julgador", processo.optText("orgaoJulgador").nullIfBlank())
                    putNullable("relator", processo.optText("relator").nullIfBlank())
                    putNullable("redator", processo.optText("redator").nullIfBlank())
                    put("assuntos", assuntos)
                    put("movimentos", movimentos)
                    put("evidence_url", evidenceUrl)
                    putNullable("portal_url", processo.optText("movementsUrl").nullIfBlank())
                    put("link_type", processo.optText("linkType") ?: "tribunal-oficial")
                    put("checked_at", checkedAt)
                    putNull("snapshot_age_hours")
                    putNull("lacuna")
                    put("review_status", status)
                    putNullable("target_key", alvo.optText("targetKey").nullIfBlank())
                    putNullable("reviewed_by", alvo.optText("reviewedBy").nullIfBlank())
                    putNullable("reviewed_at", alvo.optText("reviewedAt").nullIfBlank())
                    putNullable("review_note", alvo.optText("reviewNote").nullIfBlank())
                }, "ref_id", refId)
            }
        }
    }

    /** UPDATE + IGNORE preserva linhas filhas e o histórico de situações. */
    private fun upsert(
        db: SQLiteDatabase,
        tabela: String,
        valores: ContentValues,
        chave: String,
        id: String
    ) {
        if (db.update(tabela, valores, "$chave = ?", arrayOf(id)) == 0) {
            db.insertWithOnConflict(tabela, null, valores, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun readAsset(path: String): String? = try {
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        null
    }

    /** G3: arquivos internos atualizados têm precedência; assets embutidos são a fábrica. */
    private fun readData(path: String): String? = DataFiles.read(context, path)

    private fun listData(diretorio: String): List<String> = DataFiles.list(context, diretorio)

    /** Versão da base embarcada: usada apenas enquanto o usuário não recebeu uma OTA. */
    fun versaoBase(): String? = try {
        val bruto = readData("buildinfo.json") ?: return null
        val raiz = UpdateJson.objeto(UpdateJson.parse(bruto))
        val versao = raiz["data_version"] as? String ?: return null
        if (UpdateVersions.valida(versao)) versao else null
    } catch (_: Exception) {
        null
    }

    /** Tabela ADD-only: nunca altera esquema existente nem apaga registros. */
    suspend fun registrarAtualizacao(
        dataVersion: String,
        arquivos: Int,
        ok: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        val db = db.writableDatabase
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS data_update_log(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                data_version TEXT NOT NULL,
                files INTEGER NOT NULL,
                applied_at INTEGER NOT NULL,
                ok INTEGER NOT NULL
            )
        """.trimIndent())
        db.insert("data_update_log", null, ContentValues().apply {
            put("data_version", dataVersion)
            put("files", arquivos)
            put("applied_at", System.currentTimeMillis())
            put("ok", if (ok) 1 else 0)
        })
    }

    private fun ingestVersion(
        db: SQLiteDatabase,
        articleUid: String,
        normUid: String,
        entryNumber: String?,
        entryLabel: String?,
        version: LawVersion
    ) {
        val targetKey = version.targetKey
            ?: entryNumber?.let { SenadoTimeline.key(it).nullIfBlank() }
            ?: entryLabel?.let { SenadoTimeline.key(it).nullIfBlank() }
        val targetLabel = version.targetLabel ?: entryLabel
        val eventId = version.eventId ?: "legacy|$articleUid|${version.sequence}"

        db.insertWithOnConflict(
            "article_history", null,
            ContentValues().apply {
                put("article_uid", articleUid)
                put("sequence", version.sequence)
                put("kind", version.kind.name)
                put("text", version.text.orEmpty())
                putNullable("effective_from", version.effectiveFrom)
                putNullable("effective_to", version.effectiveTo)
                putNullable("norm_causa", version.normCausa)
                putNullable("note", version.note)
                putNullable("source", version.source)
                putNullable("confidence", version.confidence)
                putNullable("published_at", version.publishedAt)
                putNullable("event_id", eventId)
                putNullable("event_date", version.eventDate)
                putNullable("signed_at", version.signedAt)
                putNullable("operation", version.operation?.name)
                putNullable("target_key", targetKey)
                putNullable("target_label", targetLabel)
                putNullable("recovery_status", version.recoveryStatus?.name)
                putNullable("verification", version.verification.toStorage())
                putNullable("evidence_url", version.evidenceUrl)
                putNullable("previous_text", version.previousText)
                putNullable("next_text", version.nextText)
                putNullable("rationale", version.rationale)
                putNullable("effects_from", version.effectsFrom)
                putNullable("effects_to", version.effectsTo)
                putNullable("effective_basis", version.effectiveBasis)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )

        db.insertWithOnConflict(
            "validity_period", null,
            ContentValues().apply {
                put("id", "$articleUid|${version.sequence}")
                put("article_uid", articleUid)
                put("version_seq", version.sequence)
                putNullable("effective_from", version.effectiveFrom)
                putNullable("effective_to", version.effectiveTo)
                putNullable("effects_from", version.effectsFrom)
                putNullable("effects_to", version.effectsTo)
                putNullable("basis", version.normCausa ?: version.source)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )

        val hasEvent = version.eventId != null || version.eventDate != null ||
            version.signedAt != null || version.operation != null || version.evidenceUrl != null
        if (hasEvent) {
            upsertLegalEvent(
                db = db,
                eventId = eventId,
                normUid = normUid,
                targetKey = targetKey,
                targetLabel = targetLabel,
                operation = version.operation,
                signedAt = version.signedAt,
                publishedAt = version.publishedAt,
                effectiveFrom = version.effectiveFrom,
                url = version.evidenceUrl,
                normCausa = version.normCausa,
                note = version.note
            )
            insertEventTarget(db, eventId, normUid, articleUid, targetKey, targetLabel)
            insertPublication(db, eventId, version.evidenceUrl, version.publishedAt)
            insertVerificationLog(db, articleUid, eventId, version)
        }
    }

    /** Eventos da timeline do Senado (vides e por artigo) na mesma tabela canônica. */
    private fun ingestTimeline(db: SQLiteDatabase) {
        val raw = readData("senado/timeline.json") ?: return
        val norms = JSONObject(raw).optJSONObject("norms") ?: return
        val keys = norms.keys()
        while (keys.hasNext()) {
            val normUid = keys.next()
            val norm = norms.optJSONObject(normUid) ?: continue

            // Mapa dinâmico (nunca assume quantidade de normas/artigos).
            val articleUids = mutableMapOf<String, String>()
            db.rawQuery(
                "SELECT uid, number FROM article WHERE norm_uid = ?", arrayOf(normUid)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val key = SenadoTimeline.key(cursor.getString(1))
                    if (key.isNotBlank()) articleUids.putIfAbsent(key, cursor.getString(0))
                }
            }

            fun addEvent(json: JSONObject?, fallbackKey: String?, fallbackLabel: String?, articleUid: String?) {
                val event = json?.toLegalEvent() ?: return
                val key = fallbackKey ?: event.targetKey
                val label = fallbackLabel ?: event.targetLabel
                val published = event.publishedAt ?: event.date.nullIfBlank()
                upsertLegalEvent(
                    db = db,
                    eventId = event.stableId,
                    normUid = normUid,
                    targetKey = key,
                    targetLabel = label,
                    operation = event.operation,
                    signedAt = event.signedAt,
                    publishedAt = published,
                    effectiveFrom = null,
                    url = event.url.nullIfBlank(),
                    normCausa = null,
                    note = event.note
                )
                insertEventTarget(db, event.stableId, normUid, articleUid, key, label)
                insertPublication(db, event.stableId, event.url, published)
            }

            val vides = norm.optJSONArray("vides")
            if (vides != null) {
                for (index in 0 until vides.length()) addEvent(vides.optJSONObject(index), null, null, null)
            }

            val articles = norm.optJSONObject("articles")
            articles?.keys()?.forEach { number ->
                val key = SenadoTimeline.key(number)
                val label = "Art. $number"
                val articleUid = articleUids[key]
                val events = articles.optJSONArray(number) ?: return@forEach
                for (index in 0 until events.length()) {
                    addEvent(events.optJSONObject(index), key, label, articleUid)
                }
            }
        }
    }

    /**
     * UPSERT controlado pelo event_id estável. Usa UPDATE + INSERT IGNORE em vez de
     * CONFLICT_REPLACE para não disparar CASCADE nas tabelas filhas.
     */
    private fun upsertLegalEvent(
        db: SQLiteDatabase,
        eventId: String,
        normUid: String?,
        targetKey: String?,
        targetLabel: String?,
        operation: OperationKind?,
        signedAt: String?,
        publishedAt: String?,
        effectiveFrom: String?,
        url: String?,
        normCausa: String?,
        note: String?
    ) {
        val sourceId = url?.let { ensureSourceDocument(db, it, normCausa ?: it, "publication") }
        val values = ContentValues().apply {
            put("event_id", eventId)
            putNullable("norm_uid", normUid)
            putNullable("target_key", targetKey)
            putNullable("target_label", targetLabel)
            putNullable("operation", operation?.name)
            putNullable("signed_at", signedAt)
            putNullable("published_at", publishedAt)
            putNullable("effective_from", effectiveFrom)
            putNullable("url", url)
            putNullable("norm_causa", normCausa)
            putNullable("note", note)
            putNullable("source_document_id", sourceId)
        }
        val updated = db.update("legal_event", values, "event_id = ?", arrayOf(eventId))
        if (updated == 0) {
            db.insertWithOnConflict("legal_event", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun ensureSourceDocument(
        db: SQLiteDatabase,
        url: String,
        name: String?,
        kind: String?
    ): String {
        val values = ContentValues().apply {
            put("id", url)
            putNullable("name", name)
            put("url", url)
            putNullable("kind", kind)
        }
        if (db.update("source_document", values, "id = ?", arrayOf(url)) == 0) {
            db.insertWithOnConflict("source_document", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
        return url
    }

    private fun insertEventTarget(
        db: SQLiteDatabase,
        eventId: String,
        normUid: String?,
        articleUid: String?,
        targetKey: String?,
        targetLabel: String?
    ) {
        val values = ContentValues().apply {
            put("id", "$eventId|$targetKey|$articleUid")
            put("event_id", eventId)
            putNullable("norm_uid", normUid)
            putNullable("article_uid", articleUid)
            putNullable("target_key", targetKey)
            putNullable("target_label", targetLabel)
        }
        db.insertWithOnConflict("event_target", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun insertPublication(db: SQLiteDatabase, eventId: String, url: String?, publishedAt: String?) {
        val cleanUrl = url.nullIfBlank() ?: return
        val journal = Regex("""(?:[?&])jornal=([^&]+)""").find(cleanUrl)?.groupValues?.get(1)
        val page = Regex("""(?:[?&])pagina=([^&]+)""").find(cleanUrl)?.groupValues?.get(1)
        db.insertWithOnConflict(
            "publication", null,
            ContentValues().apply {
                put("id", "$eventId|$cleanUrl|$publishedAt")
                put("event_id", eventId)
                put("url", cleanUrl)
                putNullable("published_at", publishedAt)
                putNullable("journal", journal)
                putNullable("page", page)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private fun insertVerificationLog(
        db: SQLiteDatabase,
        articleUid: String,
        eventId: String,
        version: LawVersion
    ) {
        val verification = version.verification
        if (verification == null && version.recoveryStatus == null) return
        db.insertWithOnConflict(
            "verification_log", null,
            ContentValues().apply {
                put("id", "$articleUid|$eventId")
                put("article_uid", articleUid)
                put("event_id", eventId)
                putNullable("source_reliability", verification?.source)
                putNullable("text_reliability", verification?.text)
                putNullable("association_reliability", verification?.association)
                putNullable("date_reliability", verification?.dates)
                putNullable("status", version.recoveryStatus?.name)
                putNullable("note", version.rationale)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private fun ContentValues.putNullable(key: String, value: String?) {
        if (value == null) putNull(key) else put(key, value)
    }

    // ------------------------------------------------------------------ leitura

    suspend fun norms(): List<Norm> = withContext(Dispatchers.IO) {
        db.readableDatabase.query(
            "norm", null, null, null, null, null,
            "CASE type WHEN 'constitution' THEN 0 WHEN 'code' THEN 1 ELSE 2 END, title"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.toNorm()) }
        }
    }

    suspend fun norm(uid: String): Norm? = withContext(Dispatchers.IO) {
        db.readableDatabase.query("norm", null, "uid = ?", arrayOf(uid), null, null, null)
            .use { if (it.moveToFirst()) it.toNorm() else null }
    }

    suspend fun articles(normUid: String): List<Article> = withContext(Dispatchers.IO) {
        db.readableDatabase.query(
            "article", null, "norm_uid = ?", arrayOf(normUid), null, null, "ord"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.toArticle()) }
        }
    }

    suspend fun article(uid: String): Article? = withContext(Dispatchers.IO) {
        db.readableDatabase.query("article", null, "uid = ?", arrayOf(uid), null, null, null)
            .use { if (it.moveToFirst()) it.toArticle() else null }
    }

    suspend fun articleByNumber(normUid: String, number: String): Article? =
        withContext(Dispatchers.IO) {
            db.readableDatabase.query(
                "article", null, "norm_uid = ? AND number = ?",
                arrayOf(normUid, number), null, null, "ord"
            ).use { if (it.moveToFirst()) it.toArticle() else null }
        }

    // ----------------------------------------------------------- Fase E (E5)

    /** Proposições com impacto detectado nesta norma; artigos vêm do detector E3. */
    suspend fun propositionsForNorm(normUid: String): List<Proposition> =
        withContext(Dispatchers.IO) {
            db.readableDatabase.rawQuery(
                """
                SELECT p.id, p.sigla, p.numero, p.ano, p.ementa, p.situacao,
                       p.situacao_tramitacao, p.data_situacao, p.data_atualizacao, p.url,
                       p.checked_at, t.norm_uid, t.article_numbers, t.method, t.evidence,
                       t.confidence, t.target_key, t.review_status, t.reviewed_by,
                       t.reviewed_at, t.evidence_url, t.review_note
                FROM proposition_target t
                JOIN proposition p ON p.id = t.proposition_id
                WHERE t.norm_uid = ?
                ORDER BY p.checked_at DESC, p.id
                """.trimIndent(),
                arrayOf(normUid)
            ).use { cursor ->
                val agrupado = linkedMapOf<String, Proposition>()
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val numeros = runCatching {
                        JSONArray(cursor.getString(12)).let { arr ->
                            (0 until arr.length()).map { arr.optString(it) }
                        }
                    }.getOrDefault(emptyList())
                    val alvo = PropositionTarget(
                        normUid = cursor.getString(11),
                        articleNumbers = numeros,
                        method = cursor.getString(13).orEmpty(),
                        evidence = cursor.getString(14).orEmpty(),
                        confidence = cursor.getString(15).orEmpty(),
                        targetKey = cursor.getString(16).orEmpty(),
                        reviewStatus = cursor.getString(17) ?: "PENDENTE",
                        reviewedBy = cursor.getString(18).orEmpty(),
                        reviewedAt = cursor.getString(19).orEmpty(),
                        evidenceUrl = cursor.getString(20).orEmpty(),
                        reviewNote = cursor.getString(21).orEmpty()
                    )
                    val anterior = agrupado[id]
                    if (anterior == null) {
                        agrupado[id] = Proposition(
                            id = id,
                            sigla = cursor.getString(1).orEmpty(),
                            numero = cursor.getString(2).orEmpty(),
                            ano = cursor.getString(3).orEmpty(),
                            ementa = cursor.getString(4).orEmpty(),
                            situacao = cursor.getString(5).orEmpty(),
                            situacaoTramitacao = cursor.getString(6).orEmpty(),
                            dataSituacao = cursor.getString(7),
                            dataAtualizacao = cursor.getString(8),
                            url = cursor.getString(9),
                            checkedAt = cursor.getString(10).orEmpty(),
                            targets = listOf(alvo)
                        )
                    } else {
                        agrupado[id] = anterior.copy(targets = anterior.targets + alvo)
                    }
                }
                agrupado.values.toList()
            }
        }

    /** C-09: contadores separados; `PENDENTE` nunca entra como impacto confirmado. */
    suspend fun propositionReviewCounts(normUid: String): Map<String, Int> =
        withContext(Dispatchers.IO) {
            db.readableDatabase.rawQuery(
                """
                SELECT COALESCE(review_status, 'PENDENTE') AS status, COUNT(*)
                FROM proposition_target
                WHERE norm_uid = ?
                GROUP BY status
                """.trimIndent(),
                arrayOf(normUid)
            ).use { cursor ->
                buildMap {
                    while (cursor.moveToNext()) put(cursor.getString(0), cursor.getInt(1))
                }
            }
        }

    /** Histórico datado de situações; linhas antigas nunca são apagadas. */
    suspend fun propositionStatuses(id: String): List<PropositionStatus> =
        withContext(Dispatchers.IO) {
            db.readableDatabase.query(
                "proposition_status_log",
                arrayOf("situacao", "data_situacao", "detected_at"),
                "proposition_id = ?", arrayOf(id), null, null,
                "data_situacao DESC, detected_at DESC"
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(PropositionStatus(
                            situacao = cursor.getString(0).orEmpty(),
                            dataSituacao = cursor.getString(1),
                            detectedAt = cursor.getString(2).orEmpty()
                        ))
                    }
                }
            }
        }

    // ----------------------------------------------------------- Fase F1 (F1)

    private fun Cursor.toJurisTarget(): JurisTarget = JurisTarget(
        refId = getString(0).orEmpty(),
        targetKey = getString(21).orEmpty(),
        normUid = getString(1).orEmpty(),
        articleUid = getString(2).orEmpty(),
        articleNumber = getString(3).orEmpty(),
        method = getString(4).orEmpty(),
        evidence = getString(5).orEmpty(),
        evidenceFile = "",
        reviewStatus = getString(20) ?: "PENDENTE",
        reviewedBy = getString(22).orEmpty(),
        reviewedAt = getString(23).orEmpty(),
        reviewNote = getString(24).orEmpty()
    )

    /** Índices da projeção F1 (ordem fixa, compartilhada pelas consultas). */
    private val jurisColumns = arrayOf(
        "j.ref_id", "j.norm_uid", "j.article_uid", "j.article_number",
        "j.juris_ref", "j.citation_text", "j.badge", "j.source", "j.process_number",
        "j.tribunal", "j.classe", "j.orgao_julgador", "j.relator", "j.redator",
        "j.assuntos", "j.movimentos", "j.evidence_url", "j.portal_url",
        "j.link_type", "j.checked_at", "j.review_status", "j.target_key",
        "j.reviewed_by", "j.reviewed_at", "j.review_note"
    )

    private fun List<JurisProcess>.comFavoritos(favoritos: Set<String>): List<JurisProcess> =
        map { processo ->
            val acompanhado = processo.targets.any { it.refId in favoritos }
            processo.copy(acompanhado = acompanhado)
        }

    private suspend fun consultarJuris(where: String?, argumentos: Array<String>): List<JurisProcess> =
        withContext(Dispatchers.IO) {
            val sql = """
                SELECT ${jurisColumns.joinToString(", ")}
                FROM juris_ref j
                ${if (where.isNullOrBlank()) "" else "WHERE $where"}
                ORDER BY j.checked_at DESC, j.juris_ref, j.ref_id
            """.trimIndent()
            val favoritos = jurisFavoritos()
            db.readableDatabase.rawQuery(sql, argumentos).use { cursor ->
                val agrupado = linkedMapOf<String, JurisProcess>()
                while (cursor.moveToNext()) {
                    val alvo = cursor.toJurisTarget()
                    val assuntos = runCatching {
                        JSONArray(cursor.getString(14).orEmpty()).let { arr ->
                            (0 until arr.length()).map { arr.optString(it) }
                        }
                    }.getOrDefault(emptyList())
                    val movimentos = runCatching {
                        JSONArray(cursor.getString(15).orEmpty()).let { arr ->
                            (0 until arr.length()).mapNotNull { i ->
                                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                                JurisMovement(
                                    data = item.optString("data"),
                                    descricao = item.optString("descricao")
                                )
                            }
                        }
                    }.getOrDefault(emptyList())
                    val chave = "${cursor.getString(8)}|${cursor.getString(16)}"
                    val existente = agrupado[chave]
                    if (existente == null) {
                        agrupado[chave] = JurisProcess(
                            refId = alvo.refId,
                            capaId = alvo.refId,
                            jurisRef = cursor.getString(4).orEmpty(),
                            numeroProcesso = cursor.getString(8).orEmpty(),
                            tribunal = cursor.getString(9).orEmpty(),
                            classe = cursor.getString(10).orEmpty(),
                            orgaoJulgador = cursor.getString(11).orEmpty(),
                            relator = cursor.getString(12).orEmpty(),
                            redator = cursor.getString(13).orEmpty(),
                            badge = cursor.getString(6) ?: "CURADO",
                            source = cursor.getString(7).orEmpty(),
                            evidenceUrl = cursor.getString(16).orEmpty(),
                            movementsUrl = cursor.getString(17).orEmpty(),
                            linkType = cursor.getString(18) ?: "tribunal-oficial",
                            checkedAt = cursor.getString(19).orEmpty(),
                            assuntos = assuntos,
                            movimentos = movimentos,
                            targets = listOf(alvo)
                        )
                    } else {
                        agrupado[chave] = existente.copy(
                            targets = existente.targets + alvo
                        )
                    }
                }
                agrupado.values.toList().comFavoritos(favoritos)
            }
        }

    /** Processos relacionados à norma; a relação veio de citação literal no asset. */
    suspend fun jurisRefsForNorm(normUid: String): List<JurisProcess> =
        consultarJuris("j.norm_uid = ?", arrayOf(normUid))

    /** Processos relacionados ao artigo exibido, nunca por inferência de tese. */
    suspend fun jurisRefsForArticle(articleUid: String): List<JurisProcess> =
        consultarJuris("j.article_uid = ?", arrayOf(articleUid))

    /** Área própria “Processos e julgados”. */
    suspend fun allJurisRefs(): List<JurisProcess> = consultarJuris(null, emptyArray())

    /** Cobertura e limitações vêm do snapshot; nunca são geradas em memória. */
    suspend fun jurisCoverage(): JurisCoverage = withContext(Dispatchers.IO) {
        val bruto = readData("juris/processos.json")
        val raiz = bruto?.let { runCatching { JSONObject(it) }.getOrNull() }
        val porTribunal = db.readableDatabase.rawQuery(
            "SELECT tribunal, COUNT(DISTINCT ref_id) FROM juris_ref GROUP BY tribunal ORDER BY tribunal",
            null
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getInt(1)) }
        }
        val lacunas = raiz?.optJSONArray("lacunas")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                "${item.optString("tribunal")}: ${item.optString("motivo")}"
            }
        } ?: emptyList()
        val cobertura = raiz?.optJSONObject("cobertura")
        JurisCoverage(
            declarada = cobertura?.optBoolean("declarada") ?: false,
            porTribunal = porTribunal,
            lacunas = lacunas,
            semTextoDecisorio = cobertura?.optBoolean("semTextoDecisorio") ?: false,
            semTeseInferida = cobertura?.optBoolean("semTeseInferida") ?: false
        )
    }

    suspend fun jurisFavoritos(): Set<String> = withContext(Dispatchers.IO) {
        db.readableDatabase.query(
            "juris_favorite", arrayOf("ref_id"), null, null, null, null, "ref_id"
        ).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0).orEmpty()) }
        }
    }

    /** Acompanhamento individual; o histórico de favoritos é somente aditivo. */
    suspend fun alternarJurisFavorito(refId: String): Boolean = withContext(Dispatchers.IO) {
        val writable = db.writableDatabase
        val existe = writable.rawQuery(
            "SELECT 1 FROM juris_favorite WHERE ref_id = ?", arrayOf(refId)
        ).use { it.moveToFirst() }
        if (existe) {
            writable.delete("juris_favorite", "ref_id = ?", arrayOf(refId))
            false
        } else {
            writable.insertOrThrow(
                "juris_favorite", null,
                ContentValues().apply {
                    put("ref_id", refId)
                    put("created_at", java.time.Instant.now().toString())
                }
            )
            true
        }
    }

    suspend fun noteCounts(normUid: String): Map<String, Int> = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery(
            """
            SELECT nt.article_uid, COUNT(*) FROM note nt
            JOIN article a ON a.uid = nt.article_uid
            WHERE a.norm_uid = ?
            GROUP BY nt.article_uid
            """.trimIndent(),
            arrayOf(normUid)
        ).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getInt(1)) }
        }
    }

    suspend fun bookmarks(normUid: String): Set<String> = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery(
            """
            SELECT b.article_uid FROM bookmark b
            JOIN article a ON a.uid = b.article_uid
            WHERE a.norm_uid = ?
            """.trimIndent(),
            arrayOf(normUid)
        ).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }

    suspend fun isBookmarked(uid: String): Boolean = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery(
            "SELECT 1 FROM bookmark WHERE article_uid = ?", arrayOf(uid)
        ).use { it.moveToFirst() }
    }

    suspend fun setBookmark(uid: String, on: Boolean) = withContext(Dispatchers.IO) {
        if (on) {
            db.writableDatabase.insertWithOnConflict(
                "bookmark", null,
                ContentValues().apply {
                    put("article_uid", uid)
                    put("created_at", System.currentTimeMillis())
                },
                SQLiteDatabase.CONFLICT_REPLACE
            )
        } else {
            db.writableDatabase.delete("bookmark", "article_uid = ?", arrayOf(uid))
        }
    }

    /** Remissões estruturadas de um dispositivo, com diploma e situação. */
    suspend fun remissoes(deviceUid: String): List<RemissaoDetalhe> = withContext(Dispatchers.IO) {
        val sql = """
            SELECT r.id, r.raw_text, r.qualifier, r.matched_text, r.status,
                   r.classification, r.note, dn.short_name, dn.title,
                   d.label, d.uid, d.text
            FROM legal_remission r
            LEFT JOIN legal_norm dn ON dn.uid = r.target_norm_uid
            LEFT JOIN legal_device d ON d.uid = r.target_device_uid
            WHERE r.source_device_uid = ?
            ORDER BY r.raw_text, r.id
            LIMIT 40
        """.trimIndent()
        db.readableDatabase.rawQuery(sql, arrayOf(deviceUid)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val diploma = if (cursor.isNull(7)) "" else cursor.getString(7)
                    val titulo = if (cursor.isNull(8)) "" else cursor.getString(8)
                    val texto = if (cursor.isNull(11)) "" else cursor.getString(11)
                    add(
                        RemissaoDetalhe(
                            id = cursor.getString(0),
                            rawText = cursor.getString(1),
                            qualifier = cursor.getString(2),
                            targetLabel = cursor.getString(3),
                            status = RemissionStatus.fromStorage(cursor.getString(4)),
                            classification = cursor.getString(5),
                            note = cursor.getString(6),
                            diploma = diploma.ifBlank { titulo },
                            targetUid = if (cursor.isNull(10)) null else cursor.getString(10),
                            excerpt = texto.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                        )
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------- busca

    suspend fun search(query: String, scopeNormUid: String?, exact: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.length < 2) return@withContext emptyList()
            val modo = SearchEngine.modo(q)
            val originais = LinkedHashMap<String, SearchHit>()
            val candidatos = ArrayList<Pair<String, HitKind>>()

            fun registrar(hits: List<SearchHit>, kind: HitKind) {
                hits.forEach { hit ->
                    if (originais.putIfAbsent(hit.article.uid, hit) == null) {
                        candidatos += hit.article.uid to kind
                    }
                }
            }

            // Atalhos para número de artigo e número de norma do catálogo. Não retornam
            // vazio: uma lei citada apenas no texto (ex.: "Lei nº 15.487, de 2026" dentro
            // de artigos do ECA/CP/CPP) não é uma norma do catálogo e precisa cair no FTS.
            val numero = FtsQuery.numeroDaConsulta(q, exact = false)
            if (numero != null) {
                val porNumero = searchByNumber(numero, scopeNormUid)
                if (porNumero.isNotEmpty()) {
                    registrar(porNumero, HitKind.DISPOSITIVO_LOCALIZADO)
                } else {
                    // Norma ausente do catálogo: o acerto é na citação no texto,
                    // não na existência local da norma.
                    registrar(buscarPelaNorma(numero, scopeNormUid), HitKind.MENCIONA_NORMA)
                }
            }

            if (candidatos.isEmpty()) {
                val match = FtsQuery.build(q, exact) ?: return@withContext emptyList()
                var hits = searchFts(match, q, scopeNormUid)
                if (hits.isEmpty() && exact && numero != null) {
                    // No modo exato "15.487/2026" vira a frase "15 487 2026", que não casa
                    // com "15.487, de 2026" (há o token "de" entre 487 e 2026). Para consultas
                    // numéricas, tenta os termos soltos antes de desistir.
                    FtsQuery.build(q, exact = false)?.let { solto ->
                        hits = searchFts(solto, q, scopeNormUid)
                    }
                }
                registrar(hits, HitKind.CORRESPONDENCIA_TEXTUAL)
            }

            // Fontes estruturadas v8: cada modo consulta uma relação indexada,
            // mantendo o FTS como base para texto livre.
            registrar(searchRelacoesV8(q, scopeNormUid, modo), when {
                modo == SearchMode.ALTERACAO -> HitKind.ALTERADO_PELA_NORMA
                modo == SearchMode.REMISSAO -> HitKind.REMISSAO
                modo == SearchMode.HISTORICO -> HitKind.REDECAO_HISTORICA
                modo == SearchMode.NORMA -> HitKind.NORMA_LOCALIZADA
                else -> HitKind.CLASSIFICACAO_TEMATICA
            })

            val legais = candidatos.map { (uid, kind) ->
                val hit = originais.getValue(uid)
                LegalHit(
                    uid = uid,
                    normUid = hit.article.normUid,
                    normShortName = hit.shortName,
                    normTitle = hit.normTitle,
                    label = hit.article.label,
                    snippet = hit.snippet,
                    kind = kind,
                    targetExists = hit.targetExists
                )
            }
            SearchEngine.preparar(legais, q)
                .mapNotNull { legal ->
                    originais[legal.uid]?.copy(
                        kind = legal.kind,
                        relation = legal.relation,
                        confidence = legal.confidence,
                        targetExists = legal.targetExists
                    )
                }
                .distinctBy { it.article.uid }
        }

    /**
     * Consultas às relações normalizadas do esquema v8. Nenhuma delas depende de
     * rede e todas usam índices; resultados duplicados são eliminados pelo
     * chamador. Quando não há relação estruturada, o FTS continua responsável
     * pelo resultado.
     */
    private fun searchRelacoesV8(
        q: String,
        scopeNormUid: String?,
        modo: SearchMode
    ): List<SearchHit> {
        val token = q.split(Regex("""\s+"""))
            .map { it.trim('"', '.', ',', ';', ':', '/', 'º', '°') }
            .firstOrNull { it.length >= 4 } ?: return emptyList()
        val like = "%$token%"
        val sql = when (modo) {
            SearchMode.ALTERACAO -> """
                SELECT DISTINCT a.uid, a.norm_uid, a.label, a.number, a.ord, a.division_path, a.text,
                       n.short_name, n.title
                FROM legal_amendment am
                JOIN legal_amendment_target t ON t.amendment_id = am.id
                JOIN legal_device d ON d.uid = t.device_uid
                JOIN article a ON a.uid = COALESCE(NULLIF(d.parent_uid, ''), d.uid)
                JOIN norm n ON n.uid = a.norm_uid
                WHERE (am.raw_note LIKE ? OR am.altering_norm_uid IN
                       (SELECT uid FROM legal_norm WHERE citation LIKE ?))
            """.trimIndent()
            SearchMode.REMISSAO -> """
                SELECT DISTINCT a.uid, a.norm_uid, a.label, a.number, a.ord, a.division_path, a.text,
                       n.short_name, n.title, r.target_device_uid IS NOT NULL
                FROM legal_remission r
                JOIN article a ON a.uid = r.source_device_uid
                JOIN norm n ON n.uid = a.norm_uid
                WHERE r.raw_text LIKE ? OR r.matched_text LIKE ?
            """.trimIndent()
            SearchMode.HISTORICO -> """
                SELECT DISTINCT a.uid, a.norm_uid, a.label, a.number, a.ord, a.division_path, a.text,
                       n.short_name, n.title
                FROM article_version v
                JOIN article a ON a.uid = v.article_uid
                JOIN norm n ON n.uid = a.norm_uid
                WHERE v.text LIKE ?
            """.trimIndent()
            SearchMode.NORMA -> """
                SELECT DISTINCT a.uid, a.norm_uid, a.label, a.number, a.ord,
                       COALESCE(d.path, '') AS division_path, a.text,
                       n.short_name, n.title
                FROM legal_norm_identifier i
                JOIN legal_device a ON a.norm_uid = i.norm_uid AND a.kind = 'ARTICLE'
                LEFT JOIN legal_division d ON d.uid = a.division_uid
                JOIN norm n ON n.uid = a.norm_uid
                WHERE i.value = ? OR i.raw LIKE ?
            """.trimIndent()
            else -> return emptyList()
        }
        val args = ArrayList<String>()
        repeat(if (modo == SearchMode.HISTORICO) 1 else 2) { args += like }
        val completa = buildString {
            append(sql)
            if (scopeNormUid != null) append(" AND a.norm_uid = ?")
            append(" LIMIT 20")
        }
        val finalArgs = if (scopeNormUid != null) args.toTypedArray() + scopeNormUid else args.toTypedArray()
        return try {
            db.readableDatabase.rawQuery(completa, finalArgs).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val article = cursor.toArticle()
                        add(
                            SearchHit(
                                article = article,
                                shortName = cursor.getString(7),
                                normTitle = cursor.getString(8),
                                snippet = snippet(article.text, q),
                                targetExists = if (modo == SearchMode.REMISSAO) cursor.getInt(9) != 0 else true
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchFts(match: String, query: String, scopeNormUid: String?): List<SearchHit> {
        val sql = buildString {
            append(
                """
                SELECT a.uid, a.norm_uid, a.label, a.number, a.ord, a.division_path, a.text,
                       n.short_name, n.title
                FROM article_fts
                JOIN article a ON a.uid = article_fts.article_uid
                JOIN norm n ON n.uid = a.norm_uid
                WHERE article_fts MATCH ?
                """.trimIndent()
            )
            if (scopeNormUid != null) append(" AND a.norm_uid = ?")
            append(" ORDER BY a.norm_uid, a.ord LIMIT 80")
        }
        val args = if (scopeNormUid != null) arrayOf(match, scopeNormUid) else arrayOf(match)

        return try {
            db.readableDatabase.rawQuery(sql, args).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val article = cursor.toArticle()
                        add(
                            SearchHit(
                                article = article,
                                shortName = cursor.getString(7),
                                normTitle = cursor.getString(8),
                                snippet = snippet(article.text, query)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Busca a norma (lei/decreto/emenda) pelo número extraído da consulta e
     * devolve os artigos daquela norma — cobre o caso de número legal com ano,
     * como `15.487/2026`, que não é o número de artigo.
     */
    private fun buscarPelaNorma(numero: String, scopeNormUid: String?): List<SearchHit> {
        val sql = buildString {
            append(
                """
                SELECT a.uid, a.norm_uid, a.label, a.number, a.ord, a.division_path, a.text,
                       n.short_name, n.title
                FROM article a
                JOIN norm n ON n.uid = a.norm_uid
                WHERE n.citation LIKE '%' || ? || '%'
                """.trimIndent()
            )
            if (scopeNormUid != null) append(" AND a.norm_uid = ?")
            append(" ORDER BY n.title, a.ord LIMIT 40")
        }
        val args = if (scopeNormUid != null) arrayOf(numero, scopeNormUid) else arrayOf(numero)
        return db.readableDatabase.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val article = cursor.toArticle()
                    add(
                        SearchHit(
                            article = article,
                            shortName = cursor.getString(7),
                            normTitle = cursor.getString(8),
                            snippet = snippet(article.text, article.label)
                        )
                    )
                }
            }
        }
    }

    private fun searchByNumber(number: String, scopeNormUid: String?): List<SearchHit> {
        val sql = buildString {
            append(
                """
                SELECT a.uid, a.norm_uid, a.label, a.number, a.ord, a.division_path, a.text,
                       n.short_name, n.title
                FROM article a
                JOIN norm n ON n.uid = a.norm_uid
                WHERE a.number = ?
                """.trimIndent()
            )
            if (scopeNormUid != null) append(" AND a.norm_uid = ?")
            append(" ORDER BY n.title, a.ord LIMIT 40")
        }
        val args = if (scopeNormUid != null) arrayOf(number, scopeNormUid) else arrayOf(number)
        return db.readableDatabase.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val article = cursor.toArticle()
                    add(
                        SearchHit(
                            article = article,
                            shortName = cursor.getString(7),
                            normTitle = cursor.getString(8),
                            snippet = snippet(article.text, article.label)
                        )
                    )
                }
            }
        }
    }

    private fun snippet(text: String, query: String): String {
        val plain = text.replace("**", "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val terms = query.split(Regex("""\s+"""))
            .map { it.trim('"', '.', ',', ';', ':', '(', ')') }
            .filter { it.length >= 3 }
            .distinct()

        var index = -1
        for (term in terms) {
            val found = plain.indexOf(term, ignoreCase = true)
            if (found >= 0 && (index < 0 || found < index)) index = found
        }
        if (index < 0) return if (plain.length <= 260) plain else plain.take(257) + "..."

        val start = (index - 90).coerceAtLeast(0)
        val end = (index + 170).coerceAtMost(plain.length)
        val prefix = if (start > 0) "..." else ""
        val suffix = if (end < plain.length) "..." else ""
        return prefix + plain.substring(start, end).trim() + suffix
    }

    // ------------------------------------------------------------------ anotações

    suspend fun notes(articleUid: String): List<Note> = withContext(Dispatchers.IO) {
        db.readableDatabase.query(
            "note", null, "article_uid = ?", arrayOf(articleUid), null, null, "updated_at DESC"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.toNote()) }
        }
    }

    suspend fun allNotes(): List<NoteWithContext> = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery(
            """
            SELECT nt.id, nt.article_uid, nt.body, nt.color, nt.created_at, nt.updated_at,
                   a.label, n.short_name, n.title
            FROM note nt
            JOIN article a ON a.uid = nt.article_uid
            JOIN norm n ON n.uid = a.norm_uid
            ORDER BY nt.updated_at DESC
            """.trimIndent(),
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        NoteWithContext(
                            note = Note(
                                id = cursor.getLong(0),
                                articleUid = cursor.getString(1),
                                body = cursor.getString(2),
                                color = cursor.getString(3),
                                createdAt = cursor.getLong(4),
                                updatedAt = cursor.getLong(5)
                            ),
                            articleLabel = cursor.getString(6),
                            shortName = cursor.getString(7),
                            normTitle = cursor.getString(8)
                        )
                    )
                }
            }
        }
    }

    suspend fun addNote(articleUid: String, body: String, color: String): Long =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            db.writableDatabase.insert(
                "note", null,
                ContentValues().apply {
                    put("article_uid", articleUid)
                    put("body", body.trim())
                    put("color", color)
                    put("created_at", now)
                    put("updated_at", now)
                }
            )
        }

    suspend fun deleteNote(id: Long) = withContext(Dispatchers.IO) {
        db.writableDatabase.delete("note", "id = ?", arrayOf(id.toString()))
    }

    // -------------------------------------------------------------- leitura

    suspend fun saveReading(normUid: String, articleUid: String) = withContext(Dispatchers.IO) {
        db.writableDatabase.insertWithOnConflict(
            "reading_state", null,
            ContentValues().apply {
                put("norm_uid", normUid)
                put("article_uid", articleUid)
                put("updated_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    suspend fun lastRead(): LastRead? = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery(
            """
            SELECT r.norm_uid, r.article_uid, r.updated_at, n.short_name, n.title, a.label
            FROM reading_state r
            JOIN norm n ON n.uid = r.norm_uid
            LEFT JOIN article a ON a.uid = r.article_uid
            ORDER BY r.updated_at DESC
            LIMIT 1
            """.trimIndent(),
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                LastRead(
                    normUid = cursor.getString(0),
                    articleUid = cursor.getString(1) ?: "",
                    shortName = cursor.getString(3),
                    normTitle = cursor.getString(4),
                    articleLabel = cursor.getString(5) ?: "",
                    updatedAt = cursor.getLong(2)
                )
            } else null
        }
    }

    /** Linha do tempo oficial do Senado para a norma (asset gerado em tempo de build). */
    suspend fun normTimeline(normUid: String): NormTimeline? = withContext(Dispatchers.IO) {
        SenadoTimeline.load(context)[normUid]
    }

    /** Atos oficiais que alteraram este artigo, segundo os Dados Abertos do Senado. */
    suspend fun officialEvents(normUid: String, articleNumber: String): List<LegalEvent> =
        withContext(Dispatchers.IO) {
            SenadoTimeline.load(context)[normUid]
                ?.articles
                ?.get(SenadoTimeline.key(articleNumber))
                .orEmpty()
        }

    /**
     * Eventos enriquecidos (tabela legal_event 1.6). Sem [articleNumber] retorna
     * os eventos da norma; com ele, apenas os que apontam para aquele artigo.
     */
    suspend fun enrichedEvents(
        normUid: String,
        articleNumber: String? = null
    ): List<LegalEvent> = withContext(Dispatchers.IO) {
        val columns = arrayOf(
            "e.event_id", "e.signed_at", "e.published_at", "e.operation",
            "e.target_key", "e.target_label", "e.effective_from",
            "COALESCE(e.norm_causa, '') AS event_norm", "e.note", "e.url"
        )
        val sql = buildString {
            append("SELECT ").append(columns.joinToString(", ")).append(" FROM legal_event e")
            if (articleNumber != null) append(" JOIN event_target t ON t.event_id = e.event_id")
            append(" WHERE e.norm_uid = ?")
            if (articleNumber != null) append(" AND t.target_key = ?")
            append(" GROUP BY e.event_id")
            append(" ORDER BY COALESCE(e.signed_at, e.effective_from, e.published_at, '') DESC")
        }
        val args = if (articleNumber == null) {
            arrayOf(normUid)
        } else {
            arrayOf(normUid, SenadoTimeline.key(articleNumber))
        }
        db.readableDatabase.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val signedAt = cursor.text("signed_at")
                    val effectiveFrom = cursor.text("effective_from")
                    val publishedAt = cursor.text("published_at")
                    add(
                        LegalEvent(
                            date = signedAt ?: effectiveFrom ?: publishedAt.orEmpty(),
                            norm = cursor.text("event_norm").orEmpty(),
                            note = cursor.text("note").orEmpty(),
                            url = cursor.text("url").orEmpty(),
                            id = cursor.text("event_id").orEmpty(),
                            signedAt = signedAt,
                            publishedAt = publishedAt,
                            operation = OperationKind.from(cursor.text("operation")),
                            targetKey = cursor.text("target_key"),
                            targetLabel = cursor.text("target_label")
                        )
                    )
                }
            }
        }
    }

    /** Histórico de redações deste dispositivo, gerado em tempo de build. */
    suspend fun history(articleUid: String): ArticleHistory? = withContext(Dispatchers.IO) {
        LawVersions.history(context, articleUid)
    }

    suspend fun versions(articleUid: String): List<ArticleVersion> = withContext(Dispatchers.IO) {
        db.readableDatabase.query(
            "article_version", null, "article_uid = ?", arrayOf(articleUid),
            null, null, "id ASC"
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ArticleVersion(
                            id = cursor.getLong(0),
                            text = cursor.getString(2),
                            hash = cursor.getString(3),
                            capturedAt = cursor.getLong(4)
                        )
                    )
                }
            }
        }
    }

    /** Histórico enriquecido do dispositivo, com todos os campos 1.6. */
    suspend fun articleHistory(articleUid: String): List<LawVersion> = withContext(Dispatchers.IO) {
        val columns = articleHistoryColumns()
        db.readableDatabase.query(
            "article_history", columns, "article_uid = ?", arrayOf(articleUid),
            null, null, "sequence ASC"
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        LawVersion(
                            sequence = cursor.intValue("sequence") ?: 0,
                            kind = LawVersion.kindFrom(cursor.text("kind")),
                            text = cursor.text("text"),
                            effectiveFrom = cursor.text("effective_from"),
                            effectiveTo = cursor.text("effective_to"),
                            normCausa = cursor.text("norm_causa"),
                            note = cursor.text("note"),
                            source = cursor.text("source"),
                            confidence = cursor.text("confidence"),
                            publishedAt = cursor.text("published_at"),
                            eventId = cursor.text("event_id"),
                            eventDate = cursor.text("event_date"),
                            signedAt = cursor.text("signed_at"),
                            operation = OperationKind.from(cursor.text("operation")),
                            targetKey = cursor.text("target_key"),
                            targetLabel = cursor.text("target_label"),
                            recoveryStatus = RecoveryStatus.from(cursor.text("recovery_status")),
                            verification = cursor.text("verification").toVerification(),
                            evidenceUrl = cursor.text("evidence_url"),
                            previousText = cursor.text("previous_text"),
                            nextText = cursor.text("next_text"),
                            rationale = cursor.text("rationale"),
                            effectsFrom = cursor.text("effects_from"),
                            effectsTo = cursor.text("effects_to"),
                            effectiveBasis = cursor.text("effective_basis")
                        )
                    )
                }
            }
        }
    }

    /** Nunca consulta colunas que não existem (DB v2 migrado, por exemplo). */
    private fun articleHistoryColumns(): Array<String> {
        val available = mutableSetOf<String>()
        db.readableDatabase.rawQuery("PRAGMA table_info(article_history)", null).use { cursor ->
            val index = cursor.getColumnIndex("name")
            if (index >= 0) {
                while (cursor.moveToNext()) available += cursor.getString(index)
            }
        }
        return HistorySchema.ARTICLE_HISTORY_COLUMNS
            .filter { it in available }
            .toTypedArray()
    }

    suspend fun stats(): Stats = withContext(Dispatchers.IO) {
        Stats(
            norms = countRows("norm"),
            articles = countRows("article"),
            notes = countRows("note"),
            retrieved = retrievedSnapshot()
        )
    }

    /** Variante 1.6: todas as contagens são dinâmicas (nunca assume 8 normas). */
    suspend fun statsDetailed(): HistoryStats = withContext(Dispatchers.IO) {
        HistoryStats(
            norms = countRows("norm"),
            articles = countRows("article"),
            notes = countRows("note"),
            retrieved = retrievedSnapshot(),
            events = countRows("legal_event"),
            eventTargets = countRows("event_target"),
            publications = countRows("publication"),
            sourceDocuments = countRows("source_document"),
            versions = countRows("article_history"),
            validityPeriods = countRows("validity_period"),
            verificationLogs = countRows("verification_log")
        )
    }

    private fun countRows(table: String): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    private fun retrievedSnapshot(): String =
        db.readableDatabase.rawQuery(
            "SELECT retrieved FROM norm WHERE retrieved != '' LIMIT 1", null
        ).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }

    private fun normCount(): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM norm", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    // ------------------------------------------------------------------- helpers

    private fun Cursor.text(name: String): String? {
        val index = getColumnIndex(name)
        return if (index < 0 || isNull(index)) null else getString(index)
    }

    private fun Cursor.intValue(name: String): Int? {
        val index = getColumnIndex(name)
        return if (index < 0 || isNull(index)) null else getInt(index)
    }

    private fun Cursor.toNorm() = Norm(
        uid = getString(getColumnIndexOrThrow("uid")),
        title = getString(getColumnIndexOrThrow("title")),
        shortName = getString(getColumnIndexOrThrow("short_name")),
        type = getString(getColumnIndexOrThrow("type")),
        date = getString(getColumnIndexOrThrow("date")).orEmpty(),
        status = getString(getColumnIndexOrThrow("status")).orEmpty(),
        ementa = getString(getColumnIndexOrThrow("ementa")).orEmpty(),
        source = getString(getColumnIndexOrThrow("source")).orEmpty(),
        citation = getString(getColumnIndexOrThrow("citation")).orEmpty(),
        retrieved = getString(getColumnIndexOrThrow("retrieved")).orEmpty(),
        articleCount = getInt(getColumnIndexOrThrow("article_count"))
    )

    private fun Cursor.toArticle() = Article(
        uid = getString(getColumnIndexOrThrow("uid")),
        normUid = getString(getColumnIndexOrThrow("norm_uid")),
        label = getString(getColumnIndexOrThrow("label")),
        number = getString(getColumnIndexOrThrow("number")),
        ord = getInt(getColumnIndexOrThrow("ord")),
        divisionPath = getString(getColumnIndexOrThrow("division_path")).orEmpty(),
        text = getString(getColumnIndexOrThrow("text")).orEmpty()
    )

    private fun Cursor.toNote() = Note(
        id = getLong(getColumnIndexOrThrow("id")),
        articleUid = getString(getColumnIndexOrThrow("article_uid")),
        body = getString(getColumnIndexOrThrow("body")),
        color = getString(getColumnIndexOrThrow("color")),
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at"))
    )

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
