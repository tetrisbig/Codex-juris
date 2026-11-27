# Histórico de Redações Legislativas — CodexJuris 1.6

## Objetivo

Permitir ao usuário consultar, **offline**, o histórico documental de um
dispositivo legal: qual ato alterou o quê, em qual subdivisão, com que texto
comprovado e em que datas. Nenhum texto, súmula, jurisprudência ou data é
inventado; o que não foi provido por fonte oficial permanece explicitamente
marcado como não confirmado.

## Princípios invioláveis (1.6)

1. **Assinatura ≠ publicação ≠ vigência ≠ efeitos.** São campos independentes;
   nenhum é preenchido com outro.
2. **Revogação parcial nunca é revogação total.** Parágrafo, inciso, alínea e
   item são alvos distintos, com operação própria.
3. **Nunca associar texto apenas pelo número do artigo.** A associação exige
   norma de destino **e** subdivisão compatíveis; caso contrário a versão fica
   `EVENT_ONLY`.
4. **Redação compilada vigente nunca é apresentada como intermediária.**
5. **Eventos distintos nunca são fundidos por dedup.** Uma mesma norma pode ter
   várias operações sobre subdivisões diferentes do mesmo artigo.
6. **Dados locais do usuário nunca são descartados** — notas, favoritos,
   capturas e progresso sobrevivem à migração do banco.
7. **Cobertura não é inflada.** Onde não há texto provado, a interface diz
   "redação não registrada".

## Fontes oficiais (coletadas em tempo de build, nunca em runtime)

| Fonte | Evidência | Papel no histórico 1.6 |
|---|---|---|
| **Senado — Dados Abertos** `legis.senado.leg.br/dadosabertos` | `lista.json?tipo=LEI&numero=…&ano=…`; `legislacao/{id}` → `disps[].nomeDispositivo`, `refs[].comentario`, `publicacoes`, `vides`; `/legislation-event-types` (`TEXT_CHANGE`, `DELETE_ACTION`). | Eventos com dispositivo **exato**, operação classificada, ID estável e datas separadas de assinatura/publicação. `disps[].nomeDispositivo` é a âncora da granularidade (ex.: `Art. 110, § 2`). |
| **Portal do Planalto** `planalto.gov.br` | Página original com `<strike>`; páginas de atos alteradores com o trecho entre aspas de "passa a vigorar com as seguintes alterações"; notas `(Redação dada pela …)`, `(Vigência)`, `(Revogado)`. | Redação original, redação alterada citada pelo ato e dispositivo de vacatio quando expresso. |
| **Normas.leg.br** `normas.leg.br/api/public/normas?urn=<URN>&&tipo_documento=maior-detalhe` | Documento estruturado com `legislationChanges`, `citation` e identificadores embutidos (`_alt1_art2_par2`). | Recuperação documental de redações intermediárias **com associação de subdivisão**, não apenas por número de artigo. |
| **LexML / DOU** | URN LexML nos metadados; publicações referenciadas pelo Senado. | Identificação da norma e link da publicação oficial. |

Snapshots determinísticos ficam em `tools/senado_cache/` e `tools/atos_cache/`;
a regeneração é reproduzível e atômica (grava temporary + `os.replace`).

## Contrato de dados 1.6

### `assets/senado/timeline.json`

Cada evento contém: `id`, `date`, `signedAt`, `publishedAt`, `norm`, `note`,
`operation`, `targetKey`, `targetLabel`, `url`.

- `operation` ∈ `REDACAO`, `INCLUSAO`, `REVOGACAO_TOTAL`, `REVOGACAO_PARCIAL`,
  `REVOGACAO_PARAGRAFO`, `REVOGACAO_INCISO`, `REVOGACAO_ALINEA`,
  `REVOGACAO_ITEM`, `SUPRESSAO`, `RENUMERACAO`, `ALTERACAO_SEM_TEXTO`, `OUTRO`.
- `targetLabel` reproduz o dispositivo do Senado (`Art. 12, § 4, Inciso 2,
  Alínea a`); `targetKey` é a chave canônica de ligação com o artigo.
- `id` é determinístico (hash de norma + dispositivo + operação + data); IDs
  distintos para operações distintas sobre o mesmo artigo.

### `assets/lawversions/history.json`

Cada versão contém: `sequence`, `kind`, `text`, `from`, `to`, `eventDate`,
`signedAt`, `publishedAt`, `effectiveFrom`, `effectiveTo`, `effectsFrom`,
`effectsTo`, `eventId`, `operation`, `targetKey`, `targetLabel`, `normCausa`,
`note`, `source`, `confidence`, `recoveryStatus`, `verification` (com
`source`, `text`, `association`, `dates`), `evidenceUrl`, `previousText`,
`nextText`, `rationale`.

- `recoveryStatus` ∈ `CONFIRMED_FULL`, `CONFIRMED_PARTIAL`, `EVENT_ONLY`,
  `RECONSTRUCTED`, `UNVERIFIED`.
- `verification` separa quatro avaliações independentes: de onde veio o
  documento, se o texto foi lido, se a associação ao dispositivo é segura e se
  as datas foram citadas pela fonte.
- `effectiveFrom` só é preenchido quando o dispositivo de vigência foi citado
  (ex.: vacatio do art. 127 da Lei 13.146/2015); a razão fica em `rationale`.

## Regressões verificadas (testes Python e Kotlin)

| Caso | Resultado esperado e observado |
|---|---|
| **CP art. 110 — Lei 12.234/2010** | `REVOGACAO_PARAGRAFO` em `Art. 110, § 2` (assinada 05/05/2010, publicada 06/05/2010) **mais** `REDACAO` do artigo. **Nenhuma** `REVOGACAO_TOTAL`. |
| **CP art. 150 — Lei 13.869/2019** | Um único evento: `REVOGACAO_PARAGRAFO` em `Art. 150, § 2` (05/09/2019). |
| **CF art. 12 — EC 131/2023** | Cinco operações distintas preservadas sem dedup: `INCLUSAO` § 5; `REDACAO` § 4, inciso 2 (apenas caput); `REVOGACAO_ALINEA` alíneas a e b; `REDACAO` § 4, inciso 1. |
| **CC art. 3º — Lei 13.146/2015** | Original até 02/01/2016; nova redação vigente a partir de 03/01/2016 (180 dias de vacatio). A última versão é `CURRENT`, não `ALTERED`. |

## Caso de teste detalhado — Código Civil art. 3º

- **Redação original** (Planalto, `<strike>`): "Art. 3º São absolutamente
  incapazes de exercer pessoalmente os atos da vida civil: I - os menores de
  dezesseis anos; II - os que, por enfermidade ou deficiência mental, não
  tiverem o necessário discernimento para a prática desses atos; III - os que,
  mesmo por causa transitória, não puderem expressar sua vontade."
- **Ato alterador** Lei 13.146/2015, art. 114: *"'Art. 3º São absolutamente
  incapazes de exercer pessoalmente os atos da vida civil os menores de 16
  (dezesseis) anos. I - (Revogado); II - (Revogado); III - (Revogado).'"*
- **Datas** (distintas): assinatura 06/07/2015; publicação 07/07/2015; vigência
  da nova redação 03/01/2016 (art. 127, 180 dias); fim da original 02/01/2016.
- **Versões geradas**: `0 ORIGINAL` (CONFIRMED_FULL) → `1 CURRENT`
  (CONFIRMED_FULL, `eventId` ligado ao evento `b7bf545972e53ebf` da timeline).

## Implementação

1. **Geração:** `tools/fetch_senado_timeline.py` (eventos granulares) e
   `tools/fetch_redacoes.py` (histórico + recuperação documental), ambos
   determinísticos e com cache local. Relatório: `docs/GERACAO_RELATORIO.md`.
2. **Modelos/leitura:** `data/LawVersion.kt`, `data/LawVersions.kt`,
   `data/SenadoTimeline.kt` — parsing defensivo, campos 1.6 opcionais para
   manter compatibilidade com assets 1.5.
3. **Persistência v3:** `data/LawDatabase.kt` — `article_history` estendida e
   tabelas normalizadas `source_document`, `legal_event`, `event_target`,
   `publication`, `validity_period`, `verification_log`, com FKs e índices.
   A migração usa `PRAGMA table_info` antes de cada `ALTER TABLE`, em transação,
   e não remove tabelas nem colunas existentes.
4. **Ingestão/consulta:** `data/LawRepository.kt` — grava eventos, alvos,
   publicações, vigências e verificações de forma idempotente; expõe
   `articleHistory()`, `enrichedEvents()` e `statsDetailed()`.
5. **Interface:** `ui/Diff.kt` (Myers em espaço linear, tokenizer que preserva
   byte a byte, `chronologicalPair()`, porte de confirmação) e
   `ui/screens/CompareScreen.kt` (linha do tempo unificada, filtros por ano/norma/
   operação, datas e status de verificação visíveis, diff na direção cronológica
   correta).
6. **Testes:** `tools/tests/test_v16_integrity.py` e
   `tools/tests/test_v16_database.py` (22 testes Python) e
   `app/src/test/java/com/codex/juris/` (43 testes Kotlin).

## Cobertura gerada (1.5 → 1.6)

| Métrica | 1.5 | 1.6 |
|---|---|---|
| Artigos com histórico | 1.501 | **2.114** |
| Versões | 3.559 | **6.356** |
| Versões com texto | 2.212 | **3.704** |
| Eventos oficiais | ~4,1 mil | **6.353** |
| Redações recuperadas de atos | 85 | **668** |
| Versões `EVENT_ONLY` | 1.347 | **2.652** |
| Tamanho do `history.json` | ~5,5 MB | 18,23 MB |

O aumento de artigos com histórico e de versões são efeitos da
**granularidade correta**: eventos que antes eram descartados por dedup agora
aparecem como dispositivos e operações distintos.

## Limitações honestas

- **Cobertura: 20 normas prioritárias**, com parser, dispositivos e histórico
  validados (CF, CC, CPC, CP, CPP, CTN, CLT, ECA, CDC, LINDB, LEP, LIA, LJE,
  EPI, LMP, LD, LAI, LGPD, NLL e CTB). A Lei Maria da Penha usa a compilação
  oficial da Normas.leg.br porque o arquivo do LawCodex/br estava corrompido;
  a substituição está declarada no frontmatter.
- Das 733 normas alteradoras consultadas, 264 documentos com redação foram
  localizados (241 via Normas.leg.br, 23 via Planalto); **469 não foram
  localizados**. 243 associações permaneceram ambíguas e 564 subdivisões não
  tiveram correspondência — nesses casos a versão é `EVENT_ONLY`.
- **2.652 versões não têm texto** e são exibidas como "redação não registrada".
  Nenhuma é preenchida por inferência.
- A auditoria encontrou cláusulas de revogação (`Revoga-se ...`, `(Revogado)`)
  classificadas como `REDACAO` com texto confirmado (CF art. 142 e art. 153).
  O gerador agora as rejeita antes da gravação e `validate()` falha se uma
  cláusula de revogação voltar a ser usada como redação de ato alterador.
- **193 revogações não receberam texto**: a cláusula "revogada;" nunca é
  apresentada como redação do dispositivo.
- `effectiveFrom` foi confirmado por evidência citada em apenas **1** versão (o
  caso do CC art. 3º). As demais 6.355 versões não receberam data de vigência
  inventada; assinatura e publicação estão separadas e visíveis.
- 40 erros de extração foram registrados no relatório (atos sem redação
  localizada). Eles não geram versão com texto.
- Texto vigente é o compilado do LawCodex/br/Planalto, com anotações
  editoriais quando presentes; não substitui a publicação no DOU.
- O APK é assinado em modo debug (distribuição por LAN); não há instalação
  via `adb`/`pm` neste ambiente.
