# Estado do loop — CodexJuris v1.7

Data-base: 2026-11-27 · Modo: **L2** (habilitado explicitamente pelo plano v1.7).
Worktree: `.worktrees/v1.7-b` · branch: `phase-b`.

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

## Próximo

1. Receber verificação do subagente e o resultado do build; corrigir achados.
2. Commit local + tag `v1.7-b-phaseB` no branch `phase-b` (sem push).
3. C/D: LexML (confirmar OAI-PMH) e Câmara v2 (confirmar swagger) — anti-alucinação.
4. G: gate de publicação no pipeline; E: versão 1.7 e entrega; F: somente com ADR.

## Decisões pendentes do dono (Apêndice C)

- Jurisprudência (Fase F / ADR-001).
- Próximas normas do acervo.
- Âmbito municipal.
- Assinatura do manifest de dados.
- Canal de feedback.
- Recuperação efetiva: coleções históricas acessíveis e/ou credencial INLABS válida.
