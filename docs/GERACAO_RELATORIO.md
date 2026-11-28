# Relatório de geração — CodexJuris 1.6

- Gerador: 1.6 (determinístico; snapshots em `tools/atos_cache`).
- Normas: 20; artigos com histórico: 2114.
- Eventos oficiais encontrados: 6353.
- Eventos duplicados por CHAVE-incorreta: 0 (IDs distintos por dispositivo/operação).
- Eventos sem publicação localizada: 0.
- Atos alteradores com redação pendente consultados: 733; documentos com redação localizada: 264; não localizados: 469; fontes: {'normas.leg.br': 241, 'Planalto': 23}.
- Redações recuperadas: 668; associações ambíguas: 243; subdivisão sem correspondência: 564; revogações mantidas sem texto: 193.
- Versões sem redação: 2652.
- Datas de vigência não confirmadas: 6355 (assinatura/publicação não as preenchem).
- Tipos: {'ALTERED': 3314, 'CURRENT': 2044, 'ORIGINAL': 922, 'REVOKED': 76}.
- Erros de extração registrados: 40.

## Limitações explícitas

- `effectiveFrom`/`effectiveTo` ficam nulos salvo quando o dispositivo de vigência foi identificado e citado em `rationale`.
- Revogação total exige que o Senado indique o artigo inteiro; parágrafos, incisos e alíneas são alterações com operação específica.
- Texto compilado vigente nunca é apresentado como redação intermediária.
- Quando há ambiguidade na associação do ato alterador, a versão permanece `EVENT_ONLY`.

## Erros (amostra)

- redação não localizada: Medida Provisória nº 905 de 11/11/2019
- redação não localizada: Lei nº 7.209 de 11/07/1984
- redação não localizada: Decreto-Lei nº 229 de 28/02/1967
- redação não localizada: Lei nº 12.010 de 03/08/2009
- redação não localizada: Lei nº 6.514 de 22/12/1977
- redação não localizada: Decreto-Lei nº 8.740 de 19/01/1946
- redação não localizada: Lei nº 13.874 de 20/09/2019
- redação não localizada: Lei nº 12.403 de 04/05/2011
- redação não localizada: Lei nº 11.719 de 20/06/2008
- redação não localizada: Medida Provisória nº 808 de 14/11/2017
- redação não localizada: Medida Provisória nº 869 de 27/12/2018
- redação não localizada: Decreto-Lei nº 6.353 de 20/03/1944
- redação não localizada: Decreto-Lei nº 925 de 10/10/1969
- redação não localizada: Decreto-Lei nº 926 de 10/10/1969
- redação não localizada: Lei nº 14.440 de 02/09/2022
- redação não localizada: Lei nº 10.792 de 01/12/2003
- redação não localizada: Medida Provisória nº 89 de 22/09/1989
- redação não localizada: Decreto-Lei nº 1.535 de 13/04/1977
- redação não localizada: Lei nº 12.594 de 18/01/2012
- redação não localizada: Lei nº 2.244 de 23/06/1954

<!-- INICIO METRICAS V1.7 -->

## Métricas de geração — Fase A (v1.7)

- Dry-run offline com 6 fixtures, `run_id = fixtures-v17-a`.
- Logs: `tools/state/logs/http-fixtures-v17-a.jsonl`.
- Nenhuma requisição real foi feita neste dry-run; o cache usado foi temporário.

| Fonte | Requisições | Cache hits | Falhas | Retentativas | Bytes | Duração (ms) |
|---|---:|---:|---:|---:|---:|---:|
| dou | 2 | 1 | 0 | 0 | 2236 | 1 |
| lexml | 2 | 1 | 0 | 0 | 7936 | 3 |
| planalto | 4 | 2 | 0 | 0 | 185640 | 4 |
| senado-legis | 4 | 2 | 0 | 0 | 1317908 | 9 |

### Tempo por fase

- A1–A5 (coleta com fixtures): **17 ms** medidos no dry-run; tempo de CPU varia por máquina e não é dado jurídico.
- A6 (geração deste relatório): incluído no total acima; nenhuma rede foi tocada.
- Tokens de modelo: **0** — o pipeline é determinístico e não usa inferência para decidir redação, data ou cobertura.

### Falhas por categoria

- Nenhuma falha no dry-run.

### Contadores antes/depois (Fase A não altera dados)

| Métrica | Linha de base v1.6 | Estado atual |
|---|---:|---:|
| Atos sem documento | 469 | 469 |
| Redações recuperadas | 668 | 668 |
| Subdivisões sem correspondência | 564 | 564 |
| Revogações sem texto (JSON final) | 261 | 261 |
| `normMismatch` | 0 | 0 |

A Fase A entrega infraestrutura, não cobertura nova: a igualdade dos contadores é o resultado esperado e impede atribuir ganho que não aconteceu.

<!-- FIM METRICAS V1.7 -->

<!-- INICIO METRICAS FASE B -->

## Métricas de geração — Fase B (v1.7)

- Execução registrada em `tools/state/recovery_b_summary.json`.
- Sonda crua em `tools/state/recovery_probe.json` (`executadoEm` 2026-11-27T17:57:23Z).
- Todos os números abaixo vêm de `tools/recovery_b.py`, `tools/baseline_v17.py`
  e `tools/verify_phase_b.py`. Nenhum é estimativa.

### Estado das fontes (confirmado em 27/11/2026)

| Fonte | Rota usada | Resultado observado | Consequência |
|---|---|---|---|
| INLABS | `POST /logar.php` e `GET /index.php?p=…&dl=…-DO1.zip` (script oficial da Imprensa Nacional) | home 200; login/download 404 com “Sistema em Manutenção”; credencial não presente no ambiente | janela corrente não coletada |
| Consulta DOU | URL já registrada nos eventos (`pesquisa.in.gov.br/.../visualiza/index.jsp`) | 3 sondas: HTTP 200, páginas de ~1,1 KB | páginas são *frameset* com visualizador de PDF e captcha; sem texto extraível |
| Coleções históricas | página de Dados Abertos apontada pela própria home do INLABS | `www.in.gov.br/.../base-de-dados` respondeu 502 | pendência anterior a 2020 permanece |

### Decisão documental — 100% das pendências

| Abrangência | Total | Com `recoveryDecision` | Sem decisão |
|---|---:|---:|---:|
| Versões `EVENT_ONLY` | 2.652 | 2.652 | 0 |
| Atos sem documento da linha de base v1.6 | 469 | 469 | 0 |

Distribuição das decisões por versão:

| Decisão | Versões |
|---|---:|
| `ANTERIOR_2020_COLECOES_HISTORICAS` | 1.702 |
| `INLABS_JANELA_EXPIRADA_COLECOES_HISTORICAS` | 459 |
| `SEM_URL_REGISTRADA` | 458 |
| `JANELA_INLABS_FONTE_INDISPONIVEL` | 33 |

Distribuição dos 469 atos da linha de base: 356 anteriores a 2020,
19 pós-2020 com janela expirada, 93 sem URL registrada e 1 dentro da janela
com fonte indisponível. O resumo do `recovery_b.py` agrupa por `normCausa` e
por isso mostra 662 nomes distintos/33 versões na janela; a cobertura dos
**469 atos do baseline** é verificada separadamente por `verify_phase_b.py`.

### Tentativas e recuperação

| Métrica | Valor |
|---|---:|
| Registros em `recoveryAttempts` | 4 (3 URLs distintas; 1 repetida em outra entrada) |
| Páginas DOU com HTTP 200 (frameset/captcha) | 3 |
| Edições INLABS baixadas | 0 |
| Redações promovidas | 0 |
| `normMismatch` | 0 |
| Alteração em `recoveryStatus` | nenhuma (3.670 / 34 / 2.652) |

Zero recuperação é o resultado correto desta execução: a fonte de texto
integral não entregou documento e a barreira da v1.6 foi mantida.

### Parser B3 (validação com fixtures reais)

| Caso | Fixture | Resultado |
|---|---|---|
| Edição DO1 real (`id=50000041`) | `dou_article_do1.xml` | 1 matéria, `Art. 1º` e vigência `IMEDIATA` extraídos |
| `Ficam revogadas… § 3º do artigo 899` | `revogacao_ficam.txt` | `FICA_REVOGADO` / `DISPOSITIVO`, com offset |
| `Revogam-se: I – (VETADO); II – a Lei nº 6.575` | `revogacao_lista.txt` | `LISTA`, `contemVeto=true` |
| `Revogam-se as disposições em contrário` | `revogacao_disposicoes.txt` | `DISPOSICOES_CONTRARIAS` |
| `(Revogado pela Lei nº …)` | teste inline | `ruido=true`, não promovido |
| `após decorridos cento e cinquenta dias` | `vigencia_prazo.txt` | `PRAZO_DIAS = 150` |

Round-trip ZIP→índice é determinístico (o ZIP de teste é montado a partir da
matéria XML real; o formato ZIP não é dado jurídico).

<!-- FIM METRICAS FASE B -->

<!-- INICIO METRICAS FASE C -->
## Métricas de geração — Fase C (v1.7)

Execução **offline**: assets e fixtures locais; nenhuma redação promovida e
nenhum `recoveryStatus` alterado.

| Etapa | Resultado medido | Evidência |
|---|---|---|
| C1 — normalizador único | 3.909 rótulos distintos, 3.909 idempotentes, 0 sem chave, 261 colisões documentadas | `tools/target_normalizer.py`, `tools/state/matching_c_summary.json` |
| C2 — LexML | `LACUNA_EXPLICITA`: a Parte 4 oficial descreve OAI-PMH, mas não publica URL base viva | `docs/RELATORIO_C_COBERTURA.md` (adendo v3) |
| C3 — vides do Senado | 30 versões `EVENT_ONLY` amostradas; redução média de candidatos 0,95 | `tools/connectors_senado.py`, fixture `senado_tipos_vide.json` |
| C4 — reclassificação | 564 mismatches: 234 reenquadrados, 329 permanecem, 1 divergência de artigo | `tools/matching_c.py` |
| C5 — quarentena | 330 dossiês em `tools/state/quarentina_c.json` e `docs/QUARENTINA_C.md` | relatório de quarentena |
| C6 — promoção | 0 alterações em `history.json`; 3.670 / 34 / 2.652 statuses inalterados | `tools/verify_phase_cd.py` |

Rotas oficiais confirmadas na OpenAPI 3.1 do Senado
(`https://legis.senado.leg.br/dadosabertos/v3/api-docs`): `legislacao/{codigo}`,
`/urn`, `/lista`, `/tiposVide` ativos. As rotas `/materia/atualizadas` e
correlatas estão `(DEPRECATED)` e foram substituídas por `/dadosabertos/processo`
e `/dadosabertos/processo/{id}`; a substituição está registrada na `cobertura()`
do conector. Limite declarado: HTTP 429 acima de 10 requisições/segundo.

As 261 colisões do C1 são mantidas como **lacuna explícita**, não como erro
corrigido: predominantemente `caput` explícito contra `caput` implícito. O
normalizador não inventa distinção onde o rótulo original não a traz.

<!-- FIM METRICAS FASE C -->

<!-- INICIO METRICAS FASE D -->
## Métricas de geração — Fase D (v1.7)

Execução determinística e limitada aos campos de vigência: texto, `normCausa` e
`recoveryStatus` permanecem idênticos ao commit `6c16a61` (hash da projeção
jurídica conferido por `tools/verify_phase_cd.py`).

| Etapa | Resultado medido | Evidência |
|---|---|---|
| D1 — corpus real | 160 cláusulas em 153 atos HTML em `tools/atos_cache` | `docs/VIGENCIA_D_CLAUSULAS.md` |
| D1 — recall | 154/160 classificadas (96,25%); 6 lacunas explícitas | `tools/state/vigencia_d_summary.json` |
| D1 — controle manual | 50/50 (precisão 100%) sobre cláusulas reais | `tools/state/vigencia_controle_d.json` |
| D2 — cálculo | 17 datas calculadas; 100% com rationale | `tools/vigencia_d.py` |
| D2 — lacuna | 6.339 `UNKNOWN`, todos com motivo catalogado | `tools/state/vigencia_d_summary.json` |
| D3 — esquema | `DB_VERSION = 4` na Fase D (5 na Fase E), `effective_basis` por `ALTER TABLE ... ADD COLUMN` | `LawDatabase.kt`, `audit_sqlite.py` |
| D4 — reconciliação | 6.356 versões com `effectiveBasis`; texto, `normCausa`, `recoveryStatus` e `recoveryDecision` inalterados | `tools/verify_phase_cd.py` |

A reconciliação preencheu 16 `effectiveFrom` antes nulos e estendeu
6.355 `rationale` com o motivo da vigência. Nenhum texto, norma causadora,
`recoveryStatus` ou `recoveryDecision` foi alterado.

**Por que só 17 datas?** Das 6.356 versões, 945 apontam para um ato em cache.
Dessas, 922 têm cláusula de vigência reconhecível, mas **nenhuma data de
publicação registrada** na versão, no evento oficial ou na URL de evidência.
Sem publicação não há base para contar prazo; a ferramenta registra
`UNKNOWN` + rationale em vez de inventar data a partir da assinatura ou do
texto compilado. Outras 23 tinham publicação e cláusula: 16 renderam datas
calculadas e 1 data manual da v1.6 foi preservada e rotulada.

A presunção da LINDB (art. 1º — 45 dias após a publicação, salvo disposição
contrária) foi implementada com **restrição documental**: só se aplica quando
o ato está em cache e não contém cláusula de vigência. No corpus atual nenhum
ato satisfez essa condição, então o contador de LINDB é zero — não foi
aplicada presunção sem leitura do ato.

O acesso a `tools/atos_cache/` é um **adapter somente-leitura de cache legado
v1.6** (nome de arquivo `sha1(URL)`). A Fase D não grava nesse diretório; o
cache cjhttp da v1.7 continua particionado por fonte e indexado por
`sha256(URL)`.

Casos-limite verificados: virada de ano (2024-12-15 + 45 dias = 2025-01-29),
fim de mês (2024-01-31 + 1 mês = 2024-02-29) e 29/02 (2024-02-29 + 1 ano =
2025-02-28). Ressalvas explícitas e expressões calendarísticas ambíguas
suspendem o cálculo automático.

Distribuição final de `effectiveBasis`: 17 `CALCULATED_FROM_CLAUSE`,
6.339 `UNKNOWN`. Nenhuma data calculada é exibida como confirmada: a tela
Comparar usa `EffectiveBasis.descricao()` e trata base ausente em assets
antigos como `desconhecida`.

<!-- FIM METRICAS FASE D -->

<!-- INICIO METRICAS FASE G -->
## Métricas de geração — Fase G (v1.7)

| Etapa | Resultado medido | Evidência |
|---|---|---|
| G1 — identidade do build | `data_version = 1.7.0-20261127T221141Z`; 22 assets com `sha256` + tamanho | `app/src/main/assets/buildinfo.json` |
| G1 — contagens | 20 normas, 2.114 artigos com histórico, 6.353 eventos, 6.356 versões | contagem direta dos assets |
| G1 — monotonicidade | dois builds no mesmo segundo produzem versões `.1`, `.2` ordenáveis | `tools/tests/test_v17_phase_g.py` |
| G2 — manifest | 22 arquivos com URL relativa `assets/...`; nenhum host inventado | `dist/update-manifest.json` |
| G2 — gate | `audit_sqlite.py` + `verify_phase_cd.py` aprovados antes de gravar | `tools/build_manifest.py` |
| G2 — checksums | `dist/CHECKSUMS-v1.7.txt` gerado e validado no mesmo ciclo do manifest | `tools/build_manifest.py --check` |
| G3 — recuperação | `reingest()` retorna `Result<Unit>`; backup em `filesDir/updates`; sem backup, base limpa e assets embutidos | `LawRepository.kt`, `DataUpdateCoordinator.kt` |
| G3 — cliente OTA | validação byte a byte, `.old` para rollback, TTL 24 h, falha = silêncio | `DataUpdateCoordinator.kt`, `DataUpdateTest.kt` |
| G4 — ciclo agendado | ciclo local aprovado; workflow declarativo criado; runner/publicação externa **não executados** | `tools/ci_dados.py`, `.github/workflows/ci-dados.yml`, `tools/state/ci_dados.json` |
| G5 — anti-degradação | fixtures, circuit breaker e gate bloqueiam asset parcial | `cjhttp.py`, `audit_sqlite.py`, `ci_dados.py` |
| G6 — crescimento | receita documentada; norma de teste não adicionada ao acervo real | `docs/RUNBOOK.md` §5 |
| G7 — operação | rotinas, incidentes e frequências registradas | `docs/RUNBOOK.md` |
| G8 — feedback | depende de decisão do dono (canal); nenhum canal inventado | Apêndice C do plano |

O manifest usa apenas URLs relativas ao release; o publicador resolve o host. Isto
evita inventar endpoint não confirmado. O `data_version` é gerado a partir de UTC
e incrementa o sufixo quando dois builds ocorrem no mesmo segundo. O primeiro
verificador L2 devolveu **REJECT** com dois bloqueantes (falha de reingestão
engolida e backup em `cacheDir`); ambos foram corrigidos e o rerun final registrou
**BUILD SUCCESSFUL** (`:app:testDebugUnitTest :app:assembleDebug --offline
--rerun-tasks`, 41 tarefas). A suíte Python ficou com **84 testes** (78 anteriores
+ 6 de G) e a Kotlin com **57 testes** (46 anteriores + 11 de atualização de dados
e recuperação).

**Limites honestos da Fase G:** não há remoto configurado, não houve release e não
houve dois ciclos de publicação. O cenário de atualização foi validado por testes
offline com transporte falso (aplicação íntegra, download corrompido, interrupção
com restauração, sem rede e TTL); não houve servidor de teste real. `anomalies[]`
está previsto no contrato, mas ainda não é alimentado por job contínuo. A Fase F
permanece bloqueada por ADR-001.

<!-- FIM METRICAS FASE G -->

<!-- INICIO METRICAS FASE E -->
## Métricas de geração — Fase E (v1.7)

| Etapa | Resultado medido | Evidência |
|---|---|---|
| E1 — Câmara v2 | 65 requisições via `cjhttp`, 0 falhas; `siglaTipo` confirmado; `sigla` rejeitado pela API com 400 | `tools/connectors_camara.py`, `tools/state/proposicoes_e.json` |
| E1 — tolerância | v2 marcada como incompleta/sujeita a mudanças; campos ausentes não inferidos e `uri` validado no host oficial | `tools/tests/test_v17_phase_e.py` |
| E2 — Senado | 23 requisições via `cjhttp`, 0 falhas; rota atual `/dadosabertos/processo`, limite declarado 429 acima de 10 req/s | `tools/connectors_senado.py` |
| E2 — depreciação | `/materia/atualizadas` mantida como `(DEPRECATED)` com substituição registrada; nunca usada na coleta | `tools/connectors_senado.py` |
| E3 — triagem | 476 itens coletados; 420 sem referência ao catálogo; 4 descartados por ambiguidade; 52 candidatos com impacto | `app/src/main/assets/proposicoes/proposicoes.json` |
| E3 — conservadorismo | aceite exige trecho literal no catálogo e norma única; ano divergente e múltiplas normas são rejeitados | `tools/impacto_e.py`, `tools/tests/test_v17_phase_e.py` |
| E3 — revisão | 52 linhas em tabela de amostra, todas `pendente de revisão`; nenhum aceite promovido a confirmação humana | `docs/E3_REVISAO_AMOSTRA.md` |
| E4 — UI | área “Em trâmite” por norma/artigo, com “verificada em”, link oficial validado e contagem de situações não confirmadas | `CompareScreen.kt` |
| E4 — off-line | UI lê apenas do SQLite/asset; nenhuma requisição de rede na tela; status inesperado não é exibido como confirmado | `CompareScreen.kt` |
| E5 — persistência | `DB_VERSION = 5`; quatro tabelas novas + quatro índices, todos `IF NOT EXISTS`; migração sem `DROP` e sem `ALTER` novo | `LawDatabase.kt`, `audit_sqlite.py` |
| E5 — integridade | 52 proposições, 52 fontes, 52 alvos e 52 registros de situação; 0 órfãos, 0 alvos sem evidência/método, 0 URLs não oficiais | `tools/audit_sqlite.py` |
| E5 — upgrade | instalação v4 com normas existentes ingere o asset E uma vez no `ensureIngested()`; notas, favoritos e versões preservados | `LawRepository.kt` |
| Verificação | 97 testes Python OK; `verify_phase_e.py` aprovado (15 checks); `ci_dados.py` com 5 etapas aprovadas e `publicado: false` | `tools/state/ci_dados.json`, `tools/verify_phase_e.py` |

A janela declarada do piloto foi 20/11/2026 a 27/11/2026. A especificação
OpenAPI 3.0.1 da Câmara (`/api/v2/api-docs`) confirma que `dataInicio`/`dataFim`
delimitam o **intervalo de tramitação** (padrão oficial: 30 dias antes da
requisição até o dia corrente), e não a data de apresentação. Os dois parâmetros
foram efetivamente enviados em todas as páginas coletadas e constam no cursor do
asset; `--ate` também define o ano consultado. O limite numérico da Câmara não
foi confirmado — o conector registra `LACUNA_EXPLICITA` e a cadência é
sequencial por tipo, sem paralelismo. O Senado declara 429 acima de 10
requisições/segundo; a coleta é sequencial e ficou abaixo desse limite. A janela
do Senado é relativa (`numdias = 7`), equivalente aos 7 dias que terminam na
requisição; `--ate` não altera essa janela, e o asset registra a distinção.

Nenhuma proposição foi fundida entre casas: sigla+número+ano idênticos não
apareceram na amostra (`pares_bicamerais_fundidos = 0`). As 4 ambiguidades
foram descartadas inteiras — inclui ementas que alteram duas ou mais normas do
catálogo — porque escolher uma delas geraria falso positivo. A classificação
de trâmite foi explícita: 47 `EM_TRAMITE`, 2 `ENCERRADA` e 3 `DESCONHECIDA`.
A tela mostra apenas as primeiras; as últimas são contadas como “sem situação
confirmada”. `EM_TRAMITE` só é atribuído quando `tramitando=Sim` ou quando a
descrição oficial está numa allowlist documentada de situações em curso;
qualquer descrição inesperada e campos oficiais em conflito viram
`DESCONHECIDA`. 17 proposições não tinham URL HTTPS oficial e exibem
“Link oficial indisponível” em vez de link inventado. A confiança do detector
(`confidence`) é gravada no alvo e persistida na coluna de mesmo nome, sem
perda silenciosa de proveniência.

**Limites honestos da Fase E:** a revisão humana da amostra E3 foi concluída
no registro C-09 abaixo; a detecção original é feita só na ementa, sem inteiro
teor; a API v2 da Câmara é explicitamente sujeita a mudanças, por isso o
conector é tolerante e usa `siglaTipo` confirmado. Nenhuma redação, vigência,
`recoveryStatus` ou `recoveryDecision` foi alterado pela Fase E. A Fase F
continua bloqueada por ADR-001.

<!-- FIM METRICAS FASE E -->

## C-09 — revisão humana da amostra E3 (28/11/2026)

- A assistência técnica preparou o lote, mas **nenhum veredito foi promovido
  sem assinatura humana**. A folha assinada registra Ledson em
  `2026-11-28T13:21:00Z`, escopo 52/52 (51 `CONFIRMED`, 1 `REJECTED`).
- `tools/importar_revisao_c09.py` lê o CSV e a folha sem modificá-los, deriva
  revisor/data da assinatura, casa por `(propositionRef, targetKey)` e grava o
  overlay com validação e escrita atômica (`oe.salvar`). As fontes anexadas
  permanecem intactas.
- Limiar de precisão congelado antes da revisão: **≥ 90% de acerto entre os
  casos efetivamente julgados**. Todos os 10 alvos com dispositivo explícito
  no lote conferiram na fonte oficial; os 41 restantes foram confirmados no
  nível da norma. Nenhum veredito foi revertido no recheque de 28/11.
- MPV 1360/2026 é o único `REJECTED`: perdeu a eficácia em 15/09/2026 sem
  conversão em lei (Ofício CN nº 282/2026) e fica apenas como registro
  histórico, com motivo obrigatório no overlay.
- Refinos sugeridos (arts. 20, 42-B, 39, 61, 217-A etc.) **não** alteraram os
  dispositivos do lote: foram registrados na observação para não quebrar o
  `targetKey`. Observações truncadas na exportação foram cortadas em limite de
  frase; links alternativos oficiais ficam na observação.
- Regeneração preserva os vereditos byte a byte; apenas `checkedAt` se
  atualiza, por ser campo de coleta da Fase E.
- Persistência v6 somente com `ADD COLUMN`; resultado no SQLite: 51
  `CONFIRMADO`, 1 `REJEITADO`, 0 `PENDENTE`. Nenhuma redação, vigência,
  `recoveryStatus`, `recoveryDecision` ou número histórico foi alterado;
  `history.json` mantém o mesmo `sha256`.
- Evidências: 104 testes Python, 60 testes Kotlin/0 falhas, Gradle
  `BUILD SUCCESSFUL`, `verify_phase_e.py` 26/26, `verify_phase_cd.py` e
  `audit_sqlite.py` aprovados, manifest válido, `ci_dados.py` 5/5 com
  `publicado: false`, verificador L2 APPROVE.

## Fase F1 — capa processual DataJud + links profundos (28/11/2026)

- ADR-001 carimbada por Ledson em `2026-11-28T14:20Z`: opção (ii), capa
  processual (DataJud) + links profundos para portais oficiais. F1 não promoveu
  nenhum asset v1.6: nenhuma redação, vigência (`effectiveFrom`, `effectsFrom`,
  `basis`), `recoveryStatus`, `recoveryDecision` ou número histórico mudou.
- Curadoria versionada em `docs/F1_FONTES_OFICIAIS.json`: **3 capas STF**
  (ADI 5953, ADI 5534, ADPF 54), todas com `badge=CURADO`, URL oficial do
  portal e andamentos lidos na aba pública de cada processo. STF não consta da
  API pública do DataJud; por isso nenhuma capa STF é rotulada `OFICIAL`.
- Gerador único `tools/juris_f1.py`: lê a curadoria, valida a citação literal
  `(Vide ...)` no texto legislativo e grava
  `app/src/main/assets/juris/processos.json` com escrita atômica. Saída:
  **3 processos, 3 vínculos, 4 lacunas**; `sha256`
  `0c682660e5ecd7746d9cd22ad1dc1f180ef7281f8aacc89a07c61b6e69ac7eaf`.
  Duas execuções com o mesmo `--checked-at` produzem o mesmo hash.
- Vínculos apenas quando a remissão existe literalmente no dispositivo: CPC
  art. 144 ↔ ADI 5953, CPC art. 535 ↔ ADI 5534, CP art. 128 ↔ ADPF 54.
  Todos ficam com `reviewStatus=PENDENTE`: nenhum veredito humano foi inventado.
  A CLT art. 223-G cita `1004752-21.2020.5.02.0000`, mas a consulta ao
  `api_publica_trt2` encerrou em 504; o processo entra somente como lacuna.
- `precedent` existe no esquema v7 para evolução futura e permanece **vazia**.
  Nenhuma tese, ementa, texto integral ou decisão humana é inferida de
  metadado/andamento; o app mostra só rótulo e data dos andamentos oficiais.
- UI: área própria “Processos e julgados” com cobertura declarada por
  tribunal, limitações, filtro, aviso de idade do snapshot, acompanhamento
  individual e link profundo só para HTTPS em `*.jus.br`; seção “Processos
  relacionados” na tela do artigo e resumo na tela da norma. Offline-first:
  snapshot no build, aviso sem rede e link profundo exige rede.
- Persistência: `DB_VERSION = 7`, tabelas `juris_ref`, `juris_favorite` e
  `precedent` com `CREATE TABLE IF NOT EXISTS`; nenhum `DROP` e nenhum `ALTER`
  novo. Ingestão idempotente em `LawRepository`, somente para norma presente
  no catálogo local.
- Gate e CI: `audit_sqlite.py` com `gate_publicacao: true`;
  `verify_phase_f1.py` **16/16** (inclui a CLI `--check`); `build_manifest.py`
  com `data_version` `1.7.0-20261128T155227Z` e 24 assets; `ci_dados.py`
  **6/6** com `publicado: false`; `git diff --check` limpo.
- O primeiro veredito L2 foi REJECT por `KeyError` na CLI `--check` do
  gerador (`processos` vs. `processes`). Corrigido em `tools/juris_f1.py`,
  com teste de regressão em `tools/tests/test_v17_f1.py` e check explícito
  no verificador da fase; a CLI agora responde
  `{"valido": true, "processos": 3, "vinculos": 3}` sem gravar o asset.
- Verificação: **116 testes Python** (`unittest discover`), **64 testes
  Kotlin/0 falhas**, Gradle `:app:testDebugUnitTest :app:assembleDebug`
  `BUILD SUCCESSFUL`. `history.json` mantém
  `sha256 = 251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`.
- Limitações declaradas: DataJud não fornece texto decisório, partes ou
  documentos e tem completude variável por tribunal; falhas de rede viram
  lacuna explícita, nunca capa vazia confirmada. Assuntos não constavam dos
  metadados consultados e ficam vazios. Cobertura é a listada, não promessa de
  completude.
- Verificador L2: 1º REJECT (CLI `--check`), corrigido; 2º **APPROVE**.
- Com autorização do dono, F1 registrada localmente no commit `9423a5a` e na
  tag anotada `v1.7-f1-phaseF1`. Nenhum push, merge ou release foi feito.

### Atualização contínua (OTA sem VPS)

- Decisão do dono (C-03/C-08): repositório
  `https://github.com/tetrisbig/Codex-juris.git` e host público
  `https://tetrisbig.github.io/Codex-juris/`. O remote `origin` foi configurado;
  o push/merge em `master` foi executado com autorização explícita do dono.
- `.github/workflows/atualizar-dados.yml`: `schedule` diário às 05:23 UTC e
  `workflow_dispatch`; coleta apenas `fetch_senado_timeline.py --refresh` via
  `cjhttp`. `proposicoes.json` (vereditos humanos C-09) e `juris/processos.json`
  (curadoria F1/ADR-001) são snapshots congelados para preservar decisões e
  reprodução exata. Depois: `build_manifest.py`, `ci_dados.py`,
  `publicar_pages.py`; deploy por `configure-pages`/`upload-pages-artifact`/
  `deploy-pages`. O job não faz push, tag, merge nem release.
- `tools/publicar_pages.py`: revalida manifest, `buildinfo` e `CHECKSUMS`, copia
  assets para `dist/assets/` com escrita atômica e grava
  `dist/versoes/indice.json` com retenção de 12 versões de metadados. URLs
  permanecem relativas (`assets/<arquivo>`); o host é resolvido no app.
- `Prefs.UPDATE_BASE_URL_PADRAO` passa a valer a URL decidida; gravar `""`
  continua desligando OTA. `App.kt` já chama `verificarAoAbrir` e, após download
  válido, `LawRepository.reingest()` — o banco é atualizado sozinho.
- Testes novos: `tools/tests/test_v17_ota.py` (9 casos) e
  `DataUpdateTest.canal_padrao_de_atualizacao_e_https_do_dono`. Cobertura:
  preparação com hash conferido, rejeição a asset modificado, retenção de 12,
  `--check` sem gravar, workflow sem `git push`, e URL padrão do dono.
- Evidências finais locais: **125 testes Python OK**; Gradle
  `:app:testDebugUnitTest :app:assembleDebug` **BUILD SUCCESSFUL** com **65
  testes Kotlin/0 falhas**; `ci_dados.py` **6/6 aprovado**; `build_manifest.py
  --check` e `publicar_pages.py --check` válidos; `git diff --check` limpo.
- O primeiro veredito L2 da fase OTA foi **REJECT**: checkout raso faria
  `verify_phase_cd.py` falhar em `git show`, e `proposicoes_e.py` sem `--desde`
  gravaria `janela.desde` vazia, reprovada por `verify_phase_e.py`. Corrigido no
  workflow com `fetch-depth: 0` e leitura de `janela.desde` do asset aprovado
  em E3/C-09; regressões cobertas em `tools/tests/test_v17_ota.py`.
- Primeiro deploy remoto falhou por environment protection (`github-pages`
  aceitava `main`, não `master`); liberada a branch `master`. Segundo deploy
  falhou na coleta porque o runner limpo não tinha `requests`, usado por
  `tools/cjhttp.py`; criado `requirements.txt` e step de `pip install` antes dos
  geradores. Terceiro deploy falhou em `fetch_redacoes.py`: expressão de
  f-string com backslash exige Python 3.12, mas o runner é 3.11; corrigido e
  protegido por teste `ast.parse(feature_version=(3, 11))` sobre `tools/*.py`.
  Quarto deploy falhou no gate E: a janela relativa do Senado (`numdias=7`)
  removeu 3 proposições revisadas em C-09, coletadas no dia anterior;
  `--numdias 8` preserva os alvos aprovados (teste local: 54 proposições,
  `51 CONFIRMADO / 1 REJEITADO / 2 PENDENTE`, E e auditoria aprovados).
  Quinto deploy falhou na suíte ao regenerar `proposicoes.json` com data corrente:
  4 testes fixam o snapshot revisado (`PENDENTE: 0`, `ate=2026-11-27`). Corrigido
  **congelando** o asset no job, sem relaxar testes: ele contém os vereditos
  humanos de Ledson (51 `CONFIRMADO` / 1 `REJEITADO`), e refazê-lo poderia
  derrubar vereditos se a evidência mudasse (`targetKey`). Simulação local do
  job mostrou que gerar capas F1 com carimbo novo também muda o `sha256` e
  quebra 2 testes de reprodução; F1 também foi congelado (curadoria ADR-001).
  A atualização contínua segue apenas em `senado/timeline.json`. Todos são
  ajustes operacionais, sem alterar redação, vigência, `recoveryStatus`, capas
  ou vereditos.
- Sexto e sétimo deploys (`46180901549`, `46181119007`) ainda falharam na suíte.
  O gate passou a registrar linhas `FAIL:`/`ERROR:`/`AssertionError:` no resumo,
  revelando `test_v17_phase_d.py::test_corpus_real_e_controle_manual` —
  `0 not >= 40`: `tools/atos_cache/` (45 HTMLs oficiais) era ignorado pelo git
  e faltava no runner. O corpus foi versionado como fixture determinístico,
  sem relaxar testes. Correções em `6423f2c` (PR `#6`) e `3976e84` (PR `#7`).
- Oitavo deploy (`46181611907`) passou integralmente, incluindo `deploy-pages`.
  Validação pública em `2026-11-28T19:33:46Z`: `update-manifest.json` HTTP 200,
  `data_version=1.7.0-20261128T193153Z`, 24/24 assets com URL, `sha256` e
  `size` conferidos; `history.json` mantém
  `251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`;
  `versoes/indice.json` aponta para a versão atual com retenção 12.
- O pipeline remoto só publica quando o código estiver no GitHub e Pages estiver
  habilitado como **GitHub Actions**. Se o repo for privado, Cloudflare Pages ou
  Netlify servem o mesmo `dist/` gratuitamente. Sem isso, o app permanece
  offline-first e registra lacuna operacional — não finge atualização.
