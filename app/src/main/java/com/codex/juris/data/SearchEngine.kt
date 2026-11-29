package com.codex.juris.data

/**
 * Motor de pesquisa semântica local.
 *
 * Separa "como o usuário perguntou" (modo) de "por que o resultado apareceu"
 * (HitKind). O modo nunca muda o texto da consulta enviado ao FTS; ele apenas
 * escolhe a estratégia e a ordenação. Nenhuma decisão depende de rede.
 */
internal object SearchEngine {

    private val alteracao = Regex(
        """(?i)\b(alterad\w*|reda[cç][aã]o|inclu[ií]d\w*|revogad\w*|acrescid\w*)\b"""
    )
    private val historico = Regex("""(?i)\b(hist[óo]ric\w*|vers[ãa]o anterior|reda[cç][aã]o original)\b""")
    private val remissao = Regex("""(?i)\b(remiss\w*|vide|conforme o?\s+art\.?)\b""")
    private val dispositivo = Regex("""(?i)^\s*(art(igo)?s?\.?|§|par[áa]grafo|inciso|al[íi]nea|item)\b""")

    fun modo(query: String): SearchMode {
        val q = query.trim()
        if (q.isEmpty()) return SearchMode.TEXTO
        if (historico.containsMatchIn(q)) return SearchMode.HISTORICO
        if (alteracao.containsMatchIn(q)) return SearchMode.ALTERACAO
        if (remissao.containsMatchIn(q)) return SearchMode.REMISSAO
        if (dispositivo.containsMatchIn(q)) return SearchMode.DISPOSITIVO
        if (NormIdentifiers.parse(q)?.isBlank == false) return SearchMode.NORMA
        if (q.startsWith("\"") && q.endsWith("\"")) return SearchMode.TEXTO
        return SearchMode.ASSUNTO
    }

    fun descricao(modo: SearchMode): String = when (modo) {
        SearchMode.NORMA -> "Norma"
        SearchMode.DISPOSITIVO -> "Dispositivo"
        SearchMode.TEXTO -> "Texto exato"
        SearchMode.ASSUNTO -> "Assunto"
        SearchMode.ALTERACAO -> "Alterações"
        SearchMode.REMISSAO -> "Remissões"
        SearchMode.HISTORICO -> "Histórico"
    }

    /** Atribui relação legível e ordena por força da evidência. */
    fun preparar(hits: List<LegalHit>, query: String): List<LegalHit> {
        val modo = modo(query)
        val alvo = NormIdentifiers.parse(query)
        return hits
            .map { hit -> anotar(hit, modo, alvo, query) }
            .sortedWith(
                compareByDescending<LegalHit> { prioridade(it.kind) }
                    .thenBy { it.normShortName }
                    .thenBy { it.label }
            )
            .distinctBy { it.uid + "|" + it.kind.name }
    }

    private fun anotar(
        hit: LegalHit,
        modo: SearchMode,
        alvo: NormKey?,
        query: String
    ): LegalHit {
        if (alvo != null && hit.kind == HitKind.NORMA_LOCALIZADA) {
            return hit.copy(
                relation = "Identificador ${alvo.kind} nº ${alvo.number}/${alvo.year}",
                confidence = "ALTA"
            )
        }
        return when (hit.kind) {
            HitKind.ALTERADO_PELA_NORMA -> hit.copy(
                relation = "Norma citada como causa de alteração",
                confidence = "ALTA"
            )
            HitKind.MENCIONA_NORMA -> hit.copy(
                relation = "A norma aparece no texto do dispositivo",
                confidence = "MEDIA"
            )
            HitKind.REMISSAO -> hit.copy(
                relation = "Remissão ${if (hit.targetExists) "resolvida" else "pendente"}",
                confidence = if (hit.targetExists) "ALTA" else "BAIXA"
            )
            HitKind.REDECAO_HISTORICA -> hit.copy(
                relation = "Redação registrada em versão anterior",
                confidence = "ALTA"
            )
            HitKind.DISPOSITIVO_LOCALIZADO -> hit.copy(
                relation = "Dispositivo do catálogo local",
                confidence = "ALTA"
            )
            HitKind.CLASSIFICACAO_TEMATICA -> hit.copy(
                relation = "Classificação com critério rastreável",
                confidence = "MEDIA"
            )
            HitKind.CORRESPONDENCIA_TEXTUAL -> hit.copy(
                relation = if (modo == SearchMode.TEXTO) "Frase exata no texto" else "Correspondência no texto",
                confidence = if (query.length >= 6) "ALTA" else "MEDIA"
            )
            HitKind.NORMA_LOCALIZADA -> hit.copy(
                relation = "Norma do catálogo local",
                confidence = "MEDIA"
            )
        }
    }

    private fun prioridade(kind: HitKind): Int = when (kind) {
        HitKind.NORMA_LOCALIZADA -> 100
        HitKind.DISPOSITIVO_LOCALIZADO -> 90
        HitKind.ALTERADO_PELA_NORMA -> 80
        HitKind.REMISSAO -> 70
        HitKind.REDECAO_HISTORICA -> 60
        HitKind.MENCIONA_NORMA -> 50
        HitKind.CLASSIFICACAO_TEMATICA -> 40
        HitKind.CORRESPONDENCIA_TEXTUAL -> 10
    }
}
