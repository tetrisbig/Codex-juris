# Apêndice C — decisões pendentes do dono

Lista viva de decisões que **bloqueiam** implementação, publicação ou coleta.
Nenhuma delas foi resolvida por inferência neste loop.

| ID | Decisão necessária | Estado | Bloqueia | Referência |
|---|---|---|---|---|
| C-01 | Aprovar ADR-001 (jurisprudência/súmulas) | **CONCLUÍDO** (2026-11-28T14:20Z, Ledson) | — | `docs/ADR-001-jurisprudencia.md` |
| C-02 | Canal de feedback do usuário (issue pública, e-mail ou deep link) e política de dados pessoais | **AGUARDANDO** | Botão "reportar problema neste dado" (G8) | `docs/RUNBOOK.md` §7 |
| C-03 | Host público que servirá `update-manifest.json` e os assets | **AGUARDANDO** | Publicação/release da Fase G; canal OTA real | `dist/update-manifest.json` (URLs relativas) |
| C-04 | Credenciais INLABS válidas (`CJ_INLABS_EMAIL`/`CJ_INLABS_PASSWORD`) e autorização de uso | **AGUARDANDO** | Recuperação de texto das decisões INLABS | Fase B / `docs/GERACAO_RELATORIO.md` |
| C-05 | URL base viva do OAI-PMH do LexML ou permissão para manter lacuna | **AGUARDANDO** | Promoção de `LACUNA_EXPLICITA` do LexML | Fase B |
| C-06 | Aprovação humana de release com dois ciclos de CI e retenção de 12 versões | **AGUARDANDO** | Publicação externa; nenhum push foi feito | `tools/ci_dados.py`, `docs/RUNBOOK.md` §3 |
| C-07 | Definição de job contínuo para alimentar `anomalies[]` | **AGUARDANDO** | Monitoramento automático de anomalias | contrato de dados v1.7 |
| C-08 | Publicador responsável por servir `dist/assets/` e manter 12 versões | **AGUARDANDO** | Staging real do manifest; `dist/` hoje não contém `assets/` | `dist/update-manifest.json` |
| C-09 | Revisão humana da amostra E3 (52 proposições com impacto detectado) | **CONCLUÍDO** (28/11/2026) | — | `docs/E3_REVISOES_APROVADAS.json`, `docs/E3_REVISAO_AMOSTRA.md` |

Regra: while a decisão estiver `AGUARDANDO`, o sistema registra lacuna explícita e
continua funcional; ele não inventa host, credencial, tese, texto ou canal.

**C-09 (concluído):** 52/52 alvos revisados e assinados por Ledson em
`2026-11-28T13:21:00Z` — 51 `CONFIRMADO`, 1 `REJECTED` (MPV 1360/2026, perdeu
a eficácia em 15/09/2026 sem conversão em lei, preservada como registro
histórico). Os vereditos vivem somente no overlay versionado; os dois
documentos E3 são gerados e não são fonte de verdade. Nenhum impacto foi
promovido por inferência e nenhuma redação, vigência, `recoveryStatus` ou
`recoveryDecision` foi alterada.
