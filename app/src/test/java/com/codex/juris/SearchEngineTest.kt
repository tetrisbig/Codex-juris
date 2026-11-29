package com.codex.juris

import com.codex.juris.data.AlteracaoPlanner
import com.codex.juris.data.ArticleHistory
import com.codex.juris.data.EstadoAsset
import com.codex.juris.data.HitKind
import com.codex.juris.data.LawVersion
import com.codex.juris.data.LegalHit
import com.codex.juris.data.LegalIngestPlanner
import com.codex.juris.data.LegalSchema
import com.codex.juris.data.SearchEngine
import com.codex.juris.data.SearchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {

    @Test
    fun modosSaoDistintosENaoDependemDeRede() {
        val casos = mapOf(
            "15.487/2026" to SearchMode.NORMA,
            "Art. 5º, inciso XXXII" to SearchMode.DISPOSITIVO,
            "redação dada pela Lei 15.487" to SearchMode.ALTERACAO,
            "vide art. 48" to SearchMode.REMISSAO,
            "histórico do artigo 92" to SearchMode.HISTORICO,
            "\"defesa do consumidor\"" to SearchMode.TEXTO,
            "defesa do consumidor" to SearchMode.ASSUNTO
        )
        casos.forEach { (consulta, esperado) ->
            assertEquals("modo de '$consulta'", esperado, SearchEngine.modo(consulta))
        }
    }

    @Test
    fun resultadosRecebemRotuloDeRelacaoEOrdemPorEvidencia() {
        val hits = listOf(
            LegalHit("t", "n", "ECA", "ECA", "Art. 190-A", "texto", HitKind.CORRESPONDENCIA_TEXTUAL),
            LegalHit("a", "n", "ECA", "ECA", "Art. 190-A", "texto", HitKind.ALTERADO_PELA_NORMA),
            LegalHit("r", "n", "CDC", "CDC", "Art. 1º", "texto", HitKind.REMISSAO, targetExists = false)
        )
        val preparados = SearchEngine.preparar(hits, "Lei nº 15.487, de 2026")
        assertEquals(HitKind.ALTERADO_PELA_NORMA, preparados.first().kind)
        assertTrue(preparados.first().relation.contains("causa de alteração"))
        val pendente = preparados.first { it.kind == HitKind.REMISSAO }
        assertTrue(pendente.relation.contains("pendente"))
        assertEquals("BAIXA", pendente.confidence)
        assertEquals(HitKind.CORRESPONDENCIA_TEXTUAL, preparados.last().kind)
    }

    @Test
    fun planejadorReprocessaApenasAssetsNovosAlteradosOuInterrompidos() {
        val estados = listOf(
            EstadoAsset("laws/a.md", "aaa", 10, LegalIngestPlanner.OK),
            EstadoAsset("laws/b.md", "bbb", 20, LegalIngestPlanner.OK),
            EstadoAsset("laws/c.md", "ccc", 30, LegalIngestPlanner.EM_ANDAMENTO),
            EstadoAsset("laws/d.md", "ddd", 40, LegalIngestPlanner.FALHA)
        )
        val disponiveis = mapOf(
            "laws/a.md" to "aaa",
            "laws/b.md" to "BBB",
            "laws/c.md" to "ccc",
            "laws/d.md" to "ddd",
            "laws/e.md" to "eee"
        )
        val plano = LegalIngestPlanner.planejar(estados, disponiveis)
        assertEquals(listOf("laws/b.md", "laws/c.md", "laws/d.md", "laws/e.md"), plano.reproduzir)
        assertEquals(1, plano.inalterados)
        assertTrue(LegalIngestPlanner.planejar(estados, mapOf("laws/a.md" to "aaa")).vazio)
    }

    @Test
    fun alteracoesNaoInventamVigenciaNemTransformamInferenciaEmFato() {
        val historico = listOf(
            ArticleHistory(
                normUid = "eca", articleUid = "eca#art-190-A", number = "190-A",
                label = "Art. 190-A", current = null,
                versions = listOf(
                    LawVersion(
                        note = "(Incluído pela Lei nº 15.487, de 2026)",
                        normCausa = "Lei nº 15.487 de 06/08/2026",
                        publishedAt = "2026-08-07"
                    ),
                    LawVersion(
                        note = "(Redação dada pela Lei nº 15.487, de 2026)",
                        normCausa = "Lei nº 15.487 de 06/08/2026"
                    )
                )
            )
        )
        val alteracoes = AlteracaoPlanner.extrair(historico)
        assertEquals(2, alteracoes.size)
        assertEquals("INCLUSAO", alteracoes[0].operacao)
        assertEquals("REDACAO", alteracoes[1].operacao)
        assertEquals("2026-08-07", alteracoes[0].publicadaEm)
        assertEquals("", alteracoes[1].vigencia)
        assertEquals(LegalSchema.STATUS_CONFIRMADA, alteracoes[0].status)
        assertEquals(LegalSchema.STATUS_PENDENTE, alteracoes[1].status)
        assertEquals("15487", com.codex.juris.data.NormIdentifiers.parse(alteracoes[0].normaCausa)!!.number)
    }
}
