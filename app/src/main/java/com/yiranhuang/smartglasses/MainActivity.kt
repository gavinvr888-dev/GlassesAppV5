package com.yiranhuang.smartglasses

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var bluetoothManager: BluetoothManager

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.all { it.value }) {
            bluetoothManager.startScan()
        } else {
            Toast.makeText(this, "需要蓝牙和位置权限才能扫描设备", Toast.LENGTH_LONG).show()
        }
    }
    
    private val bluetoothEnableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            checkPermissionsAndScan()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bluetoothManager = BluetoothManager(this)
        
        setContent {
            AppTheme {
                MainScreen(
                    bluetoothManager = bluetoothManager,
                    onScanClick = { checkPermissionsAndScan() }
                )
            }
        }
    }

    private fun checkPermissionsAndScan() {
        // 检查蓝牙是否开启
        if (!bluetoothManager.isBluetoothEnabled()) {
            bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        
        // 获取需要的权限
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
        
        // 检查权限
        val needPermissions = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        
        if (needPermissions.isEmpty()) {
            bluetoothManager.startScan()
        } else {
            permissionLauncher.launch(needPermissions.toTypedArray())
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        bluetoothManager.release()
    }
}

// 颜色常量
object AppColors {
    val BgStart = Color(0xFF1A1A2E)
    val BgEnd = Color(0xFF0D0D1A)
    val CardBg = Color(0x15FFFFFF)
    val Blue = Color(0xFF3B82F6)
    val Green = Color(0xFF22C55E)
    val Orange = Color(0xFFF97316)
    val Red = Color(0xFFEF4444)
    val Purple = Color(0xFF8B5CF6)
    val Cyan = Color(0xFF06B6D4)
    val Gray = Color(0xFF6B7280)
    val TextPrimary = Color.White
    val TextSecondary = Color(0xFF9CA3AF)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AppColors.Blue,
            secondary = AppColors.Cyan,
            background = AppColors.BgEnd,
            surface = AppColors.CardBg
        ),
        content = content
    )
}

@Composable
fun MainScreen(bluetoothManager: BluetoothManager, onScanClick: () -> Unit) {
    val connectionState by bluetoothManager.connectionState.collectAsStateWithLifecycle()
    val devices by bluetoothManager.discoveredDevices.collectAsStateWithLifecycle()
    val connectedDevice by bluetoothManager.connectedDevice.collectAsStateWithLifecycle()
    val timeSyncStatus by bluetoothManager.timeSyncStatus.collectAsStateWithLifecycle()
    val autoSyncEnabled by bluetoothManager.autoTimeSyncEnabled.collectAsStateWithLifecycle()
    val lastError by bluetoothManager.lastError.collectAsStateWithLifecycle()

    var showDialog by remember { mutableStateOf(false) }
    var dialogTitle by remember { mutableStateOf("") }
    var dialogMessage by remember { mutableStateOf("") }
    var dialogIsSuccess by remember { mutableStateOf(false) }
    var isSendingLyrics by remember { mutableStateOf(false) }
    var isSyncingTime by remember { mutableStateOf(false) }
    
    // 示例歌词
    val sampleLyrics = "Don't stop believin', hold on to that feelin'. — Journey"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(AppColors.BgStart, AppColors.BgEnd)))
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 标题
            item {
                Text(
                    text = "智能眼镜",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            
            // 连接状态卡片
            item {
                ConnectionStatusCard(
                    state = connectionState,
                    deviceName = connectedDevice?.name,
                    signalStrength = connectedDevice?.signalStrength
                )
            }
            
            // 错误提示
            lastError?.let { error ->
                item { ErrorBanner(message = error) }
            }
            
            // 扫描/断开按钮
            item {
                ScanButton(
                    state = connectionState,
                    onScan = onScanClick,
                    onStop = { bluetoothManager.stopScan() },
                    onDisconnect = { bluetoothManager.disconnect() }
                )
            }
            
            // 设备列表（未连接时显示）
            if (devices.isNotEmpty() && connectionState != ConnectionState.CONNECTED) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Bluetooth, null, tint = AppColors.Blue)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "发现的设备",
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.TextPrimary
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${devices.size}个",
                            fontSize = 14.sp,
                            color = AppColors.TextSecondary
                        )
                    }
                }
                
                items(devices) { device ->
                    DeviceItem(
                        device = device,
                        isConnecting = connectionState == ConnectionState.CONNECTING,
                        onClick = { bluetoothManager.connect(device) }
                    )
                }
            }
            
            // 已连接时显示功能区
            if (connectionState == ConnectionState.CONNECTED) {
                // 歌词同步卡片
                item {
                    LyricsSyncCard(
                        lyrics = sampleLyrics,
                        isSending = isSendingLyrics,
                        onSend = {
                            isSendingLyrics = true
                            bluetoothManager.sendLyrics(sampleLyrics) { result ->
                                isSendingLyrics = false
                                when (result) {
                                    is SendResult.Success -> {
                                        dialogTitle = "发送成功"
                                        dialogMessage = "歌词已成功发送到眼镜"
                                        dialogIsSuccess = true
                                    }
                                    is SendResult.Failure -> {
                                        dialogTitle = "发送失败"
                                        dialogMessage = result.error
                                        dialogIsSuccess = false
                                    }
                                }
                                showDialog = true
                            }
                        }
                    )
                }
                
                // 时间同步卡片
                item {
                    TimeSyncCard(
                        syncStatus = timeSyncStatus,
                        autoSyncEnabled = autoSyncEnabled,
                        isSyncing = isSyncingTime,
                        onToggleAutoSync = { bluetoothManager.setAutoTimeSyncEnabled(it) },
                        onSync = {
                            isSyncingTime = true
                            bluetoothManager.syncTime { result ->
                                isSyncingTime = false
                                when (result) {
                                    is SendResult.Success -> {
                                        dialogTitle = "同步成功"
                                        dialogMessage = "时间已成功同步到眼镜\n${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}"
                                        dialogIsSuccess = true
                                    }
                                    is SendResult.Failure -> {
                                        dialogTitle = "同步失败"
                                        dialogMessage = result.error
                                        dialogIsSuccess = false
                                    }
                                }
                                showDialog = true
                            }
                        }
                    )
                }
            }
            
            // 底部间距
            item { Spacer(Modifier.height(32.dp)) }
        }
    }

    // 结果对话框
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            icon = {
                Icon(
                    imageVector = if (dialogIsSuccess) Icons.Default.CheckCircle else Icons.Default.Error,
                    contentDescription = null,
                    tint = if (dialogIsSuccess) AppColors.Green else AppColors.Red,
                    modifier = Modifier.size(48.dp)
                )
            },
            title = {
                Text(
                    dialogTitle,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Text(
                    dialogMessage,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("确定")
                }
            },
            containerColor = AppColors.BgStart
        )
    }
}

@Composable
fun ConnectionStatusCard(state: ConnectionState, deviceName: String?, signalStrength: String?) {
    val statusColor = when (state) {
        ConnectionState.DISCONNECTED -> AppColors.Gray
        ConnectionState.SCANNING -> AppColors.Blue
        ConnectionState.CONNECTING, ConnectionState.DISCONNECTING -> AppColors.Orange
        ConnectionState.CONNECTED -> AppColors.Green
    }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 图标
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .clip(CircleShape)
                    .background(statusColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state == ConnectionState.CONNECTED) 
                        Icons.Default.BluetoothConnected 
                    else 
                        Icons.Default.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = statusColor
                )
            }
            
            Spacer(Modifier.height(16.dp))
            
            // 状态文字
            Text(
                text = state.description,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = statusColor
            )
            
            // 设备名
            deviceName?.let {
                Text(
                    text = it,
                    fontSize = 14.sp,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            
            // 信号强度
            signalStrength?.let {
                Text(
                    text = "信号: $it",
                    fontSize = 12.sp,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
fun ErrorBanner(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.Orange.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Warning, null, tint = AppColors.Orange)
            Spacer(Modifier.width(12.dp))
            Text(message, color = AppColors.TextPrimary, fontSize = 14.sp)
        }
    }
}

@Composable
fun ScanButton(
    state: ConnectionState,
    onScan: () -> Unit,
    onStop: () -> Unit,
    onDisconnect: () -> Unit
) {
    val isConnected = state == ConnectionState.CONNECTED
    val isScanning = state == ConnectionState.SCANNING
    
    Button(
        onClick = {
            when {
                isConnected -> onDisconnect()
                isScanning -> onStop()
                else -> onScan()
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isConnected) AppColors.Red else AppColors.Blue
        )
    ) {
        if (isScanning) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(12.dp))
        } else {
            Icon(
                imageVector = if (isConnected) Icons.Default.Close else Icons.Default.Search,
                contentDescription = null
            )
            Spacer(Modifier.width(8.dp))
        }
        
        Text(
            text = when {
                isConnected -> "断开连接"
                isScanning -> "扫描中..."
                else -> "搜索眼镜"
            },
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun DeviceItem(device: BleDevice, isConnecting: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isConnecting) { onClick() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 设备图标
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(AppColors.Blue.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Bluetooth,
                    contentDescription = null,
                    tint = AppColors.Blue
                )
            }
            
            Spacer(Modifier.width(12.dp))
            
            // 设备信息
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.TextPrimary
                )
                Row {
                    Text(
                        text = "信号: ${device.signalStrength}",
                        fontSize = 12.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${device.rssi} dBm",
                        fontSize = 12.sp,
                        color = AppColors.TextSecondary
                    )
                }
            }
            
            // 右侧指示器
            if (isConnecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = AppColors.Blue,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = AppColors.TextSecondary
                )
            }
        }
    }
}

@Composable
fun LyricsSyncCard(lyrics: String, isSending: Boolean, onSend: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 标题
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.MusicNote, null, tint = AppColors.Purple)
                Spacer(Modifier.width(8.dp))
                Text(
                    "歌词同步",
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary
                )
            }
            
            Spacer(Modifier.height(16.dp))
            
            // 歌词内容
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.Purple.copy(alpha = 0.1f))
            ) {
                Text(
                    text = lyrics,
                    modifier = Modifier.padding(16.dp),
                    color = AppColors.TextPrimary.copy(alpha = 0.9f)
                )
            }
            
            Spacer(Modifier.height(16.dp))
            
            // 发送按钮
            Button(
                onClick = onSend,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Purple),
                enabled = !isSending
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (isSending) "发送中..." else "同步歌词到眼镜")
            }
        }
    }
}

@Composable
fun TimeSyncCard(
    syncStatus: TimeSyncStatus,
    autoSyncEnabled: Boolean,
    isSyncing: Boolean,
    onToggleAutoSync: (Boolean) -> Unit,
    onSync: () -> Unit
) {
    var currentTime by remember { mutableStateOf(Date()) }
    
    // 每秒更新时间
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = Date()
            delay(1000)
        }
    }
    
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val dateFormat = remember { SimpleDateFormat("yyyy年MM月dd日 EEEE", Locale.CHINESE) }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AccessTime, null, tint = AppColors.Cyan)
                Spacer(Modifier.width(8.dp))
                Text(
                    "时间同步",
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                
                // 自动同步状态指示
                if (autoSyncEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when (syncStatus) {
                                        is TimeSyncStatus.Success -> AppColors.Green
                                        is TimeSyncStatus.Syncing -> AppColors.Orange
                                        is TimeSyncStatus.Failed -> AppColors.Red
                                        else -> AppColors.Gray
                                    }
                                )
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("自动", fontSize = 12.sp, color = AppColors.TextSecondary)
                    }
                }
            }
            
            Spacer(Modifier.height(12.dp))
            
            // 同步状态提示
            if (syncStatus.isSuccess) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = AppColors.Green.copy(alpha = 0.1f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp, 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = AppColors.Green,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            syncStatus.description,
                            fontSize = 14.sp,
                            color = AppColors.Green
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            
            // 当前时间显示
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.Cyan.copy(alpha = 0.1f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = timeFormat.format(currentTime),
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Light,
                        fontFamily = FontFamily.Monospace,
                        color = AppColors.TextPrimary
                    )
                    Text(
                        text = dateFormat.format(currentTime),
                        fontSize = 14.sp,
                        color = AppColors.TextSecondary
                    )
                }
            }
            
            Spacer(Modifier.height(16.dp))
            
            // 自动同步开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Sync,
                    null,
                    tint = AppColors.Cyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "连接时自动同步时间",
                    fontSize = 14.sp,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = autoSyncEnabled,
                    onCheckedChange = onToggleAutoSync,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AppColors.Cyan
                    )
                )
            }
            
            Spacer(Modifier.height(16.dp))
            
            // 手动同步按钮
            val syncing = isSyncing || syncStatus is TimeSyncStatus.Syncing
            Button(
                onClick = onSync,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Cyan),
                enabled = !syncing
            ) {
                if (syncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = when {
                        syncing -> "同步中..."
                        syncStatus.isSuccess -> "重新同步时间"
                        else -> "同步时间到眼镜"
                    }
                )
            }
        }
    }
}
