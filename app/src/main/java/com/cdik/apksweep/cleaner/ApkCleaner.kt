package com.cdik.apksweep.cleaner

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.cdik.apksweep.data.SettingsStore
import java.io.File
import java.security.MessageDigest

data class DeletedApk(
    val packageName: String,
    val fileName: String,
    val parentPath: String,
    val bytesFreed: Long
)

data class ScanCandidate(
    val packageName: String,
    val fileName: String,
    val filePath: String,
    val parentPath: String,
    val bytes: Long
)

object ApkCleaner {

    fun cleanForPackage(context: Context, packageName: String, store: SettingsStore): List<DeletedApk> {
        if (!store.isEnabled) return emptyList()

        val pm = context.packageManager
        val appInfo = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return emptyList()
        }

        val installedApk = File(appInfo.sourceDir)
        if (!installedApk.exists()) return emptyList()

        val installedHash = sha256(installedApk)
        val installedVersion = getInstalledVersionCode(pm, packageName)
        val keepNewer = store.keepNewerApks
        val includeSubfolders = store.includeSubfolders

        val deleted = mutableListOf<DeletedApk>()
        for (folderPath in store.getWatchedFolders()) {
            val dir = File(folderPath)
            if (!dir.exists() || !dir.isDirectory) continue

            for (apkFile in collectApkFiles(dir, includeSubfolders, maxDepth = 2)) {
                val isExactHash = apkFile.length() == installedApk.length() && sha256(apkFile) == installedHash
                val isArchiveMatch = if (!isExactHash) {
                    matchesArchive(pm, apkFile, packageName, installedVersion, keepNewer)
                } else false

                if (isExactHash || isArchiveMatch) {
                    val size = apkFile.length()
                    val parent = apkFile.parent ?: folderPath
                    if (deleteFile(apkFile)) {
                        store.recordCleanup(packageName, apkFile.name, size)
                        deleted.add(DeletedApk(packageName, apkFile.name, parent, size))
                    }
                }
            }
        }
        return deleted
    }

    fun findCleanableApks(context: Context, store: SettingsStore): List<ScanCandidate> {
        val pm = context.packageManager
        val keepNewer = store.keepNewerApks
        val includeSubfolders = store.includeSubfolders
        val candidates = mutableListOf<ScanCandidate>()

        for (folderPath in store.getWatchedFolders()) {
            val dir = File(folderPath)
            if (!dir.exists() || !dir.isDirectory) continue

            for (apkFile in collectApkFiles(dir, includeSubfolders, maxDepth = 2)) {
                val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, 0) ?: continue
                val pkg = archiveInfo.packageName ?: continue
                val installedVersion = try {
                    getInstalledVersionCode(pm, pkg)
                } catch (_: PackageManager.NameNotFoundException) {
                    continue
                }
                val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    archiveInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    archiveInfo.versionCode.toLong()
                }
                val shouldDelete = if (keepNewer) {
                    installedVersion >= archiveVersion
                } else {
                    installedVersion == archiveVersion
                }
                if (shouldDelete) {
                    candidates.add(
                        ScanCandidate(
                            packageName = pkg,
                            fileName = apkFile.name,
                            filePath = apkFile.absolutePath,
                            parentPath = apkFile.parent ?: folderPath,
                            bytes = apkFile.length()
                        )
                    )
                }
            }
        }
        return candidates
    }

    fun deleteCandidates(candidates: List<ScanCandidate>, store: SettingsStore): List<DeletedApk> {
        val deleted = mutableListOf<DeletedApk>()
        for (item in candidates) {
            val file = File(item.filePath)
            if (file.exists() && deleteFile(file)) {
                store.recordCleanup(item.packageName, item.fileName, item.bytes)
                deleted.add(DeletedApk(item.packageName, item.fileName, item.parentPath, item.bytes))
            }
        }
        return deleted
    }

    fun scanAllNow(context: Context, store: SettingsStore): List<DeletedApk> {
        val pm = context.packageManager
        val keepNewer = store.keepNewerApks
        val includeSubfolders = store.includeSubfolders
        val deleted = mutableListOf<DeletedApk>()

        for (folderPath in store.getWatchedFolders()) {
            val dir = File(folderPath)
            if (!dir.exists() || !dir.isDirectory) continue

            for (apkFile in collectApkFiles(dir, includeSubfolders, maxDepth = 2)) {
                val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, 0) ?: continue
                val pkg = archiveInfo.packageName ?: continue
                val installedVersion = try {
                    getInstalledVersionCode(pm, pkg)
                } catch (_: PackageManager.NameNotFoundException) {
                    continue
                }
                val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    archiveInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    archiveInfo.versionCode.toLong()
                }
                val shouldDelete = if (keepNewer) {
                    installedVersion >= archiveVersion
                } else {
                    installedVersion == archiveVersion
                }
                if (shouldDelete) {
                    val size = apkFile.length()
                    val parent = apkFile.parent ?: folderPath
                    if (deleteFile(apkFile)) {
                        store.recordCleanup(pkg, apkFile.name, size)
                        deleted.add(DeletedApk(pkg, apkFile.name, parent, size))
                    }
                }
            }
        }
        return deleted
    }

    private fun collectApkFiles(dir: File, includeSubfolders: Boolean, maxDepth: Int): List<File> {
        val result = mutableListOf<File>()
        fun walk(current: File, depth: Int) {
            val children = current.listFiles() ?: return
            for (child in children) {
                if (child.isFile && child.extension.equals("apk", ignoreCase = true)) {
                    result.add(child)
                } else if (includeSubfolders && child.isDirectory && depth < maxDepth) {
                    walk(child, depth + 1)
                }
            }
        }
        walk(dir, 0)
        return result
    }

    private fun getInstalledVersionCode(pm: PackageManager, packageName: String): Long {
        val info = pm.getPackageInfo(packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun matchesArchive(
        pm: PackageManager,
        apkFile: File,
        targetPkg: String,
        targetVersion: Long,
        keepNewer: Boolean
    ): Boolean {
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, 0) ?: return false
        if (archiveInfo.packageName != targetPkg) return false
        val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        return if (keepNewer) targetVersion >= archiveVersion else archiveVersion == targetVersion
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deleteFile(file: File): Boolean {
        if (file.delete()) return true
        return try {
            val escaped = file.absolutePath.replace("\"", "\\\"")
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "rm -f \"$escaped\""))
            process.waitFor() == 0 && !file.exists()
        } catch (_: Exception) {
            false
        }
    }

    fun hasRootAccess(): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            process.waitFor() == 0
        } catch (_: Exception) {
            false
        }
    }
}
