package com.codex.juris.data

import java.text.Normalizer
import java.util.Locale

/**
 * Uma versão (redação) do dispositivo jurídico.
 *
 * Tipos:
 *  - ORIGINAL: redação vigente no momento da publicação da norma.
 *  - ALTERED: redação resultante de nova redação dada por norma alteradora.
 *  - REVOKED: dispositivo revogado por norma posterior.
 *  - CURRENT: retrato da redação vigente (gerado em tempo de build).
 */
enum class VersionKind {
    CURRENT,
    ORIGINAL,
    ALTERED,
    REVOKED
}

/** Operação legislativa que produziu o evento/versão. */
enum class OperationKind {
    REDACAO,
    INCLUSAO,
    REVOGACAO_TOTAL,
    REVOGACAO_PARCIAL,
    REVOGACAO_PARAGRAFO,
    REVOGACAO_INCISO,
    REVOGACAO_ALINEA,
    REVOGACAO_ITEM,
    SUPRESSAO,
    RENUMERACAO,
    ALTERACAO_SEM_TEXTO,
    OUTRO;

    companion object {
        /** Converte texto do JSON sem nunca lançar exceção para valores ausentes/desconhecidos. */
        fun from(value: String?): OperationKind? {
            val raw = normalizeEnumToken(value)
            return entries.firstOrNull { it.name == raw }
        }
    }
}

/** Grau de confiança da reconstrução do texto da versão. */
enum class RecoveryStatus {
    CONFIRMED_FULL,
    CONFIRMED_PARTIAL,
    EVENT_ONLY,
    RECONSTRUCTED,
    UNVERIFIED;

    companion object {
        fun from(value: String?): RecoveryStatus? {
            val raw = normalizeEnumToken(value)
            return entries.firstOrNull { it.name == raw }
        }
    }
}

/** Avaliações de confiabilidade que acompanham a versão reconstruída. */
data class VersionVerification(
    val source: String? = null,
    val text: String? = null,
    val association: String? = null,
    val dates: String? = null
) {
    val isEmpty: Boolean
        get() = source == null && text == null && association == null && dates == null
}

/** Normaliza tokens vindos do JSON (remove acentos, espaços e hífens). */
internal fun normalizeEnumToken(value: String?): String {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    val noAccents = Normalizer.normalize(trimmed, Normalizer.Form.NFKD)
        .replace(Regex("""\p{M}"""), "")
    return noAccents.uppercase(Locale.ROOT)
        .replace('-', '_')
        .replace(' ', '_')
        .replace(Regex("""_+"""), "_")
}

internal fun String?.nullIfBlank(): String? = this?.takeIf { it.isNotBlank() }

data class LawVersion(
    val sequence: Int = 0,
    val kind: VersionKind = VersionKind.CURRENT,
    val text: String? = null,
    /** Data de vigência. Nunca é inferida da data de assinatura do ato. */
    val effectiveFrom: String? = null,
    val effectiveTo: String? = null,
    val normCausa: String? = null,
    val note: String? = null,
    val source: String? = null,
    val confidence: String? = null,
    /** Data de publicação da norma alteradora (distinta da data do ato). */
    val publishedAt: String? = null,

    // ---- Campos 1.6 (todos opcionais: assets 1.5 continuam válidos) ----
    val eventId: String? = null,
    val eventDate: String? = null,
    val signedAt: String? = null,
    val operation: OperationKind? = null,
    val targetKey: String? = null,
    val targetLabel: String? = null,
    val recoveryStatus: RecoveryStatus? = null,
    val verification: VersionVerification? = null,
    val evidenceUrl: String? = null,
    val previousText: String? = null,
    val nextText: String? = null,
    val rationale: String? = null,
    val effectsFrom: String? = null,
    val effectsTo: String? = null,
    /** Origem da data de vigência: calculada, confirmada por dispositivo ou desconhecida. */
    val effectiveBasis: String? = null
) {
    val isCurrent: Boolean
        get() = effectiveTo == null && kind != VersionKind.ORIGINAL

    val vigenciaInicio: String
        get() = effectiveFrom ?: ""

    val vigenciaFim: String?
        get() = effectiveTo

    /** Revogação integral: operação explícita ou dispositivo revogado sem subdivisão. */
    val isFullRevocation: Boolean
        get() = operation == OperationKind.REVOGACAO_TOTAL ||
            (kind == VersionKind.REVOKED && targetKey.isNullOrBlank())

    val isRevocation: Boolean
        get() = operation?.name?.startsWith("REVOGACAO") == true || kind == VersionKind.REVOKED

    /** Texto efetivamente confirmado (não reconstruído nem apenas eventificado). */
    val hasConfirmedText: Boolean
        get() = !text.isNullOrBlank() && when (recoveryStatus) {
            null, RecoveryStatus.CONFIRMED_FULL, RecoveryStatus.CONFIRMED_PARTIAL -> true
            else -> false
        }

    /** Chave de ordenação cronológica; não altera[effectiveFrom]. */
    internal val chronologicalKey: String
        get() = effectiveFrom ?: eventDate ?: signedAt ?: publishedAt ?: ""

    companion object {
        fun kindFrom(value: String?): VersionKind = when (normalizeEnumToken(value)) {
            "ORIGINAL" -> VersionKind.ORIGINAL
            "ALTERED", "ALTERADA", "ALTERADO" -> VersionKind.ALTERED
            "REVOKED", "REVOGADA", "REVOGADO" -> VersionKind.REVOKED
            else -> VersionKind.CURRENT
        }
    }
}

data class ArticleHistory(
    val normUid: String,
    val articleUid: String,
    val number: String,
    val label: String,
    val current: LawVersion?,
    val versions: List<LawVersion>
) {
    val ordered: List<LawVersion>
        get() = versions.sortedBy { it.sequence }

    /** Ordenação cronológica com o sequencial como desempate. */
    val chronological: List<LawVersion>
        get() = versions.sortedWith(compareBy<LawVersion> { it.chronologicalKey }.thenBy { it.sequence })
}
