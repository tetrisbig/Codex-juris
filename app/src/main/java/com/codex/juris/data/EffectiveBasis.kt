package com.codex.juris.data

/** Origem da data de vigência — nunca confundir cálculo com confirmação documental. */
object EffectiveBasis {
    const val CALCULATED_FROM_CLAUSE = "CALCULATED_FROM_CLAUSE"
    const val CALCULATED_FROM_LINDB_45 = "CALCULATED_FROM_LINDB_45"
    const val UNKNOWN = "UNKNOWN"

    /**
     * Descrição exibida na Comparação. `UNKNOWN`/ausente com data preenchida
     * permanece explicitamente desconhecido (caso de bases antigas sem o campo).
     */
    fun descricao(effectiveFrom: String?, basis: String?): String = when {
        effectiveFrom.isNullOrBlank() -> "não informada (sem base documental)"
        basis == CALCULATED_FROM_CLAUSE -> "calculada (cláusula do ato)"
        basis == CALCULATED_FROM_LINDB_45 -> "calculada (LINDB art. 1º)"
        basis.isNullOrBlank() || basis == UNKNOWN -> "desconhecida (sem base documental)"
        else -> "confirmada (dispositivo citado)"
    }

    fun eCalculada(basis: String?): Boolean = basis?.startsWith("CALCULATED_") == true

    /** Só uma base explícita e não calculada autoriza o rótulo "confirmada". */
    fun eConfirmada(basis: String?): Boolean =
        !basis.isNullOrBlank() && basis != UNKNOWN && !eCalculada(basis)
}
