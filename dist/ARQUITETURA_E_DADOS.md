# Arquitetura do projeto e dos dados — CodexJuris 1.6

Documento único de referência: estrutura de código, camadas, modelos, contratos
JSON, esquema SQLite, fluxos de ingestão/consulta, geradores, conjuntos de dados
e limitações. Reflete o estado aprovado em 27/11/2026 (`versionCode = 8`,
`versionName = "1.6"`).

---

## 1. Visão geral

O CodexJuris é um vade mecum jurídico **offline para Android**. A arquitetura é
dividida em dois mundos que não se misturam em runtime:

1. **Tempo de build (Python):** consulta fontes oficiais, gera os assets
   `timeline.json`, `history.json` e os `.md` das normas. Toda a rede fica aqui.
2. **Tempo de execução (Kotlin/Compose):** lê apenas assets locais, ingere em
   SQLite e serve as telas. **Nenhuma chamada de rede em runtime.**

```mermaid
flowchart LR
  A[Fontes oficiais\nPlanalto · Senado · DOU · Normas.leg.br] --> B[Geradores Python\nfetch_senado_timeline.py\nfetch_redacoes.py]
  B --> C[Assets\nlaws/*.md\nsenado/timeline.json\nlawversions/history.json]
  C --> D[LawRepository\nParser + ingestão idempotente]
  D --> E[(SQLite\ncodexjuris.db)]
  E --> F[Compose UI\nHub · Leitor · Pesquisa · Artigo\nComparar · Anotações · Perfil · Compartilhar]
  F --> G[Diff.kt / CardRenderer / TTS]
```

Princípio central: **rastreabilidade documental**. Uma redação só é apresentada
como texto quando há evidência de norma de destino, dispositivo, subdivisão,
ato, contexto e publicação. Caso contrário, a versão é `EVENT_ONLY`.

---

## 2. Mapa de diretórios

```text
CodexJuris/
├── app/
│   ├── build.gradle.kts                 # namespace/compose/versionCode 8
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── assets/
│   │   │   ├── laws/                    # 20 normas em Markdown (7.771 artigos)
│   │   │   ├── lawversions/history.json # 6.356 versões (18,23 MB)
│   │   │   └── senado/timeline.json     # 6.353 eventos (4,5 MB)
│   │   ├── java/com/codex/juris/
│   │   │   ├── MainActivity.kt
│   │   │   ├── data/                    # parser, repositório, banco, modelos
│   │   │   ├── ui/                      # navegação, componentes, diff, TTS
│   │   │   │   ├── screens/
│   │   │   │   └── theme/
│   │   │   └── share/                   # cards 1080×1920 / 1080×1080
│   │   └── res/                         # tema, cores, ícones, strings
│   └── src/test/java/com/codex/juris/   # 43 testes Kotlin
├── tools/
│   ├── fetch_senado_timeline.py         # gera timeline.json
│   ├── fetch_redacoes.py                # gera history.json + relatório
│   ├── audit_sqlite.py                  # auditoria real do SQL do LawDatabase.kt
│   ├── senado_cache/                    # snapshots determinísticos do Senado
│   ├── atos_cache/                      # snapshots determinísticos dos atos
│   └── tests/                           # 22 testes Python
├── docs/                                # A–E + histórico, changelog, geração
├── dist/                                # APK, src.zip, tudo.zip, checksums, índice
├── README.md
├── build.gradle.kts
├── settings.gradle.kts
└── gradlew / gradle/wrapper
```

---

## 3. Camada de geração (build time)

### 3.1 `tools/fetch_senado_timeline.py`

- **Entrada:** frontmatter `senado_tipo`, `senado_numero`, `senado_ano` dos 20
  `.md`; API de Dados Abertos do Senado; URL do DOU.
- **Cache:** `tools/senado_cache/` — permite regenerar sem depender de rede.
- **Saída:** `app/src/main/assets/senado/timeline.json`.
- **Versão do gerador:** `1.6`.

Funções principais:

| Função | Papel |
|---|---|
| `frontmatter()`, `manifest()` | Lê os assets e monta a lista de normas. |
| `document_detail()`, `cache_path()` | Busca/cacheia o detalhe legislativo do Senado. |
| `relevant()`, `clean_note()` | Filtra e limpa os atos relevantes. |
| `article_key()`, `target_label()` | Normaliza `Art. 1.228, § 2º` para chave estável e rótulo exato. |
| `operation()` | Classifica `REDACAO`, `INCLUSAO`, `SUPRESSAO`, `RENUMERACAO`, `REVOGACAO_TOTAL/PARCIAL/PARAGRAFO/INCISO/ALINEA/ITEM`, `ALTERACAO_SEM_TEXTO`, `OUTRO`. |
| `stable_id()` | ID determinístico por norma + dispositivo + operação + ato; **não descarta** duas operações na mesma data. |
| `make_event()`, `build_norm()` | Constrói evento e estrutura por norma. |
| `validate()`, `main()` | Valida e grava o JSON. |

### 3.2 `tools/fetch_redacoes.py`

- **Entrada:** `laws/*.md`, `timeline.json`, cache `tools/atos_cache/`, Planalto
  e Normas.leg.br.
- **Saída:** `app/src/main/assets/lawversions/history.json` e
  `docs/GERACAO_RELATORIO.md`.
- **Timeout:** variável `CJ_FETCH_TIMEOUT` (padrão 60s; na geração final usado
  com 8s por causa de timeouts do Planalto).
- **Versão do gerador:** `1.6`.

Funções principais:

| Função | Papel |
|---|---|
| `parse_markdown()`, `load_norms()` | Extrai frontmatter, artigos, divisões e texto original. |
| `entry_for()` | Monta a entrada de cada dispositivo; revogação total só quando o alvo é o artigo inteiro. |
| `build_case_cc()` | Caso documentado do CC art. 3º / Lei 13.146/2015: `effectiveFrom` com fundamento citado. |
| `normas_urn()`, `parse_normas_document()`, `normas_quotes()` | Recuperação estruturada na Normas.leg.br. |
| `act_urls()`, `quoted_redacoes()`, `enrich_with_acts()` | Recuperação de redações intermediárias nos atos alteradores, sem limite de 45 atos. |
| `subdivisions_of()`, `deepest_subdivision()`, `parse_change_target()` | Validação de norma de destino, artigo e subdivisão. |
| `is_revocation_clause()` | Rejeita `Revoga-se`, `Revogam-se`, `(Revogado)` como redação; `validate()` falha se reaparecerem. |
| `make_version()`, `verification()` | Grava os quatro eixos de confiança (fonte, texto, associação, datas). |
| `validate()`, `write_report()`, `main()` | Valida contrato e escreve JSON + relatório. |

Regras de classificação da recuperação:

| Status | Significado |
|---|---|
| `CONFIRMED_FULL` | Texto integral confirmado na fonte oficial. |
| `CONFIRMED_PARTIAL` | Trecho parcial confirmado; não é redação completa. |
| `EVENT_ONLY` | Evento documentado, sem texto localizado. |
| `RECONSTRUCTED` | Reconstrução controlada, marcada como tal. |
| `UNVERIFIED` | Sem verificação suficiente; nunca é usado como texto confirmado. |

---

## 4. Contrato dos assets

### 4.1 `assets/laws/*.md`

Cada arquivo começa com frontmatter YAML. Campos observados:

| Campo | Exemplo | Uso |
|---|---|---|
| `title` | `Lei nº 11.340, de 7 de agosto de 2006` | Título da norma. |
| `identifier` | `urn:lex:br:federal:lei:2006-08-07;11340` | UID estável da norma. |
| `type`, `jurisdiction`, `language` | `act`, `br`, `pt` | Metadados. |
| `date`, `status` | `2006-08-07`, `in_force` | Data e situação. |
| `ementa`, `source`, `retrieved` | textos/URLs | Proveniência. |
| `text_version` | `Normas.leg.br (compilação vigente)` | Rótulo dinâmico da fonte do texto atual. |
| `struck_through_removed` | `0` | Controle de trechos suprimidos. |
| `senado_tipo`, `senado_numero`, `senado_ano` | `LEI`, `11340`, `2006` | Liga a norma ao Senado. |
| `source_original_page` | URL do Planalto | Página original de referência. |
| `text_substitute_source` | texto explicativo | Presente apenas na LMP, cujo arquivo upstream estava corrompido. |

Corpos aceitos pelo parser: artigos inline (`**Art. 1.228.** ...`) e artigos
como heading (`###### Art. 5º ...`), com hierarquia de Parte/Livro/Título/
Capítulo/Seção.

### 4.2 `assets/senado/timeline.json`

```json
{
  "generated_at": "...",
  "generator_version": "1.6",
  "source": "...",
  "source_url": "...",
  "norms": {
    "urn:lex:br:...": {
      "senado_id": "...",
      "norma": "...",
      "url": "...",
      "vides": [],
      "articles": {
        "153": [
          {
            "id": "57ffd6c083ee0a44",
            "date": "2026-11-04",
            "norm": "Medida Provisória nº 1.399 de 04/11/2026",
            "note": "Regulamentado Provisoriamente",
            "operation": "OUTRO",
            "targetKey": "153",
            "targetLabel": "Art. 153, § 6, Inciso 6",
            "signedAt": "2026-11-04",
            "publishedAt": "2026-11-04",
            "url": "https://pesquisa.in.gov.br/..."
          }
        ]
      }
    }
  }
}
```

### 4.3 `assets/lawversions/history.json`

```json
{
  "generated_at": "...",
  "generatorVersion": "1.6",
  "source": "...",
  "recovery": {
    "actsTotal": 733, "actsFetched": 264, "actsMissing": 469,
    "recovered": 668, "ambiguous": 243, "subdivisionMismatch": 564,
    "normMismatch": 0, "revogacoesSemTexto": 193,
    "sources": {"normas.leg.br": 241, "Planalto": 23}
  },
  "entries": {
    "urn:lex:br:...#art-3": {
      "articleUid": "urn:lex:br:...#art-3",
      "normUid": "urn:lex:br:...",
      "number": "3",
      "label": "Art. 3º",
      "current": { "...": "última versão" },
      "versions": [
        {
          "sequence": 0,
          "kind": "ORIGINAL",
          "text": "...",
          "effectiveFrom": null,
          "effectiveTo": "2016-01-02",
          "effectsFrom": null,
          "effectsTo": null,
          "eventDate": "2015-07-06",
          "eventId": "...",
          "signedAt": "2015-07-06",
          "publishedAt": "2015-07-07",
          "normCausa": "Lei nº 13.146/2015",
          "operation": "REDACAO",
          "targetKey": "3",
          "targetLabel": "Art. 3º",
          "recoveryStatus": "CONFIRMED_FULL",
          "verification": {"source": "...", "text": "...", "association": "...", "dates": "..."},
          "evidenceUrl": "...",
          "previousText": null,
          "nextText": "...",
          "rationale": "...",
          "source": "...",
          "confidence": "oficial",
          "supersededAt": "..."
        }
      ]
    }
  }
}
```

Tipos de versão (`VersionKind`): `ORIGINAL`, `ALTERED`, `REVOKED`, `CURRENT`.
Operações (`OperationKind`): `REDACAO`, `INCLUSAO`, `REVOGACAO_TOTAL`,
`REVOGACAO_PARCIAL`, `REVOGACAO_PARAGRAFO`, `REVOGACAO_INCISO`,
`REVOGACAO_ALINEA`, `REVOGACAO_ITEM`, `SUPRESSAO`, `RENUMERACAO`,
`ALTERACAO_SEM_TEXTO`, `OUTRO`.

---

## 5. Camada Kotlin (runtime)

| Arquivo | Responsabilidade |
|---|---|
| `MainActivity.kt` | Ponto de entrada da Activity com Compose. |
| `ui/App.kt` | `CodexApp`, `NavHost`, rotas, barra inferior e gatilho `ensureIngested()`. |
| `ui/screens/HubScreen.kt` | Hub com filtros, destaques e “Continuar leitura”. |
| `ui/screens/ReaderScreen.kt` | Leitura por norma com divisões e navegação entre artigos. |
| `ui/screens/ArticleScreen.kt` | Artigo isolado, notas, favoritos, TTS, citação e ações. |
| `ui/screens/SearchScreen.kt` | Pesquisa FTS com filtro por norma e modo exato. |
| `ui/screens/CompareScreen.kt` | Linha do tempo unificada, filtros, verificação e diff. |
| `ui/screens/NotesScreen.kt` | Lista de anotações com contexto. |
| `ui/screens/ProfileScreen.kt` | Preferências e estatísticas dinâmicas. |
| `ui/screens/ShareScreen.kt` | Compartilhamento/cards. |
| `ui/Diff.kt` | Myers em espaço linear, tokenizer que preserva espaços/pontuação/quebras/numeração, `chronologicalPair()`, `limited`, `hasConfirmedText()`. |
| `ui/TtsController.kt`, `ui/Components.kt`, `ui/Util.kt`, `ui/theme/Theme.kt` | Voz, componentes reutilizáveis, formatação e Material 3. |
| `share/CardRenderer.kt`, `share/ShareTheme.kt` | Renderização dos cards de compartilhamento. |
| `data/LawParser.kt` | Parse do Markdown com frontmatter, artigos inline/heading e `shortNames`. |
| `data/LawRepository.kt` | Singleton; ingestão idempotente, consultas, notas, favoritos, progresso, eventos, histórico e estatísticas. |
| `data/LawDatabase.kt` | `SQLiteOpenHelper`, DDL, migração v1/v2 → v3 e `HistorySchema`. |
| `data/LawVersion.kt` | Modelo de versão, enums e regras (`hasConfirmedText`, `isFullRevocation`, `chronologicalKey`). |
| `data/LawVersions.kt` | Leitura cacheada de `history.json` e conversão tolerante ao JSON. |
| `data/SenadoTimeline.kt` | Leitura cacheada de `timeline.json`, normalização de chaves e filtros. |
| `data/Model.kt` | DTOs (`Norm`, `Article`, `Note`, `SearchHit`, `Stats`, `HistoryStats`, `ParsedNorm` etc.). |
| `data/FtsQuery.kt` | Tradução segura da consulta para FTS4 (E/OU/NÃO, aspas, prefixo). |
| `data/Prefs.kt` | `SharedPreferences`: fonte, serif, histórico de buscas. |

Rotas em `ui/App.kt`: `hub`, `search`, `notes`, `profile`,
`reader/{uid}?art={art}`, `article/{uid}`, `compare/{uid}`, `share/{uid}`.

---

## 6. Modelo SQLite

Banco: `codexjuris.db`, `DB_VERSION = 3`, `PRAGMA foreign_keys=ON` habilitado em
`onOpen()` fora de transação.

### 6.1 Tabelas

| Tabela | Colunas | Papel |
|---|---|---|
| `norm` | `uid` PK, `title`, `short_name`, `type`, `date`, `status`, `ementa`, `source`, `citation`, `retrieved`, `file_name`, `article_count` | Normas ingestadas. |
| `article` | `uid` PK, `norm_uid`, `label`, `number`, `ord`, `division_path`, `text` | Artigos do texto compilado. |
| `article_fts` | FTS4(`label`, `search_text`, `norm_uid`, `article_uid`), `tokenize=unicode61` | Busca textual. |
| `note` | `id` AI PK, `article_uid`, `body`, `color`, `created_at`, `updated_at` | Anotações do usuário. |
| `bookmark` | `article_uid` PK, `created_at` | Favoritos. |
| `reading_state` | `norm_uid` PK, `article_uid`, `updated_at` | Progresso de leitura. |
| `article_version` | `id` AI PK, `article_uid`, `text`, `hash`, `captured_at` | Capturas locais, separadas do histórico legal. |
| `sync_log` | `id` AI PK, `source`, `started_at`, `finished_at`, `norms`, `articles`, `ok`, `message` | Auditoria de ingestão. |
| `article_history` | 25 colunas (abaixo) | Redações oficiais por artigo. |
| `source_document` | `id` PK, `name`, `url`, `kind` | Documentos-fonte. |
| `legal_event` | `event_id` PK, `norm_uid`, `target_key`, `target_label`, `operation`, `signed_at`, `published_at`, `effective_from`, `url`, `norm_causa`, `note`, `source_document_id` FK → `source_document` | Atos oficiais. |
| `event_target` | `id` PK, `event_id` FK → `legal_event`, `norm_uid`, `article_uid`, `target_key`, `target_label` | Dispositivo atendido pelo ato. |
| `publication` | `id` PK, `event_id` FK → `legal_event`, `url`, `published_at`, `journal`, `page` | Publicação do ato. |
| `validity_period` | `id` PK, `article_uid`, `version_seq`, `effective_from`, `effective_to`, `effects_from`, `effects_to`, `basis` | Vigência com fundamento. |
| `verification_log` | `id` PK, `article_uid`, `event_id` FK → `legal_event`, `source_reliability`, `text_reliability`, `association_reliability`, `date_reliability`, `status`, `note` | Quatro eixos de confiança. |

`article_history`: base v2 (`article_uid`, `sequence`, `kind`, `text`,
`effective_from`, `effective_to`, `norm_causa`, `note`, `source`, `confidence`,
`published_at`) + 14 colunas 1.6 (`event_id`, `event_date`, `signed_at`,
`operation`, `target_key`, `target_label`, `recovery_status`, `verification`,
`evidence_url`, `previous_text`, `next_text`, `rationale`, `effects_from`,
`effects_to`). PK: `(article_uid, sequence)`.

### 6.2 Índices

Explícitos: `idx_article_norm`, `idx_article_number`, `idx_note_article`,
`idx_article_history_uid`, `idx_version_article`, `idx_legal_event_norm`,
`idx_legal_event_target`, `idx_event_target_unique` (UNIQUE em
`event_id, target_key, article_uid`), `idx_event_target_article`,
`idx_publication_event`, `idx_validity_article`, `idx_verification_article`.
Com os índices internos do FTS4, a auditoria conta **18**.

### 6.3 Relacionamentos

```mermaid
erDiagram
  NORM ||--o{ ARTICLE : possui
  ARTICLE ||--o{ NOTE : anotacoes
  ARTICLE ||--o{ BOOKMARK : favoritos
  ARTICLE ||--o{ ARTICLE_VERSION : capturas_locais
  ARTICLE ||--o{ ARTICLE_HISTORY : redacoes_oficiais
  ARTICLE_HISTORY ||--o| VALIDITY_PERIOD : vigencia
  ARTICLE_HISTORY ||--o| VERIFICATION_LOG : verificacao
  SOURCE_DOCUMENT ||--o{ LEGAL_EVENT : origem
  LEGAL_EVENT ||--o{ EVENT_TARGET : atinge
  LEGAL_EVENT ||--o{ PUBLICATION : publicado_em
  EVENT_TARGET }o--o| ARTICLE : dispositivo_compilado
```

### 6.4 Migração

- Instalação nova: `onCreate()` já cria o `article_history` com 25 colunas.
- Atualização: se `oldVersion < 2`, cria a base v2; se `< 3`, cria a base se
  faltar, consulta `PRAGMA table_info(article_history)` e executa apenas
  `ALTER TABLE ... ADD COLUMN ... TEXT` para as 14 colunas ausentes; depois cria
  as seis tabelas e os índices 1.6.
- **Nenhum `DROP TABLE` ou `DROP COLUMN`.** Texto, notas, favoritos, progresso e
  capturas locais sobrevivem.

---

## 7. Fluxos de execução

### 7.1 Ingestão

1. `CodexApp` chama `repo.ensureIngested()`.
2. Se já existem normas, marca pronto; caso contrário, `ingestInternal()` com
   `Mutex` e transação única.
3. Para cada um dos 20 `.md`: `LawParser.parse()` → `INSERT OR REPLACE` em
   `norm`/`article`; texto normalizado entra em `article_fts`.
4. `history.json` → `article_history`, `validity_period`, `verification_log`.
5. `timeline.json` → `source_document`, `legal_event`, `event_target`,
   `publication`.
6. Registro em `sync_log` e emissão de `IngestState` progressivo.
7. `reingest()` não apaga artigos, versões, notas, favoritos nem progresso.

### 7.2 Pesquisa

`FtsQuery.build()` remove acentos/pontuação, converte `E/OU/NÃO` em operadores,
preserva `"frase exata"` e aplica prefixo `*`; consulta `article_fts` via MATCH.
Há também busca por número de artigo como fallback.

### 7.3 Comparação

- `LawVersions` fornece o histórico do dispositivo; `SenadoTimeline` fornece os
  eventos oficiais.
- `CompareScreen.mergeEvents()` funde eventos e versões por ID/chave, sem
  duplicar atos na mesma data.
- Filtros: período/ano, norma e operação.
- `Diff.kt` garante `anterior → posterior` (`chronologicalPair()`), usa Myers
  linear com sinalização de limite e não altera espaços, pontuação, quebras,
  numeração ou ordem.
- Ações: `VER REDAÇÃO ANTERIOR`, `VER REDAÇÃO POSTERIOR`, `VER DIFERENÇAS`.

---

## 8. Invariantes de integridade

1. Nenhuma redação, data ou cobertura é inventada.
2. Assinatura, publicação e vigência são campos distintos; `effectiveFrom` só
   é preenchido com dispositivo citado em `rationale`.
3. Revogação parcial (§/inciso/alínea/item) nunca vira revogação total.
4. Associação exige norma de destino + artigo + subdivisão + ato + contexto;
   número de artigo sozinho não basta.
5. Texto compilado vigente nunca é apresentado como redação intermediária.
6. Deduplicação não descarta operações diferentes no mesmo dispositivo/data.
7. Reingestão não destrói dados locais; `article_version` permanece separada.
8. Métricas são contagens reais dos assets, nunca estimativas.
9. Lacuna explícita (`EVENT_ONLY`, "redação não registrada") vale mais que
   informação jurídica incorreta.
10. IDs estáveis e UPSERT controlado tornam a ingestão idempotente.

---

## 9. Conjunto de dados entregue

### 9.1 Totais

| Métrica | Valor |
|---|---:|
| Normas | 20 |
| Artigos nos assets | 7.771 |
| Artigos com histórico | 2.114 |
| Eventos oficiais | 6.353 |
| IDs de evento únicos | 6.353 |
| Eventos sem publicação | 0 |
| Versões | 6.356 |
| Versões com texto | 3.704 |
| Versões `EVENT_ONLY` | 2.652 |
| Atos alteradores consultados | 733 |
| Documentos com redação localizados | 264 |
| Atos sem documento | 469 |
| Redações recuperadas | 668 |
| Associações ambíguas | 243 |
| Subdivisões sem correspondência | 564 |
| Revogações sem texto | 193 |
| Datas de vigência confirmadas | 1 |
| Erros de extração registrados | 40 |

### 9.2 Por norma

| Sigla | Arquivo | Artigos | Entradas | Eventos | Versões |
|---|---|---:|---:|---:|---:|
| CC | codigo-civil-lei-10406-2002.md | 2.082 | 182 | 394 | 463 |
| CDC | codigo-de-defesa-do-consumidor-lei-8078-1990.md | 130 | 25 | 157 | 149 |
| CF/88 | constituicao-1988.md | 285 | 162 | 722 | 679 |
| CLT | consolidacao-das-leis-do-trabalho-clt-del-5452-1943.md | 1.007 | 604 | 2.073 | 1.953 |
| CP | codigo-penal-del-2848-1940.md | 426 | 263 | 607 | 692 |
| CPC | codigo-de-processo-civil-lei-13105-2015.md | 1.074 | 38 | 70 | 77 |
| CPP | codigo-de-processo-penal-del-3689-1941.md | 846 | 177 | 441 | 380 |
| CTB | codigo-de-transito-brasileiro-lei-9503-1997.md | 390 | 172 | 559 | 613 |
| CTN | codigo-tributario-nacional-lei-5172-1966.md | 231 | 67 | 151 | 146 |
| ECA | estatuto-da-crianca-e-do-adolescente-lei-8069-1990.md | 329 | 152 | 334 | 384 |
| EPI | lei-10741-2003.md | 118 | 72 | 111 | 172 |
| LAI | lei-12527-2011.md | 49 | 3 | 9 | 6 |
| LD | lei-11343-2006.md | 100 | 32 | 81 | 84 |
| LEP | lei-7210-1984.md | 219 | 51 | 124 | 135 |
| LGPD | lei-13709-2018.md | 79 | 30 | 138 | 141 |
| LIA | lei-8429-1992.md | 35 | 30 | 167 | 151 |
| LINDB | del-4657-1942.md | 30 | 14 | 39 | 28 |
| LJE | lei-9099-1995.md | 99 | 14 | 20 | 26 |
| LMP | lei-11340-2006.md | 46 | 11 | 63 | 30 |
| NLL | lei-14133-2021.md | 196 | 15 | 93 | 47 |

"Entradas" = chaves em `history.json` por `normUid`; "Versões" = itens dentro
dessas entradas. Cobertura documental detalhada em
[RELATORIO_C_COBERTURA.md](RELATORIO_C_COBERTURA.md).

---

## 10. Testes, auditoria e verificação

| Verificação | Resultado |
|---|---|
| `python3 -m unittest discover -s tools/tests -p 'test_*.py' -v` | 22 testes, 0 falhas |
| `sh gradlew :app:testDebugUnitTest :app:assembleDebug --offline --rerun-tasks` | BUILD SUCCESSFUL; 43 testes Kotlin, 0 falhas |
| `python3 tools/audit_sqlite.py` | `integrity_check = ok`; `foreign_key_check = []`; migração sem `DROP`, texto e nota preservados |
| `sha256sum -c dist/CHECKSUMS-v1.6.txt` | 3 arquivos OK |
| URLs LAN | 5 respostas HTTP 200 |
| Verificador independente | **APPROVE** após correção do Relatório C |

Relatórios: [A](RELATORIO_A_CORRECOES.md), [B](RELATORIO_B_BANCO.md),
[C](RELATORIO_C_COBERTURA.md), [D](RELATORIO_D_VALIDACAO.md) e
[E](RELATORIO_E_ENTREGA.md).

---

## 11. Comandos de reprodução

```sh
# 1. Gerar a linha do tempo oficial
python3 tools/fetch_senado_timeline.py

# 2. Gerar o histórico documental e o relatório de geração
CJ_FETCH_TIMEOUT=8 python3 tools/fetch_redacoes.py

# 3. Testes
python3 -m unittest discover -s tools/tests -p 'test_*.py' -v
sh gradlew :app:testDebugUnitTest :app:assembleDebug --offline --rerun-tasks

# 4. Auditoria real do banco
python3 tools/audit_sqlite.py

# 5. Conferir entrega
cd dist && sha256sum -c CHECKSUMS-v1.6.txt
```

---

## 12. Limitações conhecidas

- Planalto apresentou time-out na geração final; 469 atos ficaram sem documento
  localizado e não receberam redação inferida.
- Normas.leg.br e Planalto foram as fontes de redação; Senado/DOU forneceram
  eventos e publicação. Câmara e LexML não forneceram redação nesta execução.
- A Lei Maria da Penha usa a compilação oficial da Normas.leg.br porque o
  arquivo do LawCodex/br continha HTML UTF-16 corrompido; a substituição está
  declarada no frontmatter.
- A linha do tempo reflete o que o Senado registrava na data de geração do
  asset; atos sobre dispositivos revogados podem não ter artigo correspondente
  na base compilada.
- O APK é assinado em modo debug para distribuição por LAN.
- Nenhuma súmula ou jurisprudência está incluída; o app não as inventa.
