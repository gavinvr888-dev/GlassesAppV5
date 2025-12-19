package com.yiranhuang.smartglasses

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BleDevice(
    val device: BluetoothDevice,
    val name: String,
    val address: String,
    val rssi: Int
) {
    val signalStrength: String
        get() = when {
            rssi >= -50 -> "强"
            rssi >= -70 -> "中"
            else -> "弱"
        }
}

enum class ConnectionState {
    DISCONNECTED, SCANNING, CONNECTING, CONNECTED, DISCONNECTING;

    val description: String
        get() = when (this) {
            DISCONNECTED -> "未连接"
            SCANNING -> "扫描中..."
            CONNECTING -> "连接中..."
            CONNECTED -> "已连接"
            DISCONNECTING -> "断开中..."
        }
}

sealed class TimeSyncStatus {
    data object Idle : TimeSyncStatus()
    data object Syncing : TimeSyncStatus()
    data class Success(val time: Date) : TimeSyncStatus()
    data class Failed(val error: String) : TimeSyncStatus()

    val description: String
        get() = when (this) {
            is Idle -> "未同步"
            is Syncing -> "同步中..."
            is Success -> "已同步 ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(time)}"
            is Failed -> "同步失败"
        }

    val isSuccess: Boolean get() = this is Success
}

sealed class SendResult {
    data object Success : SendResult()
    data class Failure(val error: String) : SendResult()
}

@SuppressLint("MissingPermission")
class BluetoothManager(private val context: Context) {
    
    companion object {
        private const val TAG = "SmartGlassesBT"
        private const val DEFAULT_MTU = 20
    }
    
    private val btAdapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter
    private val scanner get() = btAdapter?.bluetoothLeScanner
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val handler = Handler(Looper.getMainLooper())
    
    private var sendCallback: ((SendResult) -> Unit)? = null
    private var sendQueue: MutableList<ByteArray> = mutableListOf()
    private var isSending = false
    private var currentMtu = DEFAULT_MTU

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<BleDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<BleDevice>> = _discoveredDevices.asStateFlow()

    private val _connectedDevice = MutableStateFlow<BleDevice?>(null)
    val connectedDevice: StateFlow<BleDevice?> = _connectedDevice.asStateFlow()

    private val _timeSyncStatus = MutableStateFlow<TimeSyncStatus>(TimeSyncStatus.Idle)
    val timeSyncStatus: StateFlow<TimeSyncStatus> = _timeSyncStatus.asStateFlow()

    private val _autoTimeSyncEnabled = MutableStateFlow(true)
    val autoTimeSyncEnabled: StateFlow<Boolean> = _autoTimeSyncEnabled.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun isBluetoothEnabled(): Boolean = btAdapter?.isEnabled == true

    fun setAutoTimeSyncEnabled(enabled: Boolean) {
        _autoTimeSyncEnabled.value = enabled
    }

    fun startScan() {
        if (!isBluetoothEnabled()) {
            _lastError.value = "请打开蓝牙"
            return
        }
        _discoveredDevices.value = emptyList()
        _connectionState.value = ConnectionState.SCANNING
        _lastError.value = null
        
        Log.d(TAG, "开始扫描...")
        
        scanner?.startScan(
            null,
            ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build(),
            scanCallback
        )
        
        handler.postDelayed({
            if (_connectionState.value == ConnectionState.SCANNING) {
                stopScan()
            }
        }, 15000)
    }

    fun stopScan() {
        Log.d(TAG, "停止扫描")
        try {
            scanner?.stopScan(scanCallback)
        } catch (e: Exception) {
            Log.e(TAG, "停止扫描异常: ${e.message}")
        }
        if (_connectionState.value == ConnectionState.SCANNING) {
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    fun connect(device: BleDevice) {
        if (!isBluetoothEnabled()) {
            _lastError.value = "请打开蓝牙"
            return
        }
        
        Log.d(TAG, "连接: ${device.name} [${device.address}]")
        
        stopScan()
        _connectionState.value = ConnectionState.CONNECTING
        _lastError.value = null
        
        handler.postDelayed({
            if (_connectionState.value == ConnectionState.CONNECTING) {
                disconnect()
                _lastError.value = "连接超时"
                _connectionState.value = ConnectionState.DISCONNECTED
            }
        }, 30000)
        
        gatt = device.device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        Log.d(TAG, "断开连接")
        _connectionState.value = ConnectionState.DISCONNECTING
        gatt?.disconnect()
    }

    /**
     * 发送歌词到眼镜 - 通过BLE发送UTF-8文本
     */
    fun sendLyrics(lyrics: String, cb: (SendResult) -> Unit) {
        if (_connectionState.value != ConnectionState.CONNECTED) {
            cb(SendResult.Failure("未连接设备"))
            return
        }
        
        val char = writeChar
        if (char == null) {
            cb(SendResult.Failure("设备不支持"))
            return
        }
        
        Log.d(TAG, "发送歌词: $lyrics")
        val data = lyrics.toByteArray(Charsets.UTF_8)
        sendDataInternal(data, char, cb)
    }

    /**
     * 同步手机系统时间到眼镜 - 通过BLE蓝牙发送
     */
    fun syncTime(cb: ((SendResult) -> Unit)? = null) {
        if (_connectionState.value != ConnectionState.CONNECTED) {
            _timeSyncStatus.value = TimeSyncStatus.Failed("未连接")
            cb?.invoke(SendResult.Failure("未连接设备"))
            return
        }
        
        val char = writeChar
        if (char == null) {
            _timeSyncStatus.value = TimeSyncStatus.Failed("不支持")
            cb?.invoke(SendResult.Failure("设备不支持"))
            return
        }
        
        _timeSyncStatus.value = TimeSyncStatus.Syncing
        
        // 获取当前手机系统时间
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        
        // 时间字符串格式: "20251219 143025" (紧凑格式，15字节)
        val timeStr = String.format(
            Locale.US, 
            "%04d%02d%02d %02d%02d%02d",
            year, month, day, hour, minute, second
        )
        
        Log.d(TAG, "同步时间: $timeStr")
        
        val data = timeStr.toByteArray(Charsets.UTF_8)
        
        sendDataInternal(data, char) { result ->
            handler.post {
                when (result) {
                    is SendResult.Success -> {
                        _timeSyncStatus.value = TimeSyncStatus.Success(Date())
                        Log.d(TAG, "时间同步成功!")
                    }
                    is SendResult.Failure -> {
                        _timeSyncStatus.value = TimeSyncStatus.Failed(result.error)
                        Log.e(TAG, "时间同步失败: ${result.error}")
                    }
                }
                cb?.invoke(result)
            }
        }
    }

    private fun autoSync() {
        if (_autoTimeSyncEnabled.value) {
            handler.postDelayed({
                if (_connectionState.value == ConnectionState.CONNECTED) {
                    Log.d(TAG, "自动同步时间...")
                    syncTime()
                }
            }, 1000)
        }
    }

    /**
     * 内部发送数据方法 - 支持分包
     */
    @Suppress("DEPRECATION")
    private fun sendDataInternal(
        data: ByteArray, 
        char: BluetoothGattCharacteristic, 
        cb: (SendResult) -> Unit
    ) {
        val g = gatt
        if (g == null) {
            cb(SendResult.Failure("连接已断开"))
            return
        }
        
        Log.d(TAG, "发送 ${data.size} 字节, MTU=$currentMtu")
        
        if (data.size <= currentMtu) {
            // 单包发送
            sendCallback = cb
            char.value = data
            char.writeType = getWriteType(char)
            
            val ok = g.writeCharacteristic(char)
            Log.d(TAG, "单包发送: $ok")
            
            if (!ok) {
                sendCallback = null
                cb(SendResult.Failure("发送失败"))
                return
            }
            
            if (char.writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
                handler.postDelayed({
                    sendCallback?.invoke(SendResult.Success)
                    sendCallback = null
                }, 200)
            }
            
            handler.postDelayed({
                sendCallback?.let {
                    it.invoke(SendResult.Failure("超时"))
                    sendCallback = null
                }
            }, 5000)
        } else {
            // 分包发送
            sendCallback = cb
            sendQueue.clear()
            
            var offset = 0
            while (offset < data.size) {
                val end = minOf(offset + currentMtu, data.size)
                sendQueue.add(data.copyOfRange(offset, end))
                offset = end
            }
            
            Log.d(TAG, "分 ${sendQueue.size} 包发送")
            isSending = true
            sendNextPacket(char)
        }
    }
    
    @Suppress("DEPRECATION")
    private fun sendNextPacket(char: BluetoothGattCharacteristic) {
        val g = gatt
        if (g == null || sendQueue.isEmpty()) {
            isSending = false
            sendCallback?.invoke(SendResult.Success)
            sendCallback = null
            return
        }
        
        val packet = sendQueue.removeAt(0)
        char.value = packet
        char.writeType = getWriteType(char)
        
        val ok = g.writeCharacteristic(char)
        Log.d(TAG, "发送包 ${packet.size}字节, 剩余${sendQueue.size}包: $ok")
        
        if (!ok) {
            sendQueue.clear()
            isSending = false
            sendCallback?.invoke(SendResult.Failure("发送失败"))
            sendCallback = null
            return
        }
        
        if (char.writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
            handler.postDelayed({
                if (sendQueue.isEmpty()) {
                    isSending = false
                    sendCallback?.invoke(SendResult.Success)
                    sendCallback = null
                } else {
                    sendNextPacket(char)
                }
            }, 50)
        }
    }
    
    private fun getWriteType(char: BluetoothGattCharacteristic): Int {
        return if ((char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
    }

    private fun cleanup() {
        handler.removeCallbacksAndMessages(null)
        writeChar = null
        sendCallback = null
        sendQueue.clear()
        isSending = false
        currentMtu = DEFAULT_MTU
        try { gatt?.close() } catch (_: Exception) {}
        gatt = null
        _connectedDevice.value = null
        _connectionState.value = ConnectionState.DISCONNECTED
        _timeSyncStatus.value = TimeSyncStatus.Idle
    }
    
    private fun findWritableCharacteristic(gatt: BluetoothGatt): BluetoothGattCharacteristic? {
        Log.d(TAG, "查找可写特征...")
        
        val knownServiceUUIDs = listOf(
            "6E400001-B5A3-F393-E0A9-E50E24DCCA9E",
            "0000FFE0-0000-1000-8000-00805F9B34FB",
            "0000FFF0-0000-1000-8000-00805F9B34FB",
        )
        
        for (uuidStr in knownServiceUUIDs) {
            try {
                val service = gatt.getService(UUID.fromString(uuidStr))
                if (service != null) {
                    for (char in service.characteristics) {
                        if (isWritable(char)) {
                            Log.d(TAG, "使用已知特征: ${char.uuid}")
                            return char
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        
        for (service in gatt.services) {
            val svcUuid = service.uuid.toString().uppercase()
            if (svcUuid.startsWith("00001800") || 
                svcUuid.startsWith("00001801") ||
                svcUuid.startsWith("0000180A")) {
                continue
            }
            
            for (char in service.characteristics) {
                if (isWritable(char)) {
                    Log.d(TAG, "使用特征: ${char.uuid}")
                    return char
                }
            }
        }
        
        for (service in gatt.services) {
            for (char in service.characteristics) {
                if (isWritable(char)) {
                    Log.d(TAG, "备选特征: ${char.uuid}")
                    return char
                }
            }
        }
        
        return null
    }
    
    private fun isWritable(char: BluetoothGattCharacteristic): Boolean {
        val props = char.properties
        return (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
               (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            val name = device.name ?: return
            
            val bleDevice = BleDevice(device, name, device.address, result.rssi)
            val list = _discoveredDevices.value.toMutableList()
            val idx = list.indexOfFirst { it.address == bleDevice.address }
            
            if (idx >= 0) list[idx] = bleDevice else {
                list.add(bleDevice)
                Log.d(TAG, "发现: $name")
            }
            
            _discoveredDevices.value = list.sortedByDescending { it.rssi }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "扫描失败: $errorCode")
            _connectionState.value = ConnectionState.DISCONNECTED
            _lastError.value = "扫描失败"
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            Log.d(TAG, "连接状态: status=$status, state=$newState")
            handler.removeCallbacksAndMessages(null)
            
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.d(TAG, "已连接，请求MTU...")
                    g.requestMtu(512)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (status != BluetoothGatt.GATT_SUCCESS && 
                        _connectionState.value == ConnectionState.CONNECTING) {
                        handler.post { _lastError.value = "连接失败" }
                    }
                    cleanup()
                }
            }
        }
        
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            Log.d(TAG, "MTU: $mtu")
            if (status == BluetoothGatt.GATT_SUCCESS) {
                currentMtu = mtu - 3
            }
            handler.postDelayed({ g.discoverServices() }, 500)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            Log.d(TAG, "服务发现: status=$status")
            
            if (status != BluetoothGatt.GATT_SUCCESS) {
                handler.post { _lastError.value = "服务发现失败" }
                disconnect()
                return
            }
            
            writeChar = findWritableCharacteristic(g)
            
            if (writeChar != null) {
                Log.d(TAG, "连接成功!")
                handler.post {
                    _connectedDevice.value = _discoveredDevices.value.firstOrNull { 
                        it.address == g.device.address 
                    }
                    _connectionState.value = ConnectionState.CONNECTED
                    _lastError.value = null
                    autoSync()
                }
            } else {
                handler.post { _lastError.value = "设备不兼容" }
                disconnect()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            Log.d(TAG, "写入回调: $status")
            handler.post {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (isSending && sendQueue.isNotEmpty()) {
                        handler.postDelayed({ sendNextPacket(c) }, 20)
                    } else {
                        isSending = false
                        sendCallback?.invoke(SendResult.Success)
                        sendCallback = null
                    }
                } else {
                    sendQueue.clear()
                    isSending = false
                    sendCallback?.invoke(SendResult.Failure("写入失败"))
                    sendCallback = null
                }
            }
        }
    }

    fun release() {
        stopScan()
        cleanup()
    }
}
