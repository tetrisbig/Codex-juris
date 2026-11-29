package com.codex.juris.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

/**
 * Descrição pura (sem Android) do esquema adicionado na versão 3.
 * Exposta como `internal` para que os testes possam validar o SQL e a migração
 * sem precisar de um runtime Android/SQLite.
 */
internal object HistorySchema {

    const val DB_VERSION = LegalSchema.VERSION

    /** Colunas já presentes no esquema v2. */
    val ARTICLE_HISTORY_BASE_COLUMNS: List<String> = listOf(
        "article_uid", "sequence", "kind", "text", "effective_from", "effective_to",
        "norm_causa", "note", "source", "confidence", "published_at"
    )

    /** Colunas acrescentadas em v3/v4 — todas nullable para preservar dados antigos. */
    val ARTICLE_HISTORY_ADDED_COLUMNS: List<String> = listOf(
        "event_id", "event_date", "signed_at", "operation", "target_key", "target_label",
        "recovery_status", "verification", "evidence_url", "previous_text", "next_text",
        "rationale", "effects_from", "effects_to", "effective_basis"
    )

    val ARTICLE_HISTORY_COLUMNS: List<String>
        get() = ARTICLE_HISTORY_BASE_COLUMNS + ARTICLE_HISTORY_ADDED_COLUMNS

    /** Diferença tolerante a caixa, usada antes de cada ALTER TABLE. */
    fun missingColumns(
        existing: Collection<String>,
        desejadas: List<String> = ARTICLE_HISTORY_ADDED_COLUMNS,
    ): List<String> {
        val normalized = existing.map { it.lowercase(Locale.ROOT) }.toSet()
        return desejadas.filterNot {
            normalized.contains(it.lowercase(Locale.ROOT))
        }
    }

    fun alterStatements(existing: Collection<String>): List<String> =
        missingColumns(existing).map { "ALTER TABLE article_history ADD COLUMN $it TEXT" }

    /** C-09: colunas acrescentadas aos alvos de proposição, somente ADD COLUMN. */
    val PROPOSITION_TARGET_ADDED_COLUMNS: List<String> = listOf(
        "review_status", "reviewed_by", "reviewed_at", "evidence_url", "review_note",
        "target_key",
    )

    const val REVIEW_STATUS_PENDENTE = "PENDENTE"

    fun missingPropositionTargetColumns(existing: Collection<String>): List<String> =
        missingColumns(existing, PROPOSITION_TARGET_ADDED_COLUMNS)

    /** Linhas antigas passam a ter `PENDENTE`; nenhuma é apagada ou renomeada. */
    fun alterPropositionTargetStatements(existing: Collection<String>): List<String> =
        missingPropositionTargetColumns(existing).map { coluna ->
            if (coluna == "review_status") {
                "ALTER TABLE proposition_target ADD COLUMN $coluna TEXT NOT NULL DEFAULT '$REVIEW_STATUS_PENDENTE'"
            } else {
                "ALTER TABLE proposition_target ADD COLUMN $coluna TEXT"
            }
        }

    val CREATE_ARTICLE_HISTORY_BASE: String = """
        CREATE TABLE IF NOT EXISTS article_history(
            article_uid TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            kind TEXT NOT NULL,
            text TEXT NOT NULL,
            effective_from TEXT,
            effective_to TEXT,
            norm_causa TEXT,
            note TEXT,
            source TEXT,
            confidence TEXT,
            published_at TEXT,
            PRIMARY KEY(article_uid, sequence)
        )
    """.trimIndent()

    val CREATE_ARTICLE_HISTORY_V3: String = """
        CREATE TABLE IF NOT EXISTS article_history(
            article_uid TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            kind TEXT NOT NULL,
            text TEXT NOT NULL,
            effective_from TEXT,
            effective_to TEXT,
            norm_causa TEXT,
            note TEXT,
            source TEXT,
            confidence TEXT,
            published_at TEXT,
            event_id TEXT,
            event_date TEXT,
            signed_at TEXT,
            operation TEXT,
            target_key TEXT,
            target_label TEXT,
            recovery_status TEXT,
            verification TEXT,
            evidence_url TEXT,
            previous_text TEXT,
            next_text TEXT,
            rationale TEXT,
            effects_from TEXT,
            effects_to TEXT,
            PRIMARY KEY(article_uid, sequence)
        )
    """.trimIndent()

    /** Instalação nova v4: mesma tabela v3 + effective_basis (Fase D). */
    val CREATE_ARTICLE_HISTORY_V4: String = """
        CREATE TABLE IF NOT EXISTS article_history(
            article_uid TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            kind TEXT NOT NULL,
            text TEXT NOT NULL,
            effective_from TEXT,
            effective_to TEXT,
            norm_causa TEXT,
            note TEXT,
            source TEXT,
            confidence TEXT,
            published_at TEXT,
            event_id TEXT,
            event_date TEXT,
            signed_at TEXT,
            operation TEXT,
            target_key TEXT,
            target_label TEXT,
            recovery_status TEXT,
            verification TEXT,
            evidence_url TEXT,
            previous_text TEXT,
            next_text TEXT,
            rationale TEXT,
            effects_from TEXT,
            effects_to TEXT,
            effective_basis TEXT,
            PRIMARY KEY(article_uid, sequence)
        )
    """.trimIndent()

    /** Ordem importa: legal_event referencia source_document. */
    val V3_TABLES: Map<String, String> = linkedMapOf(
        "source_document" to """
            CREATE TABLE IF NOT EXISTS source_document(
                id TEXT PRIMARY KEY,
                name TEXT,
                url TEXT,
                kind TEXT
            )
        """.trimIndent(),
        "legal_event" to """
            CREATE TABLE IF NOT EXISTS legal_event(
                event_id TEXT PRIMARY KEY,
                norm_uid TEXT,
                target_key TEXT,
                target_label TEXT,
                operation TEXT,
                signed_at TEXT,
                published_at TEXT,
                effective_from TEXT,
                url TEXT,
                norm_causa TEXT,
                note TEXT,
                source_document_id TEXT REFERENCES source_document(id) ON DELETE SET NULL
            )
        """.trimIndent(),
        "event_target" to """
            CREATE TABLE IF NOT EXISTS event_target(
                id TEXT PRIMARY KEY,
                event_id TEXT NOT NULL REFERENCES legal_event(event_id) ON DELETE CASCADE,
                norm_uid TEXT,
                article_uid TEXT,
                target_key TEXT,
                target_label TEXT
            )
        """.trimIndent(),
        "publication" to """
            CREATE TABLE IF NOT EXISTS publication(
                id TEXT PRIMARY KEY,
                event_id TEXT NOT NULL REFERENCES legal_event(event_id) ON DELETE CASCADE,
                url TEXT,
                published_at TEXT,
                journal TEXT,
                page TEXT
            )
        """.trimIndent(),
        "validity_period" to """
            CREATE TABLE IF NOT EXISTS validity_period(
                id TEXT PRIMARY KEY,
                article_uid TEXT,
                version_seq INTEGER,
                effective_from TEXT,
                effective_to TEXT,
                effects_from TEXT,
                effects_to TEXT,
                basis TEXT
            )
        """.trimIndent(),
        "verification_log" to """
            CREATE TABLE IF NOT EXISTS verification_log(
                id TEXT PRIMARY KEY,
                article_uid TEXT,
                event_id TEXT REFERENCES legal_event(event_id) ON DELETE SET NULL,
                source_reliability TEXT,
                text_reliability TEXT,
                association_reliability TEXT,
                date_reliability TEXT,
                status TEXT,
                note TEXT
            )
        """.trimIndent()
    )

    val V3_INDEXES: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS idx_legal_event_norm ON legal_event(norm_uid, published_at)",
        "CREATE INDEX IF NOT EXISTS idx_legal_event_target ON legal_event(target_key)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_event_target_unique ON event_target(event_id, target_key, article_uid)",
        "CREATE INDEX IF NOT EXISTS idx_event_target_article ON event_target(article_uid)",
        "CREATE INDEX IF NOT EXISTS idx_publication_event ON publication(event_id)",
        "CREATE INDEX IF NOT EXISTS idx_validity_article ON validity_period(article_uid, version_seq)",
        "CREATE INDEX IF NOT EXISTS idx_verification_article ON verification_log(article_uid, event_id)"
    )

    val V3_STATEMENTS: List<String>
        get() = V3_TABLES.values + V3_INDEXES

    /**
     * Fase E: proposições em curso. Tabelas novas e índices idempotentes —
     * nenhuma coluna antiga é alterada e nenhuma tabela é removida.
     * `proposition_target.norm_uid` referencia a norma do catálogo; quando o
     * detector não tem certeza, nenhuma linha é gravada (E3).
     */
    val V5_TABLES: Map<String, String> = linkedMapOf(
        "proposition" to """
            CREATE TABLE IF NOT EXISTS proposition(
                id TEXT PRIMARY KEY,
                sigla TEXT NOT NULL,
                numero TEXT NOT NULL,
                ano TEXT NOT NULL,
                ementa TEXT,
                situacao TEXT,
                situacao_tramitacao TEXT NOT NULL,
                cod_situacao TEXT,
                data_situacao TEXT,
                data_atualizacao TEXT,
                url TEXT,
                checked_at TEXT NOT NULL,
                janela_desde TEXT,
                janela_ate TEXT,
                lacunas TEXT
            )
        """.trimIndent(),
        "proposition_source" to """
            CREATE TABLE IF NOT EXISTS proposition_source(
                id TEXT PRIMARY KEY,
                proposition_id TEXT NOT NULL REFERENCES proposition(id) ON DELETE CASCADE,
                casa TEXT NOT NULL,
                source_id TEXT NOT NULL,
                url TEXT,
                situacao TEXT
            )
        """.trimIndent(),
        "proposition_target" to """
            CREATE TABLE IF NOT EXISTS proposition_target(
                id TEXT PRIMARY KEY,
                proposition_id TEXT NOT NULL REFERENCES proposition(id) ON DELETE CASCADE,
                norm_uid TEXT NOT NULL REFERENCES norm(uid),
                article_numbers TEXT NOT NULL,
                method TEXT NOT NULL,
                evidence TEXT NOT NULL,
                confidence TEXT NOT NULL,
                detected_at TEXT NOT NULL,
                review_status TEXT NOT NULL DEFAULT 'PENDENTE',
                reviewed_by TEXT,
                reviewed_at TEXT,
                evidence_url TEXT,
                review_note TEXT,
                target_key TEXT
            )
        """.trimIndent(),
        "proposition_status_log" to """
            CREATE TABLE IF NOT EXISTS proposition_status_log(
                id TEXT PRIMARY KEY,
                proposition_id TEXT NOT NULL REFERENCES proposition(id) ON DELETE CASCADE,
                situacao TEXT NOT NULL,
                cod_situacao TEXT,
                data_situacao TEXT,
                detected_at TEXT NOT NULL
            )
        """.trimIndent()
    )

    val V5_INDEXES: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS idx_proposition_source_prop ON proposition_source(proposition_id)",
        "CREATE INDEX IF NOT EXISTS idx_proposition_target_prop ON proposition_target(proposition_id)",
        "CREATE INDEX IF NOT EXISTS idx_proposition_target_norm ON proposition_target(norm_uid)",
        "CREATE INDEX IF NOT EXISTS idx_proposition_status_prop ON proposition_status_log(proposition_id)"
    )

    val V5_STATEMENTS: List<String>
        get() = V5_TABLES.values + V5_INDEXES

    /**
     * Fase F1: capas processuais explícitas. Tabelas novas e índices
     * idempotentes; nenhuma coluna antiga é alterada e nada é removido.
     * `precedent` existe para upgrade futuro e permanece vazia: nenhuma tese
     * é inferida de metadado, ementa ou texto de terceiro nesta fase.
     */
    val V7_TABLES: Map<String, String> = linkedMapOf(
        "juris_ref" to """
            CREATE TABLE IF NOT EXISTS juris_ref(
                ref_id TEXT PRIMARY KEY,
                norm_uid TEXT NOT NULL REFERENCES norm(uid),
                article_uid TEXT NOT NULL,
                article_number TEXT NOT NULL,
                juris_ref TEXT NOT NULL,
                citation_text TEXT NOT NULL,
                badge TEXT NOT NULL CHECK(badge IN ('OFICIAL', 'CURADO')),
                source TEXT NOT NULL,
                process_number TEXT,
                tribunal TEXT NOT NULL,
                classe TEXT,
                orgao_julgador TEXT,
                relator TEXT,
                redator TEXT,
                assuntos TEXT,
                movimentos TEXT,
                evidence_url TEXT NOT NULL,
                portal_url TEXT,
                link_type TEXT NOT NULL,
                checked_at TEXT NOT NULL,
                snapshot_age_hours INTEGER,
                lacuna TEXT,
                review_status TEXT NOT NULL DEFAULT 'PENDENTE',
                target_key TEXT,
                reviewed_by TEXT,
                reviewed_at TEXT,
                review_note TEXT
            )
        """.trimIndent(),
        "juris_favorite" to """
            CREATE TABLE IF NOT EXISTS juris_favorite(
                ref_id TEXT NOT NULL REFERENCES juris_ref(ref_id) ON DELETE CASCADE,
                created_at TEXT NOT NULL,
                PRIMARY KEY(ref_id, created_at)
            )
        """.trimIndent(),
        "precedent" to """
            CREATE TABLE IF NOT EXISTS precedent(
                ref_id TEXT PRIMARY KEY,
                juris_ref_id TEXT NOT NULL REFERENCES juris_ref(ref_id) ON DELETE CASCADE,
                tese TEXT,
                evidence_url TEXT,
                status TEXT NOT NULL DEFAULT 'SEM_TESE'
            )
        """.trimIndent()
    )

    val V7_INDEXES: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS idx_juris_ref_norm ON juris_ref(norm_uid)",
        "CREATE INDEX IF NOT EXISTS idx_juris_ref_article ON juris_ref(article_uid)",
        "CREATE INDEX IF NOT EXISTS idx_juris_favorite_ref ON juris_favorite(ref_id)",
        "CREATE INDEX IF NOT EXISTS idx_precedent_juris_ref ON precedent(juris_ref_id)"
    )

    val V7_STATEMENTS: List<String>
        get() = V7_TABLES.values + V7_INDEXES
}

class LawDatabase(context: Context) :
    SQLiteOpenHelper(context, "codexjuris.db", null, HistorySchema.DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE norm(
                uid TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                short_name TEXT NOT NULL,
                type TEXT NOT NULL,
                date TEXT,
                status TEXT,
                ementa TEXT,
                source TEXT,
                citation TEXT,
                retrieved TEXT,
                file_name TEXT,
                article_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE article(
                uid TEXT PRIMARY KEY,
                norm_uid TEXT NOT NULL,
                label TEXT NOT NULL,
                number TEXT NOT NULL,
                ord INTEGER NOT NULL,
                division_path TEXT,
                text TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_article_norm ON article(norm_uid, ord)")
        db.execSQL("CREATE INDEX idx_article_number ON article(norm_uid, number)")

        db.execSQL(
            """
            CREATE VIRTUAL TABLE article_fts USING fts4(
                label,
                search_text,
                norm_uid,
                article_uid,
                tokenize=unicode61
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE note(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                article_uid TEXT NOT NULL,
                body TEXT NOT NULL,
                color TEXT NOT NULL DEFAULT 'bronze',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_note_article ON note(article_uid)")

        db.execSQL(
            """
            CREATE TABLE bookmark(
                article_uid TEXT PRIMARY KEY,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        // Instalação nova já nasce com todas as colunas 1.7 (inclusive Fase D).
        db.execSQL(HistorySchema.CREATE_ARTICLE_HISTORY_V4)
        db.execSQL("CREATE INDEX idx_article_history_uid ON article_history(article_uid)")

        db.execSQL(
            """
            CREATE TABLE reading_state(
                norm_uid TEXT PRIMARY KEY,
                article_uid TEXT,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        // Capturas de redação (article_version) continuam separadas do histórico legal.
        db.execSQL(
            """
            CREATE TABLE article_version(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                article_uid TEXT NOT NULL,
                text TEXT NOT NULL,
                hash TEXT NOT NULL,
                captured_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_version_article ON article_version(article_uid, id)")

        db.execSQL(
            """
            CREATE TABLE sync_log(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source TEXT,
                started_at INTEGER NOT NULL,
                finished_at INTEGER,
                norms INTEGER NOT NULL DEFAULT 0,
                articles INTEGER NOT NULL DEFAULT 0,
                ok INTEGER NOT NULL DEFAULT 0,
                message TEXT
            )
            """.trimIndent()
        )

        createV3Objects(db)
        createV5Objects(db)
        createV7Objects(db)
        createV8Objects(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.beginTransaction()
        try {
            if (oldVersion < 2) {
                db.execSQL(HistorySchema.CREATE_ARTICLE_HISTORY_BASE)
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_article_history_uid ON article_history(article_uid)")
            }
            if (oldVersion < 3) {
                // Também cobre instalações que ficaram apenas no esquema v1.
                db.execSQL(HistorySchema.CREATE_ARTICLE_HISTORY_BASE)
                addMissingArticleHistoryColumns(db)
                createV3Objects(db)
            }
            if (oldVersion < 4) {
                // Fase D: ADD COLUMN apenas; effective_basis nunca remove coluna antiga.
                addMissingArticleHistoryColumns(db)
            }
            if (oldVersion < 5) {
                // Fase E: apenas CREATE TABLE IF NOT EXISTS / CREATE INDEX IF NOT EXISTS.
                createV5Objects(db)
            }
            if (oldVersion < 6) {
                // C-09: ADD COLUMN apenas; linhas e colunas antigas preservadas.
                addMissingPropositionTargetColumns(db)
            }
            if (oldVersion < 7) {
                // F1: somente CREATE TABLE/INDEX IF NOT EXISTS.
                createV7Objects(db)
            }
            if (oldVersion < LegalSchema.VERSION) {
                // v8: tabelas relacionais novas. Nenhuma tabela antiga é
                // alterada; o preenchimento é feito pelo pipeline incremental.
                createV8Objects(db)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // FKs das novas tabelas só são aplicadas quando explicitamente habilitadas.
        // PRAGMA não pode ser alterado dentro de transação.
        if (!db.inTransaction()) db.setForeignKeyConstraintsEnabled(true)
    }

    private fun createV3Objects(db: SQLiteDatabase) {
        HistorySchema.V3_STATEMENTS.forEach { db.execSQL(it) }
    }

    private fun createV5Objects(db: SQLiteDatabase) {
        HistorySchema.V5_STATEMENTS.forEach { db.execSQL(it) }
    }

    private fun createV7Objects(db: SQLiteDatabase) {
        HistorySchema.V7_STATEMENTS.forEach { db.execSQL(it) }
    }

    private fun createV8Objects(db: SQLiteDatabase) {
        LegalSchema.STATEMENTS.forEach { db.execSQL(it) }
    }

    /** ALTER seguro: consulta PRAGMA table_info antes de mexer em cada coluna. */
    private fun colunasExistentes(db: SQLiteDatabase, tabela: String): Set<String> {
        val existing = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($tabela)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            if (nameIndex >= 0) {
                while (cursor.moveToNext()) existing += cursor.getString(nameIndex)
            }
        }
        return existing
    }

    private fun addMissingArticleHistoryColumns(db: SQLiteDatabase) {
        HistorySchema.alterStatements(colunasExistentes(db, "article_history"))
            .forEach { db.execSQL(it) }
    }

    private fun addMissingPropositionTargetColumns(db: SQLiteDatabase) {
        HistorySchema.alterPropositionTargetStatements(
            colunasExistentes(db, "proposition_target")
        ).forEach { db.execSQL(it) }
    }
}
