package com.cbdesigns.homecloud

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest
import java.util.Base64

internal interface HashRows {
    fun read(key: String): Pair<Long, String>?
    fun save(key: String, time: Long, hash: String)
}

internal class CheckDatabase(context: Context) :
    SQLiteOpenHelper(context, "verification.db", null, 1), HashRows {
    init { setWriteAheadLoggingEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE hashes (key TEXT PRIMARY KEY, checked INTEGER, digest TEXT)")
        db.execSQL("CREATE INDEX by_time ON hashes(checked)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    override fun read(key: String) = readableDatabase.rawQuery(
        "SELECT checked,digest FROM hashes WHERE key=?", arrayOf(key)).use {
        if (it.moveToFirst()) it.getLong(0) to it.getString(1) else null
    }
    override fun save(key: String, time: Long, hash: String) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO hashes VALUES(?,?,?)", arrayOf<Any>(key, time, hash))
    }
    fun prune() {
        writableDatabase.execSQL("DELETE FROM hashes WHERE checked < ?", arrayOf(System.currentTimeMillis() - HASH_AGE))
        writableDatabase.execSQL("DELETE FROM hashes WHERE key IN (SELECT key FROM hashes ORDER BY checked DESC LIMIT -1 OFFSET 25000)")
    }
}

private const val HASH_AGE = 24L * 60 * 60 * 1000

internal class CheckMemo(private val rows: HashRows, private val scope: String,
    private val clock: () -> Long = System::currentTimeMillis) {
    var phoneHits = 0
    var serverHits = 0
    private fun key(file: Source): String {
        val source = listOf(scope, file.uri, file.name, file.modified, file.size, file.mime).joinToString("\u0000")
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(source.toByteArray()))
    }
    fun lookup(file: Source): String? {
        if (file.modified <= 0) return null
        val entry = try { rows.read(key(file)) } catch (_: android.database.sqlite.SQLiteException) { null }
            ?: return null
        if (clock() - entry.first !in 0 until HASH_AGE || entry.second.length != 64) return null
        phoneHits++
        return entry.second
    }
    fun save(file: Source, hash: String) {
        if (file.modified > 0) try { rows.save(key(file), clock(), hash) }
        catch (_: android.database.sqlite.SQLiteException) { /* Optional acceleration only. */ }
    }
}

internal fun CloudApp.checkMemo(rule: Rule): CheckMemo {
    try { checksDb.prune() } catch (_: android.database.sqlite.SQLiteException) { }
    return CheckMemo(checksDb, rule.id + ":" + android.os.Build.VERSION.SDK_INT + ":" + hasMediaLocation())
}
