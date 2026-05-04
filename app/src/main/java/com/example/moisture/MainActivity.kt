package com.example.moisture

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {
    private data class CooldownOption(val seconds: Int, val label: String)

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bluetoothSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private var inputStream: InputStream? = null
    private var toneGenerator: ToneGenerator? = null
    private var mediaPlayer: MediaPlayer? = null
    private var isConnected = false
    private var soundAlertTargetIsWet = false
    private var currentSoilIsWet: Boolean? = null
    private var customAudioUri: Uri? = null
    private var isAlertSoundActive = false
    private var activeAlertStateIsWet: Boolean? = null
    private var isUsingDefaultAlertTone = false
    private var isLogsDrawerOpen = false
    private var logsDragStartY = 0f
    private val alertHandler = Handler(Looper.getMainLooper())
    private val repeatedToneRunnable = object : Runnable {
        override fun run() {
            if (!isAlertSoundActive || !isUsingDefaultAlertTone) return
            playDefaultAlertTone()
            alertHandler.postDelayed(this, soundRepeatIntervalMs)
        }
    }

    private lateinit var tvStatus: TextView
    private lateinit var imgSoilMascot: ImageView
    private lateinit var tvSoilState: TextView
    private lateinit var tvCooldownCountdown: TextView
    private lateinit var tvMoisture: TextView
    private lateinit var tvDryness: TextView
    private lateinit var tvLogs: TextView
    private lateinit var svLogs: ScrollView
    private lateinit var switchSoundAlert: SwitchCompat
    private lateinit var soundAlertGroup: RadioGroup
    private lateinit var btnChooseAudio: Button
    private lateinit var btnClearAudio: Button
    private lateinit var btnToggleLogs: Button
    private lateinit var btnAppInfo: Button
    private lateinit var btnConnect: Button
    private lateinit var tvAudioName: TextView
    private lateinit var spinnerCooldown: Spinner
    private lateinit var logsDrawer: View
    private lateinit var logsDragHandle: View
    private lateinit var logsSheetHeader: View

    private val bluetoothModuleLabel = "HC-05/HC-06"
    private val connectButtonLabel = "Connect"
    private val supportedBluetoothModuleNames = setOf("HC05", "HC06", "LINVOR")
    private val permissionRequestCode = 1001
    private val audioPickerRequestCode = 2001
    private val soundPrefsName = "sound_alert"
    private val customAudioUriKey = "custom_audio_uri"
    private val soundRepeatIntervalMs = 900L
    private val myUUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val cooldownOptions = (30..300 step 30).map { seconds ->
        CooldownOption(seconds, formatCooldownLabel(seconds))
    }
    private val percentWetThreshold = 50
    private val rawSensorWetThreshold = 500
    private val rawSensorMaxValue = 1023
    private var selectedCooldownSeconds = 30
    private var isCooldownSelectionInitialized = false
    private var isUpdatingCooldownSelection = false
    private var cooldownEndTimeMs = 0L
    private val wetDryPattern = Regex("\\b(wet|dry)\\b", RegexOption.IGNORE_CASE)
    private val numberOnlyPattern = Regex("^\\d{1,4}$")
    private val fullReadingPattern = Regex(
        "\\bmoisture\\s*[:=]\\s*(\\d{1,4})\\s*%?\\s*(?:\\||,|-)?\\s*dryness\\s*[:=]\\s*(\\d{1,4})\\s*%?",
        RegexOption.IGNORE_CASE
    )
    private val shortReadingPattern = Regex(
        "\\bm\\s*[:=]\\s*(\\d{1,4})\\s*%?\\s*(?:\\||,|-)?\\s*d\\s*[:=]\\s*(\\d{1,4})\\s*%?",
        RegexOption.IGNORE_CASE
    )
    private val moisturePattern = Regex("\\b(?:m|moisture)\\s*[:=]\\s*(\\d{1,4})\\s*%?", RegexOption.IGNORE_CASE)
    private val drynessPattern = Regex("\\b(?:d|dryness)\\s*[:=]\\s*(\\d{1,4})\\s*%?", RegexOption.IGNORE_CASE)
    private val cooldownPattern = Regex("\\bc\\s*[:=]\\s*(\\d{1,4})\\s*s?\\b", RegexOption.IGNORE_CASE)
    private val rawSensorPattern = Regex(
        "\\b(?:sensor|soil|raw|analog|reading|value)\\s*[:=]\\s*(\\d{1,4})\\b",
        RegexOption.IGNORE_CASE
    )
    private val cooldownTickRunnable = object : Runnable {
        override fun run() {
            val remainingMs = cooldownEndTimeMs - System.currentTimeMillis()
            if (remainingMs <= 0L) {
                cooldownEndTimeMs = 0L
                refreshCooldownIdleText()
                return
            }

            val remainingSeconds = ((remainingMs + 999L) / 1000L).toInt()
            val minutes = remainingSeconds / 60
            val seconds = remainingSeconds % 60
            tvCooldownCountdown.text = "Cooldown: $minutes:${seconds.toString().padStart(2, '0')} left"
            tvCooldownCountdown.setTextColor(getColor(R.color.status_connected))
            alertHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        imgSoilMascot = findViewById(R.id.imgSoilMascot)
        tvSoilState = findViewById(R.id.tvSoilState)
        tvCooldownCountdown = findViewById(R.id.tvCooldownCountdown)
        tvMoisture = findViewById(R.id.tvMoisture)
        tvDryness = findViewById(R.id.tvDryness)
        tvLogs = findViewById(R.id.tvLogs)
        svLogs = findViewById(R.id.svLogs)
        switchSoundAlert = findViewById(R.id.switchSoundAlert)
        soundAlertGroup = findViewById(R.id.soundAlertGroup)
        btnChooseAudio = findViewById(R.id.btnChooseAudio)
        btnClearAudio = findViewById(R.id.btnClearAudio)
        btnToggleLogs = findViewById(R.id.btnToggleLogs)
        btnAppInfo = findViewById(R.id.btnAppInfo)
        tvAudioName = findViewById(R.id.tvAudioName)
        spinnerCooldown = findViewById(R.id.spinnerCooldown)
        logsDrawer = findViewById(R.id.logsDrawer)
        logsDragHandle = findViewById(R.id.logsDragHandle)
        logsSheetHeader = findViewById(R.id.logsSheetHeader)

        val btnOn = findViewById<Button>(R.id.btnOn)
        val btnOff = findViewById<Button>(R.id.btnOff)
        btnConnect = findViewById(R.id.btnConnect)

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
        toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        loadSelectedAudio()
        setupSoundAlertControls()
        setupLogsDrawerControls()
        setupAppInfo()
        setupCooldownDropdown()
        stylePumpButtons(btnOn, btnOff)
        refreshCooldownIdleText()
        refreshConnectButton()

        btnConnect.setOnClickListener {
            if (isConnected) {
                disconnect()
            } else {
                setLogsDrawerOpen(true)
                addLog("Checking permissions...")
                checkPermissionsAndConnect()
            }
        }

        btnOn.setOnClickListener {
            sendCommand("1", "Pump ON")
        }

        btnOff.setOnClickListener {
            sendCommand("0", "Pump OFF")
            if (isConnected) {
                startCooldownCountdown()
            }
        }
    }

    private fun stylePumpButtons(btnOn: Button, btnOff: Button) {
        btnOn.text = "Pump ON"
        btnOn.setTextColor(getColor(R.color.white))

        btnOff.text = "Pump OFF"
        btnOff.setTextColor(getColor(R.color.white))
    }

    private fun setupCooldownDropdown() {
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            cooldownOptions.map { it.label }
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinnerCooldown.adapter = adapter

        val defaultIndex = cooldownOptions.indexOfFirst { it.seconds == selectedCooldownSeconds }.coerceAtLeast(0)
        isUpdatingCooldownSelection = true
        spinnerCooldown.setSelection(defaultIndex, false)
        isUpdatingCooldownSelection = false

        spinnerCooldown.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = cooldownOptions.getOrNull(position) ?: return
                selectedCooldownSeconds = selected.seconds

                if (!isCooldownSelectionInitialized) {
                    isCooldownSelectionInitialized = true
                    return
                }

                if (isUpdatingCooldownSelection) return

                if (isConnected) {
                    sendCommand("C${selected.seconds}", "Cooldown ${selected.label}")
                } else {
                    addLog("Cooldown set to ${selected.label}. Connect to apply.")
                }

                if (cooldownEndTimeMs == 0L) {
                    refreshCooldownIdleText()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun applySelectedCooldown() {
        if (!isConnected) return
        sendCommand("C$selectedCooldownSeconds", "Cooldown ${formatCooldownLabel(selectedCooldownSeconds)}")
    }

    private fun syncCooldownSelectionFromDevice(seconds: Int) {
        if (seconds !in 30..300 || selectedCooldownSeconds == seconds) return
        val matchingIndex = cooldownOptions.indexOfFirst { it.seconds == seconds }
        if (matchingIndex < 0) return

        selectedCooldownSeconds = seconds
        isUpdatingCooldownSelection = true
        spinnerCooldown.setSelection(matchingIndex, false)
        isUpdatingCooldownSelection = false

        if (cooldownEndTimeMs == 0L) {
            refreshCooldownIdleText()
        }
    }

    private fun formatCooldownLabel(seconds: Int): String {
        if (seconds < 60) return "${seconds}s"
        val minutes = seconds / 60
        val remainingSeconds = seconds % 60
        return "$minutes:${remainingSeconds.toString().padStart(2, '0')}"
    }

    private fun refreshCooldownIdleText() {
        if (!::tvCooldownCountdown.isInitialized) return
        tvCooldownCountdown.text = "Cooldown: READY - ${formatCooldownLabel(selectedCooldownSeconds)}"
        tvCooldownCountdown.setTextColor(getColor(R.color.text_secondary))
    }

    private fun startCooldownCountdown() {
        if (!::tvCooldownCountdown.isInitialized || selectedCooldownSeconds <= 0) return
        cooldownEndTimeMs = System.currentTimeMillis() + (selectedCooldownSeconds * 1000L)
        alertHandler.removeCallbacks(cooldownTickRunnable)
        cooldownTickRunnable.run()
    }

    private fun resetCooldownCountdown() {
        cooldownEndTimeMs = 0L
        alertHandler.removeCallbacks(cooldownTickRunnable)
        refreshCooldownIdleText()
    }

    private fun setupLogsDrawerControls() {
        btnToggleLogs.setOnClickListener {
            setLogsDrawerOpen(!isLogsDrawerOpen)
        }

        logsDragHandle.setOnTouchListener { _, event ->
            handleLogsDrag(event)
        }

        logsSheetHeader.setOnTouchListener { _, event ->
            handleLogsDrag(event)
        }
    }

    private fun handleLogsDrag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                logsDragStartY = event.rawY
                logsDrawer.animate().cancel()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dragDistance = (event.rawY - logsDragStartY).coerceAtLeast(0f)
                logsDrawer.translationY = dragDistance
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val dragDistance = event.rawY - logsDragStartY
                if (dragDistance > resources.displayMetrics.density * 72f) {
                    setLogsDrawerOpen(false)
                } else {
                    logsDrawer.animate()
                        .translationY(0f)
                        .setDuration(160L)
                        .start()
                }
                return true
            }
        }
        return false
    }

    private fun setLogsDrawerOpen(isOpen: Boolean, animate: Boolean = true) {
        val targetVisibility = if (isOpen) View.VISIBLE else View.GONE
        if (isOpen == isLogsDrawerOpen && logsDrawer.visibility == targetVisibility) return

        isLogsDrawerOpen = isOpen
        btnToggleLogs.text = if (isOpen) "Hide" else "Logs"
        logsDrawer.animate().cancel()

        if (isOpen) {
            logsDrawer.visibility = View.VISIBLE
            logsDrawer.post {
                if (animate) {
                    logsDrawer.translationY = logsDrawer.height.toFloat()
                    logsDrawer.animate()
                        .translationY(0f)
                        .setDuration(220L)
                        .start()
                } else {
                    logsDrawer.translationY = 0f
                }
            }
        } else {
            if (animate && logsDrawer.visibility == View.VISIBLE && logsDrawer.height > 0) {
                logsDrawer.animate()
                    .translationY(logsDrawer.height.toFloat())
                    .setDuration(180L)
                    .withEndAction {
                        logsDrawer.visibility = View.GONE
                        logsDrawer.translationY = 0f
                    }
                    .start()
            } else {
                logsDrawer.visibility = View.GONE
                logsDrawer.translationY = 0f
            }
        }
    }

    private fun setupAppInfo() {
        btnAppInfo.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.app_info_title))
                .setMessage(getString(R.string.app_info_message))
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun setupSoundAlertControls() {
        soundAlertTargetIsWet = soundAlertGroup.checkedRadioButtonId == R.id.rbAlertWet

        switchSoundAlert.setOnCheckedChangeListener { _, isChecked ->
            syncSoundAlertWithCurrentStatus()
            addLog("Sound alert ${if (isChecked) "enabled" else "disabled"}")
        }

        soundAlertGroup.setOnCheckedChangeListener { _, checkedId ->
            soundAlertTargetIsWet = checkedId == R.id.rbAlertWet
            syncSoundAlertWithCurrentStatus()
            addLog("Sound alert target: ${if (soundAlertTargetIsWet) "WET" else "DRY"}")
        }

        btnChooseAudio.setOnClickListener {
            openAudioPicker()
        }

        btnClearAudio.setOnClickListener {
            clearCustomAudio()
        }
    }

    private fun loadSelectedAudio() {
        val savedUri = getSharedPreferences(soundPrefsName, MODE_PRIVATE)
            .getString(customAudioUriKey, null)
        customAudioUri = savedUri?.let(Uri::parse)
        updateAudioNameLabel()
    }

    private fun openAudioPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, audioPickerRequestCode)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != audioPickerRequestCode || resultCode != RESULT_OK) return

        val audioUri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(audioUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            addLog("Warning: Could not keep long-term access to selected audio.")
        }

        customAudioUri = audioUri
        getSharedPreferences(soundPrefsName, MODE_PRIVATE)
            .edit()
            .putString(customAudioUriKey, audioUri.toString())
            .apply()

        updateAudioNameLabel()
        stopAlertSound()
        syncSoundAlertWithCurrentStatus()
        addLog("Custom alert audio selected.")
    }

    private fun clearCustomAudio() {
        if (customAudioUri == null) {
            addLog("Custom alert audio already clear.")
            return
        }

        stopAlertSound()
        customAudioUri = null
        getSharedPreferences(soundPrefsName, MODE_PRIVATE)
            .edit()
            .remove(customAudioUriKey)
            .apply()

        updateAudioNameLabel()
        syncSoundAlertWithCurrentStatus()
        addLog("Custom alert audio cleared.")
    }

    private fun updateAudioNameLabel() {
        val audioUri = customAudioUri
        if (audioUri == null) {
            btnChooseAudio.text = "Choose Audio"
            btnClearAudio.isEnabled = false
            btnClearAudio.alpha = 0.45f
            tvAudioName.text = "Default tone"
            return
        }

        btnChooseAudio.text = "Change Audio"
        btnClearAudio.isEnabled = true
        btnClearAudio.alpha = 1f
        tvAudioName.text = getAudioDisplayName(audioUri) ?: "Custom audio"
    }

    private fun getAudioDisplayName(audioUri: Uri): String? {
        return try {
            contentResolver.query(
                audioUri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) cursor.getString(nameIndex) else null
                } else {
                    null
                }
            }
        } catch (e: SecurityException) {
            null
        }
    }

    private fun addLog(message: String) {
        val timeStamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        runOnUiThread {
            val currentText = tvLogs.text.toString()
            val lines = currentText.split("\n")
            if (lines.size > 50) {
                tvLogs.text = lines.takeLast(49).joinToString("\n")
            }
            
            tvLogs.append("\n[$timeStamp] $message")
            svLogs.post { svLogs.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun checkPermissionsAndConnect() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            permissions.add(Manifest.permission.BLUETOOTH)
            permissions.add(Manifest.permission.BLUETOOTH_ADMIN)
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        val missingPermissions = permissions.filter {
            ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isNotEmpty()) {
            addLog("Requesting permissions...")
            ActivityCompat.requestPermissions(this, missingPermissions.toTypedArray(), permissionRequestCode)
        } else {
            connectToBluetoothModule()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != permissionRequestCode) return

        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            addLog("Permissions granted.")
            connectToBluetoothModule()
        } else {
            tvStatus.text = "Status: Permission denied"
            tvStatus.setTextColor(getColor(R.color.status_disconnected))
            addLog("Error: Bluetooth permission denied.")
        }
    }

    private fun connectToBluetoothModule() {
        if (bluetoothAdapter == null) {
            addLog("Error: Bluetooth not supported")
            return
        }

        if (!bluetoothAdapter!!.isEnabled) {
            addLog("Error: Bluetooth is OFF. Turn it ON.")
            return
        }

        addLog("Searching for $bluetoothModuleLabel...")
        val pairedDevices: Set<BluetoothDevice>? = bluetoothAdapter?.bondedDevices
        val device = findSupportedBluetoothModule(pairedDevices)

        if (device == null) {
            runOnUiThread {
                tvStatus.text = "Status: $bluetoothModuleLabel not found"
                tvStatus.setTextColor(getColor(R.color.status_disconnected))
            }
            addLog("Error: $bluetoothModuleLabel not paired.")
            return
        }

        val selectedDeviceName = device.name ?: bluetoothModuleLabel
        addLog("Connecting to $selectedDeviceName (${device.address})...")
        Thread {
            try {
                bluetoothAdapter?.cancelDiscovery()
                bluetoothSocket = device.createRfcommSocketToServiceRecord(myUUID)
                bluetoothSocket?.connect()
                outputStream = bluetoothSocket?.outputStream
                inputStream = bluetoothSocket?.inputStream
                isConnected = true
                
                runOnUiThread {
                    tvStatus.text = "Status: Connected"
                    tvStatus.setTextColor(getColor(R.color.status_connected))
                    showWaitingForSensorData()
                    setLogsDrawerOpen(true)
                    refreshConnectButton()
                    addLog("Connected. Listening for realtime Bluetooth data...")
                    applySelectedCooldown()
                    listenForData()
                }
            } catch (e: IOException) {
                try {
                    // Fallback for some Android versions
                    val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    bluetoothSocket = method.invoke(device, 1) as BluetoothSocket
                    bluetoothSocket?.connect()
                    outputStream = bluetoothSocket?.outputStream
                    inputStream = bluetoothSocket?.inputStream
                    isConnected = true
                    runOnUiThread {
                        tvStatus.text = "Status: Connected (Fallback)"
                        tvStatus.setTextColor(getColor(R.color.status_connected))
                        showWaitingForSensorData()
                        setLogsDrawerOpen(true)
                        refreshConnectButton()
                        addLog("Connected via fallback. Listening for realtime Bluetooth data...")
                        applySelectedCooldown()
                        listenForData()
                    }
                } catch (e2: Exception) {
                    isConnected = false
                    runOnUiThread {
                        tvStatus.text = "Status: Connection Failed"
                        tvStatus.setTextColor(getColor(R.color.status_disconnected))
                        refreshConnectButton()
                        addLog("Failed: ${e.message}")
                    }
                }
            }
        }.start()
    }

    private fun listenForData() {
        val buffer = ByteArray(1024)
        var bytes: Int
        val sb = StringBuilder()

        Thread {
            while (isConnected) {
                try {
                    bytes = inputStream?.read(buffer) ?: -1
                    if (bytes == -1) {
                        throw IOException("Device disconnected (Stream closed)")
                    }
                    
                    val incoming = String(buffer, 0, bytes).replace('\r', '\n')
                    sb.append(incoming)
                    
                    var newlineIndex: Int
                    while (sb.indexOf("\n").also { newlineIndex = it } >= 0) {
                        val line = sb.substring(0, newlineIndex).trim()
                        sb.delete(0, newlineIndex + 1)
                        
                        if (line.isNotEmpty()) {
                            runOnUiThread {
                                parseAndDisplayData(line)
                            }
                        }
                    }

                    val pending = sb.toString().trim()
                    if (pending.isNotEmpty() && hasCompleteReading(pending)) {
                        sb.clear()
                        runOnUiThread {
                            parseAndDisplayData(pending)
                        }
                    } else if (sb.length > 1024) {
                        val overflowText = sb.toString().trim()
                        sb.clear()
                        if (overflowText.isNotEmpty()) {
                            runOnUiThread {
                                parseAndDisplayData(overflowText)
                            }
                        }
                    }
                } catch (e: IOException) {
                    runOnUiThread { 
                        addLog("Disconnected: ${e.message}")
                        handleDisconnect()
                    }
                    break
                }
            }
        }.start()
    }

    private fun hasCompleteReading(data: String): Boolean {
        return fullReadingPattern.containsMatchIn(data) ||
            shortReadingPattern.containsMatchIn(data) ||
            moisturePattern.containsMatchIn(data) ||
            drynessPattern.containsMatchIn(data) ||
            cooldownPattern.containsMatchIn(data) ||
            rawSensorPattern.containsMatchIn(data) ||
            numberOnlyPattern.matches(data.trim()) ||
            wetDryPattern.matches(data.trim())
    }

    private fun parseAndDisplayData(data: String) {
        val reading = data.trim()
        if (reading.isEmpty()) return

        addLog("Received: $reading")
        try {
            val cooldownValue = cooldownPattern.find(reading)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (cooldownValue != null) {
                syncCooldownSelectionFromDevice(cooldownValue)
            }

            val fullReadingMatch = fullReadingPattern.find(reading) ?: shortReadingPattern.find(reading)
            if (fullReadingMatch != null) {
                val moistureValue = fullReadingMatch.groupValues[1].toIntOrNull()
                val drynessValue = fullReadingMatch.groupValues[2].toIntOrNull()

                if (moistureValue != null) {
                    tvMoisture.text = formatReadingValue(moistureValue)
                }

                if (drynessValue != null) {
                    tvDryness.text = formatReadingValue(drynessValue)
                }

                if (moistureValue != null && drynessValue != null) {
                    updateSoilState(moistureValue >= drynessValue)
                }
                return
            }

            val moistureValue = moisturePattern.find(reading)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val drynessValue = drynessPattern.find(reading)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val rawSensorValue = rawSensorPattern.find(reading)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val numberOnlyValue = numberOnlyPattern.matchEntire(reading)?.value?.toIntOrNull()
            val fallbackRawSensorValue = rawSensorValue ?: numberOnlyValue

            if (moistureValue != null) {
                tvMoisture.text = formatReadingValue(moistureValue)
            }

            if (drynessValue != null) {
                tvDryness.text = formatReadingValue(drynessValue)
            }

            val statusUpdatedFromSensor = updateSoilStateFromSensorValues(
                moistureValue = moistureValue,
                drynessValue = drynessValue,
                rawSensorValue = fallbackRawSensorValue
            )

            if (!statusUpdatedFromSensor) {
                val wetDryMatch = wetDryPattern.find(reading)
                if (wetDryMatch != null) {
                    updateSoilState(wetDryMatch.value.equals("wet", ignoreCase = true))
                }
            }
        } catch (e: Exception) {
            addLog("Error: Could not parse '$reading'")
        }
    }

    private fun updateSoilStateFromSensorValues(
        moistureValue: Int?,
        drynessValue: Int?,
        rawSensorValue: Int?
    ): Boolean {
        return when {
            moistureValue != null && drynessValue != null -> {
                updateSoilState(moistureValue >= drynessValue)
                true
            }
            moistureValue != null -> {
                if (moistureValue in 0..100) {
                    updateSoilState(moistureValue >= percentWetThreshold)
                } else {
                    updateFromRawSensorValue(moistureValue)
                }
                true
            }
            drynessValue != null -> {
                if (drynessValue in 0..100) {
                    updateSoilState(drynessValue < percentWetThreshold)
                } else {
                    updateFromRawSensorValue(drynessValue)
                }
                true
            }
            rawSensorValue != null -> {
                updateFromRawSensorValue(rawSensorValue)
                true
            }
            else -> false
        }
    }

    private fun updateFromRawSensorValue(rawValue: Int) {
        val clampedRawValue = rawValue.coerceIn(0, rawSensorMaxValue)
        val moisturePercent = ((rawSensorMaxValue - clampedRawValue) * 100) / rawSensorMaxValue
        val drynessPercent = 100 - moisturePercent

        tvMoisture.text = formatReadingValue(moisturePercent)
        tvDryness.text = formatReadingValue(drynessPercent)
        updateSoilState(clampedRawValue <= rawSensorWetThreshold)
    }

    private fun formatReadingValue(value: Int): String {
        return if (value in 0..100) "$value%" else value.toString()
    }

    private fun showWaitingForSensorData() {
        stopAlertSound()
        currentSoilIsWet = null
        resetCooldownCountdown()
        imgSoilMascot.setImageResource(R.drawable.normal)
        tvSoilState.text = "Soil: Waiting for data"
        tvSoilState.setTextColor(getColor(R.color.status_waiting))
        tvMoisture.text = "Waiting"
        tvDryness.text = "Waiting"
    }

    private fun updateSoilState(isWet: Boolean) {
        val previousSoilIsWet = currentSoilIsWet
        currentSoilIsWet = isWet
        val soilStateChanged = previousSoilIsWet == null || previousSoilIsWet != isWet

        if (soilStateChanged) {
            stopAlertSound()
            if (isConnected) {
                if (isWet) {
                    startCooldownCountdown()
                } else if (cooldownEndTimeMs == 0L) {
                    // Fallback: when DRY appears and no active timer is running,
                    // start local countdown so UI does not miss cooldown feedback.
                    startCooldownCountdown()
                }
            }
        }

        if (isWet) {
            imgSoilMascot.setImageResource(R.drawable.wet)
            tvSoilState.text = "Soil: WET"
            tvSoilState.setTextColor(getColor(R.color.accent_wet))
        } else {
            imgSoilMascot.setImageResource(R.drawable.dry)
            tvSoilState.text = "Soil: DRY"
            tvSoilState.setTextColor(getColor(R.color.accent_dry))
        }
        syncSoundAlertWithCurrentStatus()
    }

    private fun syncSoundAlertWithCurrentStatus() {
        val isWet = currentSoilIsWet
        if (!switchSoundAlert.isChecked || isWet == null || isWet != soundAlertTargetIsWet) {
            stopAlertSound()
            return
        }

        if (!isAlertSoundActive || activeAlertStateIsWet != isWet) {
            startAlertSound()
        }
    }

    private fun startAlertSound() {
        stopAlertSound()
        isAlertSoundActive = true
        activeAlertStateIsWet = currentSoilIsWet
        val audioUri = customAudioUri
        if (audioUri == null) {
            isUsingDefaultAlertTone = true
            playDefaultAlertTone()
            alertHandler.postDelayed(repeatedToneRunnable, soundRepeatIntervalMs)
        } else {
            isUsingDefaultAlertTone = false
            startCustomAudioLoop(audioUri)
        }
    }

    private fun playDefaultAlertTone() {
        val tone = if (soundAlertTargetIsWet) {
            ToneGenerator.TONE_PROP_ACK
        } else {
            ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
        }
        toneGenerator?.startTone(tone, 350)
    }

    private fun startCustomAudioLoop(audioUri: Uri) {
        stopMediaPlayer()
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(this@MainActivity, audioUri)
                isLooping = true
                setOnErrorListener { _, _, _ ->
                    addLog("Error: Custom alert audio failed.")
                    stopAlertSound()
                    true
                }
                prepare()
                start()
            }
        } catch (e: Exception) {
            addLog("Error: Could not play custom audio. Using default tone.")
            isUsingDefaultAlertTone = true
            playDefaultAlertTone()
            alertHandler.postDelayed(repeatedToneRunnable, soundRepeatIntervalMs)
        }
    }

    private fun stopAlertSound() {
        if (!isAlertSoundActive && mediaPlayer == null) return

        isAlertSoundActive = false
        activeAlertStateIsWet = null
        isUsingDefaultAlertTone = false
        alertHandler.removeCallbacks(repeatedToneRunnable)
        toneGenerator?.stopTone()
        stopMediaPlayer()
    }

    private fun stopMediaPlayer() {
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (e: IllegalStateException) {
                // Player can already be stopped after an audio error.
            }
            player.release()
        }
        mediaPlayer = null
    }

    private fun sendCommand(cmd: String, label: String = cmd) {
        if (isConnected && outputStream != null) {
            try {
                outputStream?.write("$cmd\n".toByteArray(Charsets.UTF_8))
                outputStream?.flush()
                addLog("Sent: $label")
            } catch (e: IOException) {
                addLog("Error: Failed to send '$label'")
            }
        } else {
            addLog("Error: Not connected")
        }
    }

    private fun refreshConnectButton() {
        if (!::btnConnect.isInitialized) return
        btnConnect.text = if (isConnected) "Disconnect" else connectButtonLabel
        btnConnect.setTextColor(getColor(R.color.section_green))
        btnConnect.setBackgroundResource(R.drawable.bg_connect_button)
    }

    private fun disconnect() {
        addLog("Disconnecting...")
        handleDisconnect()
    }

    private fun handleDisconnect() {
        stopAlertSound()
        resetCooldownCountdown()
        isConnected = false
        try {
            bluetoothSocket?.close()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        runOnUiThread {
            tvStatus.text = "Status: Disconnected"
            tvStatus.setTextColor(getColor(R.color.status_disconnected))
            currentSoilIsWet = null
            imgSoilMascot.setImageResource(R.drawable.normal)
            tvSoilState.text = "Soil: Waiting for data"
            tvSoilState.setTextColor(getColor(R.color.status_waiting))
            tvMoisture.text = "--%"
            tvDryness.text = "--%"
            refreshConnectButton()
        }
    }

    private fun findSupportedBluetoothModule(pairedDevices: Set<BluetoothDevice>?): BluetoothDevice? {
        return pairedDevices?.firstOrNull { device ->
            normalizeBluetoothName(device.name) in supportedBluetoothModuleNames
        }
    }

    private fun normalizeBluetoothName(name: String?): String {
        return name
            ?.trim()
            ?.uppercase(Locale.US)
            ?.replace("-", "")
            ?.replace(" ", "")
            .orEmpty()
    }

    override fun onDestroy() {
        super.onDestroy()
        handleDisconnect()
        stopAlertSound()
        alertHandler.removeCallbacks(cooldownTickRunnable)
        toneGenerator?.release()
        toneGenerator = null
    }
}
