package com.example.asu.chat

import android.content.Context
import android.util.AtomicFile
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.asu.chat.FileGoal.Kind
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Callable

/**
 * Recovery references only. The Termux journal, D and E1 remain authoritative for the
 * process, its attestation and its projection respectively. No content, script or grant.
 *
 * Keep this auxiliary index inside the same Room transaction and database. Registering a
 * new Room entity would require v19, which the installed v18 rollback binary refuses to
 * open. Neither its schema identity nor any table it reads changes. All callers hold
 * effect.lock, including while importing the former one-entry cursor.
 */
internal class FileHistory(private val database: AppDatabase) {
    companion object {
        private const val TTL = 86_400_000L
        private val digest = Regex("[a-f0-9]{64}")
        private val list = Regex("""(?i)(?:tolong )?(?:(?:lihat|tampilkan) )?(?:daftar|riwayat) (?:bukti|efek|hasil)(?: berkas)? termux[?]?""")
        private val lookup = Regex("""(?i)(?:tolong )?(lihat|tampilkan|cek|periksa|pastikan|cabut|lupakan)(?: ulang| lagi)? (?:hasil|efek|bukti)(?: berkas| perubahan| pekerjaan)? termux (?:untuk )?(#[a-f0-9]{12}|~/asu-[a-z0-9_-]{1,48}[.]txt)[?]?""")

        fun parse(s: String): FileGoal? {
            if (s.length > 180) return null
            if (list.matches(s)) return FileGoal(Kind.LIST)
            val (verb, ref) = lookup.matchEntire(s)?.destructured ?: return null
            val kind = when (verb.lowercase()) {
                "lihat", "tampilkan" -> Kind.STATUS
                "cabut", "lupakan" -> Kind.REVOKE
                else -> Kind.RECHECK
            }
            return FileGoal(kind, reference = if (ref.startsWith('#')) ref.lowercase() else ref)
        }

        fun tag(row: JSONObject) = "#" + row.getString("id").replace("-", "").take(12)
        fun summary(row: JSONObject) = "${tag(row)} · ${row.getString("kind")} · ${row.getString("path")} · ${row.getString("status")}"

        private fun validate(row: JSONObject) {
            require(row.getLong("time") > 0L)
            val id = row.getString("id")
            require(UUID.fromString(id).toString() == id)
            require(row.getString("scope").matches(digest) && row.getString("provider").matches(digest))
            val kind = Kind.valueOf(row.getString("kind"))
            require(kind in setOf(Kind.CREATE, Kind.UPDATE, Kind.COPY, Kind.DELETE))
            val path = row.getString("path")
            val source = row.getString("source")
            FileGoal.probe(path) // Enforce the same exact path policy as a live observation.
            if (kind == Kind.COPY) {
                require(source != path)
                FileGoal.probe(source)
            } else require(source.isEmpty())
            val expected = row.getString("expected")
            require(if (kind == Kind.DELETE) expected == FileGoal.ABSENT else expected.matches(digest))
            val effect = if (kind == Kind.DELETE) "ketiadaan" else "SHA-256"
            require(row.getString("status") in setOf("belum terverifikasi", "D terverifikasi · $effect dua kali"))
        }
    }

    data class Snapshot(val latest: JSONObject?, val records: List<JSONObject>) {
        fun matches(reference: String): List<JSONObject> = when {
            reference.isBlank() -> listOfNotNull(latest)
            reference.startsWith('#') -> records.filter { tag(it) == reference }
            else -> records.filter { it.getString("path") == reference }
        }
    }

    private fun <T> transaction(block: (SupportSQLiteDatabase) -> T): T =
        database.runInTransaction(Callable { block(database.openHelper.writableDatabase) })

    private fun insert(db: SupportSQLiteDatabase, row: JSONObject, importing: Boolean) {
        // Typed, allowlisted fields only, even for legacy JSON. Never overwrite a
        // tombstone if a crash happened between the import commit and cursor deletion.
        val conflict = if (importing) "OR IGNORE" else ""
        db.execSQL("""INSERT $conflict INTO file_effect_refs
            (scope,operation,created,kind,path,source,expected,provider,status)
            VALUES (?,?,?,?,?,?,?,?,?)""", arrayOf(row.getString("scope"), row.getString("id"), row.getLong("time"),
            row.getString("kind"), row.getString("path"), row.getString("source"), row.getString("expected"),
            row.getString("provider"), row.getString("status")))
        db.execSQL("DELETE FROM file_effect_refs WHERE seq IN (SELECT seq FROM file_effect_refs ORDER BY seq DESC LIMIT -1 OFFSET 64)")
    }

    fun open(ctx: Context, scope: String, now: Long = System.currentTimeMillis()): Snapshot {
        val legacy = AtomicFile(File(ctx.noBackupFilesDir, "file-effect.json"))
        val (snapshot, imported) = transaction { db ->
            val old = runCatching { JSONObject(legacy.readFully().decodeToString()).also(::validate) }.getOrNull()
            db.execSQL("""CREATE TABLE IF NOT EXISTS file_effect_refs(
                seq INTEGER PRIMARY KEY, scope TEXT NOT NULL, operation TEXT UNIQUE NOT NULL,
                created INTEGER NOT NULL, kind TEXT, path TEXT, source TEXT, expected TEXT,
                provider TEXT, status TEXT)""")
            db.execSQL("CREATE INDEX IF NOT EXISTS file_effect_scope ON file_effect_refs(scope, seq)")
            db.execSQL("DELETE FROM file_effect_refs WHERE created < ?", arrayOf(now - TTL))
            if (old != null && old.getLong("time") in (now - TTL)..now) insert(db, old, true)
            val rows = mutableListOf<JSONObject?>()
            db.query("""SELECT operation,created,kind,path,source,expected,provider,status
                FROM file_effect_refs WHERE scope=? ORDER BY seq DESC""", arrayOf(scope)).use { cursor ->
                while (cursor.moveToNext()) {
                    // A revoked or unreadable newest row must never silently retarget "terakhir".
                    val row = if (cursor.isNull(2) || cursor.getLong(1) > now) null else runCatching {
                        JSONObject().put("scope", scope).put("id", cursor.getString(0)).put("time", cursor.getLong(1))
                            .put("kind", cursor.getString(2)).put("path", cursor.getString(3)).put("source", cursor.getString(4))
                            .put("expected", cursor.getString(5)).put("provider", cursor.getString(6))
                            .put("status", cursor.getString(7)).also(::validate)
                    }.getOrNull()
                    rows.add(row)
                }
            }
            Snapshot(rows.firstOrNull(), rows.filterNotNull()) to (old != null && old.getLong("time") <= now)
        }
        if (imported) legacy.delete()
        return snapshot
    }

    /** Called only by the explicit delete-history actions, after session rotation.
     * Scope changes alone keep references isolated until they expire. */
    suspend fun clear(ctx: Context, owner: ChatHistoryScope?) = withContext(Dispatchers.IO) {
        val scope = owner?.let { FileGoal.digest("${it.profileId}/${it.sessionId}/${it.generation}") }
        transaction { db ->
            val legacy = AtomicFile(File(ctx.noBackupFilesDir, "file-effect.json"))
            if (scope == null || runCatching {
                    JSONObject(legacy.readFully().decodeToString()).optString("scope") == scope
                }.getOrDefault(false)) legacy.delete()
            val exists = db.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='file_effect_refs'")
                .use { it.moveToFirst() }
            if (exists) {
                if (scope == null) db.execSQL("DELETE FROM file_effect_refs")
                else db.execSQL("DELETE FROM file_effect_refs WHERE scope=?", arrayOf(scope))
            }
        }
    }

    fun begin(row: JSONObject, current: () -> Boolean = { true }) {
        validate(row)
        require(row.getString("status") == "belum terverifikasi")
        transaction { db ->
            check(current())
            insert(db, row, false)
        }
    }

    fun verify(row: JSONObject) {
        validate(row)
        change(row, "status = ? WHERE scope = ? AND operation = ? AND status = 'belum terverifikasi'",
            listOf(row.getString("status")))
    }

    fun forget(row: JSONObject) {
        change(row, """kind=NULL,path=NULL,source=NULL,expected=NULL,provider=NULL,status=NULL
            WHERE scope = ? AND operation = ? AND status IS NOT NULL""", emptyList())
    }

    private fun change(row: JSONObject, sql: String, args: List<String>) = transaction { db ->
        db.compileStatement("UPDATE file_effect_refs SET $sql").use { stmt ->
            (args + row.getString("scope") + row.getString("id")).forEachIndexed { i, value ->
                stmt.bindString(i + 1, value)
            }
            check(stmt.executeUpdateDelete() == 1)
        }
    }
}
