# Relatório A — Correções jurídicas e documentais (v1.6)

Critério: nenhuma redação, data ou cobertura é afirmada sem evidência. Quando a
evidência falta, a versão permanece `EVENT_ONLY` e o app exibe "redação não
registrada".

| Arquivo | Problema | Causa | Solução | Teste / evidência |
|---|---|---|---|---|
| `tools/fetch_senado_timeline.py` | Atos de operações diferentes no mesmo dispositivo e mesma data desapareciam. | Deduplicação pela chave do artigo+data. | ID estável por dispositivo exato (`nomeDispositivo`) + operação; nenhuma operação é descartada. | 6.353 eventos, 6.353 IDs únicos, 994 grupos com mais de um ato na mesma data preservados. `test_duplas_operacoes_na_mesma_data_nao_sao_deduplicadas`. |
| `tools/fetch_senado_timeline.py` | Revogação de §/inciso/alínea podia virar revogação total. | Classificação apenas pela presença de "revoga". | `operation()` prioriza a unidade mais específica do rótulo e distingue "parte do texto". | CP art. 110 → `REVOGACAO_PARAGRAFO § 2º` + `REDACAO`; CP art. 150 → apenas `REVOGACAO_PARAGRAFO § 2º`; `REVOGACAO_TOTAL` exige `Art. 214` sem subdivisão. `test_revogacao_total_exige_artigo_inteiro`, `test_classificacao_granular_de_revogacao`. |
| `tools/fetch_redacoes.py` (`entry_for`) | Revogação parcial era exibida como `REVOKED`. | `kind` derivado de qualquer operação de revogação. | `REVOKED` somente para `REVOGACAO_TOTAL`; demais operações viram `ALTERED`. | CP art. 110 e 150 têm `current.kind = CURRENT`. Testes de regressão no `test_v16_integrity.py`. |
| `tools/fetch_redacoes.py` | CF art. 12/EC 131/2023 aparecia como um único ato. | Agregação por artigo. | Cinco operações distintas preservadas (inclusive `REVOGACAO_ALINEA`). | `test_operacoes_granulares_preservadas`. |
| `tools/fetch_redacoes.py` | Assinatura, publicação e vigência confundidas. | Um único campo de data. | `signedAt`, `publishedAt`, `effectiveFrom`, `effectiveTo`, `effectsFrom`, `effectsTo` separados; data de vigência só com dispositivo citado. | CC art. 3º: assinatura 2015-07-06, publicação 2015-07-07, `effectiveFrom` 2016-01-03 com fundamentação. 6.355 das 6.356 versões seguem sem `effectiveFrom`. |
| `tools/fetch_redacoes.py` | Redações intermediárias atribuídas por semelhança de número de artigo. | Casamento fraco entre ato e dispositivo. | Validação de norma de destino, artigo, subdivisão e texto do ato; divergência vira `EVENT_ONLY`. | `normMismatch = 0`; 243 associações ambíguas e 564 subdivisões sem correspondência permanecem sem texto. `test_associacao_exige_norma_de_destino`. |
| `tools/fetch_redacoes.py` (verificador REJECT) | Cláusulas `Revoga-se ...` / `(Revogado)` eram gravadas como `REDACAO` confirmada (CF art. 142 e art. 153). | Filtro cobria apenas `revogada/revogado` no início do texto. | `is_revocation_clause()` rejeita a cláusula; `validate()` falha se ela reaparecer. | CF art. 142 e art. 153 com `text = null`, `EVENT_ONLY`; 0 cláusulas em 668 redações recuperadas. `test_clausula_de_revogacao_nao_e_redacao`. |
| `tools/fetch_redacoes.py` | Limite implícito de atos consultados. | Recuperação limitada a poucas dezenas de atos na versão anterior. | Consulta irrestrita a 733 atos alteradores; 668 redações recuperadas. | `actsTotal = 733`, `actsFetched = 264`; `test_recuperacao_nao_tem_limite_de_45_atos`. |
| `ui/Diff.kt` | Diff podia mostrar a redação posterior como "anterior". | Ordem dos parâmetros não era cronológica. | `chronologicalPair()` garante anterior → posterior; Myers linear com limite sinalizado. | 43 testes Kotlin, incluindo preservação de espaços, pontuação e quebras. |
| `ui/screens/CompareScreen.kt` | Evento, período e verificação não eram distinguíveis. | Linha do tempo e histórico separados. | Linha unificada, filtros por ano/norma/operação, datas e status visíveis, ações de redação anterior/posterior e diff. | Build e testes Kotlin OK. |
| `data/LawDatabase.kt` | Esquema v2 não registrava evento, fonte, publicação nem verificação. | Tabela única de histórico. | Esquema v3 com 6 tabelas normalizadas, FKs e índices; migração por `PRAGMA table_info`, sem `DROP`. | Auditoria SQLite real: `foreign_key_check = []`, `integrity_check = ok`, migração preservou texto/nota. Ver Relatório B. |
| `app/src/test/java/com/codex/juris/LawParserTest.kt` | Teste exigia exatamente 8 normas, bloqueando expansão. | Contagem fixa no manifesto. | Manifesto dinâmico: lê todos os `.md`, valida frontmatter, UID, artigos e texto. | 20 normas validadas; 0 falhas em 43 testes Kotlin. |
| `app/src/main/assets/laws/lei-11340-2006.md` | Arquivo do LawCodex/br trazia HTML UTF-16 corrompido (U+FFFD), sem artigos. | Falha na fonte upstream. | Substituído pela compilação oficial da Normas.leg.br (mesma URN), com `text_substitute_source` no frontmatter e origem do texto ajustada no gerador. | 46 artigos extraídos e validados pelo parser; sem redação inferida. |

## Regressões verificadas após as correções

- CF art. 142 e art. 153: `EVENT_ONLY`, sem texto de revogação.
- CP art. 110, CP art. 150 e CF art. 12: operações corretas e `current = CURRENT`.
- CC art. 3º: vacatio fundamentada, nenhuma data presumida.
- 22 testes Python e 43 testes Kotlin: 0 falhas.
