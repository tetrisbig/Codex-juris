package com.codex.juris.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.Article
import com.codex.juris.data.ArticleVersion
import com.codex.juris.data.EffectiveBasis
import com.codex.juris.data.LawRepository
import com.codex.juris.data.LawVersion
import com.codex.juris.data.LegalEvent
import com.codex.juris.data.Norm
import com.codex.juris.data.Proposition
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjChip
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.DiffKind
import com.codex.juris.ui.IconAction
import com.codex.juris.ui.LawText
import com.codex.juris.ui.MetaBadge
import com.codex.juris.ui.canCompareVersions
import com.codex.juris.ui.chronologicalPair
import com.codex.juris.ui.diffWordsResult
import com.codex.juris.ui.formatIsoDate
import com.codex.juris.ui.theme.Cj

private data class Amendment(val year: String, val description: String)

private val amendmentRegex = Regex(
    """\((Redação dada|Incluído|Incluída|Revogado|Revogada|Alterado|Alterada|Vide)[^)]*\)"""
)

/** Uma linha única que cruza o ato oficial com a redação recuperada (quando houver). */
private data class TimelineEntry(
    val key: String,
    val sortKey: String,
    val signedAt: String?,
    val publishedAt: String?,
    val effectiveDate: String?,
    val effectiveBasis: String?,
    val norm: String,
    val device: String?,
    val operation: String?,
    val sourceLabel: String?,
    val sourceUrl: String?,
    val verification: String,
    val historyIndex: Int?,
    val hasText: Boolean,
    val event: LegalEvent?
)

/** Acesso tolerante aos campos 1.6: funciona com o modelo 1.5 também. */
private fun Any?.fieldValue(name: String): Any? {
    if (this == null) return null
    val cls = javaClass
    val capital = name.replaceFirstChar { if (it.isLowerCase()) it.uppercaseChar() else it }
    for (method in listOf("get$capital", "is$capital", name)) {
        runCatching { cls.getMethod(method).invoke(this) }.getOrNull()?.let { return it }
    }
    var current: Class<*>? = cls
    while (current != null) {
        val declaring = current
        runCatching {
            declaring.getDeclaredField(name).apply { isAccessible = true }.get(this)
        }.getOrNull()?.let { return it }
        current = declaring.superclass
    }
    return null
}

private fun Any?.stringField(name: String): String? =
    fieldValue(name)?.toString()?.trim()?.takeIf { it.isNotBlank() }

private fun dateKey(value: String?): String {
    val s = value?.trim().orEmpty()
    if (s.isEmpty()) return "9999"
    return when {
        Regex("""^\d{2}/\d{2}/\d{4}$""").matches(s) ->
            s.split("/").reversed().joinToString("-")

        s.length >= 10 && s[4] == '-' -> s.take(10)
        else -> s
    }
}

private fun displayDate(value: String?): String =
    value?.takeIf { it.isNotBlank() }?.let { formatIsoDate(it) } ?: "não informada"

private fun prettyOperation(value: String?): String? {
    val raw = value?.trim().orEmpty()
    if (raw.isEmpty()) return null
    return when (raw.uppercase()) {
        "REDACAO" -> "Redação"
        "INCLUSAO" -> "Inclusão"
        "REVOGACAO_TOTAL" -> "Revogação total"
        "REVOGACAO_PARCIAL" -> "Revogação parcial"
        "REVOGACAO_PARAGRAFO" -> "Revogação de parágrafo"
        "REVOGACAO_INCISO" -> "Revogação de inciso"
        "REVOGACAO_ALINEA" -> "Revogação de alínea"
        "REVOGACAO_ITEM" -> "Revogação de item"
        "SUPRESSAO" -> "Supressão"
        "RENUMERACAO" -> "Renumeração"
        "ALTERACAO_SEM_TEXTO" -> "Alteração sem texto"
        else -> raw
    }
}

private fun verificationLabel(version: LawVersion?): String {
    if (version == null) return "não verificada"
    val verification = version.fieldValue("verification")
    val status = version.stringField("recoveryStatus")?.let {
        when (it.uppercase()) {
            "CONFIRMED_FULL" -> "confirmada (texto integral)"
            "CONFIRMED_PARTIAL" -> "confirmada (texto parcial)"
            "EVENT_ONLY" -> "somente evento; texto não confirmado"
            "RECONSTRUCTED" -> "reconstruída; texto não confirmado"
            "UNVERIFIED" -> "não verificada"
            else -> it
        }
    } ?: version.confidence?.takeIf { it.isNotBlank() } ?: "estado não informado"
    val textStatus = verification.stringField("text") ?: version.stringField("verificationText")
    val association = verification.stringField("association")
    val dates = verification.stringField("dates")
    return buildList {
        add(status)
        textStatus?.let { add("texto: $it") }
        association?.let { add("associação: $it") }
        dates?.let { add("datas: $it") }
    }.joinToString(" · ")
}

private fun sourceUrl(version: LawVersion?, event: LegalEvent?): String? = listOf(
    event?.url,
    version?.stringField("evidenceUrl"),
    version?.stringField("source"),
    version?.fieldValue("verification")?.stringField("source")
).firstOrNull { it?.startsWith("http", ignoreCase = true) == true }

private fun operationOf(version: LawVersion?, event: LegalEvent?): String? =
    prettyOperation(version.stringField("operation") ?: event.stringField("operation"))
        ?: event?.note?.takeIf { it.isNotBlank() }
        ?: version?.note?.takeIf { it.isNotBlank() }
        ?: when (version?.kind) {
            com.codex.juris.data.VersionKind.CURRENT -> "Redação vigente"
            com.codex.juris.data.VersionKind.ORIGINAL -> "Redação original"
            com.codex.juris.data.VersionKind.ALTERED -> "Alteração de redação"
            com.codex.juris.data.VersionKind.REVOKED -> "Revogação"
            else -> null
        }

private fun eventKey(event: LegalEvent): String = listOf(
    event.stringField("id").orEmpty(),
    event.date.take(10),
    event.norm.trim(),
    event.note.trim()
).joinToString("|")

private fun mergeEvents(official: List<LegalEvent>, enriched: List<LegalEvent>): List<LegalEvent> {
    val merged = LinkedHashMap<String, LegalEvent>()
    enriched.forEach { merged[eventKey(it)] = it }
    official.forEach { merged.putIfAbsent(eventKey(it), it) }
    return merged.values.toList()
}

private fun findHistoryIndex(history: List<LawVersion>, event: LegalEvent): Int? {
    val eventId = event.stringField("id")
    val signed = event.stringField("signedAt")
    val published = event.stringField("publishedAt")
    val operation = event.stringField("operation")
    val targetKey = event.stringField("targetKey")
    val year = Regex("""\b(19|20)\d{2}\b""").find(event.norm)?.value

    return history.indices.firstOrNull { index ->
        val version = history[index]
        val versionId = version.stringField("eventId")
        val versionSigned = version.stringField("signedAt") ?: version.stringField("eventDate")
        val versionPublished = version.stringField("publishedAt")
        val versionOperation = version.stringField("operation")
        val versionTarget = version.stringField("targetKey")
        val versionNorm = version.normCausa.orEmpty()
        val versionNote = version.note.orEmpty()
        when {
            eventId != null && versionId == eventId -> true
            signed != null && (
                versionSigned == signed ||
                    versionPublished == signed ||
                    version.effectiveFrom == signed
                ) -> true

            published != null && (versionPublished == published || versionSigned == published) -> true
            targetKey != null && versionTarget == targetKey -> true
            operation != null && versionOperation == operation -> true
            event.norm.isNotBlank() && versionNorm.contains(event.norm, ignoreCase = true) &&
                event.note.isNotBlank() && versionNote.contains(event.note, ignoreCase = true) -> true
            year != null && (versionNorm.contains(year) || versionNote.contains(year)) &&
                event.note.isNotBlank() && versionNote.contains(event.note, ignoreCase = true) -> true
            else -> false
        }
    }
}

private fun entryOf(event: LegalEvent?, version: LawVersion?, historyIndex: Int?): TimelineEntry {
    val signed = event.stringField("signedAt")
        ?: version.stringField("signedAt")
        ?: version.stringField("eventDate")
        ?: event?.date?.takeIf { it.isNotBlank() }
    val published = event.stringField("publishedAt") ?: version.stringField("publishedAt")
    val effective = version?.effectiveFrom ?: version.stringField("effectsFrom")
    val norm = event?.norm?.takeIf { it.isNotBlank() }
        ?: version?.normCausa?.takeIf { it.isNotBlank() }
        ?: "Norma não informada"
    val url = sourceUrl(version, event)
    return TimelineEntry(
        key = listOf(
            event?.let(::eventKey).orEmpty(),
            historyIndex?.toString().orEmpty(),
            effective.orEmpty()
        ).joinToString("|"),
        sortKey = dateKey(signed ?: published ?: effective),
        signedAt = signed,
        publishedAt = published,
        effectiveDate = effective,
        effectiveBasis = version?.effectiveBasis ?: version.stringField("effectiveBasis"),
        norm = norm,
        device = event.stringField("targetLabel") ?: version.stringField("targetLabel")
            ?: event.stringField("targetKey") ?: version.stringField("targetKey"),
        operation = operationOf(version, event),
        sourceLabel = version.fieldValue("verification").stringField("source")
            ?: version.stringField("evidenceUrl")
            ?: url
            ?: version?.source,
        sourceUrl = url,
        verification = verificationLabel(version),
        historyIndex = historyIndex,
        hasText = !version?.text.isNullOrBlank(),
        event = event
    )
}

private fun buildTimeline(events: List<LegalEvent>, history: List<LawVersion>): List<TimelineEntry> {
    val used = HashSet<Int>()
    val entries = ArrayList<TimelineEntry>(events.size + history.size)
    events.forEach { event ->
        val index = findHistoryIndex(history, event)?.takeIf { it !in used }
        if (index != null) used.add(index)
        entries.add(entryOf(event, index?.let { history.getOrNull(it) }, index))
    }
    history.forEachIndexed { index, version ->
        if (index !in used) entries.add(entryOf(null, version, index))
    }
    return entries.sortedBy { it.sortKey }
}

/** Só abre links oficiais das duas casas; nunca inventa URL a partir do ID. */
private fun urlOficial(url: String?): Boolean {
    if (url.isNullOrBlank() || !url.startsWith("https://")) return false
    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("").lowercase()
    return host == "camara.leg.br" || host.endsWith(".camara.leg.br") ||
        host == "senado.leg.br" || host.endsWith(".senado.leg.br") ||
        host == "senado.gov.br" || host.endsWith(".senado.gov.br")
}

/** Artigos vazios significam impacto na norma inteira, não em artigo específico. */
private fun artigoCorresponde(proposicao: Proposition, numero: String): Boolean {
    // C-09: alvo rejeitado pelo revisor não pode fazer a proposição aparecer como impacto.
    val ativos = proposicao.targets.filter { it.reviewStatus != "REJEITADO" }
    if (ativos.isEmpty()) return false
    val comArtigo = ativos.filter { it.articleNumbers.isNotEmpty() }
    if (comArtigo.isEmpty()) return true
    val numeroSimples = numero.trim().trimStart('0').ifEmpty { "0" }
    return comArtigo.any { alvo ->
        alvo.articleNumbers.any { candidato ->
            candidato.trim().trimStart('0').ifEmpty { "0" } == numeroSimples
        }
    }
}

/**
 * E4: área “Em trâmite” lida somente do banco local (asset/OTA). Sem rede na UI,
 * sem status inferido e sem texto legal alterado. Status inesperado é tratado
 * como não confirmado — nunca é exibido como trâmite confirmado.
 */
@Composable
private fun TramitacaoCard(
    proposicoes: List<Proposition>,
    contagens: Map<String, Int>,
    numeroArtigo: String,
) {
    val context = LocalContext.current
    val estados = setOf("EM_TRAMITE", "ENCERRADA", "DESCONHECIDA")
    val visiveis = proposicoes.filter { proposta ->
        proposta.situacaoTramitacao == "EM_TRAMITE" && artigoCorresponde(proposta, numeroArtigo)
    }
    val naoConfirmadas = proposicoes.count { proposta ->
        proposta.situacaoTramitacao !in estados || proposta.situacaoTramitacao == "DESCONHECIDA"
    }
    val verificadaEm = proposicoes.map { it.checkedAt }
        .filter { it.isNotBlank() }.maxOrNull()
    val rejeitados = proposicoes.flatMap { proposta ->
        proposta.targets.filter { it.reviewStatus == "REJEITADO" }.map { alvo ->
            "${proposta.sigla} ${proposta.numero}/${proposta.ano}".trim() to alvo
        }
    }
    val pendentes = contagens["PENDENTE"] ?: 0
    val confirmados = contagens["CONFIRMADO"] ?: 0

    CjCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Em trâmite",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Cj.OnSurface
            )
            Text(
                if (verificadaEm == null) "Verificada em: não registrado"
                else "Verificada em ${formatIsoDate(verificadaEm)}",
                fontSize = 10.sp,
                color = Cj.OnSurfaceVariant
            )
            Text(
                "Impactos nesta norma: $pendentes detectado(s) não revisado(s) · " +
                    "$confirmados confirmado(s) por revisor · " +
                    "${rejeitados.size} rejeitado(s) em quarentena",
                fontSize = 10.sp,
                color = Cj.OnSurfaceVariant
            )
            if (visiveis.isEmpty()) {
                Text(
                    "Nenhuma proposição em trâmite registrada para este dispositivo.",
                    fontSize = 11.sp,
                    color = Cj.OnSurfaceVariant
                )
            } else {
                visiveis.take(5).forEach { proposta ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${proposta.sigla} ${proposta.numero}/${proposta.ano}".trim(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Cj.OnSurface
                        )
                        Text(
                            proposta.situacao.ifBlank { "Situação não informada pela fonte" },
                            fontSize = 10.sp,
                            color = Cj.OnSurfaceVariant
                        )
                        val ativos = proposta.targets.filter { it.reviewStatus != "REJEITADO" }
                        val confirmado = ativos.firstOrNull { it.reviewStatus == "CONFIRMADO" }
                        if (confirmado != null) {
                            val data = if (confirmado.reviewedAt.length >= 10)
                                formatIsoDate(confirmado.reviewedAt).take(5)
                            else "data não informada"
                            Text(
                                "Confirmado por revisor ($data)",
                                fontSize = 10.sp,
                                color = Cj.OnSurface
                            )
                            if (urlOficial(confirmado.evidenceUrl)) {
                                Text(
                                    "Evidência conferida (site oficial)",
                                    fontSize = 10.sp,
                                    color = Cj.Primary,
                                    textDecoration = TextDecoration.Underline,
                                    modifier = Modifier.clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW,
                                                    Uri.parse(confirmado.evidenceUrl))
                                            )
                                        }
                                    }
                                )
                            }
                        }
                        if (ativos.any { it.reviewStatus == "PENDENTE" }) {
                            Text(
                                "Detectado — não revisado",
                                fontSize = 10.sp,
                                color = Cj.OnSurfaceVariant
                            )
                        }
                        if (urlOficial(proposta.url)) {
                            Text(
                                "Abrir no site oficial",
                                fontSize = 10.sp,
                                color = Cj.Primary,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier.clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(proposta.url))
                                        )
                                    }
                                }
                            )
                        } else {
                            Text(
                                "Link oficial indisponível",
                                fontSize = 10.sp,
                                color = Cj.OnSurfaceVariant
                            )
                        }
                    }
                }
                if (visiveis.size > 5) {
                    Text(
                        "+ ${visiveis.size - 5} proposição(ões) no acervo local.",
                        fontSize = 10.sp,
                        color = Cj.OnSurfaceVariant
                    )
                }
            }
            if (rejeitados.isNotEmpty()) {
                Text(
                    "Quarentena de impacto — rejeitado pelo revisor, não exibido como impacto:",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.OnSurfaceVariant
                )
                rejeitados.take(3).forEach { (rotulo, alvo) ->
                    val motivo = alvo.reviewNote.ifBlank { "sem motivo registrado" }
                    Text(
                        "$rotulo — $motivo",
                        fontSize = 10.sp,
                        color = Cj.OnSurfaceVariant
                    )
                }
                if (rejeitados.size > 3) {
                    Text(
                        "+ ${rejeitados.size - 3} alvo(s) em quarentena no acervo local.",
                        fontSize = 10.sp,
                        color = Cj.OnSurfaceVariant
                    )
                }
            }
            if (naoConfirmadas > 0) {
                Text(
                    "$naoConfirmadas proposição(ões) sem situação confirmada não exibidas.",
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun CompareScreen(
    repo: LawRepository,
    articleUid: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var article by remember { mutableStateOf<Article?>(null) }
    var norm by remember { mutableStateOf<Norm?>(null) }
    var versions by remember { mutableStateOf<List<ArticleVersion>>(emptyList()) }
    var officialEvents by remember { mutableStateOf<List<LegalEvent>>(emptyList()) }
    var enrichedEvents by remember { mutableStateOf<List<LegalEvent>>(emptyList()) }
    var showAllEvents by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(0) }
    var history by remember { mutableStateOf<List<LawVersion>>(emptyList()) }
    var selectedVersionIndex by remember { mutableStateOf(0) }
    var yearFrom by remember { mutableStateOf("") }
    var yearTo by remember { mutableStateOf("") }
    var normFilter by remember { mutableStateOf("") }
    var operationFilter by remember { mutableStateOf("Todas") }
    var selectedEntryKey by remember { mutableStateOf<String?>(null) }
    var diffPair by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var proposicoes by remember { mutableStateOf<List<Proposition>>(emptyList()) }
    var contagensRevisao by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    LaunchedEffect(articleUid) {
        val loaded = repo.article(articleUid)
        article = loaded
        norm = loaded?.let { repo.norm(it.normUid) }
        versions = repo.versions(articleUid)
        officialEvents = loaded?.let { repo.officialEvents(it.normUid, it.number) }.orEmpty()
        enrichedEvents = loaded?.let { loadedArticle ->
            runCatching { repo.enrichedEvents(loadedArticle.normUid, loadedArticle.number) }
                .getOrDefault(emptyList())
        }.orEmpty()
        history = repo.articleHistory(articleUid)
        proposicoes = loaded?.let { artigoCarregado ->
            runCatching { repo.propositionsForNorm(artigoCarregado.normUid) }
                .getOrDefault(emptyList())
        }.orEmpty()
        contagensRevisao = loaded?.let { artigoCarregado ->
            runCatching { repo.propositionReviewCounts(artigoCarregado.normUid) }
                .getOrDefault(emptyMap())
        }.orEmpty()
        if (history.isNotEmpty()) selectedVersionIndex = history.lastIndex
        diffPair = null
        selectedEntryKey = null
    }

    val currentArticle = article
    val currentNorm = norm

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(Icons.Filled.ArrowBack, "Voltar", onBack)
            Text(
                "Comparação de versões",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Cj.OnSurface
            )
            Spacer(Modifier.weight(1f))
            if (currentArticle != null) {
                MetaBadge(currentArticle.label)
            }
        }

        CjDivider()

        if (currentArticle == null || currentNorm == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Artigo não encontrado.", fontSize = 13.sp, color = Cj.OnSurfaceVariant)
            }
            return@Column
        }

        val amendments = remember(currentArticle.text) {
            amendmentRegex.findAll(currentArticle.text)
                .map { it.value.removeSurrounding("(", ")") }
                .distinct()
                .map { text ->
                    val year = Regex("""\b(19|20)\d{2}\b""").find(text)?.value.orEmpty()
                    Amendment(year, text)
                }
                .toList()
        }

        val timeline = remember(officialEvents, enrichedEvents, history) {
            buildTimeline(mergeEvents(officialEvents, enrichedEvents), history)
        }
        val operationOptions = remember(timeline) {
            buildList {
                add("Todas")
                timeline.mapNotNull { it.operation }.distinct().take(8).forEach { add(it) }
            }
        }
        val filteredTimeline = remember(
            timeline, yearFrom, yearTo, normFilter, operationFilter
        ) {
            val from = yearFrom.toIntOrNull()
            val to = yearTo.toIntOrNull()
            timeline.filter { entry ->
                val year = entry.sortKey.take(4).toIntOrNull()
                val inPeriod = (from == null || year == null || year >= from) &&
                    (to == null || year == null || year <= to)
                val inNorm = normFilter.isBlank() ||
                    entry.norm.contains(normFilter.trim(), ignoreCase = true) ||
                    entry.device?.contains(normFilter.trim(), ignoreCase = true) == true
                val inOperation = operationFilter == "Todas" ||
                    entry.operation?.equals(operationFilter, ignoreCase = true) == true
                inPeriod && inNorm && inOperation
            }
        }

        val oldVersion = versions.getOrNull(versions.size - 2)
        val newVersion = versions.lastOrNull()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetaBadge(currentNorm.shortName)
                Spacer(Modifier.size(6.dp))
                MetaBadge(currentArticle.label)
                Spacer(Modifier.size(6.dp))
                Text(
                    currentNorm.citation,
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    color = Cj.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TramitacaoCard(proposicoes, contagensRevisao, currentArticle.number)

            if (oldVersion != null && newVersion != null && oldVersion.hash != newVersion.hash) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Cj.SurfaceContainer, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "DE",
                            fontFamily = Cj.Mono,
                            fontSize = 9.sp,
                            color = Cj.OnSurfaceVariant
                        )
                        Text(
                            "Versão de ${formatIsoDate(isoFrom(oldVersion.capturedAt))}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Cj.OnSurface
                        )
                    }
                    Text("→", color = Cj.Primary, fontSize = 16.sp)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            "PARA",
                            fontFamily = Cj.Mono,
                            fontSize = 9.sp,
                            color = Cj.OnSurfaceVariant
                        )
                        Text(
                            "Versão de ${formatIsoDate(isoFrom(newVersion.capturedAt))}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Cj.Success
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CjChip("Unificado", mode == 0) { mode = 0 }
                    CjChip("Empilhado", mode == 1) { mode = 1 }
                    CjChip("Apenas alterações", mode == 2) { mode = 2 }
                }

                when (mode) {
                    0 -> DiffCard(oldVersion.text, newVersion.text)
                    1 -> {
                        CjCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Redação anterior",
                                    fontFamily = Cj.Mono,
                                    fontSize = 9.sp,
                                    color = Cj.OnSurfaceVariant
                                )
                                LawText(
                                    text = oldVersion.text,
                                    fontSize = 14,
                                    serif = true
                                )
                            }
                        }
                        CjCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Redação vigente",
                                    fontFamily = Cj.Mono,
                                    fontSize = 9.sp,
                                    color = Cj.Success
                                )
                                LawText(
                                    text = newVersion.text,
                                    fontSize = 14,
                                    serif = true
                                )
                            }
                        }
                    }

                    else -> {
                        val result = diffWordsResult(oldVersion.text, newVersion.text)
                        val changed = result.tokens.filter { it.kind != DiffKind.SAME }
                        if (result.limited) {
                            Text(
                                "Comparação limitada: texto muito extenso. Trechos comuns " +
                                    "são mantidos e o meio é exibido como bloco alterado.",
                                fontSize = 10.sp,
                                lineHeight = 15.sp,
                                color = Cj.Secondary
                            )
                        }
                        if (changed.isEmpty()) {
                            Text(
                                "Nenhuma alteração textual entre as duas versões registradas.",
                                fontSize = 12.sp,
                                color = Cj.OnSurfaceVariant
                            )
                        } else {
                            CjCard {
                                Text(
                                    buildAnnotatedString {
                                        changed.forEach { token ->
                                            when (token.kind) {
                                                DiffKind.ADDED -> withStyle(
                                                    SpanStyle(
                                                        color = Cj.OnSurface,
                                                        background = Cj.Primary.copy(alpha = 0.25f)
                                                    )
                                                ) { append(token.text) }

                                                DiffKind.REMOVED -> withStyle(
                                                    SpanStyle(
                                                        color = Cj.Danger,
                                                        background = Cj.Danger.copy(alpha = 0.15f),
                                                        textDecoration = TextDecoration.LineThrough
                                                    )
                                                ) { append(token.text) }

                                                DiffKind.SAME -> {}
                                            }
                                        }
                                    },
                                    fontFamily = Cj.Serif,
                                    fontSize = 14.sp,
                                    lineHeight = 22.sp,
                                    color = Cj.OnSurface
                                )
                            }
                        }
                    }
                }
            } else {
                CjCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = null,
                                tint = Cj.Secondary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                "Sem versão anterior registrada",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Cj.OnSurface
                            )
                        }
                        Text(
                            "A base LawCodex/br entrega o texto compilado — apenas a redação vigente, " +
                                "com o texto substituído descartado. O comparativo real passa a aparecer " +
                                "quando o app registrar uma segunda versão deste artigo.",
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                            color = Cj.OnSurfaceVariant
                        )
                        Text(
                            "A redação anterior pode ser conferida na página oficial do Planalto.",
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                            color = Cj.OnSurfaceVariant
                        )
                    }
                }

                Text(
                    "Redação vigente",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.Success
                )
                CjCard {
                    LawText(
                        text = currentArticle.text,
                        fontSize = 15,
                        serif = true
                    )
                }
            }

            // Linha do tempo oficial + histórico de redações em uma única sequência.
            if (timeline.isEmpty() && amendments.isNotEmpty()) {
                Text(
                    "MENÇÕES NO TEXTO COMPILADO",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurfaceVariant
                )
                Column(
                    modifier = Modifier.padding(start = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    amendments.take(10).forEachIndexed { index, amendment ->
                        Row {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (index == 0) Cj.Primary else Cj.OnSurfaceVariant,
                                    modifier = Modifier.size(7.dp)
                                ) {}
                                if (index != amendments.lastIndex) {
                                    Box(
                                        Modifier
                                            .width(1.dp)
                                            .height(34.dp)
                                            .background(Cj.Outline)
                                    )
                                }
                            }
                            Spacer(Modifier.size(10.dp))
                            Column {
                                Text(
                                    amendment.year.ifBlank { "—" },
                                    fontFamily = Cj.Mono,
                                    fontSize = 10.sp,
                                    color = Cj.Secondary
                                )
                                Text(
                                    amendment.description,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = Cj.OnSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Text(
                    "O Senado não registra atos de alteração para este artigo; as menções acima " +
                        "vêm das anotações do texto compilado.",
                    fontSize = 9.sp,
                    lineHeight = 13.sp,
                    color = Cj.OnSurfaceVariant.copy(alpha = 0.75f)
                )
            } else if (timeline.isEmpty()) {
                Text(
                    "Nenhum ato oficial de alteração registrado para este artigo nos Dados " +
                        "Abertos do Senado.",
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    color = Cj.OnSurfaceVariant
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "LINHA DO TEMPO OFICIAL",
                        fontFamily = Cj.Mono,
                        fontSize = 9.sp,
                        letterSpacing = 0.6.sp,
                        color = Cj.OnSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${filteredTimeline.size} ${if (filteredTimeline.size == 1) "ato" else "atos"}",
                        fontFamily = Cj.Mono,
                        fontSize = 9.sp,
                        color = Cj.Secondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactFilterField(
                        value = yearFrom,
                        label = "Ano de",
                        onValueChange = { yearFrom = it; showAllEvents = false },
                        modifier = Modifier.weight(0.75f),
                        keyboardType = KeyboardType.Number
                    )
                    CompactFilterField(
                        value = yearTo,
                        label = "Ano até",
                        onValueChange = { yearTo = it; showAllEvents = false },
                        modifier = Modifier.weight(0.75f),
                        keyboardType = KeyboardType.Number
                    )
                    CompactFilterField(
                        value = normFilter,
                        label = "Norma alteradora",
                        onValueChange = { normFilter = it; showAllEvents = false },
                        modifier = Modifier.weight(1.4f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Operação:",
                        fontFamily = Cj.Mono,
                        fontSize = 9.sp,
                        color = Cj.OnSurfaceVariant
                    )
                    operationOptions.forEach { option ->
                        CjChip(option, operationFilter == option) {
                            operationFilter = option
                            showAllEvents = false
                        }
                    }
                }

                if (filteredTimeline.isEmpty()) {
                    Text(
                        "Nenhum ato corresponde aos filtros selecionados.",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = Cj.OnSurfaceVariant
                    )
                } else {
                    val visible = if (showAllEvents) filteredTimeline else filteredTimeline.take(6)
                    Column(modifier = Modifier.padding(start = 6.dp)) {
                        visible.forEachIndexed { index, entry ->
                            val selected = selectedEntryKey == entry.key
                            TimelineEventRow(
                                entry = entry,
                                selected = selected,
                                first = index == 0,
                                last = index == visible.lastIndex,
                                onSelect = {
                                    selectedEntryKey = if (selected) null else entry.key
                                    diffPair = null
                                },
                                onPrevious = {
                                    val indexOfVersion = entry.historyIndex
                                    val target = if (indexOfVersion == null) null else {
                                        (indexOfVersion - 1 downTo 0).firstOrNull {
                                            !history[it].text.isNullOrBlank()
                                        }
                                    }
                                    if (target == null) {
                                        Toast.makeText(
                                            context,
                                            "Não há redação anterior registrada para este ato.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        selectedVersionIndex = target
                                        selectedEntryKey = entry.key
                                        diffPair = null
                                        Toast.makeText(
                                            context,
                                            "Redação anterior selecionada no histórico.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onNext = {
                                    val indexOfVersion = entry.historyIndex
                                    val target = if (indexOfVersion == null) null else {
                                        (indexOfVersion + 1 until history.size).firstOrNull {
                                            !history[it].text.isNullOrBlank()
                                        }
                                    }
                                    if (target == null) {
                                        Toast.makeText(
                                            context,
                                            "Não há redação posterior registrada para este ato.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        selectedVersionIndex = target
                                        selectedEntryKey = entry.key
                                        diffPair = null
                                        Toast.makeText(
                                            context,
                                            "Redação posterior selecionada no histórico.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onDiff = {
                                    val indexOfVersion = entry.historyIndex
                                    if (indexOfVersion == null || indexOfVersion <= 0) {
                                        Toast.makeText(
                                            context,
                                            "Não há par de redações para comparar neste ato.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        val (older, newer) = chronologicalPair(history, indexOfVersion)
                                        if (!canCompareVersions(older, newer)) {
                                            Toast.makeText(
                                                context,
                                                "Texto não confirmado: comparação indisponível.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            diffPair = (indexOfVersion - 1) to indexOfVersion
                                            selectedVersionIndex = indexOfVersion
                                            selectedEntryKey = entry.key
                                        }
                                    }
                                }
                            )
                        }
                    }
                    if (filteredTimeline.size > visible.size) {
                        Text(
                            "Ver todos os ${filteredTimeline.size} atos",
                            modifier = Modifier
                                .clickable { showAllEvents = true }
                                .padding(vertical = 2.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Cj.Primary
                        )
                    }
                }
                Text(
                    "Fonte: Senado Federal — Dados Abertos Legislativos e registros oficiais " +
                        "de redação. Vigência não confirmada é sinalizada explicitamente.",
                    fontSize = 9.sp,
                    lineHeight = 13.sp,
                    color = Cj.OnSurfaceVariant.copy(alpha = 0.75f)
                )
            }

            // Histórico de redações oficiais do dispositivo (asset em tempo de build).
            if (history.isNotEmpty()) {
                Text(
                    "HISTÓRICO DE REDAÇÕES DO DISPOSITIVO",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    history.forEachIndexed { index, version ->
                        CjChip(
                            version.note ?: version.stringField("operation")
                            ?: displayDate(version.effectiveFrom),
                            selectedVersionIndex == index
                        ) {
                            selectedVersionIndex = index
                            diffPair = null
                        }
                    }
                }
                val selected = history[selectedVersionIndex]
                val (chronologicalOld, chronologicalNew) =
                    chronologicalPair(history, selectedVersionIndex)
                val defaultPair = (selectedVersionIndex - 1 to selectedVersionIndex)
                    .takeIf { canCompareVersions(chronologicalOld, chronologicalNew) }
                val activePair = diffPair ?: defaultPair

                if (selected.text.isNullOrBlank()) {
                    Text(
                        "Nenhuma redação recuperada para esta versão.",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = Cj.OnSurfaceVariant
                    )
                    val officialUrl = sourceUrl(selected, null)
                    if (officialUrl != null) {
                        OfficialSourceLink(url = officialUrl)
                    } else {
                        Text(
                            "Fonte oficial indisponível para esta versão.",
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            color = Cj.OnSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }
                } else {
                    CjCard {
                        LawText(
                            text = selected.text,
                            fontSize = 14,
                            serif = true
                        )
                    }
                }

                if (
                    activePair != null && activePair.first >= 0 &&
                    activePair.second in history.indices
                ) {
                    val diffOld = history[activePair.first]
                    val diffNew = history[activePair.second]
                    if (canCompareVersions(diffOld, diffNew)) {
                        Text(
                            "DIFERENÇA ENTRE REDAÇÕES",
                            fontFamily = Cj.Mono,
                            fontSize = 9.sp,
                            letterSpacing = 0.6.sp,
                            color = Cj.OnSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "DE · ${displayDate(diffOld.effectiveFrom ?: diffOld.stringField("signedAt"))}",
                                fontFamily = Cj.Mono,
                                fontSize = 9.sp,
                                color = Cj.Danger
                            )
                            Text(
                                "PARA · ${displayDate(diffNew.effectiveFrom ?: diffNew.stringField("signedAt"))}",
                                fontFamily = Cj.Mono,
                                fontSize = 9.sp,
                                color = Cj.Success
                            )
                        }
                        DiffCard(oldText = diffOld.text.orEmpty(), newText = diffNew.text.orEmpty())
                    } else {
                        Text(
                            "Comparação indisponível: o texto de uma das versões não está confirmado.",
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            color = Cj.Secondary
                        )
                    }
                }
            }

            CjDivider()

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            clipboard.setText(AnnotatedString(currentArticle.text))
                            Toast.makeText(context, "Redação vigente copiada", Toast.LENGTH_SHORT).show()
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = Cj.SurfaceContainer,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Text(
                        "Copiar vigente",
                        modifier = Modifier.padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Cj.OnSurface
                    )
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            val source = currentNorm.source
                            if (source.isBlank()) {
                                Toast.makeText(context, "Fonte indisponível", Toast.LENGTH_SHORT).show()
                            } else {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source)))
                            }
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = Cj.Primary
                ) {
                    Text(
                        "Abrir no Planalto",
                        modifier = Modifier.padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Text(
                "Texto compilado — não substitui o publicado no DOU.",
                fontSize = 9.sp,
                color = Cj.OnSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun DiffCard(oldText: String, newText: String) {
    val result = remember(oldText, newText) { diffWordsResult(oldText, newText) }
    val tokens = result.tokens

    CjCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (result.limited) {
                Text(
                    "Comparação limitada: texto extenso. Trechos comuns foram preservados e " +
                        "o meio do texto aparece como bloco alterado.",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = Cj.Secondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = Cj.Danger,
                        modifier = Modifier.size(6.dp)
                    ) {}
                    Spacer(Modifier.size(5.dp))
                    Text("Revogado", fontSize = 10.sp, color = Cj.Danger)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = Cj.Primary,
                        modifier = Modifier.size(6.dp)
                    ) {}
                    Spacer(Modifier.size(5.dp))
                    Text("Adicionado", fontSize = 10.sp, color = Cj.Primary)
                }
            }

            Text(
                buildAnnotatedString {
                    tokens.forEach { token ->
                        when (token.kind) {
                            DiffKind.SAME -> append(token.text)
                            DiffKind.ADDED -> withStyle(
                                SpanStyle(
                                    color = Cj.OnSurface,
                                    background = Cj.Primary.copy(alpha = 0.25f)
                                )
                            ) { append(token.text) }

                            DiffKind.REMOVED -> withStyle(
                                SpanStyle(
                                    color = Cj.Danger,
                                    background = Cj.Danger.copy(alpha = 0.15f),
                                    textDecoration = TextDecoration.LineThrough
                                )
                            ) { append(token.text) }
                        }
                    }
                },
                fontFamily = Cj.Serif,
                fontSize = 14.sp,
                lineHeight = 23.sp,
                color = Cj.OnSurface
            )
        }
    }
}

@Composable
private fun CompactFilterField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.height(48.dp),
        label = { Text(label, fontSize = 10.sp) },
        singleLine = true,
        textStyle = TextStyle(fontFamily = Cj.Mono, fontSize = 11.sp, color = Cj.OnSurface),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = TextFieldDefaults.colors(
            focusedTextColor = Cj.OnSurface,
            unfocusedTextColor = Cj.OnSurface,
            cursorColor = Cj.Primary,
            focusedIndicatorColor = Cj.Primary,
            unfocusedIndicatorColor = Cj.Outline,
            focusedLabelColor = Cj.Secondary,
            unfocusedLabelColor = Cj.OnSurfaceVariant,
            focusedContainerColor = Cj.SurfaceContainer,
            unfocusedContainerColor = Cj.SurfaceContainer
        )
    )
}

@Composable
private fun OfficialSourceLink(url: String, label: String = "Ver fonte oficial") {
    val context = LocalContext.current
    Text(
        label,
        modifier = Modifier
            .clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
            .padding(vertical = 1.dp),
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = Cj.Primary
    )
}

@Composable
private fun TimelineEventRow(
    entry: TimelineEntry,
    selected: Boolean,
    first: Boolean,
    last: Boolean,
    onSelect: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDiff: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) Cj.PrimaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable { onSelect() }
            .padding(end = 4.dp)
            .height(IntrinsicSize.Min)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight()
        ) {
            Surface(
                shape = CircleShape,
                color = if (first) Cj.Primary else Cj.OnSurfaceVariant,
                modifier = Modifier
                    .padding(top = 7.dp)
                    .size(7.dp)
            ) {}
            if (!last) {
                Box(
                    Modifier
                        .width(1.dp)
                        .weight(1f)
                        .background(Cj.Outline)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.padding(bottom = if (last) 0.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    displayDate(entry.signedAt ?: entry.publishedAt),
                    fontFamily = Cj.Mono,
                    fontSize = 10.sp,
                    color = Cj.Secondary
                )
                entry.operation?.let { operation ->
                    Spacer(Modifier.width(6.dp))
                    EventNoteBadge(operation)
                }
            }
            Text(
                "Assinatura: ${displayDate(entry.signedAt)} · Publicação: ${displayDate(entry.publishedAt)}",
                fontSize = 10.sp,
                color = Cj.OnSurfaceVariant
            )
            val vigorDescricao = EffectiveBasis.descricao(entry.effectiveDate, entry.effectiveBasis)
            Text(
                "Vigência: ${
                    entry.effectiveDate?.let(::displayDate) ?: "não informada"
                } · $vigorDescricao",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    entry.effectiveDate.isNullOrBlank() -> Cj.Secondary
                    EffectiveBasis.eCalculada(entry.effectiveBasis) -> Cj.Primary
                    EffectiveBasis.eConfirmada(entry.effectiveBasis) -> Cj.Success
                    else -> Cj.Secondary
                }
            )
            Text(
                entry.norm,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 17.sp,
                color = Cj.OnSurface
            )
            Text(
                "Dispositivo alterado: ${entry.device ?: "não informado"}",
                fontSize = 10.sp,
                color = Cj.OnSurfaceVariant
            )
            Text(
                "Operação: ${entry.operation ?: "não informada"}",
                fontSize = 10.sp,
                color = Cj.OnSurfaceVariant
            )
            Text(
                "Fonte documental: ${entry.sourceLabel ?: "não informada"}",
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = Cj.OnSurfaceVariant
            )
            entry.sourceUrl?.let { OfficialSourceLink(url = it) }
            Text(
                "Verificação: ${entry.verification}",
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = Cj.OnSurfaceVariant
            )
            if (!entry.hasText) {
                Text(
                    "Nenhuma redação recuperada para este ato.",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = Cj.Danger
                )
                entry.sourceUrl?.let {
                    OfficialSourceLink(url = it, label = "Abrir publicação oficial")
                }
            }
            if (selected) {
                Spacer(Modifier.size(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CjChip(
                        "VER REDAÇÃO ANTERIOR",
                        selected = false,
                        modifier = Modifier.weight(1f),
                        onClick = onPrevious
                    )
                    CjChip(
                        "VER REDAÇÃO POSTERIOR",
                        selected = false,
                        modifier = Modifier.weight(1f),
                        onClick = onNext
                    )
                    CjChip(
                        "VER DIFERENÇAS",
                        selected = false,
                        modifier = Modifier.weight(1f),
                        onClick = onDiff
                    )
                }
            }
        }
    }
}

@Composable
private fun EventNoteBadge(note: String) {
    val tint = when {
        note.contains("Revoga", ignoreCase = true) -> Cj.Danger
        note.contains("Acréscimo", ignoreCase = true) ||
            note.contains("Inclu", ignoreCase = true) -> Cj.Success
        note.contains("Reda", ignoreCase = true) ||
            note.contains("Interpreta", ignoreCase = true) ||
            note.contains("Constituci", ignoreCase = true) -> Cj.Primary
        else -> Cj.Secondary
    }
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = tint.copy(alpha = 0.14f)
    ) {
        Text(
            note,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

private fun isoFrom(timestamp: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
        .format(java.util.Date(timestamp))
