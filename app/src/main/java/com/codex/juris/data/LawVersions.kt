package com.codex.juris.data

import android.content.Context
import org.json.JSONObject

/**
 * Histórico de redações por artigo, gerado em tempo de build por
 * `tools/fetch_redacoes.py` a partir do Portal do Planalto e dos Dados Abertos
 * do Senado. O JSON é embarcado em `assets/lawversions/history.json`; o app
 * apenas o lê (offline) com cache em memória.
 */
object LawVersions {

    private const val ASSET = "lawversions/history.json"

    @Volatile
    private var cache: Map<String, ArticleHistory>? = null

    /** Permite descartar o cache após uma reingestão (sem efeito na leitura normal). */
    fun clearCache() {
        synchronized(this) { cache = null }
    }

    fun load(context: Context): Map<String, ArticleHistory> {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: parse(context).also { cache = it }
        }
    }

    fun history(context: Context, articleUid: String): ArticleHistory? =
        load(context)[articleUid]

    private fun parse(context: Context): Map<String, ArticleHistory> {
        val raw = try {
            context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            return emptyMap()
        }
        return try {
            parseRaw(raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** Parse puro (sem Android), também usado pelos testes de regressão. */
    internal fun parseRaw(raw: String): Map<String, ArticleHistory> = try {
        val root = JSONObject(raw)
        val entries = root.optJSONObject("entries") ?: return emptyMap()
        val result = mutableMapOf<String, ArticleHistory>()
        entries.keys().forEach { articleUid ->
            val entry = entries.optJSONObject(articleUid) ?: return@forEach
            result[articleUid] = runCatching { entry.toHistory() }
                .getOrElse {
                    ArticleHistory(
                        normUid = entry.optText("normUid").orEmpty(),
                        articleUid = articleUid,
                        number = entry.optText("number").orEmpty(),
                        label = entry.optText("label").orEmpty(),
                        current = null,
                        versions = emptyList()
                    )
                }
        }
        result
    } catch (_: Exception) {
        emptyMap()
    }

    private fun JSONObject.toHistory(): ArticleHistory {
        val versionsJson = optJSONArray("versions")
        val versions = if (versionsJson == null) {
            emptyList()
        } else {
            (0 until versionsJson.length()).mapNotNull { index ->
                val v = versionsJson.optJSONObject(index) ?: return@mapNotNull null
                runCatching { v.toLawVersion() }.getOrNull()
            }
        }
        val currentJson = optJSONObject("current")
        return ArticleHistory(
            normUid = optText("normUid").orEmpty(),
            articleUid = optText("articleUid").nullIfBlank() ?: "",
            number = optText("number").orEmpty(),
            label = optText("label").orEmpty(),
            current = currentJson?.let { runCatching { it.toLawVersion() }.getOrNull() },
            versions = versions
        )
    }
}

/** Leitura tolerante de strings: blank (ou valor não textual) vira null. */
internal fun JSONObject.optText(key: String): String? =
    runCatching { optString(key) }.getOrNull().nullIfBlank()

/** Converte um objeto de versão do history.json em [LawVersion], sem lançar. */
internal fun JSONObject.toLawVersion(): LawVersion = LawVersion(
    sequence = runCatching { optInt("sequence", 0) }.getOrDefault(0),
    kind = LawVersion.kindFrom(optText("kind")),
    text = optText("text"),
    // "from"/"to" legados são as datas de vigência; os nomes novos têm precedência.
    effectiveFrom = optText("effectiveFrom") ?: optText("from"),
    effectiveTo = optText("effectiveTo") ?: optText("to"),
    normCausa = optText("normCausa"),
    note = optText("note"),
    source = optText("source"),
    confidence = optText("confidence"),
    publishedAt = optText("publishedAt"),
    eventId = optText("eventId"),
    eventDate = optText("eventDate"),
    signedAt = optText("signedAt"),
    operation = OperationKind.from(optText("operation")),
    targetKey = optText("targetKey"),
    targetLabel = optText("targetLabel"),
    recoveryStatus = RecoveryStatus.from(optText("recoveryStatus")),
    verification = optJSONObject("verification")?.toVerification(),
    evidenceUrl = optText("evidenceUrl"),
    previousText = optText("previousText"),
    nextText = optText("nextText"),
    rationale = optText("rationale"),
    effectsFrom = optText("effectsFrom"),
    effectsTo = optText("effectsTo"),
    effectiveBasis = optText("effectiveBasis")
)

private fun JSONObject.toVerification(): VersionVerification? {
    val parsed = VersionVerification(
        source = optText("source"),
        text = optText("text"),
        association = optText("association"),
        dates = optText("dates")
    )
    return if (parsed.isEmpty) null else parsed
}

/** Serialização compacta para a coluna `verification` do banco. */
internal fun VersionVerification?.toStorage(): String? {
    if (this == null || isEmpty) return null
    return JSONObject().apply {
        source?.let { put("source", it) }
        text?.let { put("text", it) }
        association?.let { put("association", it) }
        dates?.let { put("dates", it) }
    }.toString()
}

/** Leitura da coluna `verification` do banco (tolerante a JSON antigo/incompleto). */
internal fun String?.toVerification(): VersionVerification? {
    val raw = this.nullIfBlank() ?: return null
    return try {
        JSONObject(raw).toVerification()
    } catch (_: Exception) {
        null
    }
}
