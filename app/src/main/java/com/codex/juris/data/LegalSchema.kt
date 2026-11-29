package com.codex.juris.data

/**
 * Esquema relacional v8 — base para a plataforma jurídica estruturada.
 *
 * Regras:
 *  - nenhuma tabela/coluna antiga é removida ou reescrita;
 *  - todas as criações são idempotentes (`IF NOT EXISTS`) e rodam em transação;
 *  - relacionamentos que precisam ser consultados e indexados saem de JSON
 *    e de listas separadas por vírgula e viram tabelas com chaves estrangeiras;
 *  - o índice de texto continua em FTS4/unicode61 (ver tools/bench_fts.py);
 *  - remissões e alterações versionadas carregam origem, método e validação.
 */
internal object LegalSchema {

    const val VERSION = 8

    val TABLES: Map<String, String> = linkedMapOf(
        "legal_norm" to """
            CREATE TABLE IF NOT EXISTS legal_norm(
                uid TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                short_name TEXT NOT NULL,
                kind TEXT NOT NULL,
                number TEXT NOT NULL DEFAULT '',
                year TEXT NOT NULL DEFAULT '',
                publication_date TEXT NOT NULL DEFAULT '',
                effective_date TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT '',
                ementa TEXT NOT NULL DEFAULT '',
                citation TEXT NOT NULL DEFAULT '',
                source_url TEXT NOT NULL DEFAULT '',
                retrieved TEXT NOT NULL DEFAULT '',
                file_name TEXT NOT NULL DEFAULT '',
                content_sha256 TEXT NOT NULL DEFAULT '',
                is_transitional INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_norm_identifier" to """
            CREATE TABLE IF NOT EXISTS legal_norm_identifier(
                id TEXT PRIMARY KEY,
                norm_uid TEXT NOT NULL REFERENCES legal_norm(uid) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                value TEXT NOT NULL,
                raw TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_division" to """
            CREATE TABLE IF NOT EXISTS legal_division(
                uid TEXT PRIMARY KEY,
                norm_uid TEXT NOT NULL REFERENCES legal_norm(uid) ON DELETE CASCADE,
                parent_uid TEXT REFERENCES legal_division(uid) ON DELETE SET NULL,
                kind TEXT NOT NULL,
                label TEXT NOT NULL,
                ord INTEGER NOT NULL DEFAULT 0,
                path TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_device" to """
            CREATE TABLE IF NOT EXISTS legal_device(
                uid TEXT PRIMARY KEY,
                norm_uid TEXT NOT NULL REFERENCES legal_norm(uid) ON DELETE CASCADE,
                division_uid TEXT REFERENCES legal_division(uid) ON DELETE SET NULL,
                parent_uid TEXT REFERENCES legal_device(uid) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                number TEXT NOT NULL DEFAULT '',
                label TEXT NOT NULL DEFAULT '',
                ord INTEGER NOT NULL DEFAULT 0,
                text TEXT NOT NULL,
                text_sha256 TEXT NOT NULL,
                effective_from TEXT NOT NULL DEFAULT '',
                effective_to TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_device_version" to """
            CREATE TABLE IF NOT EXISTS legal_device_version(
                id TEXT PRIMARY KEY,
                device_uid TEXT NOT NULL REFERENCES legal_device(uid) ON DELETE CASCADE,
                amendment_id TEXT REFERENCES legal_amendment(id) ON DELETE SET NULL,
                text TEXT NOT NULL,
                text_sha256 TEXT NOT NULL,
                operation TEXT NOT NULL DEFAULT '',
                effective_from TEXT NOT NULL DEFAULT '',
                effective_to TEXT NOT NULL DEFAULT '',
                recorded_at TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_amendment" to """
            CREATE TABLE IF NOT EXISTS legal_amendment(
                id TEXT PRIMARY KEY,
                altering_norm_uid TEXT REFERENCES legal_norm(uid) ON DELETE SET NULL,
                altered_norm_uid TEXT REFERENCES legal_norm(uid) ON DELETE SET NULL,
                operation TEXT NOT NULL,
                raw_note TEXT NOT NULL DEFAULT '',
                published_at TEXT NOT NULL DEFAULT '',
                event_date TEXT NOT NULL DEFAULT '',
                effective_from TEXT NOT NULL DEFAULT '',
                evidence_url TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL,
                content_sha256 TEXT NOT NULL,
                validated_at TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_amendment_target" to """
            CREATE TABLE IF NOT EXISTS legal_amendment_target(
                id TEXT PRIMARY KEY,
                amendment_id TEXT NOT NULL REFERENCES legal_amendment(id) ON DELETE CASCADE,
                device_uid TEXT REFERENCES legal_device(uid) ON DELETE SET NULL,
                target_key TEXT NOT NULL DEFAULT '',
                target_label TEXT NOT NULL DEFAULT '',
                previous_text TEXT NOT NULL DEFAULT '',
                new_text TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL,
                UNIQUE(amendment_id, device_uid, target_key)
            )
        """.trimIndent(),
        "legal_remission" to """
            CREATE TABLE IF NOT EXISTS legal_remission(
                id TEXT PRIMARY KEY,
                source_norm_uid TEXT NOT NULL REFERENCES legal_norm(uid) ON DELETE CASCADE,
                source_device_uid TEXT NOT NULL REFERENCES legal_device(uid) ON DELETE CASCADE,
                target_norm_uid TEXT REFERENCES legal_norm(uid) ON DELETE SET NULL,
                target_device_uid TEXT REFERENCES legal_device(uid) ON DELETE SET NULL,
                target_division_uid TEXT REFERENCES legal_division(uid) ON DELETE SET NULL,
                device_kind TEXT NOT NULL,
                qualifier TEXT NOT NULL DEFAULT '',
                raw_text TEXT NOT NULL,
                matched_text TEXT NOT NULL DEFAULT '',
                classification TEXT NOT NULL,
                status TEXT NOT NULL,
                confidence TEXT NOT NULL DEFAULT '',
                method TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT '',
                evidence_url TEXT NOT NULL DEFAULT '',
                asset_version TEXT NOT NULL DEFAULT '',
                content_sha256 TEXT NOT NULL,
                validated_at TEXT NOT NULL DEFAULT '',
                superseded_at TEXT,
                note TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_tag" to """
            CREATE TABLE IF NOT EXISTS legal_tag(
                id TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                value TEXT NOT NULL,
                criteria TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT '',
                UNIQUE(kind, value)
            )
        """.trimIndent(),
        "legal_device_tag" to """
            CREATE TABLE IF NOT EXISTS legal_device_tag(
                device_uid TEXT NOT NULL REFERENCES legal_device(uid) ON DELETE CASCADE,
                tag_id TEXT NOT NULL REFERENCES legal_tag(id) ON DELETE CASCADE,
                status TEXT NOT NULL DEFAULT 'PENDENTE',
                confidence TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT '',
                PRIMARY KEY(device_uid, tag_id)
            )
        """.trimIndent(),
        "legal_source" to """
            CREATE TABLE IF NOT EXISTS legal_source(
                id TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                title TEXT NOT NULL DEFAULT '',
                url TEXT NOT NULL DEFAULT '',
                retrieved_at TEXT NOT NULL DEFAULT '',
                content_sha256 TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent(),
        "legal_ingest_state" to """
            CREATE TABLE IF NOT EXISTS legal_ingest_state(
                asset_path TEXT PRIMARY KEY,
                sha256 TEXT NOT NULL,
                rows INTEGER NOT NULL DEFAULT 0,
                ingested_at TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'OK'
            )
        """.trimIndent(),
        "legal_fts" to """
            CREATE VIRTUAL TABLE IF NOT EXISTS legal_fts USING fts4(
                label,
                search_text,
                norm_uid,
                device_uid,
                tokenize=unicode61
            )
        """.trimIndent()
    )

    val INDEXES: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS idx_legal_norm_ident ON legal_norm_identifier(kind, value)",
        "CREATE INDEX IF NOT EXISTS idx_legal_norm_ident_norm ON legal_norm_identifier(norm_uid)",
        "CREATE INDEX IF NOT EXISTS idx_legal_division_norm ON legal_division(norm_uid, ord)",
        "CREATE INDEX IF NOT EXISTS idx_legal_device_norm ON legal_device(norm_uid, kind, ord)",
        "CREATE INDEX IF NOT EXISTS idx_legal_device_division ON legal_device(division_uid, ord)",
        "CREATE INDEX IF NOT EXISTS idx_legal_device_parent ON legal_device(parent_uid)",
        "CREATE INDEX IF NOT EXISTS idx_legal_version_device ON legal_device_version(device_uid, recorded_at)",
        "CREATE INDEX IF NOT EXISTS idx_legal_amendment_altering ON legal_amendment(altering_norm_uid, published_at)",
        "CREATE INDEX IF NOT EXISTS idx_legal_amendment_altered ON legal_amendment(altered_norm_uid)",
        "CREATE INDEX IF NOT EXISTS idx_legal_amendment_status ON legal_amendment(status)",
        "CREATE INDEX IF NOT EXISTS idx_legal_amend_target_device ON legal_amendment_target(device_uid)",
        "CREATE INDEX IF NOT EXISTS idx_legal_amend_target_key ON legal_amendment_target(target_key)",
        "CREATE INDEX IF NOT EXISTS idx_legal_remission_source ON legal_remission(source_norm_uid, source_device_uid)",
        "CREATE INDEX IF NOT EXISTS idx_legal_remission_target ON legal_remission(target_norm_uid, target_device_uid)",
        "CREATE INDEX IF NOT EXISTS idx_legal_remission_status ON legal_remission(status)",
        "CREATE INDEX IF NOT EXISTS idx_legal_remission_hash ON legal_remission(content_sha256)",
        "CREATE INDEX IF NOT EXISTS idx_legal_device_tag_tag ON legal_device_tag(tag_id)"
    )

    val STATEMENTS: List<String> get() = TABLES.values + INDEXES

    val STATUS_CONFIRMADA = "CONFIRMADA"
    val STATUS_PENDENTE = "PENDENTE"
    val STATUS_NAO_RESOLVIDA = "NAO_RESOLVIDA"
    val STATUS_SUPERSEDED = "SUPERSEDED"
}
