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
    val watchedFolder: String,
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

        val installedHash = sha256Direct(installedApk)
        val installedVersion = getInstalledVersionCode(pm, packageName)
        val keepNewer = store.keepNewerApks
        val includeSubfolders = store.includeSubfolders

        val deleted = mutableListOf<DeletedApk>()
        for (folderPath in store.getWatchedFolders()) {
            val dir = File(folderPath)
            for (apkFile in collectApkFiles(dir, includeSubfolders, maxDepth = 4)) {
                val isExactHash = apkSize(apkFile) == installedApk.length() && sha256(context, apkFile) == installedHash
                val isArchiveMatch = if (!isExactHash) {
                    matchesArchive(context, pm, apkFile, packageName, installedVersion, keepNewer)
                } else false

                if (isExactHash || isArchiveMatch) {
                    val size = apkSize(apkFile)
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
            for (apkFile in collectApkFiles(dir, includeSubfolders, maxDepth = 4)) {
                val archiveInfo = getArchiveInfo(context, pm, apkFile) ?: continue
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
                    val size = apkSize(apkFile)
                    val parent = apkFile.parent ?: folderPath
                    candidates.add(
                        ScanCandidate(
                            packageName = pkg,
                            fileName = apkFile.name,
                            filePath = apkFile.absolutePath,
                            parentPath = parent,
                            watchedFolder = folderPath,
                            bytes = size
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
            for (apkFile in collectApkFiles(dir, includeSubfolders, maxDepth = 4)) {
                val archiveInfo = getArchiveInfo(context, pm, apkFile) ?: continue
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
        if (dir.exists() && dir.isDirectory && dir.listFiles() != null) {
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
            if (result.isNotEmpty()) return result
        }

        // Fallback to root (needed for /Android/data and /Android/obb on Android 11+)
        val depthArg = if (includeSubfolders) maxDepth + 1 else 1
        val escaped = dir.absolutePath.replace("\"", "\\\"")
        return try {
            val process = Runtime.getRuntime().exec(
                arrayOf("su", "-c", "find \"$escaped\" -maxdepth $depthArg -type f -iname '*.apk' 2>/dev/null")
            )
            val lines = process.inputStream.bufferedReader().readLines()
            process.waitFor()
            lines.filter { it.isNotBlank() }.map { File(it.trim()) }
        } catch (_: Exception) {
            result
        }
    }

    private fun apkSize(file: File): Long {
        val len = file.length()
        if (len > 0L) return len
        return try {
            val escaped = file.absolutePath.replace("\"", "\\\"")
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "stat -c %s \"$escaped\" 2>/dev/null"))
            val out = process.inputStream.bufferedReader().readLine()?.trim()
            process.waitFor()
            out?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun getArchiveInfo(
        context: Context,
        pm: PackageManager,
        apkFile: File
    ): android.content.pm.PackageInfo? {
        if (apkFile.canRead()) {
            return pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        }
        val temp = File(context.cacheDir, "tmp_inspect_${System.nanoTime()}.apk")
        return try {
            val src = apkFile.absolutePath.replace("\"", "\\\"")
            val dst = temp.absolutePath.replace("\"", "\\\"")
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "cp \"$src\" \"$dst\" && chmod 644 \"$dst\""))
            if (process.waitFor() == 0 && temp.exists()) {
                pm.getPackageArchiveInfo(temp.absolutePath, 0)
            } else null
        } catch (_: Exception) {
            null
        } finally {
            temp.delete()
        }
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
        context: Context,
        pm: PackageManager,
        apkFile: File,
        targetPkg: String,
        targetVersion: Long,
        keepNewer: Boolean
    ): Boolean {
        val archiveInfo = getArchiveInfo(context, pm, apkFile) ?: return false
        if (archiveInfo.packageName != targetPkg) return false
        val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        return if (keepNewer) targetVersion >= archiveVersion else archiveVersion == targetVersion
    }

    private fun sha256(context: Context, file: File): String {
        if (file.canRead()) return sha256Direct(file)
        return try {
            val escaped = file.absolutePath.replace("\"", "\\\"")
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "sha256sum \"$escaped\" 2>/dev/null"))
            val out = process.inputStream.bufferedReader().readLine()?.trim()
            process.waitFor()
            out?.substringBefore(' ')?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun sha256Direct(file: File): String {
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
