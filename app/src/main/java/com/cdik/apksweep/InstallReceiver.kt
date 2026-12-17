package com.cdik.apksweep

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.cdik.apksweep.cleaner.ApkCleaner
import com.cdik.apksweep.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.cdik.apksweep.ACTION_PACKAGE_INSTALLED") return
        val packageName = intent.getStringExtra("package_name") ?: return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val store = SettingsStore(appContext)
                val deleted = ApkCleaner.cleanForPackage(appContext, packageName, store)
                if (deleted.isNotEmpty() && store.showToastOnDelete) {
                    for (item in deleted) {
                        val msg = "${item.fileName}\nDeleted from ${item.parentPath}"
                        val shownViaRoot = showToastViaRoot(msg)
                        if (!shownViaRoot) {
                            Handler(Looper.getMainLooper()).post {
                                Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showToastViaRoot(msg: String): Boolean {
        return try {
            val escaped = msg.replace("\\", "\\\\").replace("\"", "\\\"")
            val cmd = "am start -n com.cdik.apksweep/.ToastActivity --es msg \"$escaped\""
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            process.waitFor() == 0
        } catch (_: Exception) {
            false
        }
    }
}
