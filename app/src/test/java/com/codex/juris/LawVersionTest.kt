package com.codex.juris

import com.codex.juris.data.ArticleHistory
import com.codex.juris.data.LawVersion
import com.codex.juris.data.OperationKind
import com.codex.juris.data.RecoveryStatus
import com.codex.juris.data.VersionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LawVersionTest {

    @Test
    fun versaoOriginalTemFimDeVigenciaUmDiaAntesDaProxima() {
        val original = LawVersion(
            sequence = 0,
            kind = VersionKind.ORIGINAL,
            text = "Art. 3º São absolutamente incapazes...",
            effectiveFrom = "2002-01-10",
            effectiveTo = "2016-01-02"
        )
        val altered = LawVersion(
            sequence = 1,
            kind = VersionKind.ALTERED,
            text = "Art. 3º São absolutamente incapazes...",
            effectiveFrom = "2016-01-03",
            effectiveTo = null
        )

        assertEquals("2016-01-02", original.effectiveTo)
        assertEquals("2016-01-03", altered.effectiveFrom)
        assertNull(altered.effectiveTo)
    }

    @Test
    fun versaoAlteradaVigenteAcumulaFimNulo() {
        val altered = LawVersion(
            sequence = 1,
            kind = VersionKind.ALTERED,
            text = "Art. 3º São absolutamente incapazes...",
            effectiveFrom = "2016-01-03",
            effectiveTo = null
        )

        assertEquals(null, altered.effectiveTo)
        assertTrue(altered.isCurrent)
    }

    @Test
    fun versoesSaoOrdenadasPeloSequencial() {
        val later = LawVersion(sequence = 2, kind = VersionKind.ALTERED, text = "t3", effectiveFrom = "2020-01-01")
        val earlier = LawVersion(sequence = 1, kind = VersionKind.ALTERED, text = "t2", effectiveFrom = "2018-01-01")
        val list = listOf(later, earlier)

        assertEquals(listOf(1, 2), list.sortedBy { it.sequence }.map { it.sequence })
    }

    @Test
    fun historicoOrdenaPorSequencialEPorDataQuandoSolicitado() {
        val history = ArticleHistory(
            normUid = "norma",
            articleUid = "norma#art-5",
            number = "5",
            label = "Art. 5º",
            current = null,
            versions = listOf(
                LawVersion(sequence = 2, effectiveFrom = "2020-01-01", text = "t2"),
                LawVersion(sequence = 0, effectiveFrom = "2000-01-01", text = "t0"),
                LawVersion(sequence = 1, effectiveFrom = "2010-01-01", text = "t1")
            )
        )
        assertEquals(listOf(0, 1, 2), history.ordered.map { it.sequence })
        assertEquals(listOf(0, 1, 2), history.chronological.map { it.sequence })
    }

    @Test
    fun assinaturaNaoInventaDataDeVigencia() {
        val version = LawVersion(
            sequence = 1,
            kind = VersionKind.ALTERED,
            text = "texto",
            eventDate = "2024-02-01",
            signedAt = "2024-02-10",
            publishedAt = "2024-02-12"
        )

        assertNull(version.effectiveFrom)
        assertEquals("", version.vigenciaInicio)
        assertEquals("2024-02-10", version.signedAt)
        assertEquals("2024-02-12", version.publishedAt)
    }

    @Test
    fun revogacaoTotalNaoSeConfundeComRevogacaoParcial() {
        val total = LawVersion(
            sequence = 1,
            kind = VersionKind.REVOKED,
            operation = OperationKind.REVOGACAO_TOTAL,
            text = ""
        )
        val partial = LawVersion(
            sequence = 2,
            kind = VersionKind.REVOKED,
            operation = OperationKind.REVOGACAO_PARAGRAFO,
            targetKey = "1",
            targetLabel = "§ 1º",
            text = ""
        )
        val legacyRevoked = LawVersion(sequence = 3, kind = VersionKind.REVOKED, text = "")
        val alteredWithSubdivision = LawVersion(
            sequence = 4,
            kind = VersionKind.ALTERED,
            operation = OperationKind.REDACAO,
            targetKey = "1"
        )

        assertTrue(total.isFullRevocation)
        assertTrue(total.isRevocation)
        assertFalse(partial.isFullRevocation)
        assertTrue(partial.isRevocation)
        assertTrue(legacyRevoked.isFullRevocation)
        assertFalse(alteredWithSubdivision.isFullRevocation)
        assertFalse(alteredWithSubdivision.isRevocation)
    }

    @Test
    fun textoConfirmadoDependeDoStatusDeRecuperacao() {
        val full = LawVersion(text = "texto", recoveryStatus = RecoveryStatus.CONFIRMED_FULL)
        val partial = LawVersion(text = "texto", recoveryStatus = RecoveryStatus.CONFIRMED_PARTIAL)
        val reconstructed = LawVersion(text = "texto", recoveryStatus = RecoveryStatus.RECONSTRUCTED)
        val unverified = LawVersion(text = "texto", recoveryStatus = RecoveryStatus.UNVERIFIED)
        val legacy = LawVersion(text = "texto") // assets 1.5 não têm recoveryStatus
        val empty = LawVersion(text = "   ", recoveryStatus = RecoveryStatus.CONFIRMED_FULL)

        assertTrue(full.hasConfirmedText)
        assertTrue(partial.hasConfirmedText)
        assertFalse(reconstructed.hasConfirmedText)
        assertFalse(unverified.hasConfirmedText)
        assertTrue(legacy.hasConfirmedText)
        assertFalse(empty.hasConfirmedText)
    }

    @Test
    fun enumsToleramAcentosESeparadores() {
        assertEquals(OperationKind.REVOGACAO_TOTAL, OperationKind.from("revogação total"))
        assertEquals(OperationKind.REVOGACAO_PARAGRAFO, OperationKind.from("REVOGACAO-PARAGRAFO"))
        assertEquals(RecoveryStatus.CONFIRMED_FULL, RecoveryStatus.from("confirmed_full"))
        assertNull(OperationKind.from(""))
        assertNull(RecoveryStatus.from(null))
    }
}
