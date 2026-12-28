package com.healthsync.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.healthsync.data.local.ExportResult
import com.healthsync.data.local.SyncedExerciseEntity
import com.healthsync.data.model.ExerciseType
import com.healthsync.data.model.SyncStatus
import com.healthsync.samsung.ConnectionState
import com.healthsync.sync.SyncStats
import com.healthsync.ui.theme.*
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val stravaAuthLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* Callback handled in StravaAuthCallbackActivity */ }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            Toast.makeText(this, "通知权限未授予，自动同步通知将不可用", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Request notification permission for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            HealthSyncTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        viewModel = viewModel,
                        onStravaConnect = {
                            stravaAuthLauncher.launch(viewModel.getStravaAuthIntent())
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onStravaConnect: () -> Unit
) {
    val context = LocalContext.current
    val samsungHealthState by viewModel.samsungHealthState.collectAsState()
    val isStravaConnected by viewModel.isStravaConnected.collectAsState()
    val stravaAthlete by viewModel.stravaAthlete.collectAsState()
    val exercises by viewModel.exercises.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val syncStats by viewModel.syncStats.collectAsState()
    val autoSyncEnabled by viewModel.autoSyncEnabled.collectAsState()

    val exportFolder by viewModel.exportFolder.collectAsState()
    val dailyExportEnabled by viewModel.dailyExportEnabled.collectAsState()
    val lastExport by viewModel.lastExport.collectAsState()
    val isExporting by viewModel.isExporting.collectAsState()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.chooseExportFolder(it) }
    }

    // Show snackbars for messages and errors
    val snackbarHostState = remember { SnackbarHostState() }
    
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    
    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar("错误: $it")
            viewModel.clearError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "HealthSync",
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                actions = {
                    IconButton(onClick = { viewModel.discoverExercises() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "刷新",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (samsungHealthState is ConnectionState.Connected && isStravaConnected && syncStats.pending > 0) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.syncAllPending() },
                    containerColor = StravaOrange,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
                    text = { Text("同步全部 (${syncStats.pending})") }
                )
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }

            // Connection cards
            item {
                ConnectionCard(
                    title = "三星健康",
                    isConnected = samsungHealthState is ConnectionState.Connected,
                    statusText = when (samsungHealthState) {
                        is ConnectionState.Connected -> "已连接"
                        is ConnectionState.Connecting -> "连接中..."
                        is ConnectionState.NotAvailable -> "三星健康不可用"
                        is ConnectionState.Error -> "连接失败"
                        ConnectionState.Disconnected -> "未连接"
                    },
                    brandColor = SamsungHealthBlue,
                    onConnect = { 
                        val activity = context as? android.app.Activity
                        activity?.let { viewModel.connectSamsungHealth(it) }
                    },
                    onDisconnect = { /* Samsung Health doesn't need disconnect */ }
                )
            }

            item {
                ConnectionCard(
                    title = "Strava",
                    isConnected = isStravaConnected,
                    statusText = if (isStravaConnected) {
                        stravaAthlete?.name ?: "已连接"
                    } else "未连接",
                    brandColor = StravaOrange,
                    onConnect = onStravaConnect,
                    onDisconnect = { viewModel.disconnectStrava() }
                )
            }

            // Export to files
            if (samsungHealthState is ConnectionState.Connected) {
                item {
                    ExportCard(
                        folder = exportFolder,
                        isExporting = isExporting,
                        lastExport = lastExport,
                        dailyEnabled = dailyExportEnabled,
                        onChooseFolder = { folderPicker.launch(null) },
                        onExport = { viewModel.exportNow() },
                        onToggleDaily = { viewModel.toggleDailyExport(it) }
                    )
                }
            }

            // Stats card
            if (samsungHealthState is ConnectionState.Connected) {
                item {
                    StatsCard(syncStats)
                }
            }

            // Auto-sync toggle
            if (samsungHealthState is ConnectionState.Connected && isStravaConnected) {
                item {
                    AutoSyncCard(
                        enabled = autoSyncEnabled,
                        onToggle = { enabled -> viewModel.toggleAutoSync(context, enabled) }
                    )
                }
            }

            // Exercise list header
            if (exercises.isNotEmpty()) {
                item {
                    Text(
                        "运动记录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            // Exercise list
            items(exercises) { exercise ->
                ExerciseCard(
                    exercise = exercise,
                    isSyncing = uiState.syncingExerciseId == exercise.samsungHealthId,
                    onSync = { viewModel.syncExercise(exercise.samsungHealthId) },
                    isStravaConnected = isStravaConnected
                )
            }

            // Empty state
            if (exercises.isEmpty() && samsungHealthState is ConnectionState.Connected) {
                item {
                    EmptyState()
                }
            }

            item { Spacer(Modifier.height(80.dp)) }
        }

        // Loading overlay
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun ConnectionCard(
    title: String,
    isConnected: Boolean,
    statusText: String,
    brandColor: Color,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon with brand color
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(brandColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isConnected) Icons.Default.CheckCircle else Icons.Default.Link,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(Modifier.width(16.dp))

            // Title and status
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isConnected) StatusSynced else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Connect/Disconnect button
            if (isConnected) {
                TextButton(onClick = onDisconnect) {
                    Text("断开", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Button(
                    onClick = onConnect,
                    colors = ButtonDefaults.buttonColors(containerColor = brandColor)
                ) {
                    Text("连接")
                }
            }
        }
    }
}

@Composable
fun StatsCard(stats: SyncStats) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StatItem("待同步", stats.pending, StatusPending)
            StatItem("已同步", stats.synced, StatusSynced)
            StatItem("失败", stats.error, StatusError)
        }
    }
}

@Composable
fun StatItem(label: String, count: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            count.toString(),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ExportCard(
    folder: String?,
    isExporting: Boolean,
    lastExport: ExportResult?,
    dailyEnabled: Boolean,
    onChooseFolder: () -> Unit,
    onExport: () -> Unit,
    onToggleDaily: (Boolean) -> Unit
) {
    val timeFormatter = remember { DateTimeFormatter.ofPattern("MM/dd HH:mm") }
    val folderName = remember(folder) {
        folder?.let { DocumentsContract.getTreeDocumentId(Uri.parse(it)).substringAfter(':').ifEmpty { "/" } }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "导出健康数据",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (folderName == null) "将运动、睡眠、步数和心率保存为文件，供 AI 或其他应用使用" else "文件夹：$folderName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            lastExport?.let { result ->
                val time = timeFormatter.format(Instant.ofEpochMilli(result.atMs).atZone(ZoneId.systemDefault()))
                Text(
                    if (result.error == null) "上次导出：$time" else "导出失败（$time）：${result.error}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result.error == null) MaterialTheme.colorScheme.onSurfaceVariant else StatusError
                )
            }

            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (folder != null) {
                    Button(onClick = onExport, enabled = !isExporting) {
                        Text(if (isExporting) "正在导出…" else "立即导出")
                    }
                }
                OutlinedButton(onClick = onChooseFolder, enabled = !isExporting) {
                    Text(if (folder == null) "选择文件夹" else "更换文件夹")
                }
            }

            if (folder != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "每天自动导出",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = dailyEnabled, onCheckedChange = onToggleDaily)
                }
            }
        }
    }
}

@Composable
fun AutoSyncCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Sync,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "自动同步",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "每6小时自动同步新运动",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
fun ExerciseCard(
    exercise: SyncedExerciseEntity,
    isSyncing: Boolean,
    onSync: () -> Unit,
    isStravaConnected: Boolean
) {
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("MM/dd HH:mm")
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Exercise type icon
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.tertiary
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    getExerciseIcon(exercise.exerciseType),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            // Exercise info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    dateFormatter.format(
                        exercise.startTime.atZone(ZoneId.systemDefault())
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                exercise.distanceMeters?.let { distance ->
                    Text(
                        "%.2f km".format(distance / 1000),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Status indicator and sync button
            when {
                isSyncing -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                }
                exercise.syncStatus == SyncStatus.SYNCED -> {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "已同步",
                        tint = StatusSynced
                    )
                }
                exercise.syncStatus == SyncStatus.ERROR -> {
                    IconButton(onClick = onSync, enabled = isStravaConnected) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = "重试",
                            tint = StatusError
                        )
                    }
                }
                else -> {
                    IconButton(onClick = onSync, enabled = isStravaConnected) {
                        Icon(
                            Icons.Default.CloudUpload,
                            contentDescription = "同步",
                            tint = StravaOrange
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.DirectionsRun,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "暂无运动记录",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "点击刷新按钮发现来自三星健康的新运动",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}

@Composable
fun getExerciseIcon(exerciseType: String) = when (exerciseType) {
    "RUNNING", "TREADMILL" -> Icons.Default.DirectionsRun
    "WALKING", "HIKING" -> Icons.Default.DirectionsWalk
    "CYCLING", "MOUNTAIN_BIKING", "INDOOR_CYCLING" -> Icons.Default.DirectionsBike
    "SWIMMING", "POOL_SWIMMING", "OPEN_WATER_SWIMMING" -> Icons.Default.Pool
    "STRENGTH_TRAINING" -> Icons.Default.FitnessCenter
    "YOGA", "PILATES" -> Icons.Default.SelfImprovement
    else -> Icons.Default.SportsScore
}
