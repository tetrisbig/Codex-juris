# Estado do loop — CodexJuris v1.7

Data-base: 2026-11-29 · Modo: **L2** (habilitado explicitamente pelo plano v1.7).
Worktree ativo: `.worktrees/v1.7-ota` · branch: `fix-busca-numeros` (reestruturação v8 e correção da vigência commitadas e enviadas; PR `#12` em mesclagem; sem tag/release).

## Fase B fechada

- Commit local `6c16a61`, tag anotada `v1.7-b-phaseB` no branch `phase-b`; sem push.
- Verificador L2 **APPROVE** e `python3 tools/verify_phase_b.py` reaprovado após o parecer.

## Última execução (Fase B)

- Conector INLABS (`tools/connectors_inlabs.py`) com login/download via `cjhttp`,
  cookie `inlabs_session_cookie`, header `origem`, janela de 120 dias e
  credenciais **somente** por `CJ_INLABS_EMAIL`/`CJ_INLABS_PASSWORD`.
- Parser DOU (`tools/dou_parser.py`): XML/CDATA, ZIP, offsets auditáveis,
  revogações (com barreira de ruído e veto) e vigência (prazo por extenso).
- `tools/recovery_b.py`: 2.652/2.652 versões `EVENT_ONLY` e 469/469 atos da
  baseline com `recoveryDecision`; 4 registros em `recoveryAttempts`
  (3 URLs DOU distintas, todas HTTP 200 com frameset/PDF/captcha, sem texto).
- INLABS em manutenção (404 “Sistema em Manutenção”); coleções históricas
  (`www.in.gov.br/.../base-de-dados`) HTTP 502. **Zero redação promovida**,
  nenhum `recoveryStatus` alterado (3.670 / 34 / 2.652).
- Relatórios atualizados: `docs/GERACAO_RELATORIO.md` (seção Fase B) e
  `docs/RELATORIO_C_COBERTURA.md` (adendo v2 com decisão por norma).
- Verificador L2 (subagente): **APPROVE**, sem achados bloqueantes; revisou
  `cjhttp`, `connectors_inlabs`, `dou_parser`, `recovery_b`, `verify_phase_b`,
  compatibilidade com `LawVersions.kt` e a coerência dos relatórios.
- Build Gradle completo: **BUILD SUCCESSFUL** (41 tarefas, `testDebugUnitTest`
  + `assembleDebug`). Artefatos `app/build/` com caminhos do worktree foram
  restaurados; não entram no commit.

## Verificação executada

- `python3 -m unittest discover -s tools/tests -p 'test_*.py'` — 62 testes OK.
- `python3 tools/recovery_b.py --probe` — sonda limitada; 4 resultados.
- `python3 tools/verify_phase_b.py` — `aprovado: true`; 2.652 decisões,
  469 atos cobertos, nenhuma promoção sem evidência.
- `python3 tools/audit_sqlite.py` — `gate_publicacao: true`,
  `migracao_somente_add_column: true`, `recovery_status_ausente: 0`.
- `sh gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug --offline
  --rerun-tasks` com `ANDROID_HOME`/`ANDROID_SDK_ROOT` apontando para
  `/data/user/0/ai.antigem/files/home/android-sdk` — BUILD SUCCESSFUL.

## Fases C e D fechadas (commits/tags locais, sem push)

- Fase C: commit local `67aaf12`, tag anotada `v1.7-c-phaseC`.
- Fase D: commit local `a0d053d`, tag anotada `v1.7-d-phaseD`.

- OpenAPI oficial do Senado confirmada em
  `https://legis.senado.leg.br/dadosabertos/v3/api-docs`: `legislacao/{codigo}`,
  `/urn`, `/lista`, `/tiposVide` ativos; `/materia/atualizadas` e correlatas
  `(DEPRECATED)` substituídas por `/dadosabertos/processo` e
  `/dadosabertos/processo/{id}`. Limite declarado: 429 acima de 10 req/s.
- C1: 3.909 rótulos, 3.909 idempotentes, 0 sem chave, 261 colisões (`caput`)
  mantidas como lacuna. C2: LexML `LACUNA_EXPLICITA` — a Parte 4 oficial
  descreve OAI-PMH, mas não publica URL base viva; endpoint não inventado.
- C3: 30 versões amostradas, redução média de candidatos 0,95 via
  `documentos.documento[].vides.vide[]` (fixture real).
- C4/C5/C6: 564 mismatches reclassificados (234 reenquadrados, 329
  permanecem, 1 divergência de artigo); 330 dossiês em quarentena;
  **0 alteração em `history.json` pela Fase C** e statuses 3.670 / 34 / 2.652 intactos.
- D1: 160 cláusulas reais em 153 atos; precisão 50/50 no controle manual e
  recall 154/160 (96,25%). D2: 17 datas calculadas, 100% com rationale;
  6.339 `UNKNOWN` com motivo (5.411 sem ato em cache, 922 com cláusula mas
  sem publicação registrada, 6 não classificadas). LINDB só com ato lido e
  sem cláusula — zero aplicações no corpus atual.
- D3: `DB_VERSION = 4`, `effective_basis` via `ADD COLUMN`-only; Comparar
  distingue confirmada/calculada/desconhecida, inclusive bases sem o campo.
- D4: 6.356 versões com `effectiveBasis`; projeção jurídica idêntica a
  `6c16a61`; hash de `history.json` de
  `96edf00d…` para `251697e5…`.

## Verificação executada (Fases C/D)

- `python3 -m unittest discover -s tools/tests -p 'test_*.py'` — **78 testes**,
  suíte verde após ajustar a invariante v1.6 que proibia vigência imediata
  igual à publicação (agora exige `CALCULATED_FROM_CLAUSE` + cláusula literal).
- `python3 tools/matching_c.py` — `aprovado: true`; 564 mismatches, 330 dossiês.
- `python3 tools/verify_phase_cd.py` — `aprovado: true`; 19 checks,
  nenhuma promoção de redação, migração `ADD COLUMN`-only.
- `python3 tools/audit_sqlite.py` — `gate_publicacao: true`,
  `migracao_somente_add_column: true`, `effective_basis_ausente: 0`,
  `vigencia_calculada_sem_rationale: 0`.
- Gradle `:app:testDebugUnitTest` + `:app:assembleDebug` — **BUILD SUCCESSFUL**
  (41 tarefas); rerun de `:app:testDebugUnitTest` após as correções do L2 também
  **BUILD SUCCESSFUL** (22 tarefas).

## Fase G — verificada L2 (APPROVE) e commitada localmente

- Tag local anotada `v1.7-g-phaseG` no HEAD desta fase. Sem push/merge/release.
- Verificador L2: **APPROVE** na reexecução sobre `bf4f2a9`, após a correção dos
  dois bloqueantes do primeiro REJECT. Três achados não bloqueantes foram fechados
  em seguida: toast de "Base reprocessada" só em sucesso (falha registra `ok=0`),
  caches de `LawVersions`/`SenadoTimeline` descartados quando o backup desaparece,
  e documentação atualizada. Nenhum deles altera o contrato verificado.

- G1: `tools/build_manifest.py` gera `buildinfo.json` com `data_version`
  `1.7.0-20261127T221141Z`, 22 assets com `sha256`/tamanho e contagens reais.
  `--check` valida sem gravar.
- G2: `dist/update-manifest.json` e `dist/CHECKSUMS-v1.7.txt`; URLs relativas
  (`assets/...`), nenhum host inventado. Sem release/publicação externa.
- G3: `DataUpdateCoordinator`, `HttpUpdateTransport` e modelos puros em
  `data/update/`; leitura `filesDir/data` com precedência sobre assets; rollback
  por `.old`, marcador de interrupção, HTTPS obrigatório, redirects até HTTPS,
  versão inicial do `buildinfo.json`, caches invalidados na reingestão e
  `data_update_log` com `ok=0` em falha. `AndroidManifest` com `INTERNET`.
- G4: `tools/ci_dados.py` executou ciclo local aprovado
  (`tools/state/ci_dados.json`); workflow declarativo em
  `.github/workflows/ci-dados.yml`. Nenhum remoto/runner remoto, logo zero ciclos
  de publicação — lacuna operacional explícita.
- G5/G6/G7: `docs/RUNBOOK.md` com gate, thresholds, playbooks e receita de nova
  norma (comandos inexistentes removidos); `docs/ADR-001-jurisprudencia.md` e
  `docs/APENDICE_C_DECISOES.md` com decisões pendentes.
- G8: canal de feedback segue pendente do dono (Apêndice C).
- Inventário L2 apontou 13 riscos; os corrigíveis localmente foram tratados.
  Permanece sem solução: host de release, staging `dist/assets/`, dois ciclos de
  CI, retenção de 12 versões, job de `anomalies[]` e canal de feedback.
- Primeiro verificado L2: **REJECT** com 2 bloqueantes — (1) `reingest()` engolia
  falha e a OTA podia ser marcada `APLICADO` com base não reingerida; (2) backup
  em `cacheDir` podia ser removido pelo SO e deixar marcador órfão/base parcial.
  Correções: `reingest(): Result<Unit>` via `ResultadoIngestao`, backup em
  `filesDir/updates`, limpeza para assets embutidos quando o backup desaparece,
  HTTPS rejeitado antes de `openConnection`, `url == assets/<arquivo>` e
  `CHECKSUMS-v1.7.txt` gerado/validado pelo próprio `build_manifest.py`.

### Verificação executada (Fase G)

- `python3 -m unittest discover -s tools/tests -p 'test_*.py'` — **84 testes**,
  suíte verde (78 anteriores + 6 de G).
- `python3 tools/build_manifest.py --check` — `valido: true`.
- `python3 tools/ci_dados.py` — 4 etapas aprovadas; `publicado: false`.
- Gradle `:app:testDebugUnitTest :app:assembleDebug --offline --rerun-tasks` —
  **BUILD SUCCESSFUL** (41 tarefas), **57 testes Kotlin** (46 anteriores + 11 de G).
  Rerun final após as correções do REJECT: **BUILD SUCCESSFUL** (5min47s),
  41 tarefas executadas, 57 testes Kotlin aprovados. Corrigidas as iterações
  anteriores: `validja`, `repo.runCatching`, asserção de TTL e, após o REJECT,
  propagação de falha de reingestão e backup em `filesDir`.
- `git rm -r --cached app/build` removeu 1.006 artefatos de build versionados;
  os arquivos físicos foram preservados e `.gitignore` agora cobre `/app/build`.

## Fase E — proposições em curso (em verificação)

- E1: conector Câmara v2 em `tools/connectors_camara.py`, somente `cjhttp`,
  `siglaTipo` confirmado, `sigla` registrado como 400, `uri` validada no host
  oficial e campos ausentes tolerados (API v2 é sujeita a mudanças).
- E2: conector Senado em `tools/connectors_senado.py` pela rota atual
  `/dadosabertos/processo`; `/materia/atualizadas` registrado como
  `(DEPRECATED)` e nunca chamado. Limite 429 acima de 10 req/s documentado.
- E3: detector conservador em `tools/impacto_e.py`; 476 itens → 52 candidatos,
  4 ambiguidades descartadas, 420 sem referência ao catálogo. Amostra em
  `docs/E3_REVISAO_AMOSTRA.md` com 52 linhas pendentes de revisão humana (C-09).
- E4: área “Em trâmite” em `CompareScreen.kt`, somente leitura local, com data
  de verificação, link oficial validado e situações não confirmadas contadas à
  parte. Nenhuma requisição de rede na tela.
- E5: `DB_VERSION = 5`, quatro tabelas novas e índices `IF NOT EXISTS`, sem
  `DROP` e sem `ALTER` novo; 52 proposições/52 alvos carregados pela auditoria,
  0 órfãos e 0 URLs não oficiais. Instalação v4 com normas existentes ingere o
  asset E uma vez no `ensureIngested()`. Nenhuma redação, vigência,
  `recoveryStatus` ou `recoveryDecision` alterada.
- Asset `app/src/main/assets/proposicoes/proposicoes.json` regenerado e
  `buildinfo.json`, `dist/update-manifest.json` e `dist/CHECKSUMS-v1.7.txt`
  atualizados pelo `build_manifest.py` com gate aprovado.

### Verificação executada (Fase E)

- `python3 -m unittest discover -s tools/tests -p 'test_*.py'` — **97 testes**,
  suíte verde (84 anteriores + 13 de E).
- `python3 tools/audit_sqlite.py` — `gate_publicacao: true`, 52 proposições e
  52 alvos, `migracao_sem_drop: true`, `migracao_somente_add_column: true`.
- `python3 tools/verify_phase_cd.py` — `checks.aprovado: true` (verificação
  C/D preservada; checagem de migração ajustada para `DB_VERSION = 5`).
- `python3 tools/build_manifest.py --check` — `valido: true`.
- `python3 tools/verify_phase_e.py` — 15 checks aprovados, 52 proposições e
  52 alvos; `history.json` com `sha256` idêntico ao da Fase D.
- `python3 tools/ci_dados.py` — 5 etapas aprovadas, `publicado: false`.
- Gradle: primeiro build falhou por anotação `@Composable` deslocada na função
  auxiliar de URL; corrigido. Rerun com `--rerun-tasks`: **BUILD SUCCESSFUL**
  (41 tarefas, 7m51s), 58 testes Kotlin/0 falhas; rerun incremental:
  **BUILD SUCCESSFUL** (41 tarefas up-to-date); após a correção do verificado,
  **BUILD SUCCESSFUL** (3 tarefas executadas, 38 up-to-date).

### Verificador L2 — primeira rodada: REJECT (sem commit/tag)

- **Alta (bloqueante):** a janela da Câmara não era aplicada na coleta e os
  documentos afirmavam o contrário. Confirmado o significado de
  `dataInicio`/`dataFim` no OpenAPI 3.0.1 (`/api/v2/api-docs`): intervalo de
  **tramitação**, não de apresentação. Corrigido: janela repassada no cursor,
  asset e relatório registram a semântica e a distinção da janela relativa do
  Senado; lacuna falsa removida.
- **Média:** produtor gravava `confianca` e consumidor/auditoria liam
  `confidence`, deixando a coluna vazia. Padronizado para `confidence` e
  verificado no `verify_phase_e.py`.
- **Média/baixa:** situação inesperada caía em `EM_TRAMITE`. Substituído por
  allowlist documentada de situações em curso; `DESCONHECIDA` para valores
  inesperados e para campos oficiais em conflito.
- Informativo: `docs/BASELINE_V17.md` passou a constar como modificado durante
  a revisão; inclusão no commit é intencional (registro das rotas confirmadas).
- Nenhuma redação, vigência, `recoveryStatus` ou `recoveryDecision` alterada.

### Verificador L2 — segunda rodada: APPROVE

- Reverificação somente-leitura: janela aplicada e documentada, `confidence`
  gravado/persistido (52/52 linhas não vazias: 48 `alta`, 4 `media`), nenhuma
  situação inesperada promovida a `EM_TRAMITE`, `history.json` idêntico.
- Evidências reexecutadas: 97 testes Python OK, `verify_phase_e.py` 15/15,
  auditoria e `verify_phase_cd.py` aprovados, manifest válido, `ci_dados.py`
  5 etapas com `publicado: false`, Gradle `BUILD SUCCESSFUL`, `git diff --check`
  limpo e 0 artefatos de build versionados.
- Autorizado pelo verificador: **commit local** e **tag anotada
  `v1.7-e-phaseE`**. Não autorizado: push, merge ou release.

## C-09 — infraestrutura + importação dos vereditos (concluído)

- Overlay versionado `docs/E3_REVISOES_APROVADAS.json` (`overlayVersion: 1`,
  **52 decisões**) é a única fonte de verdade dos vereditos. Assinatura do
  responsável: `Ledson`, `2026-11-28T13:21:00Z`, escopo 52/52
  (51 `CONFIRMED`, 1 `REJECTED`). Nenhum veredito foi inferido pelo sistema.
- `tools/overlay_e3.py` valida esquema, ISO8601 UTC, URL HTTPS oficial,
  duplicidade, referência inexistente e motivo obrigatório em `REJECTED`.
  `tools/proposicoes_e.py` aplica por `(propositionRef, targetKey)` e gera
  `docs/E3_REVISAO_AMOSTRA.md` + `docs/E3_KIT_REVISAO.md` por escrita atômica.
- Asset passa a conter `targetKey`, `reviewStatus`, `reviewedBy`, `reviewedAt`,
  `evidenceUrl` e `reviewNote`; SQLite sobe para `DB_VERSION = 6` somente com
  `ALTER TABLE ... ADD COLUMN` (linha antiga preservada com `PENDENTE`).
- `LawRepository` expõe contadores separados; a tela distingue
  "Confirmado por revisor (dd/mm)", "Detectado — não revisado" e quarentena
  de rejeitados com motivo. Nenhum pendente é exibido como afirmativo.
- Limiar de precisão fixado antes da revisão: **≥ 90% de acerto entre os casos
  efetivamente julgados**, registrado no cabeçalho do lote.
- Importação: `tools/importar_revisao_c09.py` lê o CSV e a folha assinada sem
  modificá-los, casa por `(propositionRef, targetKey)`, preserva os
  dispositivos do lote (refinos ficam só na observação), corta observações
  truncadas em limite de frase e grava com `oe.salvar()` (valida + atômica).
  Asset/documentos/regeneração preservam os vereditos byte a byte; somente
  `checkedAt` se atualiza por ser campo de coleta, comportamento da Fase E.
- Evidências pós-importação: 104 testes Python OK, `audit_sqlite.py`
  `gate_publicacao: true` (0 inválidos, 0 pendentes com revisão, 0 confirmados
  sem revisão/evidência, 0 rejeitados sem motivo), `verify_phase_e.py` 26/26
  (`CONFIRMADO 51 / REJEITADO 1 / PENDENTE 0`), `verify_phase_cd.py` aprovado,
  manifest válido, `ci_dados.py` 5 etapas/`publicado: false`, Gradle
  `BUILD SUCCESSFUL`, `git diff --check` limpo.
- `history.json` mantém o `sha256` inalterado; nenhuma redação, vigência,
  `recoveryStatus` ou `recoveryDecision` foi tocada.
- ✅ **[GATE-2]** fechado com autorização explícita do dono: Apêndice C,
  `GERACAO_RELATORIO.md` e `RELATORIO_C_COBERTURA.md` atualizados; commit local
  e tag anotada `v1.7-e-c09` criados neste fechamento. Sem push, merge ou
  release.
- Verificador L2 da importação: **APPROVE**, sem achados bloqueantes.

## Fase F1 — implementada no worktree (sem commit/tag)

- ADR-001 carimbada por Ledson em `2026-11-28T14:20Z`, opção (ii): capa
  processual (DataJud) + links profundos para portais oficiais. C-01 marcado
  `CONCLUÍDO` no Apêndice C.
- Curadoria versionada `docs/F1_FONTES_OFICIAIS.json`; gerador único
  `tools/juris_f1.py` produz `app/src/main/assets/juris/processos.json` com
  3 capas STF (`badge=CURADO`), 3 vínculos literais e 4 lacunas. Hash do asset:
  `0c682660e5ecd7746d9cd22ad1dc1f180ef7281f8aacc89a07c61b6e69ac7eaf`.
- `DB_VERSION = 7`: `juris_ref`, `juris_favorite`, `precedent` (vazia), todas
  `CREATE TABLE IF NOT EXISTS`, sem `DROP` e sem `ALTER` novo. Ingestão
  idempotente; favoritos e aviso local de novos andamentos são somente aditivos.
- UI: aba “Processos”, área “Processos e julgados”, seção “Processos
  relacionados” no artigo e resumo na norma. Links apenas HTTPS `*.jus.br`.
  Offline-first com aviso de idade; deep link exige rede.
- Nenhum texto decisório, ementa ou tese: `precedent` permanece vazia e todos
  os vínculos ficam `PENDENTE`. TRT-2 `1004752-21.2020.5.02.0000` é lacuna
  explícita (DataJud 504), não capa inventada.
- Gate/manifest/CI: `audit_sqlite.py` `gate_publicacao: true`;
  `verify_phase_f1.py` 16/16 (inclui a CLI `--check`); `build_manifest.py`
  aprovado com `data_version 1.7.0-20261128T155227Z`; `ci_dados.py` 6/6,
  `publicado: false`; `git diff --check` limpo. Verificador L2: 1º REJECT
  (`KeyError` em `--check`), corrigido; 2º **APPROVE**.
- Evidências: 116 testes Python OK, 64 testes Kotlin/0 falhas, Gradle
  `:app:testDebugUnitTest :app:assembleDebug` `BUILD SUCCESSFUL`,
  `history.json` com `sha256`
  `251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`.
- Com autorização do dono: commit local `9423a5a` e tag anotada
  `v1.7-f1-phaseF1`. Nenhum push, merge ou release foi executado.

## Autoatualização contínua (fase OTA)

- Worktree correto: `.worktrees/v1.7-ota`, branch `phase-ota`, HEAD `3976e84`,
  equivalente ao `master` remoto `1431328`. Worktree acidental do ChordPlay
  removido; sessão movida para o repo certo.
- Dono declarou repo `https://github.com/tetrisbig/Codex-juris.git` e host
  `https://tetrisbig.github.io/Codex-juris/` (C-03/C-08 `CONCLUÍDO`). Remote
  `origin` configurado; push e merge em `master` executados com autorização
  explícita (PRs `#1`–`#8`). Tag anotada `v1.7-ota` e release com todos os
  artefatos criadas em `2026-11-28T20:13Z` com autorização do dono.
- `.github/workflows/atualizar-dados.yml`: diário 05:23 UTC + `workflow_dispatch`.
  Coleta oficial **apenas** de `fetch_senado_timeline.py --refresh`;
  `proposicoes.json` (vereditos humanos C-09) e `juris/processos.json`
  (curadoria F1/ADR-001) são snapshots congelados. Depois: `build_manifest.py`,
  `ci_dados.py`, `publicar_pages.py`, `upload-pages-artifact` e `deploy-pages`.
  Sem `git push`, tag, merge ou release no job.
- `tools/publicar_pages.py`: materializa `dist/assets/`, revalida todos os
  hashes e grava `dist/versoes/indice.json` com 12 versões de metadados.
  URLs relativas preservadas; o host é decidido no app, não inferido no gerador.
- `Prefs.UPDATE_BASE_URL_PADRAO` = URL do dono; `App.kt` já chama
  `verificarAoAbrir` e `repo.reingest()` após download válido. Modo offline
  continua disponível gravando `""` no canal.
- Evidências locais e remotas: ver seção `Evidências OTA` ao final deste arquivo.
  Veredito L2: 1º REJECT; 2º/3º **APPROVE**; 4º **APPROVE** final cobrindo
  as correções do runner (`6423f2c`, `3976e84`) e o deploy validado.
- Publicação remota concluída via GitHub Actions/Pages. Cloudflare/Netlify
  continuam documentados como alternativa se o repo deixar de ser público.
  Nenhuma capa/tese/redação/vigência/`recoveryStatus` alterada.

## Evidências OTA

- `python3 -m unittest discover -s tools/tests -p 'test_*.py'`: **125 testes OK**
  (inclui os 9 novos de `tools/tests/test_v17_ota.py`).
- Gradle `:app:testDebugUnitTest :app:assembleDebug` (`--offline`):
  **BUILD SUCCESSFUL em 2m20s**; relatório XML: **65 testes Kotlin,
  0 falhas, 0 erros, 0 ignorados**.
- `python3 tools/ci_dados.py`: **6/6 etapas aprovadas**, `aprovado: true` no
  clone limpo em `2026-11-28T19:31:13.773859Z`; a publicação remota é feita
  somente pelo workflow, nunca por este script (`publicado: false`).
- `python3 tools/build_manifest.py --check`: `valido: true`.
  `python3 tools/publicar_pages.py --check`: `valido: true`, 24 assets.
  `git diff --check`: limpo (exceto trailing whitespace preservado nos HTMLs
  oficiais do corpus versionado, conteúdo original das fontes).
- `gh auth status`: login como `tetrisbig` (escopos `gist`, `read:org`, `repo`,
  `workflow`). `gh repo view`: `Codex-juris`, visibilidade `PUBLIC`.
- Autorização humana: login `gh` como `tetrisbig`, token com escopo `workflow`
  (necessário para enviar `.github/workflows/`); repo confirmado `PUBLIC`.
- Commit local `765c810` (`feat: publicacao continua de dados via GitHub Actions
  e Pages`). Push de `master` e `phase-ota` concluídos. PR `#1` aberto e
  **MERGED** em `master` (`mergeCommit 41ad894`, `2026-11-28T18:47:21Z`), com
  aprovação explícita do dono para o merge.
- Pages configurado via API como `build_type=workflow`, URL
  `https://tetrisbig.github.io/Codex-juris/`. Primeiro deploy (`46177781938`)
  falhou em 2 s por environment protection: o ambiente `github-pages` só
  permitia a branch `main`, enquanto o default é `master`. Corrigido via API
  adicionando `master` às `deployment-branch-policies`. Segundo deploy
  (`46177923324`) falhou na coleta: runner limpo não tem `requests`, exigido por
  `tools/cjhttp.py`. Corrigido com `requirements.txt` (`requests>=2.31,<3`) e
  step `pip install -r requirements.txt` antes dos geradores. Correção
  commitada localmente como `1b8a999`, enviada e mesclada via PR `#2`
  (`mergeCommit a905fd7`, `2026-11-28T18:58:03Z`). Terceiro deploy
  (`46178672773`) falhou na coleta: `fetch_redacoes.py` usava backslash dentro
  de expressão de f-string, sintaxe só aceita a partir do Python 3.12, enquanto
  o runner usa 3.11. Corrigido calculando `digits` antes da f-string, com teste
  `ast.parse(feature_version=(3, 11))` para todos os geradores. Correção
  commitada como `ad3686e`, enviada e mesclada via PR `#3`
  (`mergeCommit c273df5`, `2026-11-28T19:00:00Z`). Quarto deploy
  (`46178839615`) falhou no gate E: `numdias=7`, relativo ao dia da coleta,
  excluiu 3 proposições revisadas em C-09 cuja amostra foi coletada em 27/11.
  Corrigido para `--numdias 8`, preservando os 3 alvos; teste local com
  `--desde 2026-11-20 --ate 2026-11-28 --paginas 1 --numdias 8` gerou 54
  proposições com `51 CONFIRMADO / 1 REJEITADO / 2 PENDENTE`, e
  `verify_phase_e.py` + `audit_sqlite.py` aprovaram. Correção commitada como
  `22667ef`, enviada e mesclada via PR `#4` (`mergeCommit 6067f22`,
  `2026-11-28T19:06:42Z`). Quinto deploy (`46179448525`) falhou na suíte:
  regenerar `proposicoes.json` com `ate` corrente quebrou 4 testes que fixam
  o snapshot revisado (`PENDENTE: 0`, `ate=2026-11-27`). Decisão: **congelar**
  `proposicoes.json` no job, sem relaxar nenhum teste. É o artefato com vereditos
  humanos de Ledson (51 `CONFIRMADO` / 1 `REJEITADO`); refazê-lo acrescentaria
  itens sem decisão e poderia derrubar vereditos se a evidência mudasse
  (`targetKey`). Simulação local do job (`ota_probe6`) mostrou que gerar F1 com
  carimbo novo também muda o `sha256` e quebra 2 testes de reprodução exata;
  F1 (curadoria ADR-001) também foi congelado. Atualização contínua permanece
  apenas em `timeline.json`. Regressão coberta em `test_v17_ota.py`
  (`assertNotIn("proposicoes_e.py")`, `assertNotIn("tools/juris_f1.py")`,
  snapshot C09 exato). Correção commitada como `95b4abf`, enviada e mesclada
  via PR `#5` (`mergeCommit 8015566`, `2026-11-28T19:23:03Z`). Sexto deploy
  (`46180901549`) ainda falhou na suíte com `FAILED (failures=1)`; como
  `ci_dados.py` só registrava a última linha, o nome do teste não aparecia no
  log. Melhorado o relatório para incluir linhas `FAIL:`/`ERROR:`/
  `AssertionError:`; sétimo deploy (`46181119007`) revelou a causa:
  `test_v17_phase_d.py::test_corpus_real_e_controle_manual` — `0 not >= 40`.
  `tools/atos_cache/` (45 HTMLs oficiais, 2,4 MB) era ignorado pelo git e
  ausente no checkout limpo. Corrigido versionando o cache como fixture
  determinístico (`.gitignore` ajustado); nenhum teste foi relaxado. Correção
  commitada como `3976e84`, enviada e mesclada via PR `#7` (`mergeCommit
  1431328`, `2026-11-28T19:29:42Z`). Clone local completo (com `.git`, como o
  runner) passou: `ci_dados.py` 6/6 em `2026-11-28T19:31:13.773859Z`,
  `publicar_pages.py --check` OK. Oitavo deploy (`46181611907`) passou todos os steps, inclusive
   `configure-pages`, `upload-pages-artifact` e `deploy-pages`.
- Validação pública em `2026-11-28T19:33:46Z`:
  `https://tetrisbig.github.io/Codex-juris/update-manifest.json` HTTP 200
  (`last-modified: 2026-11-28T19:32:13Z`), `data_version=
  1.7.0-20261128T193153Z`, versão anterior `1.7.0-20261128T155227Z`,
  `contract_version: 2`. **24/24 assets** baixados da URL pública com `sha256`
  e `size` idênticos ao manifesto, sem divergência. `lawversions/history.json`
  publicado com `sha256=251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`;
  `juris/processos.json` (`0c682660…`) e `proposicoes/proposicoes.json`
  (`4dff4f19…`) permanecem com os hashes dos snapshots revisados; apenas
  `senado/timeline.json` foi regenerado (`7e5f621b…`). `versoes/indice.json`
  aponta para a versão atual com `retencao: 12` (1 versão publicada até agora).
- Release `v1.7-ota` publicada em `2026-11-28T20:13Z`, apontando para o `master`
  `158a7932` (código efetivamente implantado). Seis assets: fonte do `master`,
  APK debug (`sha256 2abed5a4…`), APK release unsigned (`fe917eb2…`), site
  `dist/` (`4abbda08…`), pacote consolidado `tudo.zip` (`a2b0b5ce…`) e
  `CHECKSUMS-v1.7-ota.txt`. `gh release download` + `sha256sum -c`: 5/5 OK.
  O build release exigiu buscar `lint-gradle` online; o debug foi compilado
  offline. Nenhum dado jurídico foi alterado.
- Veredito L2: 1º **REJECT** — checkout raso quebrava `verify_phase_cd.py`
  (`git show` de commit antigo) e `proposicoes_e.py` sem `--desde` gravava
  `janela.desde` vazia, reprovada por `verify_phase_e.py`. Corrigido com
  `fetch-depth: 0`; 2º **APPROVE** para commit, push, merge em `master` e Pages;
  3º **APPROVE** para o congelamento dos snapshots C-09 e F1 (simulação do job
  com `ci_dados.py` 6/6); 4º **APPROVE** final para as correções do runner
  (diagnóstico do gate e corpus versionado), com reprodução independente a
  partir do `master` remoto `1431328` (6/6) e deploy `46181611907` verde. A
  ressalva original (alvos C-09 saírem da página 1) desapareceu; nenhum teste
  pré-existente foi enfraquecido.

## Correção pós-release: demora absoluta na abertura (OTA duplicada)

- Relato do dono: "o aplicativo não carrega a base de dados fica em um
  carregamento em loop"; esclarecido depois para "ele entra, mas demora um tempo
  absurdo" e "o problema não é o dispositivo". Não é loop de UI nem falta de
  memória: na primeira abertura da v1.7.0 o app faz o seed completo a partir dos
  assets (`ensureIngested()`: `history.json` de 21,5 MB com 6.356 versões,
  `timeline.json` de 4,6 MB, 20 leis de 5 MB, ~50 mil escritas SQLite) e, logo
  depois, a OTA baixava os 24 assets (~32 MB) e chamava `reingest()`, repetindo
  todo o processamento com `IngestScreen` bloqueando a interface.
- Diagnóstico quantificado: manifesto público `1.7.0-20261128T193153Z` contra
  `buildinfo.json` embutido `1.7.0-20261128T155227Z`. Comparação por `sha256` e
  tamanho dos 24 assets mostrou **um único divergente**,
  `senado/timeline.json` (`7e5f621b…`); os outros 23 são byte-idênticos ao APK,
  mas eram baixados e reprocessados mesmo assim.
- Correção em 5 arquivos Kotlin, sem qualquer dado jurídico alterado:
  - `DataUpdateCoordinator.kt`: novo parâmetro opcional `assetLocal`; arquivos
    já idênticos em `filesDir/data` **ou nos assets embutidos** são validados
    por tamanho + `sha256` e não são baixados. Somente downloads de rede entram
    em `alterados`, o conjunto repassado ao callback; `aoAplicar` recebe
    `Set<String>` em vez de `Int`. Backup/rollback seguem integrais.
  - `LawRepository.kt`: `reingestTimelineOnly()` (apenas `ingestTimeline`, sem
    reler os 21 MB de histórico), `reingest(silencioso = true)` e
    `ingestInternal(publicarEstado)` com abertura do banco dentro do `try`,
    `finally` seguro e estado sempre terminal — nunca `running = true` sem erro.
  - `App.kt`: sem arquivos alterados não há reingestão; só `timeline.json`
    alterada usa `reingestTimelineOnly()`; demais casos usam reingestão
    silenciosa, sem derrubar `ingest.done` nem reexibir `IngestScreen`.
    `assetLocal` ligado a `context.assets`.
  - `UpdateModels.kt`: `errosDeDownload(..., locais)` valida arquivos locais
    sem download; assinatura anterior permanece válida.
  - `DataUpdateTest.kt`: 4 testes novos — local idêntico aceito sem download,
    só timeline alterada não baixa lei, versão nova sem mudança baixa só o
    manifesto, primeira abertura com assets embutidos baixa só a timeline.
- Evidências: `:app:testDebugUnitTest` BUILD SUCCESSFUL, **69/0/0** (antes 65);
  `python3 -m unittest discover -s tools/tests -p 'test_*.py'` **125 OK**;
  `tools/ci_dados.py` 6/6 em `2026-11-28T21:59:51.334784Z`;
  `git diff --check` limpo. Veredito L2: 1º **REJECT** — o skip olhava somente
  `filesDir`, então a primeira abertura ainda transferia os 24 assets; corrigido
  com `assetLocal`; 2º **APPROVE**, com confirmação independente de que apenas
  `senado/timeline.json` diverge do manifesto; 3º **APPROVE** para o bump de
  versão (`versionCode 10`, `versionName 1.7.1`), sem impacto no contrato de dados.
- Publicação autorizada pelo dono em `2026-11-28T22:13Z`: commits
  `40d1015` (correção) e `793c6aa` (bump) enviados para `phase-ota`; PR `#10`
  mesclado em `master` como `4ffb6a0` (`2026-11-28T22:00:24Z`). Tag anotada
  `v1.7.1-ota` aponta para `4ffb6a0`. Release
  [`v1.7.1-ota`](https://github.com/tetrisbig/Codex-juris/releases/tag/v1.7.1-ota)
  com 6 assets: fonte do merge commit, APK debug (`e11a5524…`), APK release
  unsigned (`e00f59cb…`), site `dist/`, `tudo.zip` e
  `CHECKSUMS-v1.7.1-ota.txt`. Download remoto + `sha256sum -c`: **5/5 OK**.
  Manifesto público segue HTTP 200 em `1.7.0-20261128T193153Z` com
  `min_app_version: 1.7.0`; nenhum dado jurídico, snapshot congelado ou vigência
  foi alterado. O deploy diário não foi reexecutado (nenhum asset de dados mudou).
- Ressalva: a primeira instalação ainda paga **uma** ingestão de seed
  offline-first (21,5 MB + ~50 mil upserts). A correção removeu a segunda
  ingestão redundante da OTA e ~31 MB de download desnecessário; o custo que
  resta é o seed único, não um loop.

## Próximo

1. F1 entregue: verificador L2 **APPROVE**, commit local `9423a5a` e tag
   anotada `v1.7-f1-phaseF1` (sem push/merge/release).
2. OTA concluída: `master` com Pages `build_type=workflow` e deploy
   `46181611907` verde. Correções finais (congelar C-09/F1, manter só
   `timeline.json`, diagnosticar falhas do gate e versionar o corpus do runner)
   commitadas em `95b4abf`, `6423f2c` e `3976e84`, mescladas via PRs `#5`–`#7`;
   documentação final via PR `#8`. Manifesto público 200 com 24/24 assets
   validados. Tag/release `v1.7-ota` com fonte, APKs e site publicada com
   autorização do dono; checksums remotos 5/5 OK.
3. Hardening futuro (não bloqueante): validar identidade do ato, não apenas
   `markup.strip()`, antes de aplicar a presunção da LINDB.
4. Correção da demora na abertura entregue: L2 **APPROVE**, PR `#10` mesclado
   (`4ffb6a0`), tag/release `v1.7.1-ota` publicada com 6 assets e checksums
   remotos 5/5 OK. Instalar o APK debug `v1.7.1` sobre o `v1.7.0` com a mesma
   chave; o release unsigned continua sem instalar.

## Correção pós-v1.7.1: busca por número de lei com ano (2026-11-28)

- Relato do dono: busca "tá uma bagunça"; buscas por lei (ex.: `15.487/2026`)
  não localizavam; quando encontravam, mostrava só o artigo original, sem
  contexto de alteração.
- Causa encontrada: consultas numéricas eram encaminhadas pelo regex
  `^art\.?\s*(\d[\d.]*(?:-[A-Za-z])?)$`, que **não aceita ano** (`15.487/2026`);
  a entrada caía no FTS, que tokenizava o número em dígitos separados e
  implicitamente ANDava — sem resultado útil.
- Correção: `FtsQuery.numeroDaConsulta` extrai número com ano (`15.487`,
  `Lei nº 15.487, de 2026`, `Lei nº 10.406, de 10 de janeiro de 2002`); com
  número, busca artigo (`searchByNumber`) com fallback por norma
  (`n.citation LIKE '%' || ? || '%'`). Frases com `exact=true` seguem no FTS.
- Evidências: `:app:testDebugUnitTest` **BUILD SUCCESSFUL, 72/0/0** (69 + 3
  novos); Python 125 OK; gate 6/6; L2 **APPROVE`.
- Follow-up publicado: commits locais `d677e24` e `4145054`, branch
  `fix-busca-numeros`, PR `#12` (sem tag ou release).

## Follow-up 2: "0 resultados" para `15.487/2026` (2026-11-29)

- Relato do dono (captura da tela de pesquisa): campo `15.487/2026`, escopo
  `Toda a base`, mecanismo `FTS local`, `0 resultados`.
- Diagnóstico (duas causas, ambas reproduzidas):
  1. Chip `Termo exato` aparecia em azul-lavanda (`Cj.SecondaryContainer`),
     ou seja, ligado. O redesign M3 acrescentou um ícone de engrenagem nesse
     chip, induzindo clique como se fosse configuração. Com `exact=true`,
     `numeroDaConsulta` retorna `null` e `FtsQuery.build` gera a frase
     `"15 487 2026"`, que não casa com `Lei nº 15.487, de 2026` (token `de`
     entre `487` e `2026`). Prova com FTS4/unicode61 em memória:
     frase exata → 0; termos soltos `15 487 2026*` → 1.
  2. Mesmo com `exact=false`, `LawRepository.search` fazia `return` após
     `searchByNumber` + `buscarPelaNorma`. Como não existe norma `15.487` no
     catálogo (20 leis), o FTS nunca era consultado — e é justamente onde
     aparecem as 51 ocorrências de `15.487` no texto de ECA/CP/CPP.
- Correção publicada via PR `#12`: `LawRepository.search` não encerra mais no
  atalho numérico; cai no FTS (`searchFts`) e, para consultas numéricas com
  `exact=true` sem resultado, tenta os termos soltos como fallback. Removida a
  engrenagem do chip `Termo exato`; dica de aspas exibida só quando o modo está
  desligado.
- Evidências: `:app:testDebugUnitTest` **BUILD SUCCESSFUL, 73/0/0** (novo teste
  `numeroComAnoTemFallbackDeTermosSoltosQuandoExatoFalha`); Python 125 OK;
  `audit_sqlite.py` `gate_publicacao: true`; verifier L2 **APPROVE** (diff
  revisado, sem schema/HTTP/recovery/campos proibidos).
- Publicado via PR `#12`, incluindo o visual M3 versionado na mesma branch.

## Reestruturação estrutural v8 — publicada via PR #12 (2026-11-29)

- Arquitetura-alvo apresentada antes da implementação: normalização relacional,
  separação extração → resolução → validação → apresentação, ingestão por
  hash/versão e busca local com `HitKind` explícito. Nenhuma tabela legada foi
  removida, reescrita ou teve coluna alterada.
- `LawDatabase.kt`: `DB_VERSION = LegalSchema.VERSION` (8); `createV8Objects()`
  chamado em `onCreate`/`onUpgrade` dentro da transação. `HistorySchemaTest`
  e os verificadores Python C/D/E/F1 passaram a validar a versão 8 sem enfraquecer
  as verificações `ADD COLUMN`-only anteriores.
- `LegalSchema.kt`: 13 tabelas (norma, identificadores, divisões, dispositivos,
  versões de dispositivo, alterações, alvos, remissões, tags, fontes, estado de
  ingestão e FTS) + 17 índices; FK e `IF NOT EXISTS` em todas as criações.
  FTS4/`unicode61` mantido por decisão técnica medida: FTS5 falha
  `no such module: FTS5` no SQLite do Android (API 26); benchmark em
  `tools/bench_fts.py` com 3.485 artigos reais/20.000 docs mostrou FTS4 com
  mediana 3,46 ms e FTS5 com 3.696 ms — compatibilidade prevaleceu.
- `LegalIngestor.kt`/`LegalIngestPlanner`: hash `sha256` por asset, estado
  `OK`/`EM_ANDAMENTO`/`FALHA` em `legal_ingest_state`, reprocessamento apenas de
  assets novos/alterados/interrompidos; escrita dentro da mesma transação da
  ingestão legada, com upserts determinísticos e rebuild do FTS por norma.
  `AlteracaoPlanner` extrai causa/operação/publicação do `history.json` sem
  inferir vigência e marca como `PENDENTE` o que não tem evidência explícita.
- `RemissaoParser`/`RemissaoResolver`: gramática + resolução contextual por
  diploma/divisão/qualificador, nunca por igualdade de número. Corrigidos os
  casos reais: chaves sem acento, `item`, `a` de prosa, `§` com número embutido,
  extensão até `Disposições Transitórias` e colisão CF art. 5º/48 × ADCT.
  CDC Art. 1º passa a devolver três remissões para a CF com o art. 48 da ADCT
  separado. `validatedAt` não é preenchido por confirmação automática.
- `SearchEngine`/`LegalHit`: modos distintos (`NORMA`, `DISPOSITIVO`, `TEXTO`,
  `ASSUNTO`, `ALTERACAO`, `REMISSAO`, `HISTORICO`) e rótulo de relação por
  resultado. `LawRepository.search()` conserva o fallback de `15.487/2026` e
  anota cada hit; consultas de alteração/remissão/histórico/norma também leem
  tabelas v8 indexadas. A UI mostra tipo de relação, confiança e situação;
  remissões pendentes não são clicáveis como dispositivo válido.
- Arquivo temporário `ParserDebugTest.kt` removido. Novos testes:
  `RemissaoTest` (A–F + CDC real), `SearchEngineTest` (modos, rótulos,
  incremental/recuperação, alterações sem vigência inventada) e
  `LegalSchemaTest` (migração `ADD ONLY`, FTS4, 2.000 artigos/8.000 dispositivos
  com UIDs determinísticos).
- Evidências executadas nesta sessão: `:app:testDebugUnitTest` +
  `:app:assembleDebug` (`--offline`) **BUILD SUCCESSFUL**, **90 testes Kotlin,
  0 falhas, 0 erros, 0 ignorados**; `python3 -m unittest discover -s tools/tests
  -p 'test_*.py'` **125 testes OK**; `tools/audit_sqlite.py`
  `gate_publicacao: true`; `executar_gate()` aprovado
  (audit + verify C/D, E e F1). Nenhuma execução em aparelho/logcat/E2E visual.
- Verificador L2 da reestruturação: 1º **REJECT** com dois bloqueantes, ambos
  corrigidos e revalidados:
  1. `target_division_uid` era derivado de forma diferente no resolvedor e na
     ingestão, o que deixaria FK órfã com `foreign_keys=ON` e abortaria a
     transação. `LegalHash.divisaoUid(normUid, caminho)` passou a ser a única
     derivação, usada pelos dois lados; `RemissaoTest` confere a igualdade no
     caso real do CDC Art. 1º.
  2. O ramo NORMA de `searchRelacoesV8` selecionava `a.division_path`, coluna
     inexistente em `legal_device`. Passou a ler `COALESCE(d.path, '')` via
     `LEFT JOIN legal_division d`.
  Também foi eliminado o `CONFLICT_REPLACE` em `legal_norm` (o DELETE implícito
  cascatearia e anularia FKs de `legal_amendment`).
- Observação não bloqueante registrada: com a ingestão inteira em uma única
  transação, `EM_ANDAMENTO`/`FALHA` não chegam a ser observados após rollback;
  a recuperação ocorre por divergência de `sha256`, não por status persistido.
  Teste de ingestão real com `foreign_keys=ON` depende de instrumentação/device
  (não há Robolectric offline); a consistência dos UIDs é coberta por teste puro.
- Verificador L2 da reestruturação: 1º REJECT (dois bloqueantes corrigidos),
  2º **APPROVE** após as correções, sem novos achados bloqueantes.
## Correção da vigência da Lei nº 15.487/2026 (2026-11-29)

- O dono corrigiu a auditoria anterior: a vigência está **CONFIRMADA**, com início em
  **07/08/2026**. Fundamento literal do art. 7º: "Esta Lei entra em vigor na data de sua
  publicação." Publicação oficial: DOU, Seção 1, Edição 148, p. 1, de 07/08/2026; texto no
  Planalto `https://www.planalto.gov.br/ccivil_03/_ato2023-2026/2026/lei/l15487.htm`. A
  afirmação antiga de "vigência desconhecida" estava incorreta.
- Antes da correção, 28 versões e 16 espelhos `current` com
  `normCausa = "Lei nº 15.487 de 06/08/2026"` (CP art. 92, CPP art. 313 e 14 dispositivos do
  ECA) tinham `effectiveFrom = null`, `effectiveBasis = UNKNOWN` e rationale dizendo
  "vigência desconhecida".
- Extração generalizada, sem número de lei na lógica: `tools/vigencia_d.py` passou a aceitar
  `--norma-causa` (filtro por substring), `ato_da_norma()` (somente texto local que declara
  `norma:` e `fonte:`), `encontrar_clausula_final()` (preferência pelo fecho da norma) e
  `sincronizar_correntes()`. A fonte oficial versionada é
  `tools/normas_oficiais/lei-15487-2026.txt`. A aplicação foi dirigida
  (`--aplicar --norma-causa "15.487"`), sem `--aplicar` global.
- Resultado: exatamente **44 registros** alterados (28 versões + 16 `current`), somente em
  `effectiveFrom`, `effectiveBasis` e `rationale`. `effectiveFrom = 2026-08-07`,
  `effectiveBasis = CALCULATED_FROM_CLAUSE`; o rationale traz a cláusula literal,
  `Dispositivo fundamentador: Art. 7º` e a fonte oficial (Planalto + DOU Seção 1 de
  07/08/2026). A projeção jurídica protegida pela Fase C/D (texto, `normCausa`,
  `recoveryStatus`, datas de assinatura/publicação etc.) ficou idêntica; nenhum outro registro
  legislativo foi tocado.
- `CALCULATED_FROM_CLAUSE` foi mantido (e não `CONFIRMED_*`) para preservar a invariante
  pré-existente `tools/tests/test_v16_integrity.py`: data igual a `publishedAt` exige cálculo a
  partir de cláusula literal. A confirmação documental do dono ficou registrada no rationale e
  na fonte, sem inventar dispositivo, data ou promover o campo automaticamente.
- Hash de `history.json`: `251697e5…` → `fd9fb2e8…`. Atualizados `buildinfo.json`,
  `dist/update-manifest.json`, `dist/CHECKSUMS-v1.7.txt`, `tools/state/vigencia_d_summary.json`
  (somente D4; D1/D2 preservados) e as constantes de `verify_phase_e.py`/`verify_phase_f1.py`.
  `build_manifest.py --check` e `publicar_pages.py --check` (24 assets) válidos.
- Regressões: 3 novos testes em `tools/tests/test_v17_phase_d.py` (cláusula no artigo final com
  fonte, estado real da base e filtro que não altera outras normas) e 1 teste puro em
  `EffectiveBasisTest.kt` (o primeiro usava `JSONObject`, indisponível no unit test JVM, e foi
  substituído sem enfraquecer a asserção).
- Evidências: Python **128 testes OK**; `audit_sqlite.py` `gate_publicacao: true`,
  `integrity_check: ok`; `verify_phase_cd/e/f1` aprovados; `executar_gate()` aprovado;
  `git diff --check` limpo; Gradle `:app:testDebugUnitTest :app:assembleDebug --offline`
  **BUILD SUCCESSFUL**, **91 testes Kotlin, 0 falhas, 0 erros, 0 ignorados**.
- Verificador L2 desta correção: 1º **REJECT** por usar log Gradle antigo (o teste já havia
  sido corrigido e reexecutado) e por apontar o `STATE.md` contraditório; ambos fechados.
  Reverificação final **APPROVE**, sem achados bloqueantes, sobre o log
  `cj-gradle-15487-final.log` (BUILD SUCCESSFUL, 91 testes Kotlin/0 falhas).
- Publicação: com autorização explícita do dono, commit local `969d0ce`, push da branch
  `fix-busca-numeros` para `origin` (upstream configurado) e abertura do PR `#12` para `master`.
  Sem tag ou release; merge em `master` em andamento via PR `#12`.
- Pendências que permanecem: teste de ingestão real com `foreign_keys=ON` depende de
  device/instrumentação; nenhuma tag ou release pós-v1.7.1 foi criada; a publicação/OTA
  correspondente ainda depende de decisão e execução separadas.

## Decisões pendentes do dono (Apêndice C)

- ~~Jurisprudência (Fase F / ADR-001)~~ — decidida em `2026-11-28T14:20Z`.
- Próximas normas do acervo.
- Âmbito municipal.
- Assinatura do manifest de dados.
- Canal de feedback.
- Recuperação efetiva: coleções históricas acessíveis e/ou credencial INLABS válida.
