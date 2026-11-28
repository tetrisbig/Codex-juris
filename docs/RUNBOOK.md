# Runbook — CodexJuris 1.7 (operação de dados)

Este documento descreve a operação **executada** e o que ainda depende de decisão ou
de publicação externa. Nenhuma etapa aqui autoriza push, merge ou release sem
aprovação humana.

## 1. Princípio operacional

Integridade jurídica vem antes de velocidade. `EVENT_ONLY`, `UNKNOWN` e quarentena
são estados legítimos: lacuna explícita vale mais que data ou redação inventada.
Todo campo novo de vigência carrega `effectiveBasis` e `rationale`; toda versão
continua com `recoveryStatus` obrigatório.

## 2. Rotinas (G7)

| Rotina | Frequência | Comando/ação | Publica? |
|---|---|---|---|
| Coleta de eventos | diária | `python3 tools/fetch_senado_timeline.py` (gerador completo; `--incremental` **ainda não existe**) | somente se houver mudança **e** o gate passar |
| Feeds DOU/proposições | diária | coletores `tools/connectors_*.py` via `cjhttp` — pendente de credencial INLABS válida e de Fase E | não, até Fase E |
| Regeneração da timeline | semanal | `python3 tools/fetch_senado_timeline.py` | release se mudar e gate passar |
| Reclassificação/matching | semanal | `python3 tools/matching_c.py` | não (somente leitura) |
| Reconciliação de vigência | sob nova captura de atos | `python3 tools/vigencia_d.py --aplicar` | não, até auditoria |
| Auditoria completa | mensal | `python3 tools/audit_sqlite.py` + `python3 tools/verify_phase_cd.py` + amostragem manual | não (só relatório) |
| Build e testes de cada mudança | cada commit | suíte Python + `:app:testDebugUnitTest :app:assembleDebug` | não |
| Revisão de rotas `(DEPRECATED)` | trimestral | conferir OpenAPI do Senado e swagger da Câmara | não |

## 3. Gate de publicação (G2/G5)

`python3 tools/build_manifest.py` executa **antes** de gerar qualquer manifest:

1. `python3 tools/audit_sqlite.py` — exige `gate_publicacao: true`,
   `migracao_somente_add_column: true`, `recovery_status_ausente: 0`,
   `effective_basis_ausente: 0`, `vigencia_calculada_sem_rationale: 0`.
2. `python3 tools/verify_phase_cd.py`, `verify_phase_e.py` e `verify_phase_f1.py`
   — exigem `aprovado: true` em cada um.
3. Comparação byte a byte dos hashes de todos os assets (`sha256`).

Falha em qualquer etapa: nenhum `buildinfo.json`, nenhum manifest, diagnóstico no
stdout. `python3 tools/build_manifest.py --check` revalida o manifest já gerado sem gravar.
`python3 tools/publicar_pages.py --check` revalida também o artefato que será servido.

**Estado real:** o manifest foi gerado localmente em `dist/update-manifest.json`,
com `data_version` monotônica e URLs **relativas** (`assets/...`). O host não é
inventado: foi decidido pelo dono e registrado em `docs/APENDICE_C_DECISOES.md`
(C-03). O remote `origin` aponta para `https://github.com/tetrisbig/Codex-juris.git`,
mas nenhum push foi feito neste loop. O workflow
`.github/workflows/atualizar-dados.yml` (diário às 05:23 UTC + `workflow_dispatch`)
executa coleta oficial, gate, manifest, suíte completa, preparação do `dist/` e
deploy via `actions/deploy-pages@v4`. A publicação remota depende de o código
existir no repositório e de Pages estar configurado como **GitHub Actions**; se o
repo for privado, o mesmo `dist/` pode ir para Cloudflare Pages/Netlify. Nenhum
push, merge, tag ou release manual foi executado.

## 4. Atualização no app sem reinstalação (G3)

- O app lê primeiro `filesDir/data/<arquivo>`; se não houver arquivo local, usa o
  asset embutido (fábrica/rollback).
- `DataUpdateCoordinator` consulta `update-manifest.json` com TTL de 24 h, via
  `HttpUpdateTransport` (somente HTTPS, redirects permitidos, timeouts de 8 s).
  Qualquer falha de rede = silêncio; o app continua 100% offline-first.
- Antes de substituir qualquer arquivo, todos os downloads são validados por
  tamanho, `sha256` e mapeamento `url == assets/<arquivo>`. A cópia anterior vai
  para `filesDir/updates/<versão>.old` (armazenamento estável, não cache);
  interrupção no meio é detectada por marcador `em-andamento` e restaurada na
  próxima execução. Se o backup tiver desaparecido, a base interna é limpa e o
  app cai nos assets embutidos — nunca mantém arquivos parcialmente sobrescritos.
- Depois da troca, `LawRepository.reingest()` é idempotente (novas versões em
  `article_version`, notas e favoritos preservados), descarta os caches de
  `history.json`/`timeline.json` e registram o resultado em `data_update_log`
  (`ok=0` se a reingestão falhar). Tabela nova, `CREATE TABLE IF NOT EXISTS` — nenhum `DROP`.
  Falha na reingestão restaura os arquivos anteriores e devolve `REVERTIDO`.
- A versão inicial vem do `buildinfo.json` embarcado; depois da primeira OTA, de
  `Prefs.dataVersion`. Perfil mostra "Base jurídica: versão X — verificada em dd/mm"
  e o botão "Verificar atualizações".
- O canal padrão é `Prefs.UPDATE_BASE_URL_PADRAO` =
  `https://tetrisbig.github.io/Codex-juris/` (decisão C-03). O campo continua
  configurável em `Prefs.updateBaseUrl`; gravar valor vazio força modo 100%
  offline. Nenhuma credencial ou autenticação é enviada pelo app.

### 4.1 Publicação contínua sem VPS

O job diário `atualizar-dados.yml` faz checkout com `fetch-depth: 0` porque
`verify_phase_cd.py` consulta commits antigos com `git show`; checkout raso
faria o gate falhar no runner. Regenera apenas `senado/timeline.json`, a partir
de fontes oficiais via `cjhttp`; roda `build_manifest.py`, `ci_dados.py` e
`publicar_pages.py`.

Os demais assets são **snapshots revisados e não são regenerados**:
- `proposicoes/proposicoes.json`: vereditos humanos de E3/C-09 (51
  `CONFIRMADO` / 1 `REJEITADO`, janela 20–27/11). Refazer a coleta acrescentaria
  proposições sem decisão e, se uma evidência mudasse, o `targetKey` mudaria e
  derrubaria um veredito humano.
- `juris/processos.json`: curadoria F1 aprovada por ADR-001. Gerá-lo com carimbo
  UTC novo muda o `sha256` e quebra os testes de reprodução exata.

Novos itens sem decisão ficariam `PENDENTE` (lacuna explícita, sem veredito
inventado), mas não agregam valor promocional ao app. A atualização contínua do
banco vem de `timeline.json`; nenhuma decisão humana é promovida automaticamente.
Só depois disso `upload-pages-artifact` + `deploy-pages` publicam `dist/`.
`publicar_pages.py` copia os assets aprovados para `dist/assets/`, grava
`dist/versoes/indice.json` e mantém no máximo 12 versões de metadados; o
rollback do app continua usando os assets embutidos no APK. URLs do manifest
seguem relativas (`assets/...`), e o host é resolvido pelo app. O job não faz
`git push`, tag, merge ou release.

Cenários com teste automatizado em `app/src/test/java/com/codex/juris/DataUpdateTest.kt`:
aplicação íntegra, download corrompido (rollback), interrupção com restauração do
backup, backup ausente (limpa a base e volta aos assets), falha de reingestão
(`Result.failure`), validação de `url == assets/<arquivo>`, ausência de rede e
respeito ao TTL. O botão manual "Reprocessar agora" só anuncia sucesso quando a
reingestão sucede; em falha registra `ok=0` e preserva a base anterior. O host
público de produção foi validado por HTTP (24/24 assets com hash conferido), mas
não houve demonstração presencial da reingestão no dispositivo; essa cobertura é
offline e determinística.

## 5. Adicionar uma norma ao acervo (G6)

1. Criar `.md` em `app/src/main/assets/laws/` com frontmatter completo, incluindo
   `senado_tipo`, `senado_numero`, `senado_ano` e, se houver, códigos da Câmara.
2. Rodar `python3 tools/fetch_senado_timeline.py` (gerador completo) e
   `python3 tools/fetch_redacoes.py`. Prioridade por norma ainda não tem flag
   própria: editar a lista de alvos no script ou rodar o gerador direcionado.
3. Rodar `python3 tools/matching_c.py`, `python3 tools/vigencia_d.py --aplicar` e
   conferir `docs/RELATORIO_C_COBERTURA.md`.
4. Rodar gate, testes e auditoria; só então registrar commit/tag local.
5. Critério de escolha: relevância para os usuários do app e existência de fonte
   oficial confirmada. Nenhuma norma é adicionada por inferência.

**Teste de receita:** não executado neste loop (evita poluir o acervo com norma fictícia).

## 6. Proteção contra degradação (G5)

- Golden tests com fixtures reais rodam na suíte Python e no `:app:testDebugUnitTest`.
- `cjhttp` registra JSONL por execução (url, status, duração, retries, erro) e o
  circuit breaker aborta fase com taxa alta de erro, sem gravar asset parcial.
- `build_manifest.py` bloqueia a publicação se hashes ou contagens divergirem e
  gera/valida `dist/CHECKSUMS-v1.7.txt` no mesmo ciclo.
- Amostragem mensal assistida: conferir 10 versões contra `evidenceUrl` oficial;
  divergência vira issue e hotfix de dados, nunca edição silenciosa.
- `anomalies[]` em `timeline.json`/`history.json`: campo previsto no contrato,
  ainda não alimentado por job contínuo (lacuna registrada).

## 7. Feedback loop (G8)

Botão de "reportar problema neste dado" depende da decisão do dono sobre o canal
(issue pública, e-mail ou deep link) registrada no Apêndice C. Enquanto não há
decisão, nenhum canal é inventado e nenhum dado pessoal é coletado.

## 8. Proposições em curso (E1–E5)

- Coleta somente via `cjhttp`: `python3 tools/proposicoes_e.py --desde AAAA-MM-DD
  --ate AAAA-MM-DD --paginas 1 --numdias 7`. A Câmara usa `/proposicoes` com
  `ano`, `siglaTipo` e `dataInicio`/`dataFim`, que delimitam o **intervalo de
  tramitação** (confirmado no OpenAPI `/api/v2/api-docs`), não a data de
  apresentação. O parâmetro `sigla` não é válido nessa rota (400). O Senado usa
  `/dadosabertos/processo` com `numdias` relativo à requisição;
  `/materia/atualizadas` está `(DEPRECATED)` e não é chamado. `--ate` controla a
  janela da Câmara e o ano consultado, mas não altera a janela relativa do
  Senado — o asset registra essa distinção.
- Cadência: chamadas sequenciais por tipo; o Senado limita a 429 acima de 10
  requisições/segundo. A Câmara não publicou limite numérico confirmado — se
  aparecer 429, parar e registrar em vez de aumentar paralelismo.
- O detector E3 aceita apenas menção literal no catálogo e uma única norma.
  Ano divergente, duas ou mais normas e ementa vazia são descartados. O trecho
  usado fica em `evidence`; a tela nunca mostra alvo sem evidência.
- Revisão assistida obrigatória: abrir `docs/E3_REVISAO_AMOSTRA.md`, conferir as
  proposições contra a fonte oficial e só então mudar o veredito de
  `pendente de revisão`. Enquanto isso, o impacto é tratado como detectado, não
  como confirmado por humano.
- O asset `app/src/main/assets/proposicoes/proposicoes.json` é reingerido de
  forma idempotente nas tabelas `proposition`, `proposition_source`,
  `proposition_target` e `proposition_status_log` (`DB_VERSION = 5`, apenas
  `CREATE TABLE/INDEX IF NOT EXISTS`). Instalações que já tinham normas antes da
  v5 ingerem o asset de proposições uma vez no `ensureIngested()`, sem apagar
  notas, favoritos ou versões. Regenerar `buildinfo.json`,
  `dist/update-manifest.json` e `dist/CHECKSUMS-v1.7.txt` pelo
  `build_manifest.py` depois de qualquer mudança no asset.
- `tools/verify_phase_e.py` checa URL oficial, evidência, status explícito,
  esquema ADD-only e integridade; o `ci_dados.py` executa essa verificação
  antes do `build_manifest.py --check`.
- A tela “Em trâmite” lê só do SQLite; sem rede, exibe o último snapshot com a
  data em que foi verificado. Link aberto apenas se o host for oficial das duas
  casas; caso contrário aparece “Link oficial indisponível”.

## 9. Incidentes

| Sintoma | Ação |
|---|---|
| Parser quebrou em massa | Pausar publicação; congelar nova fixture; corrigir parser; replay do dia; rodar gate de novo. |
| INLABS em manutenção / 404 | Registrar indisponibilidade; usar consulta pontual do DOU; manter `EVENT_ONLY`. |
| Coleções históricas 502 | Não inferir texto; classificar decisão `ANTERIOR_2020_COLECOES_HISTORICAS`. |
| Rota oficial `(DEPRECATED)` | Atualizar conector conforme swagger/OpenAPI; manter registro da substituição. |
| Atualização OTA corrompida | App restaura `.old`; registrar `data_update_log` com falha; não reinstalar. |
| Usuário reporta dado errado | Abrir hotfix de dados com evidência oficial; gateway de publicação permanece obrigatório. |
