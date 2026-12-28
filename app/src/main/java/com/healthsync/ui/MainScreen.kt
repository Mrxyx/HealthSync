package com.healthsync.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.healthsync.data.local.ExportResult
import com.healthsync.data.local.SyncedExerciseEntity
import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.SyncStatus
import com.healthsync.export.ExportProgress
import com.healthsync.samsung.ConnectionState
import com.healthsync.sync.SyncStats
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything the main screen shows. */
data class MainState(
    val samsung: ConnectionState = ConnectionState.Disconnected,
    val stravaConnected: Boolean = false,
    val stravaName: String? = null,
    val exercises: List<SyncedExerciseEntity> = emptyList(),
    val stats: SyncStats = SyncStats(0, 0, 0),
    val autoSync: Boolean = false,
    val exportFolder: String? = null,
    val dailyExport: Boolean = false,
    val lastExport: ExportResult? = null,
    val export: ExportStatus = ExportStatus(false, null),
    val ui: UiState = UiState()
) {
    val samsungConnected get() = samsung is ConnectionState.Connected
}

/** Everything the user can do on the main screen. */
data class MainActions(
    val connectSamsung: () -> Unit = {},
    val disconnectSamsung: () -> Unit = {},
    val connectStrava: () -> Unit = {},
    val disconnectStrava: () -> Unit = {},
    val refresh: () -> Unit = {},
    val chooseFolder: () -> Unit = {},
    val export: () -> Unit = {},
    val setDailyExport: (Boolean) -> Unit = {},
    val upload: (String) -> Unit = {},
    val uploadAll: () -> Unit = {},
    val setAutoSync: (Boolean) -> Unit = {}
)

@Composable
fun MainScreen(viewModel: MainViewModel, onConnectSamsung: () -> Unit, onConnectStrava: () -> Unit) {
    val samsung by viewModel.samsungHealthState.collectAsState()
    val stravaConnected by viewModel.isStravaConnected.collectAsState()
    val athlete by viewModel.stravaAthlete.collectAsState()
    val exercises by viewModel.exercises.collectAsState()
    val stats by viewModel.syncStats.collectAsState()
    val autoSync by viewModel.autoSyncEnabled.collectAsState()
    val exportFolder by viewModel.exportFolder.collectAsState()
    val dailyExport by viewModel.dailyExportEnabled.collectAsState()
    val lastExport by viewModel.lastExport.collectAsState()
    val export by viewModel.exportStatus.collectAsState()
    val ui by viewModel.uiState.collectAsState()

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::chooseExportFolder)
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    MainContent(
        state = MainState(
            samsung, stravaConnected, athlete?.name, exercises, stats, autoSync,
            exportFolder, dailyExport, lastExport, export, ui
        ),
        actions = MainActions(
            connectSamsung = onConnectSamsung,
            disconnectSamsung = viewModel::disconnectSamsungHealth,
            connectStrava = onConnectStrava,
            disconnectStrava = viewModel::disconnectStrava,
            refresh = { viewModel.discoverExercises() },
            chooseFolder = { folderPicker.launch(null) },
            export = viewModel::exportNow,
            setDailyExport = viewModel::toggleDailyExport,
            upload = viewModel::syncExercise,
            uploadAll = viewModel::syncAllPending,
            setAutoSync = viewModel::toggleAutoSync
        ),
        snackbar = snackbar
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainContent(
    state: MainState,
    actions: MainActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("HealthSync", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    if (state.ui.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(horizontal = 14.dp).size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (state.samsungConnected) {
                        IconButton(onClick = actions.refresh) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp)
        ) {
            item { ConnectionsCard(state, actions) }
            if (state.samsungConnected) {
                item { ExportCard(state, actions, Modifier.padding(top = 12.dp)) }
                if (state.stravaConnected) {
                    item { StravaCard(state, actions, Modifier.padding(top = 12.dp)) }
                }
            }

            item { ExerciseHeader(state) }
            itemsIndexed(state.exercises, key = { _, it -> it.samsungHealthId }) { index, exercise ->
                ExerciseRow(
                    exercise = exercise,
                    isFirst = index == 0,
                    isLast = index == state.exercises.lastIndex,
                    isUploading = state.ui.syncingExerciseId == exercise.samsungHealthId ||
                        // An upload that Android interrupted keeps this status, so it must be possible to retry.
                        (state.ui.uploading != null && exercise.syncStatus == SyncStatus.SYNCING),
                    showUpload = state.stravaConnected,
                    canUpload = state.samsungConnected,
                    onUpload = { actions.upload(exercise.samsungHealthId) }
                )
            }
        }
    }
}

private val CardShape = RoundedCornerShape(16.dp)

@Composable
private fun Section(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun Detail(text: String, isError: Boolean = false) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
)

@Composable
private fun ConnectionsCard(state: MainState, actions: MainActions) {
    var disconnecting by remember { mutableStateOf<String?>(null) }

    Section {
        ConnectionRow(
            name = SAMSUNG,
            detail = when (val samsung = state.samsung) {
                is ConnectionState.Connected -> "已连接"
                is ConnectionState.Connecting -> "正在连接…"
                is ConnectionState.NotAvailable -> "不可用"
                is ConnectionState.Error -> samsung.message
                is ConnectionState.Disconnected -> "未连接"
            },
            isError = state.samsung is ConnectionState.Error,
            isConnected = state.samsungConnected,
            isBusy = state.samsung is ConnectionState.Connecting,
            onConnect = actions.connectSamsung,
            onDisconnect = { disconnecting = SAMSUNG },
            onCancel = actions.disconnectSamsung
        )
        Divider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
        ConnectionRow(
            name = STRAVA,
            detail = if (state.stravaConnected) state.stravaName?.ifBlank { null } ?: "已连接" else "未连接",
            isConnected = state.stravaConnected,
            onConnect = actions.connectStrava,
            onDisconnect = { disconnecting = STRAVA }
        )
    }

    disconnecting?.let { name ->
        AlertDialog(
            onDismissRequest = { disconnecting = null },
            title = { Text("断开$name？") },
            text = {
                Text(
                    if (name == SAMSUNG) {
                        "HealthSync 将停止读取健康数据，自动导出和自动同步也会暂停。已导出的文件会保留。" +
                            "如需撤销授权，请在三星健康的设置中操作。"
                    } else {
                        "新的运动将不再上传到 Strava，已上传的运动不受影响。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    disconnecting = null
                    if (name == SAMSUNG) actions.disconnectSamsung() else actions.disconnectStrava()
                }) { Text("断开") }
            },
            dismissButton = { TextButton(onClick = { disconnecting = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun ConnectionRow(
    name: String,
    detail: String,
    isConnected: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    isError: Boolean = false,
    isBusy: Boolean = false,
    onCancel: () -> Unit = {}
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Detail(detail, isError)
        }
        when {
            isBusy -> {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                TextButton(onClick = onCancel) { Text("取消") }
            }
            isConnected -> TextButton(onClick = onDisconnect) {
                Text("断开", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> Button(onClick = onConnect) { Text("连接") }
        }
    }
}

@Composable
private fun ExportCard(state: MainState, actions: MainActions, modifier: Modifier = Modifier) {
    val folder = state.exportFolder
    val folderName = remember(folder) {
        folder?.let { DocumentsContract.getTreeDocumentId(Uri.parse(it)).substringAfter(':').ifEmpty { "/" } }
    }

    Section(modifier) {
        SectionTitle("导出健康数据")
        Detail(if (folderName == null) "将运动、睡眠、步数和心率保存为文件，供 AI 或其他应用使用" else "保存到 $folderName")

        if (state.export.active) {
            ExportProgressView(state.export.progress)
        } else {
            state.lastExport?.let { result ->
                val time = SHORT_TIME.format(Instant.ofEpochMilli(result.atMs).atZone(ZoneId.systemDefault()))
                if (result.error == null) Detail("上次导出：$time") else Detail("导出失败（$time）：${result.error}", isError = true)
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (folder == null) {
                    Button(onClick = actions.chooseFolder) { Text("选择文件夹") }
                } else {
                    Button(onClick = actions.export) { Text("立即导出") }
                    TextButton(onClick = actions.chooseFolder) { Text("更换文件夹") }
                }
            }
        }

        if (folder != null) {
            SwitchRow("每天自动导出", null, state.dailyExport, actions.setDailyExport)
        }
    }
}

@Composable
private fun ExportProgressView(progress: ExportProgress?) {
    Column(Modifier.padding(top = 12.dp)) {
        val track = MaterialTheme.colorScheme.surfaceVariant
        val bar = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        when (progress) {
            is ExportProgress.Writing -> {
                LinearProgressIndicator(progress.done.toFloat() / progress.total, bar, trackColor = track)
                Text("正在写入文件 ${progress.done * 100 / progress.total}%", style = MaterialTheme.typography.bodyMedium)
                Detail("${progress.done} / ${progress.total}")
            }
            is ExportProgress.Reading -> {
                LinearProgressIndicator(bar, trackColor = track)
                Text(
                    "正在读取${kindName(progress.kind)}（${progress.step}/${progress.steps}）",
                    style = MaterialTheme.typography.bodyMedium
                )
                Detail(
                    listOfNotNull(
                        "已读取 ${"%,d".format(progress.count)} 条",
                        progress.readTo?.let { "到 $it" }
                    ).joinToString("，")
                )
            }
            null -> {
                LinearProgressIndicator(bar, trackColor = track)
                Text("正在准备导出…", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun kindName(kind: String) = when (kind) {
    RecordKind.EXERCISE -> "运动"
    RecordKind.SLEEP -> "睡眠"
    RecordKind.STEPS -> "步数"
    RecordKind.HEART_RATE -> "心率"
    else -> kind
}

@Composable
private fun StravaCard(state: MainState, actions: MainActions, modifier: Modifier = Modifier) {
    Section(modifier) {
        SectionTitle("上传到 Strava")
        Detail(
            buildList {
                add("${state.stats.pending} 个待上传")
                add("${state.stats.synced} 个已上传")
                if (state.stats.error > 0) add("${state.stats.error} 个失败")
            }.joinToString(" · ")
        )
        val uploading = state.ui.uploading
        if (uploading != null) {
            LinearProgressIndicator(
                progress = (uploading.first - 1).toFloat() / uploading.second,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Text("正在上传 ${uploading.first}/${uploading.second}", style = MaterialTheme.typography.bodyMedium)
        } else if (state.stats.pending > 0) {
            Button(onClick = actions.uploadAll, modifier = Modifier.padding(top = 12.dp)) { Text("全部上传") }
        }
        SwitchRow("自动上传", "每 6 小时检查一次新运动", state.autoSync, actions.setAutoSync)
    }
}

@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Detail(it) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ExerciseHeader(state: MainState) {
    Column(Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp)) {
        if (state.exercises.isNotEmpty() || state.samsungConnected) SectionTitle("运动记录")
        when {
            state.ui.isRefreshing -> Detail(
                if (state.ui.readCount > 0) "正在读取，已读取 ${state.ui.readCount} 个" else "正在读取三星健康…"
            )
            state.exercises.isEmpty() && state.samsungConnected -> Detail("最近一年没有运动记录")
        }
    }
}

@Composable
private fun ExerciseRow(
    exercise: SyncedExerciseEntity,
    isFirst: Boolean,
    isLast: Boolean,
    isUploading: Boolean,
    showUpload: Boolean,
    canUpload: Boolean,
    onUpload: () -> Unit
) {
    val start = remember(exercise.startTime) { exercise.startTime.atZone(ZoneId.systemDefault()) }
    val corner = 16.dp
    // The rows form one card, so only its outer corners are round.
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(
            topStart = if (isFirst) corner else 0.dp, topEnd = if (isFirst) corner else 0.dp,
            bottomStart = if (isLast) corner else 0.dp, bottomEnd = if (isLast) corner else 0.dp
        )
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        exerciseIcon(exercise.exerciseType),
                        contentDescription = null,
                        modifier = Modifier.padding(8.dp).size(24.dp)
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        // Generated names end with the start time, which the next line already shows.
                        exercise.name.removeSuffix(CLOCK_TIME.format(start)).trim(),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val time = if (start.year == LocalDate.now().year) SHORT_TIME else LONG_TIME
                    Detail(
                        listOfNotNull(
                            time.format(start),
                            exercise.distanceMeters?.takeIf { it > 0 }?.let { "%.2f km".format(it / 1000) },
                            formatDuration(exercise.durationSeconds)
                        ).joinToString(" · ")
                    )
                }
                if (showUpload) UploadStatus(exercise.syncStatus, isUploading, canUpload, onUpload)
            }
            if (!isLast) {
                Divider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun UploadStatus(status: SyncStatus, isUploading: Boolean, canUpload: Boolean, onUpload: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        isUploading -> CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
        status == SyncStatus.SYNCED -> Icon(
            Icons.Default.Check, contentDescription = "已上传",
            modifier = Modifier.padding(14.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary
        )
        else -> IconButton(onClick = onUpload, enabled = canUpload) {
            if (status == SyncStatus.ERROR) {
                Icon(Icons.Default.ErrorOutline, contentDescription = "重试上传", tint = MaterialTheme.colorScheme.error)
            } else {
                Icon(Icons.Default.CloudUpload, contentDescription = "上传到 Strava", tint = quiet)
            }
        }
    }
}

private fun formatDuration(seconds: Long): String {
    val (hours, minutes) = seconds / 3600 to seconds / 60 % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds % 60) else "%d:%02d".format(minutes, seconds % 60)
}

private fun exerciseIcon(exerciseType: String) = when (exerciseType) {
    "RUNNING", "TREADMILL" -> Icons.Default.DirectionsRun
    "WALKING", "HIKING" -> Icons.Default.DirectionsWalk
    "CYCLING", "MOUNTAIN_BIKING", "INDOOR_CYCLING" -> Icons.Default.DirectionsBike
    "SWIMMING", "POOL_SWIMMING", "OPEN_WATER_SWIMMING" -> Icons.Default.Pool
    "STRENGTH_TRAINING" -> Icons.Default.FitnessCenter
    "YOGA", "PILATES" -> Icons.Default.SelfImprovement
    else -> Icons.Default.SportsScore
}

private const val SAMSUNG = "三星健康"
private const val STRAVA = "Strava"
private val CLOCK_TIME = DateTimeFormatter.ofPattern("HH:mm")
private val SHORT_TIME = DateTimeFormatter.ofPattern("M月d日 HH:mm")
private val LONG_TIME = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")
