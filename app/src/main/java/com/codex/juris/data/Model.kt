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
    val snippet: String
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
