# Estado do loop — CodexJuris v1.7

Data-base: 2026-11-27 · Modo: **L2** (habilitado explicitamente pelo plano v1.7).

## Última execução

- Fase A concluída e verificada: `requests.Session` com pool, cache por fonte,
  checkpoint, breaker, métricas, fixtures, baseline e gate de publicação na auditoria.
- Nenhum asset da v1.6 foi promovido; `history.json`, `timeline.json` e
  `GERACAO_RELATORIO.md` (seção 1.6) permanecem com os hashes da entrega estável.
- Nenhum push ou merge. Fase F permanece bloqueada até ADR aprovado.

## Verificação executada

- `python3 -m unittest discover -s tools/tests -p 'test_*.py' -v` — 37 testes.
- `python3 tools/audit_sqlite.py` — `gate_publicacao: true`,
  `migracao_somente_add_column: true`, `recovery_status_ausente: 0`.
- `python3 tools/baseline_v17.py` — determinístico (hash estável entre execuções).
- `python3 tools/generate_report_v17.py` — determinístico (hash estável).
- `sh gradlew :app:testDebugUnitTest :app:assembleDebug --offline --rerun-tasks`.

## Próximo

1. B: conector INLABS/DOU e fallback do Planalto (confirmar coleções históricas).
2. C/D: LexML (confirmar OAI-PMH) e Câmara v2 (confirmar swagger) — anti-alucinação.
3. G: gate de publicação no pipeline; E: versão 1.7 e entrega; F: somente com ADR.

## Decisões pendentes do dono (Apêndice C)

- Jurisprudência (Fase F / ADR-001).
- Próximas normas do acervo.
- Âmbito municipal.
- Assinatura do manifest de dados.
- Canal de feedback.
