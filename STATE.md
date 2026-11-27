# Estado do loop — CodexJuris v1.7

Data-base: 2026-11-27 · Modo: **L2** (habilitado explicitamente pelo plano v1.7).
Worktree: `.worktrees/v1.7-b` · branch: `phase-b`.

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
- Fase D: commit local nesta sequência, tag anotada `v1.7-d-phaseD`.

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

## Próximo

1. Commits/tags locais de C e D concluídos, sem push; seguir com a Fase G.
2. G: gate de publicação no pipeline + atualização contínua sem reinstalação.
3. E: versão 1.7 e entrega; F: somente com ADR aprovado pelo dono.
4. Hardening futuro (não bloqueante): validar identidade do ato, não apenas
   `markup.strip()`, antes de aplicar a presunção da LINDB.

## Decisões pendentes do dono (Apêndice C)

- Jurisprudência (Fase F / ADR-001).
- Próximas normas do acervo.
- Âmbito municipal.
- Assinatura do manifest de dados.
- Canal de feedback.
- Recuperação efetiva: coleções históricas acessíveis e/ou credencial INLABS válida.
