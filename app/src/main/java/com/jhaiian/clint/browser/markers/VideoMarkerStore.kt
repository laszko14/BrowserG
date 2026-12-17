package com.jhaiian.clint.browser.markers

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jhaiian.clint.profiles.ProfileDatabase
import com.jhaiian.clint.profiles.ProfileRepository
import com.jhaiian.clint.profiles.WebProfiles
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

internal interface VideoMarkerStore {
    fun marked(profile: String, keys: Set<String>): Set<String>
    /** Zaznaczone klucze razem z kolorem poświaty (numer slotu [MarkerPalette]). */
    fun markedColors(profile: String, keys: Set<String>): Map<String, Int>
    fun setDesiredState(profile: String, key: String, marked: Boolean, color: Int = 0, url: String = "", title: String = "")
    fun clear(profile: String)
}

internal enum class MarkerMutationResult { COMMITTED, STATE_CONFIRMED, UNCONFIRMED }

internal class FixtureVideoMarkerStore : VideoMarkerStore {
    private val marked = mutableSetOf<Pair<String, String>>()
    private val colors = mutableMapOf<Pair<String, String>, Int>()

    override fun marked(profile: String, keys: Set<String>): Set<String> =
        keys.filterTo(mutableSetOf()) { (profile to it) in marked }

    override fun markedColors(profile: String, keys: Set<String>): Map<String, Int> =
        marked(profile, keys).associateWith { colors[profile to it] ?: 0 }

    override fun setDesiredState(profile: String, key: String, marked: Boolean, color: Int, url: String, title: String) {
        if (marked) {
            this.marked.add(profile to key)
            colors[profile to key] = color
        } else {
            this.marked.remove(profile to key)
            colors.remove(profile to key)
        }
    }

    override fun clear(profile: String) {
        marked.removeAll { it.first == profile }
    }
}

internal class SqliteVideoMarkerStore(private val context: Context) : VideoMarkerStore {
    private val helper get() = ProfileRepository.database(context)

    override fun marked(profile: String, keys: Set<String>): Set<String> {
        if (keys.isEmpty()) return emptySet()
        val params = arrayOf(profile, *keys.toTypedArray())
        val placeholders = keys.joinToString(",") { "?" }
        return helper.readableDatabase.query(ProfileDatabase.MARKERS_TABLE, arrayOf("material_key"),
            "profile_id = ? AND material_key IN ($placeholders)", params, null, null, null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }

    override fun markedColors(profile: String, keys: Set<String>): Map<String, Int> {
        if (keys.isEmpty()) return emptyMap()
        val params = arrayOf(profile, *keys.toTypedArray())
        val placeholders = keys.joinToString(",") { "?" }
        return helper.readableDatabase.query(ProfileDatabase.MARKERS_TABLE,
            arrayOf("material_key", ProfileDatabase.COL_MARKER_COLOR),
            "profile_id = ? AND material_key IN ($placeholders)", params, null, null, null).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getInt(1)) }
        }
    }

    override fun setDesiredState(profile: String, key: String, marked: Boolean, color: Int, url: String, title: String) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (profile != WebProfiles.DEFAULT_ID) {
                val exists = db.query(ProfileDatabase.TABLE, arrayOf(ProfileDatabase.COL_ID),
                    "${ProfileDatabase.COL_ID} = ?", arrayOf(profile), null, null, null).use { it.moveToFirst() }
                check(exists) { "Marker profile is unavailable" }
            }
            if (marked) {
                val table = ProfileDatabase.MARKERS_TABLE
                // This insert preserves the original timestamp and propagates DB errors.
                db.execSQL(
                    "INSERT INTO $table (profile_id, material_key, marked_at, ${ProfileDatabase.COL_MARKER_COLOR}, ${ProfileDatabase.COL_MARKER_URL}, ${ProfileDatabase.COL_MARKER_TITLE}) " +
                        "SELECT ?, ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM $table WHERE profile_id = ? AND material_key = ?)",
                    arrayOf<Any>(profile, key, System.currentTimeMillis(), color, url, title, profile, key)
                )
                // Adres uzupełniamy tylko, gdy jest znany (stare znaczniki mają pusty); zmiana koloru go nie kasuje.
                db.execSQL(
                    "UPDATE $table SET ${ProfileDatabase.COL_MARKER_COLOR} = ?, " +
                        "${ProfileDatabase.COL_MARKER_URL} = CASE WHEN ? <> '' THEN ? ELSE ${ProfileDatabase.COL_MARKER_URL} END, " +
                        "${ProfileDatabase.COL_MARKER_TITLE} = CASE WHEN ? <> '' THEN ? ELSE ${ProfileDatabase.COL_MARKER_TITLE} END " +
                        "WHERE profile_id = ? AND material_key = ?",
                    arrayOf<Any>(color, url, url, title, title, profile, key)
                )
            } else {
                db.delete(ProfileDatabase.MARKERS_TABLE, "profile_id = ? AND material_key = ?", arrayOf(profile, key))
                db.delete(ProfileDatabase.TAG_LINKS_TABLE, "profile_id = ? AND material_key = ?", arrayOf(profile, key))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun clear(profile: String) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete(ProfileDatabase.MARKERS_TABLE, "profile_id = ?", arrayOf(profile))
            db.delete(ProfileDatabase.TAG_LINKS_TABLE, "profile_id = ?", arrayOf(profile))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

internal class MarkerWipeGate {
    data class Ticket(val profile: String, val generation: Long)
    private data class State(val generation: Long, val open: Boolean)
    private val states = mutableMapOf<String, State>()

    @Synchronized
    fun begin(profile: String): Ticket {
        val generation = (states[profile]?.generation ?: 0L) + 1
        states[profile] = State(generation, open = false)
        return Ticket(profile, generation)
    }

    @Synchronized
    fun finish(ticket: Ticket, cleared: Boolean) {
        if (cleared && states[ticket.profile]?.generation == ticket.generation) {
            states[ticket.profile] = State(ticket.generation, open = true)
        }
    }

    @Synchronized
    fun access(profile: String): Ticket? {
        val state = states[profile]
        return if (state?.open == false) null else Ticket(profile, state?.generation ?: 0L)
    }

    @Synchronized
    fun allows(ticket: Ticket): Boolean = access(ticket.profile) == ticket
}

internal object VideoMarkerStorage {
    const val PREF_ENABLED = "video_thumbnail_markers_enabled"
    private val executor = Executors.newSingleThreadExecutor()
    private val readSlots = Semaphore(64)
    private val main = Handler(Looper.getMainLooper())
    private val wipeGate = MarkerWipeGate()
    private val observers = mutableSetOf<(String?, Long?) -> Unit>()
    data class Access(val profile: String, val durableTicket: MarkerWipeGate.Ticket?)
    private var revision = 0L // Accessed only by the database worker.

    fun observe(observer: (String?, Long?) -> Unit) { observers.add(observer) }
    fun removeObserver(observer: (String?, Long?) -> Unit) { observers.remove(observer) }

    fun access(profile: String, store: VideoMarkerStore): Access? {
        if (store is FixtureVideoMarkerStore) return Access(profile, null)
        return wipeGate.access(profile)?.let { Access(profile, it) }
    }

    fun allows(access: Access): Boolean = access.durableTicket?.let(wipeGate::allows) ?: true

    fun <T> read(access: Access, action: () -> T, complete: (Result<T>, Long) -> Unit) {
        if (!readSlots.tryAcquire()) {
            main.post { complete(Result.failure(IllegalStateException("Marker read capacity reached")), -1L) }
            return
        }
        executor.execute {
            val result = try {
                runCatching {
                    check(allows(access)) { "Marker profile unavailable" }
                    action()
                }
            } finally {
                readSlots.release()
            }
            val atRevision = revision
            main.post {
                if (allows(access)) complete(result, atRevision)
                else complete(Result.failure(IllegalStateException("Marker profile unavailable")), atRevision)
            }
        }
    }

    fun mutate(access: Access, store: VideoMarkerStore, key: String, desired: Boolean, color: Int, url: String = "", title: String = "", complete: (MarkerMutationResult, Long) -> Unit) {
        val profile = access.profile
        executor.execute {
            val outcome = when {
                !allows(access) -> MarkerMutationResult.UNCONFIRMED
                runCatching { store.setDesiredState(profile, key, desired, color, url, title) }.isSuccess -> MarkerMutationResult.COMMITTED
                runCatching { (key in store.marked(profile, setOf(key))) == desired }.getOrDefault(false) -> MarkerMutationResult.STATE_CONFIRMED
                else -> MarkerMutationResult.UNCONFIRMED
            }
            val atRevision = ++revision
            main.post {
                val authorized = allows(access)
                complete(if (authorized) outcome else MarkerMutationResult.UNCONFIRMED, atRevision)
                if (authorized && store is SqliteVideoMarkerStore) notify(profile, atRevision)
            }
        }
    }

    fun clear(context: Context, profile: String, complete: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        synchronized(wipeGate) {
            val ticket = wipeGate.begin(profile)
            main.post { notify(profile, null) }
            executor.execute {
                val ok = try {
                    SqliteVideoMarkerStore(app).clear(profile)
                    true
                } catch (_: Exception) {
                    false
                }
                val atRevision = ++revision
                main.post {
                    wipeGate.finish(ticket, ok)
                    notify(profile, atRevision)
                    complete(ok)
                }
            }
        }
    }

    fun profilesRestored() {
        executor.execute {
            val atRevision = ++revision
            main.post { notify(null, atRevision) }
        }
    }

    private fun notify(profile: String?, atRevision: Long?) {
        observers.toList().forEach { it(profile, atRevision) }
    }
}
