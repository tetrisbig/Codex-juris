package com.codex.juris.data

data class Norm(
    val uid: String,
    val title: String,
    val shortName: String,
    val type: String,
    val date: String,
    val status: String,
    val ementa: String,
    val source: String,
    val citation: String,
    val retrieved: String,
    val articleCount: Int = 0
)

data class Article(
    val uid: String,
    val normUid: String,
    val label: String,
    val number: String,
    val ord: Int,
    val divisionPath: String,
    val text: String
) {
    val caput: String get() = text.substringBefore('\n').trim()
    val rest: String get() = text.substringAfter('\n', "").trim()
    val divisionLabel: String
        get() = divisionPath.split(" › ").lastOrNull().orEmpty()
}

data class SearchHit(
    val article: Article,
    val shortName: String,
    val normTitle: String,
    val snippet: String,
    /** Por que este resultado apareceu; nunca é inferido apenas do número. */
    val kind: HitKind = HitKind.CORRESPONDENCIA_TEXTUAL,
    val relation: String = "",
    val confidence: String = "",
    val targetExists: Boolean = true
)

data class Note(
    val id: Long,
    val articleUid: String,
    val body: String,
    val color: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class NoteWithContext(
    val note: Note,
    val articleLabel: String,
    val shortName: String,
    val normTitle: String
)

data class ArticleVersion(
    val id: Long,
    val text: String,
    val hash: String,
    val capturedAt: Long
)

data class LastRead(
    val normUid: String,
    val articleUid: String,
    val shortName: String,
    val normTitle: String,
    val articleLabel: String,
    val updatedAt: Long
)

data class Stats(
    val norms: Int,
    val articles: Int,
    val notes: Int,
    val retrieved: String
)

/** Estatísticas dinâmicas do esquema 1.6 (sem contagens fixas de normas). */
data class HistoryStats(
    val norms: Int,
    val articles: Int,
    val notes: Int,
    val retrieved: String,
    val events: Int,
    val eventTargets: Int,
    val publications: Int,
    val sourceDocuments: Int,
    val versions: Int,
    val validityPeriods: Int,
    val verificationLogs: Int
)

/** Fase E: registro datado de mudança de situação (nunca sobrescreve o anterior). */
data class PropositionStatus(
    val situacao: String,
    val dataSituacao: String?,
    val detectedAt: String
)

/** Fase E/C-09: relação detectada e, quando houver veredito humano, revisada. */
data class PropositionTarget(
    val normUid: String,
    val articleNumbers: List<String>,
    val method: String,
    val evidence: String,
    val confidence: String,
    /** Chave estável usada no overlay; ausência de veredito nunca é confirmada. */
    val targetKey: String = "",
    val reviewStatus: String = "PENDENTE",
    val reviewedBy: String = "",
    val reviewedAt: String = "",
    val evidenceUrl: String = "",
    /** Motivo obrigatório quando o revisor rejeita o alvo. */
    val reviewNote: String = ""
)

/** Fase E: proposição em curso; `situacaoTramitacao` nunca é inferida silenciosamente. */
data class Proposition(
    val id: String,
    val sigla: String,
    val numero: String,
    val ano: String,
    val ementa: String,
    val situacao: String,
    val situacaoTramitacao: String,
    val dataSituacao: String?,
    val dataAtualizacao: String?,
    val url: String?,
    val checkedAt: String,
    val targets: List<PropositionTarget>
)

/** F1: andamento de capa — apenas rótulo e data publicados pelo tribunal. */
data class JurisMovement(
    val data: String,
    val descricao: String
)

/** F1: vínculo norma↔processo. Nunca é inferido de ementa ou texto decisório. */
data class JurisTarget(
    val refId: String,
    val targetKey: String,
    val normUid: String,
    val articleUid: String,
    val articleNumber: String,
    val method: String,
    val evidence: String,
    val evidenceFile: String,
    val reviewStatus: String = "PENDENTE",
    val reviewedBy: String = "",
    val reviewedAt: String = "",
    val reviewNote: String = ""
)

/**
 * F1: capa processual. `badge` identifica a origem do metadado (OFICIAL =
 * CNJ/DataJud; CURADO = página oficial nomeada). Nenhum texto decisório,
 * ementa ou tese entra neste modelo.
 */
data class JurisProcess(
    val refId: String,
    val capaId: String,
    val jurisRef: String,
    val numeroProcesso: String,
    val tribunal: String,
    val classe: String,
    val orgaoJulgador: String,
    val relator: String,
    val redator: String,
    val assuntos: List<String>,
    val movimentos: List<JurisMovement>,
    val badge: String,
    val source: String,
    val evidenceUrl: String,
    val movementsUrl: String,
    val linkType: String,
    val checkedAt: String,
    val targets: List<JurisTarget> = emptyList(),
    val acompanhado: Boolean = false
) {
    /** Aviso local de idade do snapshot: nunca inventa dado de rede. */
    val idadeHoras: Long
        get() = runCatching {
            val texto = checkedAt.replace("Z", "+00:00")
            val normalizado = Regex("""(T\d{2}:\d{2})(\+00:00)$""")
                .replace(texto, "$1:00$2")
            val instant = java.time.Instant.parse(normalizado)
            ((System.currentTimeMillis() - instant.toEpochMilli()) / 3_600_000L).coerceAtLeast(0)
        }.getOrDefault(0)
}

/** F1: cobertura declarada, sem promessa de completude. */
data class JurisCoverage(
    val declarada: Boolean,
    val porTribunal: List<Pair<String, Int>>,
    val lacunas: List<String>,
    val semTextoDecisorio: Boolean,
    val semTeseInferida: Boolean
)

data class ParsedArticle(
    val uid: String,
    val label: String,
    val number: String,
    val ord: Int,
    val divisionPath: String,
    val text: String,
    val searchText: String
)

data class ParsedNorm(
    val uid: String,
    val title: String,
    val shortName: String,
    val type: String,
    val date: String,
    val status: String,
    val ementa: String,
    val source: String,
    val citation: String,
    val retrieved: String,
    val fileName: String,
    val articles: List<ParsedArticle>
)
