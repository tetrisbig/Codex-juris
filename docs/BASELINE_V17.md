# Linha de base v1.7 — medidas sobre os assets da v1.6

- Medido em: `2026-11-27T00:00:00+00:00`.
- Reprodução: `python3 tools/baseline_v17.py` (somente leitura dos assets; usa os snapshots locais em `tools/atos_cache`).
- Metodologia: mesmas funções de `fetch_redacoes.py` (`collect_documents`, `deepest_subdivision`), sem promover versão alguma.

## Atos alteradores sem documento

- Total de atos com versão `EVENT_ONLY`: **733**.
- Documento localizado: **264**.
- Sem documento: **469**.
- Desse total, com data do ato **>= 2020-01-01**: **20** (janela potencial do INLABS).
- Anteriores a 2020: **449** (dependem das coleções históricas).

### Atos sem documento na janela recente

- Lei nº 14.440 de 02/09/2022
- Medida Provisória nº 1.153 de 29/12/2022
- Medida Provisória nº 1.085 de 27/12/2021
- Medida Provisória nº 1.116 de 04/05/2022
- Medida Provisória nº 1.167 de 31/03/2023
- Medida Provisória nº 1.124 de 13/06/2022
- Medida Provisória nº 1.327 de 09/12/2025
- Lei nº 14.711 de 30/10/2023
- Medida Provisória nº 1.317 de 17/09/2025
- Medida Provisória nº 1.108 de 25/03/2022
- Medida Provisória nº 1.050 de 18/05/2021
- Medida Provisória nº 1.107 de 17/03/2022
- Medida Provisória nº 1.360 de 19/05/2026
- Medida Provisória nº 1.166 de 22/03/2023
- Medida Provisória nº 1.393 de 25/09/2026
- Medida Provisória nº 1.040 de 29/03/2021
- Medida Provisória nº 1.112 de 31/03/2022
- Medida Provisória nº 931 de 30/03/2020
- Medida Provisória nº 958 de 24/04/2020
- Medida Provisória nº 959 de 29/04/2020

## Revogações sem texto

- Versões de revogação sem texto no JSON final: **261**.
- Contador `recovery.revogacoesSemTexto` do gerador: **193** (conta apenas atos com documento localizado; as duas medidas não são intercambiáveis).

| Norma (UID) | Versões |
|---|---:|
| urn:lex:br:federal:decreto.lei:1943-05-01;5452 | 71 |
| urn:lex:br:federal:lei:1997-09-23;9503 | 39 |
| urn:lex:br:federal:lei:2002-01-10;10406 | 38 |
| urn:lex:br:federal:lei:1992-06-02;8429 | 21 |
| urn:lex:br:federal:lei:2006-08-23;11343 | 18 |
| urn:lex:br:federal:decreto.lei:1940-12-07;2848 | 13 |
| urn:lex:br:federal:lei:2018-08-14;13709 | 12 |
| urn:lex:br:federal:decreto.lei:1941-10-03;3689 | 11 |
| urn:lex:br:federal:lei:2015-03-16;13105 | 11 |
| urn:lex:br:federal:constituicao:1988-10-05;1988 | 10 |
| urn:lex:br:federal:lei:1990-07-13;8069 | 7 |
| urn:lex:br:federal:lei:1984-07-11;7210 | 6 |
| urn:lex:br:federal:lei:1966-10-25;5172 | 2 |
| urn:lex:br:federal:lei:2006-08-07;11340 | 1 |
| urn:lex:br:federal:lei:2021-04-01;14133 | 1 |

## Subdivisões sem correspondência

- Total recalculado: **564**.

| Operação | Casos |
|---|---:|
| INCLUSAO | 360 |
| REDACAO | 188 |
| RENUMERACAO | 16 |

| Subdivisão | Casos |
|---|---:|
| caput | 272 |
| 2 | 78 |
| 1 | 70 |
| 3 | 41 |
| 4 | 21 |
| 5 | 18 |
| 7 | 12 |
| 6 | 10 |
| 8 | 8 |
| 10 | 5 |
| 11 | 4 |
| 9 | 4 |
| 16 | 3 |
| 12 | 2 |
| 14 | 2 |
| 15 | 2 |
| 13 | 2 |
| 17 | 2 |
| A | 2 |
| B | 2 |
| 23 | 1 |
| C | 1 |
| 22 | 1 |
| H | 1 |

## Verificação das referências canônicas (27/11/2026)

- OpenAPI do Senado `4.1.3.120`, obtido pelo `configUrl` publicado na própria Swagger UI (`/dadosabertos/v3/api-docs/swagger-config` → `/dadosabertos/v3/api-docs`):
  - `GET /dadosabertos/legislacao/lista`, `/urn`, `/{codigo}`, `/{tipo}/{numdata}/{anoseq}`, `/tiposVide` — **ativos**.
  - `GET /dadosabertos/materia/atualizadas` e `/dadosabertos/materia/atualizacoes/{codigo}` — **(DEPRECATED)**. A própria especificação indica como substitutos `/dadosabertos/processo` e `/dadosabertos/processo/{id}`.
  - Na rota sucessora `GET /dadosabertos/processo` os parâmetros `numdias` (máximo 30) e `alteracao` (com `numdias`) existem e cobrem o caso de uso 'matérias atualizadas nos últimos dias'. Há também `dataInicioApresentacao`/`dataFimApresentacao`, `tipoNorma`/`numeroNorma`/`anoNorma` e `termo`.
  - Limite declarado na especificação: acima de **10 requisições/segundo** o serviço pode responder HTTP 429; evitar horários exatos e picos.
  - Detalhe da sucessora confirmado em `GET /dadosabertos/processo/{id}`; a listagem expõe `id`, `codigoMateria`, `identificacao`, `ementa`, `situacaoAtual`, `tramitando`, `dataSituacaoAtual`, `urlDocumento`. Sigla/número/ano só são lidos desses campos ou da própria `identificacao` literal — nunca deduzidos de padrão externo.
- Câmara dos Deputados (API v2, Swagger em `https://dadosabertos.camara.leg.br/swagger/api.html`, verificado em 27/11/2026):
  - `GET /api/v2/proposicoes` responde 200 com `dados[]` e `links[]`; paginação segue `links[]`, não índice inventado. Parâmetros confirmados: `ano`, `siglaTipo`, `itens` e `dataInicio`/`dataFim`. A especificação OpenAPI 3.0.1 publicada em `/api/v2/api-docs` define `dataInicio`/`dataFim` como o intervalo em que houve **tramitação** (padrão: 30 dias antes da requisição até o dia corrente), distinto de `dataApresentacaoInicio`/`dataApresentacaoFim`; a janela é efetivamente repassada pelo coletor e registrada no cursor do asset.
  - Campos confirmados na listagem: `id`, `uri`, `siglaTipo`, `codTipo`, `numero`, `ano`, `ementa`, `dataApresentacao`; no detalhe: `statusProposicao.descricaoSituacao`, `codSituacao`, `dataHora`, `descricaoTramitacao`, `url`, `ementaDetalhada`, `keywords`, `urlInteiroTeor`, `urnFinal`; em `GET /proposicoes/{id}/tramitacoes`: `dataHora`, `sequencia`, `descricaoTramitacao`, `descricaoSituacao`, `codSituacao`, `despacho`, `url`.
  - `?sigla=PLP` responde **400** nesta rota; o parâmetro válido é `siglaTipo`. `GET /api/v2/` responde 405. A API v2 é explicitamente sujeita a mudanças: o conector tolera campos ausentes e não preenche o que não veio.
- Repositório oficial INLABS (Imprensa Nacional): edições completas em PDF e XML, livres desde 01/01/2020; disponíveis na ferramenta por uma **janela móvel de ~4 meses**. Períodos anteriores exigem as coleções de Dados Abertos da Imprensa Nacional.
- Projeto LexML: documentação confirma a 'Parte 4 – Coleta de Metadados'. A URL exata do serviço OAI-PMH ainda não foi confirmada nesta medição e fica como pendência da Fase C (não inventar endpoint).

## Pendências que não dependem de código

1. Fase F: **decidida** — ADR-001, carimbo `2026-11-28T14:20Z`, autoridade
   Ledson, opção (ii): capa processual (DataJud) + links profundos para
   portais oficiais. F1 entregue em worktree isolado; publicação continua
   com verificação L2 APPROVE e commit/tag local autorizados (`9423a5a`,
   `v1.7-f1-phaseF1`); sem push, merge ou release.
2. Fase C: confirmar na documentação do LexML a URL do OAI-PMH antes de implementar.
3. Fase B: confirmar se as coleções históricas do DOU cobrem os atos anteriores a 2020.
