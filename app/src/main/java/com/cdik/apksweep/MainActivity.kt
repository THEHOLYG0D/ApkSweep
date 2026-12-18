package com.cdik.apksweep

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cdik.apksweep.cleaner.ApkCleaner
import com.cdik.apksweep.cleaner.ScanCandidate
import com.cdik.apksweep.data.CleanupRecord
import com.cdik.apksweep.data.SettingsStore
import com.cdik.apksweep.ui.theme.ApkSweepTheme
import com.cdik.apksweep.xposed.ModuleStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ApkSweepTheme {
                ApkSweepScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkSweepScreen() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context.applicationContext) }

    val scope = rememberCoroutineScope()
    var isScanning by remember { mutableStateOf(false) }
    var scanCandidates by remember { mutableStateOf<List<ScanCandidate>?>(null) }
    var isEnabled by remember { mutableStateOf(store.isEnabled) }
    var showToast by remember { mutableStateOf(store.showToastOnDelete) }
    var includeSubfolders by remember { mutableStateOf(store.includeSubfolders) }
    var keepNewer by remember { mutableStateOf(store.keepNewerApks) }
    var hideLauncherIcon by remember {
        mutableStateOf(isLauncherIconHidden(context))
    }
    var folders by remember { mutableStateOf(store.getWatchedFolders()) }
    val quickPresets = remember(folders) {
        SettingsStore.commonPresetFolders().filter { (_, path) ->
            File(path).exists() && !folders.contains(path)
        }
    }
    var history by remember { mutableStateOf(store.getHistory()) }
    var totalDeleted by remember { mutableIntStateOf(store.getTotalDeletedCount()) }
    var totalBytes by remember { mutableLongStateOf(store.getTotalBytesFreed()) }
    var hasRoot by remember { mutableStateOf<Boolean?>(null) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val isHookActive = remember { ModuleStatus.isModuleActive() }
    val hasStoragePerm = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true
    }

    LaunchedEffect(Unit) {
        hasRoot = withContext(Dispatchers.IO) { ApkCleaner.hasRootAccess() }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val resolved = resolveTreeUriToPath(uri)
            if (resolved != null) {
                store.addFolder(resolved)
                folders = store.getWatchedFolders()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "ApkSweep",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    if (!hasStoragePerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        FilledTonalButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            },
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Text("Grant Storage")
                        }
                    }
                    IconButton(
                        onClick = { showResetDialog = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset stats"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Status Pills
            item(key = "status_pills") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusChip(
                        label = if (isHookActive) "LSPosed Active" else "LSPosed Inactive",
                        ok = isHookActive,
                        modifier = Modifier.weight(1f)
                    )
                    StatusChip(
                        label = when (hasRoot) {
                            true -> "Root Ready"
                            false -> "No Root"
                            null -> "Checking Root..."
                        },
                        ok = hasRoot == true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Hero Card
            item(key = "hero_card") {
                ElevatedCard(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isEnabled) "Auto-Delete Active" else "Auto-Delete Paused",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Zero background usage • Wakes only on install",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = isEnabled,
                                onCheckedChange = {
                                    isEnabled = it
                                    store.isEnabled = it
                                }
                            )
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Hide Launcher Icon",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Open anytime from LSPosed Manager",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = hideLauncherIcon,
                                onCheckedChange = { hidden ->
                                    hideLauncherIcon = hidden
                                    setLauncherIconHidden(context, hidden)
                                }
                            )
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatTile(
                                label = "APKs Cleaned",
                                value = totalDeleted.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            StatTile(
                                label = "Space Freed",
                                value = Formatter.formatShortFileSize(context, totalBytes),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Button(
                            onClick = {
                                if (!isScanning) {
                                    isScanning = true
                                    scope.launch {
                                        val found = withContext(Dispatchers.IO) {
                                            ApkCleaner.findCleanableApks(context.applicationContext, store)
                                        }
                                        isScanning = false
                                        if (found.isEmpty()) {
                                            Toast.makeText(context, "No matching APKs found", Toast.LENGTH_SHORT).show()
                                        } else {
                                            scanCandidates = found
                                        }
                                    }
                                }
                            },
                            enabled = !isScanning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Scanning...")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Scan Watched Folders")
                            }
                        }
                    }
                }
            }

            // Preferences Card
            item(key = "preferences_card") {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        SettingToggleRow(
                            title = "Toast on Cleanup",
                            subtitle = "Show filename and folder when deleted",
                            checked = showToast,
                            onCheckedChange = {
                                showToast = it
                                store.showToastOnDelete = it
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SettingToggleRow(
                            title = "Include Subfolders",
                            subtitle = "Scan up to 2 levels inside watched folders",
                            checked = includeSubfolders,
                            onCheckedChange = {
                                includeSubfolders = it
                                store.includeSubfolders = it
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SettingToggleRow(
                            title = "Keep Newer APKs",
                            subtitle = "Skip APKs newer than the installed version",
                            checked = keepNewer,
                            onCheckedChange = {
                                keepNewer = it
                                store.keepNewerApks = it
                            }
                        )
                    }
                }
            }

            // Watched Folders Header
            item(key = "folders_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Watched Folders",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showManualDialog = true }) {
                            Text("Path")
                        }
                        FilledTonalButton(onClick = { folderPicker.launch(null) }) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Add Folder")
                        }
                    }
                }
            }

            // Quick-Add Common Folders
            if (quickPresets.isNotEmpty()) {
                item(key = "quick_presets") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickPresets.forEach { (label, path) ->
                            AssistChip(
                                onClick = {
                                    store.addFolder(path)
                                    folders = store.getWatchedFolders()
                                },
                                label = { Text("+ $label") }
                            )
                        }
                    }
                }
            }

            // Watched Folders List
            items(folders, key = { "folder_$it" }) { folderPath ->
                val isDefault = folderPath == SettingsStore.defaultDownloadFolder()
                OutlinedCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = folderPath.substringAfterLast('/'),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isDefault) "$folderPath (Default)" else folderPath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!isDefault) {
                            IconButton(
                                onClick = {
                                    store.removeFolder(folderPath)
                                    folders = store.getWatchedFolders()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove folder"
                                )
                            }
                        }
                    }
                }
            }

            // Recent Cleanups Header
            item(key = "history_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Recent Cleanups",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (history.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                store.clearHistory()
                                history = emptyList()
                            }
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            if (history.isEmpty()) {
                item(key = "history_empty") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CleaningServices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "No APKs cleaned yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(history, key = { "hist_${it.timestampMs}_${it.fileName}" }) { record ->
                    HistoryRow(record)
                }
            }
        }
    }

    if (showManualDialog) {
        ManualPathDialog(
            onDismiss = { showManualDialog = false },
            onAdd = { path ->
                store.addFolder(path)
                folders = store.getWatchedFolders()
                showManualDialog = false
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Stats & History?") },
            text = {
                Text("This will reset APKs Cleaned, Space Freed, and Recent Cleanups back to 0.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        store.resetAllStats()
                        totalDeleted = 0
                        totalBytes = 0L
                        history = emptyList()
                        showResetDialog = false
                        Toast.makeText(context, "Stats reset", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    scanCandidates?.let { candidates ->
        ScanResultsDialog(
            candidates = candidates,
            onDismiss = { scanCandidates = null },
            onDeleteSelected = { selected ->
                scanCandidates = null
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) {
                        ApkCleaner.deleteCandidates(selected, store)
                    }
                    totalDeleted = store.getTotalDeletedCount()
                    totalBytes = store.getTotalBytesFreed()
                    history = store.getHistory()
                    Toast.makeText(
                        context,
                        "Deleted ${deleted.size} APK(s)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }
}

@Composable
private fun StatusChip(label: String, ok: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (ok) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.errorContainer
        },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (ok) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                }
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (ok) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HistoryRow(record: CleanupRecord) {
    val context = LocalContext.current
    val timeAgo = DateUtils.getRelativeTimeSpanString(
        record.timestampMs,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS
    )
    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteSweep,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${record.packageName} • $timeAgo",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = Formatter.formatShortFileSize(context, record.bytesFreed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ScanResultsDialog(
    candidates: List<ScanCandidate>,
    onDismiss: () -> Unit,
    onDeleteSelected: (List<ScanCandidate>) -> Unit
) {
    val context = LocalContext.current
    var selectedPaths by remember(candidates) {
        mutableStateOf(candidates.map { it.filePath }.toSet())
    }
    val grouped = remember(candidates) {
        candidates.groupBy { it.watchedFolder }
    }
    var expandedFolders by remember(candidates) {
        mutableStateOf(grouped.keys.toSet())
    }
    val allSelected = selectedPaths.size == candidates.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Found ${candidates.size} APK(s)")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedPaths.size} selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            selectedPaths = if (allSelected) emptySet()
                            else candidates.map { it.filePath }.toSet()
                        }
                    ) {
                        Text(if (allSelected) "Deselect All" else "Select All")
                    }
                }
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    grouped.forEach { (folderPath, itemsInFolder) ->
                        val folderName = folderPath.trimEnd('/').substringAfterLast('/')
                        val isExpanded = expandedFolders.contains(folderPath)
                        val folderPaths = itemsInFolder.map { it.filePath }.toSet()
                        val allInFolderSelected = folderPaths.all { selectedPaths.contains(it) }

                        item(key = "hdr_$folderPath") {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            expandedFolders = if (isExpanded) {
                                                expandedFolders - folderPath
                                            } else {
                                                expandedFolders + folderPath
                                            }
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isExpanded) {
                                                Icons.Rounded.ExpandMore
                                            } else {
                                                Icons.Rounded.ChevronRight
                                            },
                                            contentDescription = "Toggle folder"
                                        )
                                    }
                                    Text(
                                        text = "$folderName (${itemsInFolder.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(rememberScrollState())
                                    )
                                    Checkbox(
                                        checked = allInFolderSelected,
                                        onCheckedChange = { checked ->
                                            selectedPaths = if (checked) {
                                                selectedPaths + folderPaths
                                            } else {
                                                selectedPaths - folderPaths
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (isExpanded) {
                            items(itemsInFolder, key = { it.filePath }) { item ->
                                val checked = selectedPaths.contains(item.filePath)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedPaths = if (isChecked) {
                                                selectedPaths + item.filePath
                                            } else {
                                                selectedPaths - item.filePath
                                            }
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.fileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.horizontalScroll(rememberScrollState())
                                        )
                                        Text(
                                            text = "${Formatter.formatShortFileSize(context, item.bytes)} • ${item.parentPath}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.horizontalScroll(rememberScrollState())
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDeleteSelected(candidates.filter { selectedPaths.contains(it.filePath) })
                },
                enabled = selectedPaths.isNotEmpty()
            ) {
                Text("Delete (${selectedPaths.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ManualPathDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var path by remember { mutableStateOf("/storage/emulated/0/") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Folder Path") },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("Folder path") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onAdd(path) }) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun isLauncherIconHidden(context: android.content.Context): Boolean {
    val component = ComponentName(context, "${context.packageName}.MainActivityLauncher")
    val state = context.packageManager.getComponentEnabledSetting(component)
    return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
}

private fun setLauncherIconHidden(context: android.content.Context, hidden: Boolean) {
    val component = ComponentName(context, "${context.packageName}.MainActivityLauncher")
    val newState = if (hidden) {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    } else {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }
    context.packageManager.setComponentEnabledSetting(
        component,
        newState,
        PackageManager.DONT_KILL_APP
    )
}

private fun resolveTreeUriToPath(uri: Uri): String? {
    val docId = DocumentsContract.getTreeDocumentId(uri) ?: return null
    val parts = docId.split(":")
    if (parts.size != 2) return null
    val type = parts[0]
    val relative = parts[1]
    return if (type.equals("primary", ignoreCase = true)) {
        "${Environment.getExternalStorageDirectory().absolutePath}/$relative"
    } else {
        "/storage/$type/$relative"
    }
}
