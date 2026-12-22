package com.jhaiian.clint.tabs

import android.content.Context
import com.jhaiian.clint.browser.logs.logged
import java.io.File
import java.util.concurrent.Executors

/**
 * Keeps each regular tab's back/forward history (Gecko session state) on disk so it survives
 * process death. One small file per tab id; incognito tabs are never passed in.
 */
internal object TabHistoryStore {
    private const val DIR = "tab_history"
    private const val MAX_BYTES = 512 * 1024

    private val writer = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "tab-history-io") }
    private val written = HashMap<String, Int>()

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR)

    /** [states] holds the current state for every tab that has one; [keepIds] is every saved tab id. */
    fun saveAsync(context: Context, states: Map<String, String>, keepIds: Set<String>) {
        val app = context.applicationContext
        writer.execute {
            runCatching {
                val folder = dir(app).also { it.mkdirs() }
                states.forEach { (id, json) ->
                    if (json.length > MAX_BYTES || !safeId(id)) return@forEach
                    val hash = json.hashCode()
                    if (written[id] == hash && File(folder, "$id.json").exists()) return@forEach
                    val tmp = File(folder, "$id.json.tmp")
                    tmp.writeText(json)
                    if (tmp.renameTo(File(folder, "$id.json"))) written[id] = hash else tmp.delete()
                }
                folder.listFiles()?.forEach { file ->
                    val id = file.name.removeSuffix(".json").removeSuffix(".json.tmp")
                    if (id !in keepIds) {
                        file.delete()
                        written.remove(id)
                    }
                }
            }
        }
    }

    fun load(context: Context, tabId: String): String? {
        if (!safeId(tabId)) return null
        val file = File(dir(context), "$tabId.json")
        return runCatching { if (file.isFile && file.length() <= MAX_BYTES) file.readText() else null }.logged("odczyt historii karty").getOrNull()
    }

    fun clearAll(context: Context) {
        val app = context.applicationContext
        writer.execute {
            runCatching { dir(app).deleteRecursively() }
            written.clear()
        }
    }

    private fun safeId(id: String) = id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' }
}
