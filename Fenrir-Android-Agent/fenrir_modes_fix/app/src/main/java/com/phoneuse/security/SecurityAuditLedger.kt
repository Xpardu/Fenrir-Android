package com.phoneuse.security

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.phoneuse.chat.ChatDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** A deliberately redacted event. Never add message bodies, tool arguments, screen labels or notification text. */
internal data class SecurityAuditRecord(
    val id: Long,
    val at: Long,
    val action: String,
    val outcome: String,
    val packageName: String?,
    val thirdPartySeen: Boolean,
    val previousHash: String,
    val hash: String,
)

data class SecurityAuditVerification(
    val valid: Boolean,
    val entries: Int,
    val tamperedAt: Long? = null,
    val keyUnavailable: Boolean = false,
)

/** Deterministic, length-delimited HMAC encoding shared by Android storage and JVM tests. */
internal object SecurityAuditChain {
    const val GENESIS = "FENRIR-AUDIT-V1"

    private fun payload(record: SecurityAuditRecord): ByteArray = ByteArrayOutputStream().use { bytes ->
        DataOutputStream(bytes).use { out ->
            out.writeUTF("FENRIR-AUDIT-V1")
            out.writeLong(record.id)
            out.writeLong(record.at)
            out.writeUTF(record.action)
            out.writeUTF(record.outcome)
            out.writeUTF(record.packageName.orEmpty())
            out.writeBoolean(record.thirdPartySeen)
            out.writeUTF(record.previousHash)
        }
        bytes.toByteArray()
    }

    fun sign(key: ByteArray, record: SecurityAuditRecord): String =
        signWith(SecretKeySpec(key, "HmacSHA256"), payload(record))

    fun sign(key: SecretKey, record: SecurityAuditRecord): String = signWith(key, payload(record))

    fun signCheckpoint(key: SecretKey, id: Long, hash: String): String {
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeUTF("FENRIR-AUDIT-CHECKPOINT-V1")
                out.writeLong(id)
                out.writeUTF(hash)
            }
            buffer.toByteArray()
        }
        return signWith(key, bytes)
    }

    private fun signWith(key: SecretKey, data: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(data).joinToString("") { "%02x".format(it) }
    }

    /** Returns the first broken row id, or null when the entire chain is valid. */
    fun firstBroken(key: ByteArray, records: List<SecurityAuditRecord>): Long? =
        firstBroken(SecretKeySpec(key, "HmacSHA256"), records)

    fun firstBroken(key: SecretKey, records: List<SecurityAuditRecord>): Long? {
        var previous = GENESIS
        for (row in records) {
            if (row.previousHash != previous || sign(key, row) != row.hash) return row.id
            previous = row.hash
        }
        return null
    }

    /** The separately signed checkpoint must still be represented in the DB chain; this catches tail deletion. */
    fun checkpointMatches(records: List<SecurityAuditRecord>, checkpointId: Long, checkpointHash: String): Boolean {
        if (checkpointId < 0) return false
        val headId = records.lastOrNull()?.id ?: 0L
        if (checkpointId > headId) return false
        val hashAtCheckpoint = if (checkpointId == 0L) {
            GENESIS
        } else {
            records.firstOrNull { it.id == checkpointId }?.hash
        }
        return hashAtCheckpoint == checkpointHash
    }
}

/**
 * Redacted, HMAC-chained local audit trail. The HMAC key lives in Android Keystore. A separately stored signed
 * checkpoint anchors the latest database row, so ordinary edits, reordering and deletions are detectable while that
 * checkpoint remains current. This is tamper-evident, not an immutable remote ledger: a privileged attacker able to
 * roll back the database and checkpoint to an older matching snapshot, or clear app data and the Keystore key
 * together, is outside this local-only guarantee.
 */
class SecurityAuditLedger(context: Context) {
    private val app = context.applicationContext
    private val helper = ChatDb.get(app)
    private val checkpointPrefs: SharedPreferences =
        app.getSharedPreferences(CHECKPOINT_PREFS, Context.MODE_PRIVATE)

    suspend fun append(action: String, outcome: String, packageName: String?, thirdPartySeen: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            synchronized(AUDIT_LOCK) {
                appendBlocking(action, outcome, packageName, thirdPartySeen)
            }
        }

    suspend fun verify(): SecurityAuditVerification = withContext(Dispatchers.IO) {
        synchronized(AUDIT_LOCK) {
            val db = helper.readableDatabase
            val key = loadExistingKey()
            val rows = readRows(db)
            if (key == null) {
                return@synchronized if (rows.isEmpty() && !checkpointPrefs.contains(CHECKPOINT_INITIALIZED)) {
                    SecurityAuditVerification(true, 0)
                } else {
                    SecurityAuditVerification(false, rows.size, keyUnavailable = true)
                }
            }
            verifyAndRepairCheckpoint(key, rows)
        }
    }

    /** Explicit user data wipe: removes the rows, signed checkpoint and Keystore key to start a fresh ledger. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(AUDIT_LOCK) {
            helper.writableDatabase.delete("security_audit", null, null)
            check(checkpointPrefs.edit().clear().commit()) { "could not clear the audit checkpoint" }
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        }
        Unit
    }

    private fun appendBlocking(
        action: String,
        outcome: String,
        packageName: String?,
        thirdPartySeen: Boolean,
    ): Boolean {
        val db = helper.writableDatabase
        val key = keyForExistingOrEmpty(db) ?: return false
        val before = readRows(db)
        if (!verifyAndRepairCheckpoint(key, before).valid) return false

        val safeAction = action.takeIf { it.matches(ACTION_PATTERN) } ?: "unknown"
        val safeOutcome = outcome.takeIf { it in OUTCOMES } ?: "unknown"
        val safePackage = packageName?.takeIf { it.length <= 255 && it.matches(PACKAGE_PATTERN) }
        db.beginTransaction()
        val inserted = try {
            val lastHash = db.rawQuery("SELECT hash FROM security_audit ORDER BY id DESC LIMIT 1", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else SecurityAuditChain.GENESIS
            }
            val at = System.currentTimeMillis()
            val values = ContentValues().apply {
                put("at", at)
                put("action", safeAction)
                put("outcome", safeOutcome)
                if (safePackage == null) putNull("package_name") else put("package_name", safePackage)
                put("third_party", if (thirdPartySeen) 1 else 0)
                put("previous_hash", lastHash)
                put("hash", "")
            }
            val id = db.insertOrThrow("security_audit", null, values)
            val unsigned = SecurityAuditRecord(
                id, at, safeAction, safeOutcome, safePackage, thirdPartySeen, lastHash, "",
            )
            val hash = SecurityAuditChain.sign(key, unsigned)
            db.update("security_audit", ContentValues().apply { put("hash", hash) }, "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
            id to hash
        } finally {
            db.endTransaction()
        }

        // A crash between committing the row and saving this checkpoint is recoverable: verify() can advance an
        // older valid checkpoint to the signed database head. A checkpoint ahead of the database is rejected.
        return writeCheckpoint(key, inserted.first, inserted.second)
    }

    private fun verifyAndRepairCheckpoint(
        key: SecretKey,
        rows: List<SecurityAuditRecord>,
    ): SecurityAuditVerification {
        if (rows.isNotEmpty()) {
            SecurityAuditChain.firstBroken(key, rows)?.let {
                return SecurityAuditVerification(false, rows.size, tamperedAt = it)
            }
        }
        val checkpoint = readCheckpoint(key)
            ?: return SecurityAuditVerification(false, rows.size, keyUnavailable = true)
        val head = rows.lastOrNull()
        val headId = head?.id ?: 0L
        val headHash = head?.hash ?: SecurityAuditChain.GENESIS

        if (!SecurityAuditChain.checkpointMatches(rows, checkpoint.id, checkpoint.hash)) {
            return SecurityAuditVerification(false, rows.size, tamperedAt = checkpoint.id)
        }
        if (checkpoint.id < headId && !writeCheckpoint(key, headId, headHash)) {
            return SecurityAuditVerification(false, rows.size, keyUnavailable = true)
        }
        return SecurityAuditVerification(true, rows.size)
    }

    private fun readRows(db: SQLiteDatabase): List<SecurityAuditRecord> = db.rawQuery(
        "SELECT id, at, action, outcome, package_name, third_party, previous_hash, hash " +
            "FROM security_audit ORDER BY id ASC", null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                SecurityAuditRecord(
                    c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
                    c.getString(4), c.getInt(5) != 0, c.getString(6), c.getString(7),
                ),
            )
        }
    }

    /** A missing key is not recreated over existing rows or an existing checkpoint. */
    private fun keyForExistingOrEmpty(db: SQLiteDatabase): SecretKey? {
        loadExistingKey()?.let { return it }
        if (checkpointPrefs.contains(CHECKPOINT_INITIALIZED)) return null
        val hasRows = db.rawQuery("SELECT 1 FROM security_audit LIMIT 1", null).use { it.moveToFirst() }
        if (hasRows) return null
        val store = runCatching { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }.getOrNull()
            ?: return null
        if (store.containsAlias(KEY_ALIAS)) return null // alias exists but was not readable: fail closed
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            ).setDigests(KeyProperties.DIGEST_SHA256).build(),
        )
        val key = generator.generateKey()
        if (!writeCheckpoint(key, 0L, SecurityAuditChain.GENESIS)) {
            runCatching { store.deleteEntry(KEY_ALIAS) }
            return null
        }
        return key
    }

    private fun loadExistingKey(): SecretKey? = runCatching {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!store.containsAlias(KEY_ALIAS)) null else store.getKey(KEY_ALIAS, null) as? SecretKey
    }.getOrNull()

    private data class Checkpoint(val id: Long, val hash: String)

    private fun readCheckpoint(key: SecretKey): Checkpoint? {
        if (!checkpointPrefs.getBoolean(CHECKPOINT_INITIALIZED, false)) return null
        val id = checkpointPrefs.getLong(CHECKPOINT_ID, -1L)
        val hash = checkpointPrefs.getString(CHECKPOINT_HASH, null) ?: return null
        val signature = checkpointPrefs.getString(CHECKPOINT_SIGNATURE, null) ?: return null
        if (id < 0 || !hash.matches(HASH_PATTERN)) return null
        if (SecurityAuditChain.signCheckpoint(key, id, hash) != signature) return null
        return Checkpoint(id, hash)
    }

    private fun writeCheckpoint(key: SecretKey, id: Long, hash: String): Boolean = runCatching {
        checkpointPrefs.edit()
            .putBoolean(CHECKPOINT_INITIALIZED, true)
            .putLong(CHECKPOINT_ID, id)
            .putString(CHECKPOINT_HASH, hash)
            .putString(CHECKPOINT_SIGNATURE, SecurityAuditChain.signCheckpoint(key, id, hash))
            .commit()
    }.getOrDefault(false)

    companion object {
        private val AUDIT_LOCK = Any()
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "fenrir.security.audit.hmac.v1"
        private const val CHECKPOINT_PREFS = "fenrir_security_audit_checkpoint"
        private const val CHECKPOINT_INITIALIZED = "initialized"
        private const val CHECKPOINT_ID = "last_id"
        private const val CHECKPOINT_HASH = "last_hash"
        private const val CHECKPOINT_SIGNATURE = "signature"
        private val ACTION_PATTERN = Regex("[a-z][a-z0-9_]{0,63}")
        private val PACKAGE_PATTERN = Regex("[A-Za-z0-9._]+")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
        private val OUTCOMES = setOf(
            "returned", "dispatched_unverified", "declined", "failed", "permission", "stopped", "unknown",
        )
    }
}
