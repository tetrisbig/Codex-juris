package com.codex.juris.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Linha do tempo legislativa oficial, gerada em tempo de build por
 * `tools/fetch_senado_timeline.py` a partir dos Dados Abertos do Senado.
 *
 * O JSON é embarcado em `assets/senado/timeline.json`; nada é consultado em
 * runtime. O arquivo tem cerca de 800 KB, então é lido uma única vez e mantido
 * em memória pelo processo.
 */
data class LegalEvent(
    val date: String = "",
    val norm: String = "",
    val note: String = "",
    val url: String = "",

    // ---- Campos 1.6 (todos opcionais; timeline 1.5 continua válida) ----
    val id: String = "",
    val signedAt: String? = null,
    val publishedAt: String? = null,
    val operation: OperationKind? = null,
    val targetKey: String? = null,
    val targetLabel: String? = null
) {
    /** ID determinístico para eventos antigos que não trazem `id`. */
    val stableId: String
        get() = id.nullIfBlank() ?: listOf(date, norm, note, url).joinToString("|")

    val isRevocation: Boolean
        get() = operation?.name?.startsWith("REVOGACAO") == true

    fun matches(operation: OperationKind? = null, targetKey: String? = null): Boolean {
        if (operation != null && this.operation != operation) return false
        if (targetKey != null && !this.targetKey.equals(targetKey, ignoreCase = true)) return false
        return true
    }
}

data class NormTimeline(
    val senadoId: String,
    val norma: String,
    val url: String,
    val vides: List<LegalEvent>,
    val articles: Map<String, List<LegalEvent>>
)

object SenadoTimeline {

    private const val ASSET = "senado/timeline.json"

    /** Tudo que vem depois da vírgula/§/inciso não faz parte da chave do artigo. */
    private val SUBDIVISION_BOUNDARY = Regex(
        """(?i)(?:[,;]|§|(?:\s+|^)(?:par[aá]grafo|inciso|al[ií]nea|item)\b)"""
    )

    @Volatile
    private var cache: Map<String, NormTimeline>? = null

    /**
     * Normaliza o número do artigo para a chave usada pelo Senado ("1.228" -> "1228").
     * Subdivisões (§, inciso, alínea, item) ficam de fora: a chave é sempre a do artigo.
     */
    fun key(number: String): String {
        val boundary = SUBDIVISION_BOUNDARY.find(number)
        val articleOnly = if (boundary == null) number else number.substring(0, boundary.range.first)
        return articleOnly.trim()
            .replace(Regex("""(?i)^arts?\.?\s*"""), "")
            .replace(".", "")
            .replace("º", "")
            .replace("°", "")
            .replace(Regex("""\s+"""), "")
            .uppercase()
    }

    /** Descarta o cache em memória após uma reingestão de dados. */
    fun clearCache() {
        synchronized(this) { cache = null }
    }

    fun load(context: Context): Map<String, NormTimeline> {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: parse(context).also { cache = it }
        }
    }

    private fun parse(context: Context): Map<String, NormTimeline> {
        val raw = DataFiles.read(context, ASSET) ?: return emptyMap()

        return try {
            val norms = JSONObject(raw).optJSONObject("norms") ?: return emptyMap()
            buildMap {
                norms.keys().forEach { uid ->
                    val norm = norms.optJSONObject(uid) ?: return@forEach
                    put(uid, runCatching { norm.toTimeline() }.getOrElse {
                        NormTimeline(
                            senadoId = norm.optText("senado_id").orEmpty(),
                            norma = norm.optText("norma").orEmpty(),
                            url = norm.optText("url").orEmpty(),
                            vides = emptyList(),
                            articles = emptyMap()
                        )
                    })
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun JSONObject.toTimeline(): NormTimeline {
        val articlesJson = optJSONObject("articles")
        val articles = buildMap {
            articlesJson?.keys()?.forEach { number ->
                val events = articlesJson.optJSONArray(number).toEvents()
                if (events.isNotEmpty()) put(number, events)
            }
        }
        return NormTimeline(
            senadoId = optText("senado_id").orEmpty(),
            norma = optText("norma").orEmpty(),
            url = optText("url").orEmpty(),
            vides = optJSONArray("vides").toEvents(),
            articles = articles
        )
    }

    // ------------------------------------------------------------- filtros

    /** Filtra eventos por operação e/ou chave de destino (artigo ou subdivisão). */
    fun filterEvents(
        events: List<LegalEvent>,
        operation: OperationKind? = null,
        targetKey: String? = null
    ): List<LegalEvent> = events.filter { it.matches(operation, targetKey) }
}

fun List<LegalEvent>.withOperation(operation: OperationKind): List<LegalEvent> =
    filter { it.operation == operation }

fun List<LegalEvent>.withTargetKey(targetKey: String): List<LegalEvent> =
    filter { it.targetKey.equals(targetKey, ignoreCase = true) }

fun List<LegalEvent>.revocations(): List<LegalEvent> = filter { it.isRevocation }

/** Parse tolerante de um evento da timeline (usado também na ingestão em banco). */
internal fun JSONObject.toLegalEvent(): LegalEvent? {
    val norm = optText("norm") ?: return null
    return LegalEvent(
        date = optText("date").orEmpty(),
        norm = norm,
        note = optText("note").orEmpty(),
        url = optText("url").orEmpty(),
        id = optText("id").orEmpty(),
        signedAt = optText("signedAt"),
        publishedAt = optText("publishedAt"),
        operation = OperationKind.from(optText("operation")),
        targetKey = optText("targetKey"),
        targetLabel = optText("targetLabel")
    )
}

private fun JSONArray?.toEvents(): List<LegalEvent> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            val item = optJSONObject(index) ?: continue
            val event = runCatching { item.toLegalEvent() }.getOrNull() ?: continue
            add(event)
        }
    }
}
