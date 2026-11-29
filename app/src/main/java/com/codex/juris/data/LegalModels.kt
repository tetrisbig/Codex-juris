package com.codex.juris.data

/** Tipos estruturais de um dispositivo. A identidade nunca é só o número. */
enum class DeviceKind(val label: String) {
    ARTICLE("Artigo"),
    PARAGRAPH("Parágrafo"),
    PARAGRAPH_UNIQUE("Parágrafo único"),
    INCISO("Inciso"),
    ALINEA("Alínea"),
    ITEM("Item");

    companion object {
        fun fromStorage(value: String): DeviceKind =
            entries.firstOrNull { it.name == value || it.label.equals(value, true) } ?: ARTICLE
    }
}

enum class RemissionStatus(val label: String) {
    CONFIRMADA("Resolvida"),
    PENDENTE("Pendente de validação"),
    NAO_RESOLVIDA("Não resolvida"),
    SUPERSEDED("Superseded");

    companion object {
        fun fromStorage(value: String): RemissionStatus =
            entries.firstOrNull { it.name == value } ?: NAO_RESOLVIDA
    }
}

/** Modos semanticamente distintos de consulta. */
enum class SearchMode {
    NORMA, DISPOSITIVO, TEXTO, ASSUNTO, ALTERACAO, REMISSAO, HISTORICO
}

/** Por que um resultado apareceu — usado na interface para não equiparar cartões. */
enum class HitKind(val label: String) {
    NORMA_LOCALIZADA("Norma localizada"),
    DISPOSITIVO_LOCALIZADO("Dispositivo localizado"),
    ALTERADO_PELA_NORMA("Alterado pela norma"),
    MENCIONA_NORMA("Menciona a norma"),
    REMISSAO("Remissão"),
    REDECAO_HISTORICA("Redação histórica"),
    CORRESPONDENCIA_TEXTUAL("Correspondência textual"),
    CLASSIFICACAO_TEMATICA("Classificação temática")
}

/**
 * Chave canônica de identificação de norma: tipo + número + ano.
 * `15.487/2026`, `15487/2026`, `Lei nº 15.487, de 2026` e
 * `Lei 15487 de 06/08/2026` produzem a mesma chave.
 */
data class NormKey(
    val kind: String,
    val number: String,
    val year: String,
    val publicationDate: String = ""
) {
    val canonical: String get() = "$kind|$number|$year"
    val isBlank: Boolean get() = number.isBlank()
}

/** Identidade de um dispositivo: diploma + divisão + estrutura interna. */
data class DeviceIdentity(
    val uid: String,
    val normUid: String,
    val divisionUid: String?,
    val parentUid: String?,
    val kind: DeviceKind,
    val number: String,
    val label: String,
    val ord: Int
)

/** Um dispositivo extraído do texto de um artigo (caput, §, inciso...). */
data class ParsedDevice(
    val kind: DeviceKind,
    val number: String,
    val label: String,
    val text: String,
    val ord: Int,
    val parentNumber: String
)

/** Referência encontrada no texto, antes da resolução. */
data class ReferenceCandidate(
    val raw: String,
    val start: Int,
    val end: Int,
    val articleNumber: String,
    val paragraph: String = "",
    val inciso: String = "",
    val alinea: String = "",
    val item: String = "",
    val isRange: Boolean = false,
    val rangeEnd: String = "",
    val normHint: String = "",
    val divisionHint: String = "",
    val possessive: Boolean = false,
    val sameNorm: Boolean = false,
    val method: String = "GRAMATICA"
)

/** Remissão persistida, com rastreabilidade completa. */
data class RemissionRecord(
    val id: String,
    val sourceNormUid: String,
    val sourceDeviceUid: String,
    val targetNormUid: String?,
    val targetDeviceUid: String?,
    val targetDivisionUid: String?,
    val deviceKind: String,
    val qualifier: String,
    val rawText: String,
    val matchedText: String,
    val classification: String,
    val status: RemissionStatus,
    val confidence: String,
    val method: String,
    val source: String,
    val evidenceUrl: String,
    val assetVersion: String,
    val contentSha256: String,
    val validatedAt: String,
    val note: String = ""
)

/** Relação alteradora↔alterada com prova e validade. */
data class AmendmentRecord(
    val id: String,
    val alteringKey: NormKey,
    val alteredNormUid: String,
    val operation: String,
    val rawNote: String,
    val publishedAt: String,
    val eventDate: String,
    val effectiveFrom: String,
    val evidenceUrl: String,
    val source: String,
    val status: String,
    val targetKey: String,
    val targetLabel: String
)

/** Cartão de remissão mostrado ao usuário, com destino e situação explícitos. */
data class RemissaoDetalhe(
    val id: String,
    val rawText: String,
    val diploma: String,
    val targetLabel: String,
    val qualifier: String,
    val excerpt: String,
    val status: RemissionStatus,
    val classification: String,
    val note: String,
    val targetUid: String?
) {
    val podeAbrir: Boolean get() = targetUid != null && status == RemissionStatus.CONFIRMADA
    val rotuloStatus: String get() = status.label
}

/** Resultado classificado — a UI nunca recebe um hits sem rótulo de relação. */
data class LegalHit(
    val uid: String,
    val normUid: String,
    val normShortName: String,
    val normTitle: String,
    val label: String,
    val snippet: String,
    val kind: HitKind,
    val relation: String = "",
    val confidence: String = "",
    val targetExists: Boolean = true
)
