# Changelog — CodexJuris

| Versão | Foco | Mudanças principais | Histórico de redações |
|---|---|---|---|
| **1.0** | Base offline | 8 normas do LawCodex/br, SQLite + FTS4, telas Hub/Leitor/Pesquisa/Artigo/Comparar/Compartilhar, tema escuro Material 3, anotações, favoritos, TTS, citação ABNT e cards de compartilhamento. Sem rede em runtime. | Apenas texto compilado vigente; nenhum histórico. |
| **1.1** | Linha do tempo oficial | `tools/fetch_senado_timeline.py` → `assets/senado/timeline.json`; `SenadoTimeline.kt`, `LawRepository.officialEvents()`; `CompareScreen` mostra atos do Senado e recorre às anotações do compilado quando não há registro. | 8 normas, ~4,1 mil atos oficiais. |
| **1.2** | Histórico de redações | Modelos `LawVersion`/`ArticleHistory`, leitura do asset por `LawVersions`, migração do banco para v2 com tabela `article_history`, ingestão em `LawRepository`. Caso dedicado do CC art. 3º (original 2002 → alterada pela Lei 13.146/2015 com vigência em 03/01/2016). Cobertura ampla de eventos. | 1.502 artigos / 2.882 versões, mas só 2 com texto. |
| **1.3** | Cobertura ampla de texto | URLs oficiais lidas do frontmatter dos `.md`; parser Python equivalente ao `LawParser.kt` corrige UIDs com ponto de milhar (`#art-1.228`); original extraído dos `<strike>` do Planalto; vigente do compilado; redações intermediárias citadas por 33 atos alteradores. | 1.514 artigos / 4.454 versões / 3.102 com texto. |
| **1.4** | Correção jurídica | Textos riscados com nota de ato posterior deixam de ser chamados de "originais"; revogação parcial deixa de ser `REVOKED`; datas fim nunca anteriores ao início; originais fragmentados sinalizados. | 1.501 artigos / 3.574 versões / 2.227 com texto. |
| **1.5** | Auditoria final | Detector de notas posteriores passa a cobrir parênteses não fechados e notas sem parêntese; `REVOKED` com eventos posteriores é rebaixado para `ALTERED`; docs sincronizados. | 1.501 artigos / 3.559 versões / 2.212 com texto. |
| **1.6** | Documentalidade e rastreabilidade | Eventos granulares por dispositivo (`nomeDispositivo`) com ID estável; assinatura/publicação separadas de vigência; classificação explícita de revogação total/parcial/§/inciso/alínea/item; `history.json` com `recoveryStatus`, quatro avaliações de verificação, ligação evento↔versão e recuperação documental via Normas.leg.br/Planalto; banco v3 normalizado (evento, alvo, publicação, vigência, verificação) com migração v1/v2 sem perda de dados; diff de Myers e `CompareScreen` com filtros, cronologia correta e estado de recuperação visível; 20 normas com parser e histórico validados; cláusulas de revogação rejeitadas como redação. | 2.114 artigos / 6.356 versões / 3.704 com texto; 6.353 eventos oficiais; 668 redações recuperadas de 733 atos consultados; 2.652 versões permanecem `EVENT_ONLY` (sem texto inventado). |

| **1.7** | Fontes oficiais e atualização contínua | Fase A: `cjhttp`, cache `sha256(URL)`, checkpoint, breaker e gate. Fase B: conector INLABS/DOU com decisões documentais (INLABS em manutenção; 2.652 `EVENT_ONLY` permanecem sem texto inventado). Fase C: normalizador canônico, `vides` do Senado, 330 dossiês em quarentena e zero promoção de redação. Fase D: `effectiveBasis` + `rationale`, esquema v4 `ADD COLUMN`-only, 17 datas calculadas e 6.339 lacunas `UNKNOWN`. Fase G: `buildinfo.json`, manifest com hashes, coordenador de atualização OTA com rollback e runbook; sem publicação externa neste loop. | 2.114 artigos / 6.356 versões / 3.670 `CONFIRMED_FULL`; 6.353 eventos oficiais. |

## Observação

As versões 1.3 e 1.4 continham dados que a auditoria posterior considerou incorretos
(redações intermediárias datadas como originais). Elas permanecem no servidor apenas como
registro histórico; **use sempre a última versão**.
