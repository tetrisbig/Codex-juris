# Relatório B — Auditoria real do banco (SQLite)

Auditoria executada com `sqlite3` em memória, usando **o SQL extraído de
`app/src/main/java/com/codex/juris/data/LawDatabase.kt`** (não uma descrição
manual do esquema). Os dados de `timeline.json`, `history.json` e dos 20 assets
foram carregados nas tabelas antes das verificações.

## Esquema e índices

- Tabelas criadas: `norm`, `article`, `article_fts`, `article_version`, `note`,
  `bookmark`, `reading_state`, `sync_log`, `article_history`, `source_document`,
  `legal_event`, `event_target`, `publication`, `validity_period`,
  `verification_log`.
- Índices criados: **18**, inclusive o índice único de `event_target`.
- `PRAGMA integrity_check`: **ok**.
- `PRAGMA foreign_key_check`: **nenhuma violação**.
- Nenhuma instrução `DROP` no arquivo de esquema.

## Contagens carregadas

| Tabela | Linhas |
|---|---:|
| `norm` | 20 |
| `article` | 7.771 |
| `article_history` | 6.356 |
| `legal_event` | 6.353 |
| `event_target` | 6.353 |
| `publication` | 6.353 |
| `source_document` | 779 |
| `validity_period` | 1 |
| `verification_log` | 6.356 |

`validity_period` tem apenas 1 linha porque `effectiveFrom`/`effectsFrom` só
foram preenchidos com evidência citada (CC art. 3º). Isso é intencional:
assinatura e publicação não são vigência.

## Integridade referencial e duplicatas

| Verificação | Resultado |
|---|---:|
| Eventos sem publicação | 0 |
| Versões sem texto (`EVENT_ONLY`) | 2.652 |
| Versões com vigência confirmada | 1 |
| Alvos de evento órfãos | 0 |
| Versões apontando para evento inexistente | 0 |
| Artigos com sequência descontígua | 0 |
| Versões duplicadas (`article_uid`, `sequence`) | 0 |
| Eventos duplicados (`event_id`) | 0 |

## Migração v1 → v3 e preservação local

- Tabela antiga criada com as 11 colunas do esquema v2, com texto, nota e origem.
- As 14 colunas 1.6 foram acrescentadas com `ALTER TABLE ... ADD COLUMN ... TEXT`.
- Texto antigo preservado: **sim**.
- Nota do usuário preservada: **sim**.
- Favorito e progresso de leitura preservados após reingestão e remoção de
  artigo do manifesto: **sim** (teste `test_reingestao_idempotente_e_preservacao_de_dados_locais`).
- Capturas locais (`article_version`) continuam separadas do histórico legal:
  **sim** (teste `test_article_version_fica_separado_do_historico_legal`).

## Comando de auditoria

```sh
python3 tools/audit_sqlite.py
```

A lógica também está coberta por `tools/tests/test_v16_database.py`
(6 testes Python).
