package com.cdik.apksweep.data

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject

data class CleanupRecord(
    val packageName: String,
    val fileName: String,
    val bytesFreed: Long,
    val timestampMs: Long
)

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("apksweep_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ENABLED = "auto_delete_enabled"
        private const val KEY_TOAST = "show_toast_on_delete"
        private const val KEY_SUBFOLDERS = "include_subfolders"
        private const val KEY_KEEP_NEWER = "keep_newer_apks"
        private const val KEY_FOLDERS = "watched_folders"
        private const val KEY_HISTORY = "cleanup_history"
        private const val KEY_TOTAL_DELETED = "total_deleted_count"
        private const val KEY_TOTAL_BYTES = "total_bytes_freed"
        private const val MAX_HISTORY = 50

        fun defaultDownloadFolder(): String =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath

        fun commonPresetFolders(): List<Pair<String, String>> {
            val ext = Environment.getExternalStorageDirectory().absolutePath
            return listOf(
                "Telegram" to "$ext/Download/Telegram",
                "APKs" to "$ext/Download/APKs",
                "WhatsApp Docs" to "$ext/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"
            )
        }
    }

    var isEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var showToastOnDelete: Boolean
        get() = prefs.getBoolean(KEY_TOAST, true)
        set(value) = prefs.edit().putBoolean(KEY_TOAST, value).apply()

    var includeSubfolders: Boolean
        get() = prefs.getBoolean(KEY_SUBFOLDERS, false)
        set(value) = prefs.edit().putBoolean(KEY_SUBFOLDERS, value).apply()

    var keepNewerApks: Boolean
        get() = prefs.getBoolean(KEY_KEEP_NEWER, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_NEWER, value).apply()

    fun getWatchedFolders(): List<String> {
        val raw = prefs.getStringSet(KEY_FOLDERS, null)
        if (raw == null) {
            val defaults = listOf(defaultDownloadFolder())
            saveWatchedFolders(defaults)
            return defaults
        }
        return raw.sorted()
    }

    fun addFolder(path: String) {
        val normalized = path.trimEnd('/')
        if (normalized.isBlank()) return
        val current = getWatchedFolders().toMutableSet()
        current.add(normalized)
        saveWatchedFolders(current.toList())
    }

    fun removeFolder(path: String) {
        val current = getWatchedFolders().toMutableSet()
        current.remove(path)
        saveWatchedFolders(current.toList())
    }

    private fun saveWatchedFolders(folders: List<String>) {
        prefs.edit().putStringSet(KEY_FOLDERS, folders.toSet()).apply()
    }

    fun getTotalDeletedCount(): Int = prefs.getInt(KEY_TOTAL_DELETED, 0)

    fun getTotalBytesFreed(): Long = prefs.getLong(KEY_TOTAL_BYTES, 0L)

    fun getHistory(): List<CleanupRecord> {
        val json = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        val arr = JSONArray(json)
        val list = ArrayList<CleanupRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(
                CleanupRecord(
                    packageName = obj.getString("pkg"),
                    fileName = obj.getString("file"),
                    bytesFreed = obj.getLong("bytes"),
                    timestampMs = obj.getLong("ts")
                )
            )
        }
        return list
    }

    fun recordCleanup(packageName: String, fileName: String, bytesFreed: Long) {
        val current = getHistory().toMutableList()
        current.add(0, CleanupRecord(packageName, fileName, bytesFreed, System.currentTimeMillis()))
        val trimmed = current.take(MAX_HISTORY)
        val arr = JSONArray()
        for (item in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("pkg", item.packageName)
                    put("file", item.fileName)
                    put("bytes", item.bytesFreed)
                    put("ts", item.timestampMs)
                }
            )
        }
        prefs.edit()
            .putString(KEY_HISTORY, arr.toString())
            .putInt(KEY_TOTAL_DELETED, getTotalDeletedCount() + 1)
            .putLong(KEY_TOTAL_BYTES, getTotalBytesFreed() + bytesFreed)
            .apply()
    }

    fun clearHistory() {
        prefs.edit().putString(KEY_HISTORY, "[]").apply()
    }

    fun resetAllStats() {
        prefs.edit()
            .putString(KEY_HISTORY, "[]")
            .putInt(KEY_TOTAL_DELETED, 0)
            .putLong(KEY_TOTAL_BYTES, 0L)
            .apply()
    }
}
