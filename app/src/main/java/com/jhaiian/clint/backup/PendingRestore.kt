package com.jhaiian.clint.backup

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Restore is staged into files/pending_restore and applied at the next process start, before any
 * database or SharedPreferences file is opened. This keeps a restore all-or-nothing: a failure while
 * staging leaves live data untouched, and nothing is replaced under open connections.
 */
object PendingRestore {
    private const val DIR_NAME = "pending_restore"
    private const val CLAIMED_DIR_NAME = "pending_restore_applying"
    private const val PLAN_FILE = "plan.json"

    class Builder(private val context: Context) {
        private val dir = File(context.filesDir, DIR_NAME)
        private val ops = JSONArray()
        private var counter = 0

        init {
            dir.deleteRecursively()
            dir.mkdirs()
        }

        fun stageFile(dest: File, isDatabase: Boolean, write: (File) -> Unit) {
            val name = "f${counter++}.bin"
            write(File(dir, name))
            ops.put(JSONObject().put("op", "put").put("src", name).put("dest", dest.absolutePath).put("db", isDatabase))
        }

        fun stageDelete(dest: File) {
            ops.put(JSONObject().put("op", "delete").put("dest", dest.absolutePath))
        }

        fun stageRelinkShortcuts() {
            ops.put(JSONObject().put("op", "relink_shortcuts"))
        }

        fun commit() {
            val tmp = File(dir, "$PLAN_FILE.tmp")
            tmp.writeText(JSONObject().put("ops", ops).toString())
            if (!tmp.renameTo(File(dir, PLAN_FILE))) {
                tmp.copyTo(File(dir, PLAN_FILE), overwrite = true)
                tmp.delete()
            }
        }

        fun abort() {
            dir.deleteRecursively()
        }
    }

    /** Called from Application.attachBaseContext, before anything opens a database or preferences. */
    fun applyIfPending(context: Context) {
        runCatching {
            val dir = File(context.filesDir, DIR_NAME)
            if (!File(dir, PLAN_FILE).isFile) {
                if (dir.exists()) dir.deleteRecursively()
                return
            }
            val claimed = File(context.filesDir, CLAIMED_DIR_NAME)
            claimed.deleteRecursively()
            if (!dir.renameTo(claimed)) return
            val dataRoot = File(context.applicationInfo.dataDir).canonicalFile
            val ops = JSONObject(File(claimed, PLAN_FILE).readText()).getJSONArray("ops")
            var relink = false
            for (i in 0 until ops.length()) {
                val op = ops.getJSONObject(i)
                runCatching {
                    when (op.getString("op")) {
                        "relink_shortcuts" -> relink = true
                        "delete" -> safeDest(dataRoot, op.getString("dest"))?.let { deleteWithSidecars(it) }
                        "put" -> {
                            val dest = safeDest(dataRoot, op.getString("dest")) ?: return@runCatching
                            val src = File(claimed, File(op.getString("src")).name)
                            if (!src.isFile) return@runCatching
                            dest.parentFile?.mkdirs()
                            if (op.optBoolean("db")) deleteWithSidecars(dest) else dest.delete()
                            if (!src.renameTo(dest)) {
                                src.copyTo(dest, overwrite = true)
                                src.delete()
                            }
                        }
                    }
                }
            }
            if (relink) RestoreManager.relinkShortcutIcons(context)
            claimed.deleteRecursively()
        }
    }

    private fun safeDest(root: File, path: String): File? {
        val file = File(path)
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return null
        return if (canonical.path.startsWith(root.path + File.separator)) file else null
    }

    private fun deleteWithSidecars(file: File) {
        file.delete()
        val parent = file.parentFile ?: return
        File(parent, "${file.name}-journal").delete()
        File(parent, "${file.name}-wal").delete()
        File(parent, "${file.name}-shm").delete()
    }
}
