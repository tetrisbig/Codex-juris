# Relatório C — Cobertura documental por norma (v1.6)

Cobertura real medida nos assets gerados, sem estimativa. "Entradas no
histórico" conta as chaves de `history.json` agrupadas por `normUid`
(dispositivos com histórico), enquanto "Versões" conta as versões dentro dessas
entradas. As duas colunas são diferentes e não devem ser confundidas.

Classificação heurística, baseada apenas na fração de versões com texto
confirmado: **boa** ≥ 70%, **parcial** 40–69%, **insuficiente** < 40%.
Ela descreve documentação recuperada, não correção jurídica.

| Norma | Artigos no asset | Entradas no histórico | Eventos | Versões | Com texto | `EVENT_ONLY` | Índice | Classificação |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| CLT (Del 5.452/1943) | 1.007 | 604 | 2.073 | 1.953 | 904 | 1.049 | 46% | parcial |
| CF/88 | 285 | 162 | 722 | 679 | 430 | 249 | 63% | parcial |
| CC (Lei 10.406/2002) | 2.082 | 182 | 394 | 463 | 312 | 151 | 67% | parcial |
| CP (Del 2.848/1940) | 426 | 263 | 607 | 692 | 437 | 255 | 63% | parcial |
| CTN (Lei 5.172/1966) | 231 | 67 | 151 | 146 | 105 | 41 | 72% | boa |
| CDC (Lei 8.078/1990) | 130 | 25 | 157 | 149 | 44 | 105 | 30% | insuficiente |
| CPC (Lei 13.105/2015) | 1.074 | 38 | 70 | 77 | 66 | 11 | 86% | boa |
| CPP (Del 3.689/1941) | 846 | 177 | 441 | 380 | 281 | 99 | 74% | boa |
| CTB (Lei 9.503/1997) | 390 | 172 | 559 | 613 | 354 | 259 | 58% | parcial |
| LINDB (Del 4.657/1942) | 30 | 14 | 39 | 28 | 26 | 2 | 93% | boa |
| ECA (Lei 8.069/1990) | 329 | 152 | 334 | 384 | 247 | 137 | 64% | parcial |
| EPI (Lei 10.741/2003) | 118 | 72 | 111 | 172 | 159 | 13 | 92% | boa |
| LMP (Lei 11.340/2006) | 46 | 11 | 63 | 30 | 26 | 4 | 87% | boa |
| LD (Lei 11.343/2006) | 100 | 32 | 81 | 84 | 46 | 38 | 55% | parcial |
| LAI (Lei 12.527/2011) | 49 | 3 | 9 | 6 | 4 | 2 | 67% | parcial |
| LGPD (Lei 13.709/2018) | 79 | 30 | 138 | 141 | 59 | 82 | 42% | parcial |
| NLL (Lei 14.133/2021) | 196 | 15 | 93 | 47 | 28 | 19 | 60% | parcial |
| LEP (Lei 7.210/1984) | 219 | 51 | 124 | 135 | 89 | 46 | 66% | parcial |
| LIA (Lei 8.429/1992) | 35 | 30 | 167 | 151 | 64 | 87 | 42% | parcial |
| LJE (Lei 9.099/1995) | 99 | 14 | 20 | 26 | 23 | 3 | 88% | boa |

## Totais

- **20 normas**, **7.771 artigos** nos assets e **2.114 entradas** com histórico.
- **6.353 eventos oficiais**, todos com publicação localizada e ID único.
- **6.356 versões**, das quais **3.704 (58%)** com texto e **2.652 (42%)**
  `EVENT_ONLY`.
- **733 atos alteradores** consultados; **264 documentos** com redação
  localizada (241 via Normas.leg.br, 23 via Planalto); **469 sem documento**.
- **243 associações ambíguas** e **564 subdivisões sem correspondência** não
  receberam texto.
- **193 revogações** permaneceram sem texto, inclusive cláusulas `Revoga-se`
  rejeitadas como redação.

## Fontes e exceções

- Ordem de prioridade documental: Planalto (original e atos), Normas.leg.br
  (atos estruturados), com Senado/DOU para eventos e publicação. Câmara e LexML
  não foram usados como fonte de redação nesta geração.
- Lei Maria da Penha: o texto do LawCodex/br estava corrompido; a compilação
  vigente foi obtida da Normas.leg.br e a substituição está declarada no
  frontmatter. Nenhuma redação intermediária foi inferida.
- Texto compilado vigente nunca é apresentado como redação intermediária.

---

# Adendo v2 — Fase B (27/11/2026)

Os números da v1.6 acima **permanecem inalterados**: a Fase B não promoveu
nenhuma redação nem alterou `recoveryStatus`. O que muda é a *explicitação
documental*: cada uma das 2.652 versões `EVENT_ONLY` passou a carregar um
`recoveryDecision` com motivo, fonte, data do ato e URL considerada. As contagens
vêm de `tools/verify_phase_b.py` e `tools/recovery_b.py`; nenhuma é estimativa.

## Decisão por norma (versões `EVENT_ONLY`)

| Norma | Anteriores 2020 | Janela expirada | Janela indisponível | Sem URL | Total | Cobertura |
|---|---:|---:|---:|---:|---:|---:|
| CLT | 615 | 34 | 0 | 400 | 1.049 | 100% |
| CF/88 | 204 | 40 | 5 | 0 | 249 | 100% |
| CTB | 146 | 113 | 0 | 0 | 259 | 100% |
| CP | 129 | 73 | 0 | 53 | 255 | 100% |
| CC | 97 | 54 | 0 | 0 | 151 | 100% |
| ECA | 105 | 20 | 12 | 0 | 137 | 100% |
| CDC | 102 | 2 | 1 | 0 | 105 | 100% |
| CPP | 81 | 13 | 0 | 5 | 99 | 100% |
| LIA | 59 | 28 | 0 | 0 | 87 | 100% |
| LGPD | 56 | 26 | 0 | 0 | 82 | 100% |
| LEP | 30 | 16 | 0 | 0 | 46 | 100% |
| CTN | 17 | 9 | 15 | 0 | 41 | 100% |
| LD | 37 | 1 | 0 | 0 | 38 | 100% |
| NLL | 0 | 19 | 0 | 0 | 19 | 100% |
| EPI | 12 | 1 | 0 | 0 | 13 | 100% |
| CPC | 7 | 4 | 0 | 0 | 11 | 100% |
| LMP | 2 | 2 | 0 | 0 | 4 | 100% |
| LJE | 1 | 2 | 0 | 0 | 3 | 100% |
| LAI | 0 | 2 | 0 | 0 | 2 | 100% |
| LINDB | 2 | 0 | 0 | 0 | 2 | 100% |
| **Total** | **1.702** | **459** | **33** | **458** | **2.652** | **100%** |

Significado das decisões:

- `ANTERIOR_2020_COLECOES_HISTORICAS` — ato anterior à janela do INLABS;
  depende das coleções históricas (página oficial apontada pelo INLABS
  respondeu HTTP 502 em 27/11/2026).
- `INLABS_JANELA_EXPIRADA_COLECOES_HISTORICAS` — ato pós-2020, mas fora da
  janela de 120 dias do INLABS; mesmo destino documental acima.
- `JANELA_INLABS_FONTE_INDISPONIVEL` — dentro da janela, mas o login/download
  retornou “Sistema em Manutenção” e a credencial não estava disponível.
- `SEM_URL_REGISTRADA` — o evento da v1.6 não traz URL de publicação; a decisão
  registra a ausência em vez de escolher uma fonte arbitrária.

## Cobertura dos 469 atos sem documento

Todos os **469 atos** da linha de base v1.6 receberam decisão: 356 anteriores a
2020, 19 com janela expirada, 93 sem URL e 1 na janela com fonte indisponível.
O resumo `atosPendentes: 662` de `recovery_b.py` conta nomes distintos de
`normCausa` (inclui variações de redação do mesmo ato); a verificação usa a
lista exata do `baseline_v17.py` para evitar contagem inflada.

## Tentativas e resultado

| Métrica | Valor |
|---|---:|
| URLs sondadas no DOU | 3 |
| HTTP 200 no DOU | 3 (frameset com PDF/captcha — sem texto) |
| Registros em `recoveryAttempts` | 4 (3 URLs, uma repetida em outra entrada) |
| Edições INLABS baixadas | 0 |
| Redações promovidas / `recoveryStatus` alterado | 0 |
| `normMismatch` | 0 |

A lacuna continua explícita: **nenhuma redação foi inventada** para cobrir os
2.652 eventos sem texto. A recuperação efetiva depende de coleções históricas
acessíveis e/ou credencial INLABS válida, registradas como pendência.

## Adendo v3 — Fase C (matching reforçado, 27/11/2026)

Execução **somente leitura** sobre `history.json`: nenhuma redação promovida,
nenhum `recoveryStatus` mudado (3.670 `CONFIRMED_FULL`, 34 `CONFIRMED_PARTIAL`,
2.652 `EVENT_ONLY`).

| Item | Número | Interpretação |
|---|---:|---|
| Rótulos normalizados | 3.909 | idempotentes; 0 sem chave |
| Colisões de chave | 261 | `caput` explícito × implícito; mantidas como lacuna, não resolvidas por inferência |
| Tipos de declaração do Senado | 114 | catálogo `legislacao/tiposVide` |
| Mismatches reclassificados | 564 | 234 reenquadrados, 329 permanecem, 1 divergência de artigo |
| Dossiês de quarentena | 330 | `docs/QUARENTINA_C.md` |
| Alterações em `history.json` | 0 | verificadas por `tools/verify_phase_cd.py` |

**LexML (C2):** a documentação oficial (Parte 4 — Coleta de Metadados) confirma
OAI-PMH e o esquema `lexml_oai.xsd`, mas não publica uma URL base viva do
serviço. Inventar o endpoint violaria a regra de integridade; por isso a
integração fica registrada como `LACUNA_EXPLICITA`, substituída temporariamente
pelas declarações formais do Senado (`vides.vide[]`). A URL da URN
`https://www.lexml.gov.br/urn/urn:lex:br:federal:lei:1990-09-11;8078` responde
HTML sem JSON-LD/Schema.org útil — confirmado, sem relação formal extraível.

**Senado (C3):** a amostra de 30 versões `EVENT_ONLY` usa as declarações oficiais
para reduzir o espaço de candidatos em 95% em média. Isso **não** promove
redação: apenas reordena candidatos e registra a evidência no dossiê.

**Subdivisões sem correspondência:** os 329 casos que permanecem não são
declarados inexistentes — o texto compilado atual não prova inexistência
histórica. Continuam em quarentena, com razão e evidência por item.

## Adendo v4 — Fase D (vigência fundamentada, 27/11/2026)

`history.json` passou de **1** para **17** datas de vigência com base
documental explícita (`effectiveBasis = CALCULATED_FROM_CLAUSE`) e
**6.339** versões com `UNKNOWN` + rationale. A reconciliação acrescentou
somente `effectiveFrom`, `effectsFrom`, `effectiveBasis` e `rationale`:
texto, `normCausa`, `recoveryStatus` e `recoveryDecision` são idênticos ao
estado do commit `6c16a61` (verificação por hash de projeção).

Motivos catalogados para `UNKNOWN`: 5.411 versões sem ato em cache, 922 com
cláusula reconhecível mas sem publicação registrada, e 6 com cláusula não
classificada. Nenhuma data foi derivada da assinatura do ato ou do texto
compilado vigente. A tela Comparar distingue confirmada / calculada /
desconhecida, inclusive para bases antigas que não trazem `effectiveBasis`.

## Adendo v5 — Fase E (proposições em curso, 27/11/2026)

A Fase E não alterou nenhuma métrica C: `history.json` permanece com o mesmo
`sha256` (`251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`),
3.909 rótulos, 261 colisões, 564 mismatches e 330 dossiês. As 52 relações de
proposições ficam em asset e tabelas separadas; nenhuma foi promovida a
redação, vigência ou `recoveryStatus` confirmado. A revisão humana da amostra
foi concluída no adendo v6 abaixo (Apêndice C, C-09); a detecção original só
considerou a ementa oficial.

## Adendo v6 — C-09 (revisão humana da amostra E3, 28/11/2026)

- As 52 relações detectadas foram revisadas linha a linha e assinadas por
  Ledson em `2026-11-28T13:21:00Z`: **51 `CONFIRMADO` e 1 `REJECTED`**,
  nenhuma `PENDENTE`. O único `REJECTED` é MPV 1360/2026, que perdeu a eficácia
  em 15/09/2026 sem conversão em lei; permanece só como registro histórico.
- Os vereditos estão exclusivamente em `docs/E3_REVISOES_APROVADAS.json`
  (`overlayVersion: 1`). `docs/E3_REVISAO_AMOSTRA.md` e
  `docs/E3_KIT_REVISAO.md` são gerados a partir dele e sobrescritos a cada
  execução; edição manual não é fonte de verdade.
- Casamento por `(propositionRef, targetKey)`, com `targetKey =
  normUid | artigos | método | sha256(evidência)[:10]`. Refinos identificados
  na fonte foram registrados na observação, sem alterar dispositivos nem
  reaproveitar vereditos sobre evidência modificada.
- Persistência: `DB_VERSION = 6`, somente `ALTER TABLE ... ADD COLUMN` em
  `proposition_target`; linhas antigas preservadas com `PENDENTE`. A tela
  separa “Confirmado por revisor (dd/mm)”, “Detectado — não revisado” e
  quarentena de rejeitados com motivo.
- Nenhuma métrica C mudou: `history.json` mantém o mesmo `sha256`
  (`251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`),
  3.909 rótulos, 261 colisões, 564 mismatches e 330 dossiês. Nenhuma redação,
  vigência, `recoveryStatus` ou `recoveryDecision` foi tocada.
- Evidências: 104 testes Python, 60 testes Kotlin/0 falhas, Gradle
  `BUILD SUCCESSFUL`, `verify_phase_e.py` 26/26, `verify_phase_cd.py` e
  `audit_sqlite.py` aprovados, manifest válido, `ci_dados.py` 5/5 com
  `publicado: false`, verificador L2 APPROVE.

## Adendo v7 — F1 (capas processuais, 28/11/2026)

A Fase F1 não alterou nenhuma métrica C. `history.json` permanece com o mesmo
`sha256` (`251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b`),
3.909 rótulos, 261 colisões, 564 mismatches e 330 dossiês. As 3 capas e os 3
vínculos ficam em tabelas/asset próprios; nenhum foi promovido a redação,
vigência, `recoveryStatus` ou `recoveryDecision`.

Cobertura **declarada**, não completa: STF 3 capas curadas (ADI 5953, ADI 5534,
ADPF 54), obtidas das páginas oficiais indicadas no asset; TRT-2 0 capas — a
citação literal na CLT art. 223-G existe, mas a API pública do DataJud
respondeu 504 e nenhum metadado foi preenchido por inferência. As demais
remissões do corpus (inclusive ADI 6050/6069/6082) seguem sem capa confirmada.

Limitações registradas: STF fora do índice público do DataJud; a API não traz
texto decisório, partes ou documentos; a completude varia por tribunal;
assuntos ausentes dos metadados públicos ficam vazios; andamentos são rótulos
e datas publicados, não ementa ou tese. A tela mostra explicitamente essas
lacunas e a idade do snapshot quando não há rede.

Verificação: 116 testes Python, 64 testes Kotlin/0 falhas, Gradle
`BUILD SUCCESSFUL`, `verify_phase_f1.py` 16/16 (inclui a CLI `--check`),
`audit_sqlite.py` `gate_publicacao: true`, `ci_dados.py` 6/6 com
`publicado: false`, `git diff --check` limpo. O primeiro veredito L2 foi
REJECT por falha na CLI `--check` do gerador; corrigida, com teste de
regressão, o segundo veredito foi **APPROVE**.

### Cobertura da atualização contínua

O host de publicação e o publicador foram decididos pelo dono (C-03/C-08):
`https://tetrisbig.github.io/Codex-juris/` servindo o `dist/` gerado no
repositório `https://github.com/tetrisbig/Codex-juris.git`. O job diário roda
somente fontes oficiais pelo `cjhttp`, mantém o gate e publica assets com URLs
relativas; o app valida `sha256`, reingesta o banco e preserva rollback/falha
silenciosa. Nenhuma nova fonte, capa, tese, texto decisório, veredito humano,
redação ou vigência foi adicionada por essa mudança: a cobertura jurídica
continua exatamente a declarada acima (3 capas STF curadas, 3 vínculos literais,
4 lacunas e `precedent` vazia). A cobertura operacional acrescenta apenas o
canal OTA e a retenção de 12 versões de metadados. A publicação remota foi
concluída em `master` via GitHub Actions/Pages; Cloudflare/Netlify seguem como
alternativa se o repositório deixar de ser público. O modo offline permanece
íntegro. Evidências: 125 testes Python, 65 testes Kotlin/0 falhas, Gradle
`BUILD SUCCESSFUL`, `ci_dados.py` 6/6 aprovado em clone limpo, deploy
`46181611907` verde e `git diff --check` limpo. O primeiro veredito L2 da fase
OTA foi REJECT por checkout raso e janela da Câmara sem `--desde`; ambos
corrigidos com testes de regressão, sem alterar a cobertura jurídica declarada
acima. O manifesto público (`data_version=1.7.0-20261128T193153Z`) foi validado
em 24/24 assets por `sha256`/`size`, incluindo `history.json`
(`251697e5…`) e os snapshots congelados de `proposicoes.json` e
`juris/processos.json`; somente `senado/timeline.json` é regenerado pelo job.
