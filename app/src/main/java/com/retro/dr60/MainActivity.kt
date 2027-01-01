package com.retro.dr60

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.content.Intent
import kotlin.math.pow
import java.util.concurrent.Executors
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.camera.view.PreviewView
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.core.Preview
import androidx.camera.core.ImageProxy
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.CameraSelector
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.ActivityResultLauncher
import android.widget.ImageView
import android.widget.FrameLayout
import android.util.Size
import android.provider.MediaStore
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.graphics.drawable.GradientDrawable
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity(), SensorEventListener {

    private enum class CameraMode(val label: String) {
        RAW("RAW"), LOW_LIGHT("IR BOOST"), MOTION("MOTION")
    }

    private enum class PlaybackEnhancement(val label: String) {
        NORMAL("NORMAL"), VOICE("VOICE"), DETAIL("DETAIL")
    }

    private enum class RecordMode(val sampleRate: Int, val label: String) {
        SP(6000, "SP"),
        LP(4000, "LP"),
        WIDE(24000, "WIDE")
    }

    private lateinit var lcd: LcdView
    private lateinit var selectedLabel: TextView
    private lateinit var filesContainer: LinearLayout
    private lateinit var investigationLogContainer: LinearLayout
    private val investigationLogEntries = mutableListOf<String>()
    private lateinit var seekBar: SeekBar
    private lateinit var playbackTimeLabel: TextView
    private lateinit var playbackToggleButton: Button

    private val ui = Handler(Looper.getMainLooper())
    private var mode = RecordMode.SP
    private var playbackEnhancement = PlaybackEnhancement.NORMAL
    private lateinit var evpFilterButton: Button
    private lateinit var evpSpectrumView: EvpSpectrumView
    @Volatile private var autoCaptureEnabled = false
    private lateinit var autoCaptureButton: Button
    private lateinit var autoCaptureStatus: TextView
    private var folder = "A"
    private val selectedByFolder = mutableMapOf<String, File>()
    private val selectedRecordingState = MutableStateFlow<File?>(null)
    private var selectedFile: File?
        get() = selectedRecordingState.value
        set(value) {
            selectedRecordingState.value = value
            if (value == null) selectedByFolder.remove(folder)
            else selectedByFolder[folder] = value
        }
    private var currentToast: Toast? = null
    private var holdEnabled = false
    private var batteryLevel = -1
    private var batteryRefreshAt = 0L
    private var actualInputSampleRate = 0
    private var folderFileCount = 0

    @Volatile private var recording = false
    @Volatile private var recordingStartedAt = 0L
    @Volatile private var recordedMillis = 0L
    @Volatile private var inputLevel = 0f
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var adpcmWriter: ImaAdpcmWaveWriter? = null
    private var pendingPermissionStart = false
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    @Volatile private var cameraEnabled = false
    private var pendingCameraPermission = false
    private lateinit var audioPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var cameraPermissionLauncher: ActivityResultLauncher<String>
    @Volatile private var cameraMode = CameraMode.RAW
    private var previousCameraLuma: ByteArray? = null
    @Volatile private var latestProcessedCameraBitmap: Bitmap? = null
    private lateinit var cameraPreview: PreviewView
    private lateinit var cameraProcessedImage: ImageView
    private lateinit var cameraTelemetryLabel: TextView
    private lateinit var cameraStatusOverlay: TextView
    private lateinit var cameraToggleButton: Button
    private var latestMagneticDeviation = 0f
    private var currentUiPage = 0
    private lateinit var uiPages: List<ScrollView>
    private lateinit var pageDots: TextView

    private lateinit var sensorManager: SensorManager
    private val radarScanState = RadarScanState()
    private var sensorScanActive: Boolean
        get() = radarScanState.isScanning
        set(value) { if (value) radarScanState.start() else radarScanState.stop() }
    private var magneticSensor: Sensor? = null
    private var accelerometerSensor: Sensor? = null
    private var lightSensor: Sensor? = null
    private var rotationSensor: Sensor? = null
    private lateinit var radarView: MagneticRadarView
    private lateinit var radarDirectionLabel: TextView
    private val latestDeviceMagnetic = FloatArray(3)
    private var latestEarthField = FloatArray(3)
    private var latestEarthFieldReady = false
    private val deviceToWorldRotation = FloatArray(9)
    private var rotationMatrixReady = false
    private var filteredEarthField = FloatArray(3)
    private var filteredEarthFieldReady = false
    private lateinit var magneticLabel: TextView
    private lateinit var motionLabel: TextView
    private lateinit var lightLabel: TextView
    private lateinit var sensorStatusLabel: TextView
    private lateinit var sensorEventLabel: TextView
    private lateinit var magneticBaselineLabel: TextView
    private lateinit var magneticGraph: MagneticGraphView
    private lateinit var sensorLogLabel: TextView
    private var previousMagnetic: FloatArray? = null
    private var lastMagneticEventAt = 0L
    private var lastMagneticSampleAt = 0L
    private var sensorScanStartedAt = 0L
    private var magneticDataStale = false
    private var consecutiveMagneticHits = 0
    private var calibrationStartedAt = 0L
    private var calibrationCount = 0
    private var calibrationX = 0.0
    private var calibrationY = 0.0
    private var calibrationZ = 0.0
    private var calibrationMagnitudeSum = 0.0
    private var baselineX = 0f
    private var baselineY = 0f
    private var baselineZ = 0f
    private var baselineMagnitude = 0f
    private var baselineReady = false
    private var baselineUsesWorldCoordinates = false
    private val sensorLogEntries = mutableListOf<String>()
    private val sensorHealthTicker = object : Runnable {
        override fun run() {
            if (!sensorScanActive) return
            val now = SystemClock.elapsedRealtime()
            val stale = now - sensorScanStartedAt > 3000L &&
                (lastMagneticSampleAt == 0L || now - lastMagneticSampleAt > 3000L)
            if (stale && !magneticDataStale) {
                magneticDataStale = true
                sensorStatusLabel.text = "NO LIVE MAGNETOMETER DATA"
                sensorEventLabel.text = "EVENT: sensor data stopped / stale"
                radarView.clearDetection()
                addSensorLog("Warning: no fresh magnetometer samples")
            } else if (!stale && magneticDataStale) {
                magneticDataStale = false
                sensorStatusLabel.text = "SCANNING • LIVE MAG DATA"
                sensorEventLabel.text = "EVENT: live sensor data restored"
                addSensorLog("Live magnetometer data restored")
            }
            ui.postDelayed(this, 1000L)
        }
    }

    private val calibrationTicker = object : Runnable {
        override fun run() {
            if (calibrationStartedAt <= 0L || !sensorScanActive) return
            val elapsed = SystemClock.elapsedRealtime() - calibrationStartedAt
            val remaining = max(0L, 20000L - elapsed) / 1000L
            magneticBaselineLabel.text = "CALIBRATING: ${remaining}s • samples $calibrationCount"
            if (elapsed >= 20000L) {
                finishMagneticCalibration()
            } else {
                ui.postDelayed(this, 250L)
            }
        }
    }

    @Volatile private var playbackPaused = false
    @Volatile private var playbackStopRequested = false
    @Volatile private var playbackPosition = 0
    @Volatile private var pendingSeekSample = -1
    @Volatile private var playbackRate = 6000
    @Volatile private var playbackSampleCount = 0
    @Volatile private var playbackData: ShortArray? = null
    private var playbackTrack: AudioTrack? = null
    private var playbackThread: Thread? = null

    private val clockUpdater = object : Runnable {
        override fun run() {
            val elapsed = currentElapsedMillis()
            lcd.elapsedMillis = elapsed
            lcd.level = inputLevel
            lcd.modeLabel = mode.label
            lcd.folderLabel = folder
            lcd.fileNumber = folderFileCount
            lcd.isRecording = recording
            lcd.isPlaying = playbackThread?.isAlive == true && !playbackPaused
            val total = playbackSampleCount
            if (total > 0 && !recording) {
                val totalMillis = total.toLong() * 1000L / max(1, playbackRate)
                val positionMillis = playbackPosition.toLong() * 1000L / max(1, playbackRate)
                playbackTimeLabel.text = formatTime(positionMillis) + " / " + formatTime(totalMillis)
                if (!seekBar.isPressed) {
                    seekBar.progress = ((playbackPosition.toFloat() / total) * 1000f)
                        .toInt().coerceIn(0, 1000)
                }
            } else if (::playbackTimeLabel.isInitialized) {
                playbackTimeLabel.text = "00:00 / --:--"
            }
            if (::playbackToggleButton.isInitialized) {
                playbackToggleButton.text = when {
                    playbackThread?.isAlive == true && !playbackPaused -> "PAUSE"
                    playbackThread?.isAlive == true && playbackPaused -> "RESUME"
                    else -> "PLAY"
                }
            }
            updateBatteryIndicator()
            lcd.invalidate()
            if (::cameraTelemetryLabel.isInitialized) updateCameraTelemetry()
            ui.postDelayed(this, 180L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && pendingPermissionStart) {
                pendingPermissionStart = false
                startRecording()
            } else {
                pendingPermissionStart = false
                toast(getString(R.string.microphone_permission_denied))
            }
        }
        cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && pendingCameraPermission) {
                pendingCameraPermission = false
                startCamera()
            } else {
                pendingCameraPermission = false
                toast(getString(R.string.camera_permission_denied))
            }
        }
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        magneticSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        buildInterface()
        refreshFiles()
        loadInvestigationLog()
        updateBatteryIndicator(force = true)
    }

    override fun onStart() {
        super.onStart()
        if (::lcd.isInitialized) {
            ui.removeCallbacks(clockUpdater)
            ui.post(clockUpdater)
        }
    }

    override fun onStop() {
        ui.removeCallbacks(clockUpdater)
        stopAll()
        stopSensorScan()
        stopCamera(clearPendingPermission = false)
        super.onStop()
    }

    override fun onDestroy() {
        ui.removeCallbacks(clockUpdater)
        ui.removeCallbacks(sensorHealthTicker)
        ui.removeCallbacks(calibrationTicker)
        stopAll()
        stopSensorScan()
        stopCamera()
        cameraExecutor.shutdownNow()
        currentToast?.cancel()
        currentToast = null
        super.onDestroy()
    }

    private fun buildInterface() {
        val page = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(48, 51, 54))
            isFillViewport = true
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(40))
        }
        page.addView(column)
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, windowInsets ->
            val statusBarInset = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val navigationBarInset = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            column.setPadding(
                dp(16),
                dp(12) + statusBarInset,
                dp(16),
                dp(56) + navigationBarInset
            )
            windowInsets
        }

        val brand = TextView(this).apply {
            text = "GHOST HUNTER"
            textSize = 29f
            letterSpacing = 0.12f
            setTextColor(Color.rgb(184, 255, 142))
            typeface = Typeface.create("monospace", Typeface.BOLD)
            gravity = Gravity.CENTER
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            paint.setShadowLayer(dp(9).toFloat(), 0f, 0f, Color.rgb(105, 255, 70))
        }
        column.addView(brand, fullWidth(48))

        val subtitle = TextView(this).apply {
            text = "EVP RECORDER  •  DR-60 EDITION"
            textSize = 10f
            letterSpacing = 0.16f
            setTextColor(Color.rgb(188, 213, 178))
            typeface = Typeface.create("monospace", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        column.addView(subtitle, fullWidth(25))

        lcd = LcdView(this)
        val lcdParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(178)
        ).apply {
            topMargin = dp(10)
            bottomMargin = dp(14)
        }
        column.addView(lcd, lcdParams)

        val folderCaption = caption(getString(R.string.folder))
        column.addView(folderCaption, fullWidth(24))
        val folders = horizontalRow()
        listOf("A", "B", "C", "D").forEach { name ->
            folders.addView(makeButton(name, Color.rgb(96, 101, 104), Color.WHITE) {
                if (holdEnabled) {
                    toast(getString(R.string.hold_unlock_controls))
                } else if (recording) {
                    toast(getString(R.string.stop_recording_before_folder_change))
                } else {
                    stopPlayback()
                    folder = name
                    selectedFile = selectedByFolder[name]?.takeIf { it.exists() }
                    resetPlaybackSelectionState()
                    refreshFiles()
                }
            }, equalWeight())
        }
        column.addView(folders, fullWidth(48))

        val modes = horizontalRow()
        listOf(RecordMode.SP, RecordMode.LP, RecordMode.WIDE).forEach { option ->
            val selected = mode == option
            modes.addView(
                makeButton(
                    option.label,
                    if (selected) Color.rgb(72, 105, 79) else Color.rgb(72, 82, 76),
                    Color.WHITE
                ) {
                    if (recording) {
                        toast(getString(R.string.mode_cannot_change_while_recording))
                    } else {
                        mode = option
                        lcd.modeLabel = mode.label
                        toast(
                            when (mode) {
                                RecordMode.SP -> getString(R.string.mode_sp_selected)
                                RecordMode.LP -> getString(R.string.mode_lp_selected)
                                RecordMode.WIDE -> getString(R.string.mode_wide_selected)
                            }
                        )
                        buildInterfaceModeRefresh()
                    }
                },
                equalWeight()
            )
        }
        column.addView(modes, fullWidth(54))

        val recordControls = horizontalRow()
        recordControls.addView(
            makeButton(getString(R.string.rec), Color.rgb(154, 47, 43), Color.WHITE) {
            if (holdEnabled) toast(getString(R.string.hold_unlock_controls)) else requestRecordPermissionAndStart()
        },
            equalWeight()
        )
        recordControls.addView(
            makeButton(getString(R.string.stop), Color.rgb(65, 68, 70), Color.WHITE) {
                if (holdEnabled) toast(getString(R.string.hold_unlock_controls)) else stopAll()
            },
            equalWeight()
        )
        recordControls.addView(
            makeButton(getString(R.string.play_pause), Color.rgb(82, 105, 84), Color.WHITE) { togglePlayback() },
            equalWeight()
        )
        column.addView(recordControls, fullWidth(58))

        evpFilterButton = makeButton(getString(R.string.evp_filter_normal), Color.rgb(65, 91, 73), Color.WHITE) {
            if (playbackThread?.isAlive == true) {
                toast(getString(R.string.stop_playback_before_filter_change))
            } else {
                playbackEnhancement = when (playbackEnhancement) {
                    PlaybackEnhancement.NORMAL -> PlaybackEnhancement.VOICE
                    PlaybackEnhancement.VOICE -> PlaybackEnhancement.DETAIL
                    PlaybackEnhancement.DETAIL -> PlaybackEnhancement.NORMAL
                }
                evpFilterButton.text = getString(R.string.evp_filter_label, playbackEnhancement.label)
                toast(when (playbackEnhancement) {
                    PlaybackEnhancement.NORMAL -> getString(R.string.filter_normal_toast)
                    PlaybackEnhancement.VOICE -> getString(R.string.filter_voice_toast)
                    PlaybackEnhancement.DETAIL -> getString(R.string.filter_detail_toast)
                })
            }
        }
        column.addView(evpFilterButton, fullWidth(48))
        autoCaptureButton = makeButton(getString(R.string.evp_auto_capture_off), Color.rgb(65, 82, 70), Color.WHITE) {
            autoCaptureEnabled = !autoCaptureEnabled
            autoCaptureButton.text = getString(R.string.evp_auto_capture_state, if (autoCaptureEnabled) "ON" else "OFF")
            autoCaptureStatus.text = getString(if (autoCaptureEnabled) R.string.auto_capture_armed else R.string.auto_capture_disabled_status)
            toast(getString(if (autoCaptureEnabled) R.string.auto_capture_enabled else R.string.auto_capture_disabled))
        }
        column.addView(autoCaptureButton, fullWidth(46))
        autoCaptureStatus = TextView(this).apply {
            text = getString(R.string.auto_capture_disabled_status)
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        column.addView(autoCaptureStatus, fullWidth(25))
        val audioNote = TextView(this).apply {
            text = getString(R.string.audio_filter_disclaimer)
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(3), dp(4), dp(8))
        }
        column.addView(audioNote, fullWidth(42))

        column.addView(caption(getString(R.string.evp_spectrum)), fullWidth(28))
        evpSpectrumView = EvpSpectrumView(this)
        column.addView(evpSpectrumView, fullWidth(142))
        val spectrumNote = TextView(this).apply {
            text = getString(R.string.spectrum_note)
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(3), dp(4), dp(8))
        }
        column.addView(spectrumNote, fullWidth(38))

        val navigation = horizontalRow()
        navigation.addView(
            makeButton(getString(R.string.previous), Color.rgb(111, 115, 117), Color.WHITE) { moveSelection(-1) },
            equalWeight()
        )
        navigation.addView(
            makeButton(getString(R.string.next), Color.rgb(111, 115, 117), Color.WHITE) { moveSelection(1) },
            equalWeight()
        )
        navigation.addView(
            makeButton(getString(R.string.delete), Color.rgb(119, 73, 61), Color.WHITE) {
                if (holdEnabled) toast(getString(R.string.hold_unlock_controls)) else confirmErase()
            },
            equalWeight()
        )
        column.addView(navigation, fullWidth(54))

        // REAL SENSOR SCANNER: only hardware readings supplied by Android sensors.
        val scannerTitle = caption(getString(R.string.mic_scanner))
        column.addView(scannerTitle, fullWidth(30))
        sensorStatusLabel = TextView(this).apply {
            text = getString(R.string.scanner_stopped)
            textSize = 11f
            setTextColor(Color.rgb(190, 205, 180))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        column.addView(sensorStatusLabel, fullWidth(26))
        magneticLabel = sensorValueText("MAGNETIC FIELD: -- µT")
        column.addView(magneticLabel, fullWidth(28))
        motionLabel = sensorValueText("ACCELEROMETER: -- m/s²")
        column.addView(motionLabel, fullWidth(28))
        lightLabel = sensorValueText("LIGHT: -- lux")
        column.addView(lightLabel, fullWidth(28))
        sensorEventLabel = TextView(this).apply {
            text = getString(R.string.scan_waiting_event)
            textSize = 10f
            setTextColor(Color.rgb(169, 177, 173))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        column.addView(sensorEventLabel, fullWidth(30))
        magneticBaselineLabel = sensorValueText("BASELINE: NOT CALIBRATED")
        column.addView(magneticBaselineLabel, fullWidth(27))
        magneticGraph = MagneticGraphView(this)
        column.addView(magneticGraph, fullWidth(118))
        column.addView(caption(getString(R.string.compass_radar)), fullWidth(28))
        radarView = MagneticRadarView(this)
        column.addView(radarView, fullWidth(270))
        radarDirectionLabel = sensorValueText("DIRECTION: WAITING FOR CALIBRATION")
        column.addView(radarDirectionLabel, fullWidth(30))
        val sensorControls = horizontalRow()
        sensorControls.addView(
            makeButton(getString(R.string.start_scan), Color.rgb(72, 105, 79), Color.WHITE) { startSensorScan() },
            equalWeight()
        )
        sensorControls.addView(
            makeButton(getString(R.string.calibrate_20s), Color.rgb(105, 91, 57), Color.WHITE) { beginMagneticCalibration() },
            equalWeight()
        )
        sensorControls.addView(
            makeButton(getString(R.string.stop), Color.rgb(65, 68, 70), Color.WHITE) { stopSensorScan() },
            equalWeight()
        )
        column.addView(sensorControls, fullWidth(52))
        sensorLogLabel = TextView(this).apply {
            text = if (sensorLogEntries.isEmpty()) "EVENT LOG: empty"
                else sensorLogEntries.joinToString("\n", prefix = "EVENT LOG\n")
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            typeface = Typeface.MONOSPACE
            setPadding(dp(5), dp(5), dp(5), dp(8))
        }
        column.addView(sensorLogLabel, fullWidth(100))
        val sensorNote = TextView(this).apply {
            text = getString(R.string.sonar_calibration_note)
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), dp(10))
        }
        column.addView(sensorNote, fullWidth(68))


        val cameraPageStart = caption(getString(R.string.camera_panel))
        column.addView(cameraPageStart, fullWidth(30))
        val cameraPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(12, 25, 17))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.rgb(65, 125, 76))
            }
        }
        val previewFrame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        cameraPreview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            visibility = View.GONE
        }
        previewFrame.addView(cameraPreview, FrameLayout.LayoutParams(-1, -1))
        cameraProcessedImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
        }
        previewFrame.addView(cameraProcessedImage, FrameLayout.LayoutParams(-1, -1))
        cameraStatusOverlay = TextView(this).apply {
            text = getString(R.string.camera_off_overlay)
            textSize = 10f
            setTextColor(Color.rgb(145, 255, 156))
            typeface = Typeface.MONOSPACE
            setPadding(dp(7), dp(5), dp(7), dp(5))
            setBackgroundColor(Color.argb(165, 0, 18, 8))
        }
        previewFrame.addView(cameraStatusOverlay, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        cameraTelemetryLabel = TextView(this).apply {
            text = "Δ MAG: -- µT   AUDIO: --   TIME: --:--:--"
            textSize = 9f
            setTextColor(Color.rgb(145, 255, 156))
            typeface = Typeface.MONOSPACE
            setPadding(dp(7), dp(5), dp(7), dp(5))
            setBackgroundColor(Color.argb(175, 0, 18, 8))
        }
        previewFrame.addView(cameraTelemetryLabel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        cameraPanel.addView(previewFrame, LinearLayout.LayoutParams(-1, dp(218)))
        val cameraModesRow = horizontalRow()
        CameraMode.values().forEach { option ->
            val buttonLabel = when (option) {
                CameraMode.RAW -> "RAW"
                CameraMode.LOW_LIGHT -> "IR BOOST"
                CameraMode.MOTION -> "MOTION"
            }
            cameraModesRow.addView(makeButton(buttonLabel,
                if (cameraMode == option) Color.rgb(55, 112, 65) else Color.rgb(48, 66, 54),
                Color.WHITE
            ) {
                cameraMode = option
                if (cameraEnabled) cameraStatusOverlay.text = CameraStatusPolicy.overlay(cameraEnabled, cameraMode.label, getString(R.string.camera_off_overlay), getString(R.string.camera_active_overlay))
                previousCameraLuma = null
        latestProcessedCameraBitmap?.recycle()
        latestProcessedCameraBitmap = null
                cameraProcessedImage.visibility = if (cameraEnabled && option != CameraMode.RAW) View.VISIBLE else View.GONE
                if (option == CameraMode.RAW) cameraProcessedImage.setImageBitmap(null)
            }, equalWeight())
        }
        cameraPanel.addView(cameraModesRow, fullWidth(44))
        val cameraActions = horizontalRow()
        cameraToggleButton = makeButton(getString(R.string.camera_on), Color.rgb(48, 105, 60), Color.WHITE) {
            if (cameraEnabled) {
                stopCamera()
                cameraStatusOverlay.text = getString(R.string.camera_off_overlay)
            } else requestCameraPermissionAndStart()
        }
        cameraActions.addView(cameraToggleButton, equalWeight())
        cameraActions.addView(makeButton("SAVE PHOTO", Color.rgb(94, 91, 52), Color.WHITE) {
            captureCameraSnapshot()
        }, equalWeight())
        cameraPanel.addView(cameraActions, fullWidth(48))
        val cameraNote = TextView(this).apply {
            text = getString(R.string.camera_low_light_note)
            textSize = 9f
            setTextColor(Color.rgb(158, 180, 160))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(3))
        }
        cameraPanel.addView(cameraNote, fullWidth(42))
        column.addView(cameraPanel, fullWidth(0))

        val playbackPageStart = horizontalRow()
        val playbackHeader = playbackPageStart
        playbackHeader.addView(caption(getString(R.string.playback_position)), LinearLayout.LayoutParams(0, dp(38), 1f))
        playbackTimeLabel = TextView(this).apply {
            text = "00:00 / --:--"
            textSize = 10f
            setTextColor(Color.rgb(184, 255, 142))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        playbackHeader.addView(playbackTimeLabel, LinearLayout.LayoutParams(dp(112), dp(38)))
        playbackToggleButton = makeButton(getString(R.string.play), Color.rgb(72, 105, 79), Color.WHITE) {
            togglePlayback()
        }.apply { textSize = 10f }
        playbackHeader.addView(playbackToggleButton, LinearLayout.LayoutParams(dp(78), dp(38)))
        column.addView(playbackHeader, fullWidth(42))
        seekBar = SeekBar(this).apply {
            max = 1000
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser && playbackSampleCount > 0) {
                        val target = (playbackSampleCount.toLong() * value / 1000L).toInt()
                        pendingSeekSample = target.coerceIn(0, max(0, playbackSampleCount - 1))
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar?) {
                }

                override fun onStopTrackingTouch(bar: SeekBar?) {
                }
            })
        }
        column.addView(seekBar, fullWidth(46))

        selectedLabel = TextView(this).apply {
            text = getString(R.string.no_recording_selected)
            textSize = 12f
            setTextColor(Color.rgb(220, 222, 220))
            gravity = Gravity.CENTER_VERTICAL
            typeface = Typeface.MONOSPACE
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        column.addView(selectedLabel, fullWidth(34))

        val shareRecordingButton = makeButton(
            "SHARE RECORDING",
            Color.rgb(65, 91, 73),
            Color.WHITE
        ) {
            shareSelectedRecording()
        }
        column.addView(shareRecordingButton, fullWidth(46))

        val listTitle = caption(getString(R.string.recordings))
        column.addView(listTitle, fullWidth(28))
        filesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(filesContainer, fullWidth(0))

        column.addView(caption(getString(R.string.investigation_log)), fullWidth(30))
        investigationLogContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(8))
            setBackgroundColor(Color.rgb(25, 31, 27))
        }
        column.addView(investigationLogContainer, fullWidth(0))

        val note = TextView(this).apply {
            text = getString(R.string.audio_format_note)
            textSize = 10f
            setTextColor(Color.rgb(165, 170, 169))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        column.addView(note, fullWidth(48))

        val serviceDiagnostics = makeButton(
            getString(R.string.mic_diagnostics),
            Color.rgb(63, 72, 66),
            Color.rgb(205, 215, 205)
        ) {
            showMicrophoneDiagnostics()
        }.apply {
            textSize = 10f
            alpha = 0.82f
        }
        val serviceParams = LinearLayout.LayoutParams(
            dp(170),
            dp(32)
        ).apply {
            topMargin = dp(8)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        column.addView(serviceDiagnostics, serviceParams)

        // Split the existing controls into three independent, vertically scrollable pages.
        // Keep the existing views and listeners intact; only their containers change.
        val originalChildren = (0 until column.childCount).map { column.getChildAt(it) }
        val pageColumns = List(3) {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(12), dp(16), dp(40))
            }
        }
        pageColumns[1].addView(pageHeading("MAGNETIC SONAR", "REAL SENSOR SCANNER"))
        pageColumns[2].addView(pageHeading("CAMERA SYSTEM", "RAW • LOW-LIGHT • MOTION"))

        var destinationPage = 0
        originalChildren.forEach { child ->
            when (child) {
                scannerTitle -> destinationPage = 1
                cameraPageStart -> destinationPage = 2
                playbackPageStart -> destinationPage = 0
            }
            column.removeView(child)
            pageColumns[destinationPage].addView(child)
        }

        val pageScrolls = pageColumns.map { pageColumn ->
            ScrollView(this).apply {
                setBackgroundColor(Color.rgb(48, 51, 54))
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                addView(pageColumn)
                ViewCompat.setOnApplyWindowInsetsListener(this) { _, windowInsets ->
                    val statusBarInset = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                    val navigationBarInset = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                    pageColumn.setPadding(
                        dp(16),
                        dp(12) + statusBarInset,
                        dp(16),
                        dp(40) + navigationBarInset
                    )
                    windowInsets
                }
            }
        }
        uiPages = pageScrolls

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(48, 51, 54))
        }
        val swipeHost = SwipeHost(this) { delta ->
            showUiPage(currentUiPage + delta)
        }
        val pageFrame = FrameLayout(this)
        pageScrolls.forEachIndexed { index, scroll ->
            pageFrame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            scroll.visibility = if (index == currentUiPage) View.VISIBLE else View.GONE
        }
        swipeHost.addView(pageFrame, FrameLayout.LayoutParams(-1, -1))
        root.addView(swipeHost, LinearLayout.LayoutParams(-1, 0, 1f))

        val pageNavigation = horizontalRow()
        val pageNames = listOf("1  EVP", "2  SONAR", "3  CAMERA")
        pageNames.forEachIndexed { index, label ->
            pageNavigation.addView(
                makeButton(label, Color.rgb(55, 86, 63), Color.rgb(205, 235, 205)) {
                    showUiPage(index)
                },
                equalWeight()
            )
        }
        pageDots = TextView(this).apply {
            textSize = 10f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(184, 255, 142))
            setPadding(0, dp(2), 0, dp(5))
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(3), dp(12), dp(4))
            setBackgroundColor(Color.rgb(35, 40, 38))
            addView(pageNavigation, fullWidth(43))
            addView(pageDots, fullWidth(18))
        }
        root.addView(footer, LinearLayout.LayoutParams(-1, -2))

        // Android edge-to-edge: reserve the system navigation-bar area below
        // the page switcher so the footer never covers the app or system UI.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            val navigationBarInset = windowInsets.getInsets(
                WindowInsetsCompat.Type.navigationBars()
            ).bottom
            footer.setPadding(
                dp(12),
                dp(3),
                dp(12),
                dp(4) + navigationBarInset
            )
            windowInsets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        showUiPage(currentUiPage)
    }

    private fun pageHeading(title: String, subtitle: String): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(10))
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 21f
                letterSpacing = 0.12f
                gravity = Gravity.CENTER
                typeface = Typeface.create("monospace", Typeface.BOLD)
                setTextColor(Color.rgb(184, 255, 142))
            }, fullWidth(36))
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                textSize = 9f
                letterSpacing = 0.12f
                gravity = Gravity.CENTER
                typeface = Typeface.MONOSPACE
                setTextColor(Color.rgb(155, 190, 160))
            }, fullWidth(22))
        }
    }

    private fun showUiPage(index: Int) {
        if (!::uiPages.isInitialized || !::pageDots.isInitialized) return
        currentUiPage = index.coerceIn(0, uiPages.lastIndex)
        uiPages.forEachIndexed { pageIndex, page ->
            page.visibility = if (pageIndex == currentUiPage) View.VISIBLE else View.GONE
        }
        pageDots.text = when (currentUiPage) {
            0 -> "●  ○  ○     " + getString(R.string.swipe_navigation)
            1 -> "○  ●  ○     " + getString(R.string.swipe_navigation)
            else -> "○  ○  ●     " + getString(R.string.swipe_navigation)
        }
    }

    private inner class SwipeHost(
        context: android.content.Context,
        private val onSwipe: (Int) -> Unit
    ) : FrameLayout(context) {
        private var downX = 0f
        private var downY = 0f
        private var swipeDetected = false

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    swipeDetected = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (kotlin.math.abs(dx) > dp(14) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.25f) {
                        swipeDetected = true
                        return true
                    }
                }
            }
            return super.onInterceptTouchEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    if (swipeDetected) {
                        val dx = event.x - downX
                        if (kotlin.math.abs(dx) > dp(55)) onSwipe(if (dx < 0f) 1 else -1)
                    }
                    swipeDetected = false
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    swipeDetected = false
                    return true
                }
            }
            return swipeDetected || super.onTouchEvent(event)
        }
    }

    private fun buildInterfaceModeRefresh() {
        // Rebuild the screen so the active mode button is visibly highlighted.
        val wasRecording = recording
        if (!wasRecording) {
            val selectedMode = mode
            buildInterface()
            mode = selectedMode
            lcd.modeLabel = selectedMode.label
            refreshFiles()
        }
    }

    private fun sensorValueText(value: String) = TextView(this).apply {
        text = value
        textSize = 11f
        setTextColor(Color.rgb(40, 57, 43))
        typeface = Typeface.MONOSPACE
        gravity = Gravity.CENTER
    }

    private fun startSensorScan() {
        if (sensorScanActive) {
            sensorStatusLabel.text = getString(R.string.scanner_already_running)
            sensorEventLabel.text = getString(R.string.scan_active_event)
            return
        }
        sensorScanActive = true
        if (::radarView.isInitialized) {
            radarView.clearDetection()
            radarView.setScanning(true)
        }
        lastMagneticSampleAt = 0L
        sensorScanStartedAt = SystemClock.elapsedRealtime()
        magneticDataStale = false
        ui.removeCallbacks(sensorHealthTicker)
        ui.post(sensorHealthTicker)
        previousMagnetic = null
        baselineReady = false
        baselineUsesWorldCoordinates = false
        calibrationStartedAt = 0L
        calibrationCount = 0
        calibrationX = 0.0
        calibrationY = 0.0
        calibrationZ = 0.0
        calibrationMagnitudeSum = 0.0
        lastMagneticEventAt = 0L
        consecutiveMagneticHits = 0
        magneticGraph.clear()
        val magneticRegistered = magneticSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        } ?: false
        magneticLabel.text = if (magneticRegistered) "MAGNETIC FIELD: waiting..." else "MAGNETOMETER: NOT AVAILABLE"
        accelerometerSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            motionLabel.text = "ACCELEROMETER: waiting..."
        } ?: run { motionLabel.text = "ACCELEROMETER: NOT AVAILABLE" }
        lightSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            lightLabel.text = "LIGHT: waiting..."
        } ?: run { lightLabel.text = "LIGHT: NOT AVAILABLE" }
        val rotationRegistered = rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: false
        latestEarthFieldReady = false
        rotationMatrixReady = false
        filteredEarthFieldReady = false
        sensorStatusLabel.text = if (magneticRegistered) {
            getString(if (rotationRegistered) R.string.scanner_running_compass else R.string.scanner_running_mag_only)
        } else getString(R.string.scanner_no_magnetometer)
        sensorEventLabel.text = if (magneticRegistered) getString(R.string.scan_waiting_live_event) else getString(R.string.scanner_unavailable_event)
        radarDirectionLabel.text = "DIRECTION: WAITING FOR LIVE DATA"
        magneticBaselineLabel.text = if (magneticRegistered) "BASELINE: live seed; calibrate for 20s average" else "BASELINE: unavailable"
        addSensorLog(getString(if (magneticRegistered) R.string.log_scan_started else R.string.log_scan_failed))
        if (!magneticRegistered) {
            sensorManager.unregisterListener(this)
            sensorScanActive = false
            if (::radarView.isInitialized) radarView.clearDetection()
        }
    }

    private fun beginMagneticCalibration() {
        if (!sensorScanActive) startSensorScan()
        if (!sensorScanActive || magneticSensor == null) {
            sensorEventLabel.text = "EVENT: magnetometer unavailable"
            toast(getString(R.string.magnetometer_unavailable))
            return
        }
        calibrationStartedAt = SystemClock.elapsedRealtime()
        filteredEarthFieldReady = false
        calibrationCount = 0
        calibrationX = 0.0
        calibrationY = 0.0
        calibrationZ = 0.0
        calibrationMagnitudeSum = 0.0
        baselineReady = false
        magneticBaselineLabel.text = "CALIBRATING: keep phone still (20s)"
        sensorEventLabel.text = "EVENT: collecting background field"
        addSensorLog(getString(R.string.log_calibration_started))
        ui.removeCallbacks(calibrationTicker)
        ui.post(calibrationTicker)
    }

    private fun finishMagneticCalibration() {
        if (calibrationStartedAt <= 0L) return
        ui.removeCallbacks(calibrationTicker)
        calibrationStartedAt = 0L
        if (calibrationCount <= 0) {
            baselineReady = false
            magneticBaselineLabel.text = "CALIBRATION FAILED: NO SENSOR DATA"
            sensorEventLabel.text = "EVENT: no magnetometer samples received"
            addSensorLog("Calibration failed: no samples")
            return
        }
        baselineX = (calibrationX / calibrationCount).toFloat()
        baselineY = (calibrationY / calibrationCount).toFloat()
        baselineZ = (calibrationZ / calibrationCount).toFloat()
        baselineReady = true
        baselineUsesWorldCoordinates = rotationMatrixReady
        baselineMagnitude = (calibrationMagnitudeSum / calibrationCount).toFloat()
        magneticBaselineLabel.text = String.format(Locale.US, "BASELINE: %.1f µT • READY", baselineMagnitude)
        sensorEventLabel.text = "EVENT: baseline calibrated"
        radarDirectionLabel.text = if (rotationMatrixReady) "MAGNETIC BEARING: MONITORING" else "DIRECTION: WAITING FOR COMPASS"
        radarView.clearDetection()
        addSensorLog(String.format(Locale.US, "Compass baseline set: %.1f µT", baselineMagnitude))
    }

    private fun stopSensorScan() {
        if (!::sensorManager.isInitialized) return
        sensorManager.unregisterListener(this)
        sensorScanActive = false
        if (::radarView.isInitialized) radarView.clearDetection()
        ui.removeCallbacks(sensorHealthTicker)
        ui.removeCallbacks(calibrationTicker)
        calibrationStartedAt = 0L
        if (::sensorStatusLabel.isInitialized) sensorStatusLabel.text = getString(R.string.scanner_stopped)
        if (::sensorEventLabel.isInitialized) sensorEventLabel.text = getString(R.string.scan_stopped_event)
        addSensorLog(getString(R.string.log_scan_stopped))
    }

    private fun addSensorLog(message: String) {
        if (!::sensorLogLabel.isInitialized) return
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
        sensorLogEntries.add(0, "$stamp  $message")
        while (sensorLogEntries.size > 8) sensorLogEntries.removeAt(sensorLogEntries.lastIndex)
        sensorLogLabel.text = sensorLogEntries.joinToString("\n", prefix = "EVENT LOG\n")
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!sensorScanActive) return
        try {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                // Cache the newest orientation only. Transform each fresh magnetic
                // sample with this matrix in the magnetometer callback below.
                SensorManager.getRotationMatrixFromVector(deviceToWorldRotation, event.values)
                rotationMatrixReady = true
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                if (event.values.size < 3) return
                lastMagneticSampleAt = SystemClock.elapsedRealtime()
                latestDeviceMagnetic[0] = event.values[0]; latestDeviceMagnetic[1] = event.values[1]; latestDeviceMagnetic[2] = event.values[2]
                val magnitude = kotlin.math.sqrt(event.values[0]*event.values[0] + event.values[1]*event.values[1] + event.values[2]*event.values[2])
                magneticLabel.text = String.format(Locale.US, "MAG FIELD: %.1f µT  X %.1f Y %.1f Z %.1f", magnitude, event.values[0], event.values[1], event.values[2])
                // If Android does not provide a rotation-vector sensor, keep the
                // magnetometer scanner and calibration working in device coordinates.
                // Compass bearings are only meaningful when Earth-coordinate data exists.
                val rawX = event.values[0]
                val rawY = event.values[1]
                val rawZ = event.values[2]
                val ex: Float
                val ey: Float
                val ez: Float
                if (rotationMatrixReady) {
                    // Rotate the CURRENT magnetometer sample, not a stale sample
                    // captured on the previous rotation-vector callback.
                    latestEarthField[0] = deviceToWorldRotation[0] * rawX + deviceToWorldRotation[1] * rawY + deviceToWorldRotation[2] * rawZ
                    latestEarthField[1] = deviceToWorldRotation[3] * rawX + deviceToWorldRotation[4] * rawY + deviceToWorldRotation[5] * rawZ
                    latestEarthField[2] = deviceToWorldRotation[6] * rawX + deviceToWorldRotation[7] * rawY + deviceToWorldRotation[8] * rawZ
                    latestEarthFieldReady = true
                    val alpha = 0.35f
                    if (!filteredEarthFieldReady) {
                        for (axis in 0..2) filteredEarthField[axis] = latestEarthField[axis]
                        filteredEarthFieldReady = true
                    } else {
                        for (axis in 0..2) filteredEarthField[axis] += alpha * (latestEarthField[axis] - filteredEarthField[axis])
                    }
                    ex = filteredEarthField[0]; ey = filteredEarthField[1]; ez = filteredEarthField[2]
                } else {
                    ex = rawX; ey = rawY; ez = rawZ
                }
                if (calibrationStartedAt > 0L) {
                    calibrationX += ex; calibrationY += ey; calibrationZ += ez
                    calibrationMagnitudeSum += kotlin.math.sqrt((ex * ex + ey * ey + ez * ez).toDouble())
                    calibrationCount++
                    // The independent UI ticker completes calibration after 20 seconds,
                    // even if sensor callbacks are delayed or temporarily stop.
                } else if (baselineReady && baselineUsesWorldCoordinates != rotationMatrixReady) {
                    // Android may deliver the first magnetic sample before the
                    // rotation vector. Re-seed once the coordinate frame changes
                    // rather than treating that frame change as a magnetic event.
                    baselineX = ex
                    baselineY = ey
                    baselineZ = ez
                    baselineMagnitude = kotlin.math.sqrt(ex * ex + ey * ey + ez * ez)
                    baselineUsesWorldCoordinates = rotationMatrixReady
                    consecutiveMagneticHits = 0
                    magneticGraph.clear()
                    radarView.clearDetection()
                    radarDirectionLabel.text = "DIR: -- • BASELINE FRAME UPDATED"
                    magneticBaselineLabel.text = String.format(Locale.US, "BASELINE: %.1f µT • FRAME UPDATED", baselineMagnitude)
                    addSensorLog("Baseline reseeded after coordinate-frame initialization")
                } else if (baselineReady) {
                    // Magnitude of the magnetic vector is invariant to handset rotation.
                    val currentMagnitude = kotlin.math.sqrt(ex * ex + ey * ey + ez * ez)
                    // Use the calibrated horizontal vector as the radar displacement.
                    // In world coordinates X points east and Y points north.
                    val dx = ex - baselineX
                    val dy = ey - baselineY
                    val dz = ez - baselineZ
                    // Include all three axes so Z-axis changes can create radar anomalies.
                    val deviation = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                    latestMagneticDeviation = deviation
                    magneticGraph.addSample(deviation)
                    magneticBaselineLabel.text = String.format(Locale.US, "VECTOR Δ: %.2f µT", deviation)
                    val candidate = RadarDetectionPolicy.isAnomaly(deviation)
                    if (candidate) consecutiveMagneticHits++ else consecutiveMagneticHits = 0
                    val active = consecutiveMagneticHits >= 3
                    if (!candidate && deviation < 3.0f) {
                        baselineX += dx * 0.002f
                        baselineY += dy * 0.002f
                        baselineZ += (ez - baselineZ) * 0.002f
                        baselineMagnitude += (currentMagnitude - baselineMagnitude) * 0.002f
                    }
                    val bearing = if (deviation >= 0.15f) {
                        ((Math.toDegrees(kotlin.math.atan2(dx.toDouble(), dy.toDouble())) + 360.0) % 360.0).toFloat()
                    } else null
                    radarView.setDetection(dx, dy, deviation, active)
                    radarDirectionLabel.text = when {
                        bearing == null -> "DIR: -- • FIELD STABLE"
                        active -> String.format(Locale.US, "AZIMUTH: %.0f° %s • CHANGE %.2f µT", bearing, compassDirection(bearing), deviation)
                        else -> String.format(Locale.US, "DIR: %.0f° %s • MONITORING", bearing, compassDirection(bearing))
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (active && now - lastMagneticEventAt >= 3000L) {
                        sensorEventLabel.text = String.format(Locale.US, "FIELD CHANGE: %.2f µT", deviation)
                        addSensorLog(getString(R.string.log_magnitude_change, deviation))
                        lastMagneticEventAt = now
                    }
                } else {
                    // Establish a provisional live baseline on the first sensor
                    // event. The explicit CALIBRATE button replaces it with a
                    // 20-second average; scan itself never starts calibration.
                    baselineX = ex
                    baselineY = ey
                    baselineZ = ez
                    baselineMagnitude = kotlin.math.sqrt(ex * ex + ey * ey + ez * ez)
                    baselineReady = true
                    baselineUsesWorldCoordinates = rotationMatrixReady
                    consecutiveMagneticHits = 0
                    magneticBaselineLabel.text = String.format(
                        Locale.US, "LIVE BASELINE: %.1f µT • CALIBRATE 20s FOR AVERAGE", baselineMagnitude
                    )
                    sensorEventLabel.text = "EVENT: live scan started"
                    radarDirectionLabel.text = "DIR: -- • FIELD STABLE"
                    radarView.clearDetection()
                    addSensorLog("Live baseline seeded from first magnetic sample")
                }
            }
            Sensor.TYPE_ACCELEROMETER -> if (event.values.size >= 3) motionLabel.text = String.format(Locale.US, "ACCEL: X %.2f Y %.2f Z %.2f m/s²", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_LIGHT -> if (event.values.isNotEmpty()) lightLabel.text = String.format(Locale.US, "LIGHT: %.1f lux", event.values[0])
        }
        } catch (error: Exception) {
            Log.e("GHOST_HUNTER", "Sensor callback failed", error)
            if (::sensorEventLabel.isInitialized) sensorEventLabel.text = "SENSOR ERROR: ${error.javaClass.simpleName}"
        }
    }

    private fun compassDirection(degrees: Float): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return names[((degrees + 22.5f) / 45f).toInt() % 8]
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD && accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
            if (::sensorEventLabel.isInitialized) sensorEventLabel.text = "MAGNETOMETER: LOW ACCURACY"
        }
    }

    private fun caption(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.16f
        setTextColor(Color.rgb(169, 177, 173))
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(3), 0, dp(3), 0)
    }

    private fun horizontalRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }

    private fun fullWidth(heightDp: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        if (heightDp == 0) LinearLayout.LayoutParams.WRAP_CONTENT else dp(heightDp)
    )

    private fun equalWeight() = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }

    private fun makeButton(
        label: String,
        buttonColor: Int,
        foreground: Int,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(foreground)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    lighten(buttonColor, 18),
                    buttonColor,
                    darken(buttonColor, 15)
                )
            ).apply {
                cornerRadius = dp(7).toFloat()
                setStroke(dp(1), Color.argb(90, 20, 20, 20))
            }
            minWidth = 0
            maxLines = 1
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2), dp(3), dp(2), dp(3))
            setOnClickListener {
                try {
                    action()
                } catch (error: Exception) {
                    Log.e("GHOST_HUNTER", "Button action failed: $label", error)
                    toast("Operation failed: ${error.message ?: "sensor error"}")
                }
            }
        }
    }

    private fun lighten(color: Int, amount: Int): Int {
        return Color.rgb(
            min(255, Color.red(color) + amount),
            min(255, Color.green(color) + amount),
            min(255, Color.blue(color) + amount)
        )
    }

    private fun darken(color: Int, amount: Int): Int {
        return Color.rgb(
            max(0, Color.red(color) - amount),
            max(0, Color.green(color) - amount),
            max(0, Color.blue(color) - amount)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun rootFolder(): File = File(filesDir, "DR60")

    private val recordingFileStore by lazy { RecordingFileStore(rootFolder()) }

    private fun folderDirectory(): File = recordingFileStore.folderDirectory(folder)

    private fun filesInFolder(): List<File> = recordingFileStore.filesInFolder(folder)

    private fun fileNumber(name: String): Int {
        return Regex("_(\\d+)").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun newRecordingFile(folderName: String): File =
        recordingFileStore.createNextFile(folderName)

    private fun refreshFiles() {
        if (!::filesContainer.isInitialized) return
        filesContainer.removeAllViews()
        val list = filesInFolder()
        folderFileCount = list.size
        if (selectedFile != null && !selectedFile!!.exists()) {
            selectedFile = null
            resetPlaybackSelectionState()
        }

        if (list.isEmpty()) {
            filesContainer.addView(TextView(this).apply {
                text = getString(R.string.folder_empty, folder)
                textSize = 12f
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, dp(14))
            }, fullWidth(45))
        } else {
            list.asReversed().forEach { file ->
                val selected = file == selectedFile
                val button = makeButton(
                    file.name + "    " + fileSizeLabel(file),
                    if (selected) Color.rgb(83, 105, 87) else Color.rgb(75, 79, 81),
                    Color.WHITE
                ) {
                    stopPlayback()
                    selectedFile = file
                    resetPlaybackSelectionState()
                    updateSelectedLabel()
                    refreshFiles()
                }
                val params = fullWidth(43).apply {
                    bottomMargin = dp(4)
                }
                filesContainer.addView(button, params)
            }
        }
        updateSelectedLabel()
        if (::playbackToggleButton.isInitialized) playbackToggleButton.isEnabled = selectedFile?.exists() == true && !recording
        lcd.folderLabel = folder
        lcd.fileNumber = folderFileCount
        lcd.invalidate()
    }

    private fun shareSelectedRecording() {
        if (recording || recordThread?.isAlive == true) {
            toast("STOP RECORDING BEFORE SHARING")
            return
        }
        val file = selectedFile
        if (file == null || !file.exists() || !file.isFile || file.length() <= 0L) {
            toast("SELECT A SAVED RECORDING FIRST")
            return
        }
        try {
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(sendIntent, "Share recording"))
        } catch (error: Exception) {
            Log.e("GHOST_HUNTER", "Could not share recording", error)
            toast("SHARING FAILED: " + (error.message ?: "unknown error"))
        }
    }

    private fun fileSizeLabel(file: File): String {
        val kb = file.length() / 1024L
        return kb.toString() + " KB"
    }

    private fun loadInvestigationLog() {
        val logFile = File(rootFolder(), "investigation.log")
        investigationLogEntries.clear()
        if (logFile.exists()) investigationLogEntries.addAll(logFile.readLines().takeLast(12).asReversed())
        refreshInvestigationLog()
    }

    private fun addInvestigationLog(type: String, detail: String, audioFile: File? = null) {
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())
        val relativePath = audioFile?.let { it.parentFile?.name + "/" + it.name } ?: ""
        val entry = "$stamp|$type|$detail|$relativePath"
        investigationLogEntries.add(0, entry)
        while (investigationLogEntries.size > 12) investigationLogEntries.removeAt(investigationLogEntries.lastIndex)
        try {
            rootFolder().mkdirs()
            File(rootFolder(), "investigation.log").appendText(entry + "\n")
        } catch (error: Exception) {
            Log.e("GHOST_HUNTER", "Could not write investigation log", error)
        }
        refreshInvestigationLog()
    }

    private fun refreshInvestigationLog() {
        if (!::investigationLogContainer.isInitialized) return
        investigationLogContainer.removeAllViews()
        if (investigationLogEntries.isEmpty()) {
            investigationLogContainer.addView(TextView(this).apply {
                text = getString(R.string.no_events_yet)
                textSize = 10f
                setTextColor(Color.rgb(130, 155, 135))
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
            }, fullWidth(38))
            return
        }
        investigationLogEntries.forEach { entry ->
            val parts = entry.split('|', limit = 4)
            val stamp = parts.getOrNull(0).orEmpty()
            val type = parts.getOrNull(1).orEmpty()
            val detail = parts.getOrNull(2).orEmpty()
            val path = parts.getOrNull(3).orEmpty()
            val label = if (path.isNotBlank()) "$stamp  [$type]\n$detail\nAUDIO: $path" else "$stamp  [$type]\n$detail"
            val row = TextView(this).apply {
                text = label
                textSize = 9f
                setTextColor(if (path.isNotBlank()) Color.rgb(174, 245, 175) else Color.rgb(185, 196, 187))
                typeface = Typeface.MONOSPACE
                setPadding(dp(5), dp(7), dp(5), dp(7))
                if (path.isNotBlank()) {
                    isClickable = true
                    setOnClickListener {
                        val file = File(rootFolder(), path)
                        if (file.exists()) {
                            stopPlayback()
                            folder = file.parentFile?.name ?: folder
                            selectedFile = file
                            resetPlaybackSelectionState()
                            refreshFiles()
                            toast(getString(R.string.recording_selected, file.name))
                        } else toast(getString(R.string.audio_file_not_found, path))
                    }
                }
            }
            investigationLogContainer.addView(row, fullWidth(0))
            investigationLogContainer.addView(View(this).apply {
                setBackgroundColor(Color.rgb(49, 72, 54))
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun resetPlaybackSelectionState() {
        recordedMillis = 0L
        playbackPosition = 0
        playbackSampleCount = 0
        playbackData = null
        pendingSeekSample = -1
        playbackRate = mode.sampleRate
        playbackPaused = false
        if (::seekBar.isInitialized) seekBar.progress = 0
        if (::playbackTimeLabel.isInitialized) playbackTimeLabel.text = "00:00 / --:--"
        if (::lcd.isInitialized) {
            lcd.elapsedMillis = 0L
            lcd.fileNumber = folderFileCount
            lcd.isPlaying = false
            lcd.invalidate()
        }
    }

    private fun updateSelectedLabel() {
        if (!::selectedLabel.isInitialized) return
        selectedLabel.text = selectedFile?.let {
            "SELECTED: " + it.name + "  (" + fileSizeLabel(it) + ")"
        } ?: getString(R.string.no_recording_selected)
    }

    private fun moveSelection(delta: Int) {
        if (recording) {
            toast(getString(R.string.stop_recording_first))
            return
        }
        val list = filesInFolder()
        if (list.isEmpty()) {
            toast(getString(R.string.no_recordings_in_folder))
            return
        }
        val current = selectedFile?.let { list.indexOf(it) } ?: -1
        val next = if (current < 0) {
            if (delta >= 0) 0 else list.lastIndex
        } else {
            (current + delta).coerceIn(0, list.lastIndex)
        }
        stopPlayback()
        selectedFile = list[next]
        resetPlaybackSelectionState()
        refreshFiles()
    }

    private fun confirmErase() {
        val file = selectedFile
        if (file == null || !file.exists()) {
            toast(getString(R.string.no_recording_to_erase))
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.erase_recording_title)
            .setMessage(getString(R.string.erase_recording_message, file.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                stopPlayback()
                if (file.delete()) {
                    selectedFile = null
                    resetPlaybackSelectionState()
                    refreshFiles()
                    toast(getString(R.string.recording_deleted))
                } else {
                    toast(getString(R.string.delete_failed))
                }
            }
            .show()
    }

    private fun requestRecordPermissionAndStart() {
        if (recording) {
            toast(getString(R.string.recording_already_running))
            return
        }
        if (playbackThread?.isAlive == true) stopPlayback()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            pendingPermissionStart = true
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun formatHardwareDb(value: Float): String {
        return if (!value.isFinite() || value <= -1000f) {
            "Unknown / Not reported by hardware"
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }

    private fun showMicrophoneDiagnostics() {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val report = StringBuilder()
        report.append("GHOST HUNTER • INPUT DIAGNOSTICS\n\n")
        report.append("APP CAPTURE REQUEST: 48000 Hz • PCM 16-bit • MONO\n")
        report.append("LAST NEGOTIATED CAPTURE RATE: " + (if (actualInputSampleRate > 0) "${actualInputSampleRate} Hz" else "not measured yet") + "\n")
        report.append("SOURCE ORDER: UNPROCESSED → VOICE_RECOGNITION\n")
        report.append("Digital gain does not increase physical mic sensitivity.\n\n")

        val inputs = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        } catch (error: Exception) {
            report.append("INPUT ENUMERATION ERROR: ${error.message}\n")
            emptyList()
        }

        report.append("ANDROID INPUT DEVICES: ${inputs.size}\n")
        if (inputs.isEmpty()) report.append("No input devices reported.\n")
        inputs.forEachIndexed { index, device ->
            report.append("\n[${index + 1}] ${device.productName}\n")
            report.append("ID ${device.id} • type ${device.type}\n")
            report.append("Rates: ${device.sampleRates?.joinToString().takeUnless { it.isNullOrBlank() } ?: "not specified"}\n")
            report.append("Channels: ${device.channelCounts?.joinToString().takeUnless { it.isNullOrBlank() } ?: "not specified"}\n")
            report.append("Channel masks: ${device.channelMasks?.joinToString().takeUnless { it.isNullOrBlank() } ?: "not specified"}\n")
        }

        report.append("\nMICROPHONE ARRAY INFO (if exposed):\n")
        try {
            val microphones = audioManager.microphones
            report.append("Reported microphones: ${microphones.size}\n")
            microphones.forEachIndexed { index, mic ->
                report.append("\nMIC ${index + 1}: type ${mic.type}, location ${mic.location}\n")
                report.append("Address: ${mic.address.ifBlank { "not reported" }}\n")
                report.append("Group ${mic.group}, index ${mic.indexInTheGroup}\n")
                val response = mic.frequencyResponse
                if (response.isNotEmpty()) {
                    val frequencies = response.map { it.first }.filter { it.isFinite() }
                    if (frequencies.isNotEmpty()) {
                        report.append("Frequency response points: ${frequencies.minOrNull()}–${frequencies.maxOrNull()} Hz\n")
                    }
                } else {
                    report.append("Frequency response: not reported\n")
                }
                report.append(
                    "Sensitivity: ${formatHardwareDb(mic.sensitivity)} dBFS/Pa • " +
                        "max SPL: ${formatHardwareDb(mic.maxSpl)} dB • " +
                        "min SPL: ${formatHardwareDb(mic.minSpl)} dB\n"
                )
            }
        } catch (error: Exception) {
            report.append("Microphone metadata unavailable: ${error.message}\n")
        }

        val activeRecorder = audioRecord
        report.append("\nACTIVE RECORDER ROUTE:\n")
        if (activeRecorder == null) {
            report.append("Recorder is stopped. Start REC to inspect its actual route.\n")
        } else {
            try {
                val route = activeRecorder.routedDevice
                if (route == null) {
                    report.append("No routed input reported yet.\n")
                } else {
                    report.append("${route.productName} • device ID ${route.id} • type ${route.type}\n")
                    report.append("Rates: ${route.sampleRates?.joinToString() ?: "not specified"}\n")
                    report.append("Channels: ${route.channelCounts?.joinToString() ?: "not specified"}\n")
                }
            } catch (error: Exception) {
                report.append("Route query failed: ${error.message}\n")
            }
        }

        report.append("\nIMPORTANT: listed microphones are hardware endpoints Android exposes; this does not mean the app records all of them simultaneously. Android/OEM routing decides the active microphone path.")
        val view = TextView(this).apply {
            text = report.toString()
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(220, 230, 220))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(view) }
        AlertDialog.Builder(this)
            .setTitle("MICROPHONE DIAGNOSTICS")
            .setView(scroll)
            .setPositiveButton("CLOSE", null)
            .show()
    }


    private fun requestCameraPermissionAndStart() {
        if (cameraEnabled) return
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else {
            pendingCameraPermission = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        if (cameraEnabled) return
        cameraEnabled = true
        cameraPreview.visibility = View.VISIBLE
        cameraToggleButton.text = getString(R.string.camera_off)
        cameraStatusOverlay.text = CameraStatusPolicy.overlay(cameraEnabled, cameraMode.label, getString(R.string.camera_off_overlay), getString(R.string.camera_active_overlay))
        cameraTelemetryLabel.text = getString(R.string.camera_standby_telemetry)
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                if (!cameraEnabled || isFinishing) return@addListener
                cameraProvider = provider
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(cameraPreview.surfaceProvider) }
                val stillCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                imageCapture = stillCapture
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(320, 240))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { proxy ->
                    try { analyzeCameraFrame(proxy) }
                    catch (error: Exception) { Log.e("GHOST_HUNTER", "Camera analysis failed", error) }
                    finally { proxy.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, stillCapture, analysis)
                runOnUiThread {
                    cameraStatusOverlay.text = CameraStatusPolicy.overlay(cameraEnabled, cameraMode.label, getString(R.string.camera_off_overlay), getString(R.string.camera_active_overlay))
                    updateCameraTelemetry()
                    toast(getString(R.string.camera_started))
                }
            } catch (error: Exception) {
                Log.e("GHOST_HUNTER", "Camera start failed", error)
                runOnUiThread {
                    cameraEnabled = false
                    cameraToggleButton.text = getString(R.string.camera_on)
                    cameraStatusOverlay.text = getString(R.string.camera_error_overlay)
                    cameraPreview.visibility = View.GONE
                    cameraProcessedImage.visibility = View.GONE
                    toast(getString(R.string.camera_error, error.message ?: "unavailable"))
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera(clearPendingPermission: Boolean = true) {
        cameraEnabled = false
        if (clearPendingPermission) pendingCameraPermission = false
        try { cameraProvider?.unbindAll() } catch (error: Exception) { Log.w("GHOST_HUNTER", "Camera stop warning", error) }
        imageCapture = null
        previousCameraLuma = null
        if (::cameraPreview.isInitialized) cameraPreview.visibility = View.GONE
        if (::cameraToggleButton.isInitialized) cameraToggleButton.text = getString(R.string.camera_on)
        if (::cameraProcessedImage.isInitialized) {
            cameraProcessedImage.setImageBitmap(null)
            cameraProcessedImage.visibility = View.GONE
        }
        if (::cameraStatusOverlay.isInitialized) cameraStatusOverlay.text = getString(R.string.camera_off_overlay)
        if (::cameraTelemetryLabel.isInitialized) cameraTelemetryLabel.text = getString(R.string.camera_standby_telemetry)
    }

    private fun analyzeCameraFrame(image: ImageProxy) {
        if (!cameraEnabled || image.planes.isEmpty()) return
        val width = image.width
        val height = image.height
        val plane = image.planes[0]
        val buffer = plane.buffer
        val luma = ByteArray(width * height)
        var index = 0
        for (y in 0 until height) {
            val rowStart = y * plane.rowStride
            for (x in 0 until width) {
                val pos = rowStart + x * plane.pixelStride
                luma[index++] = if (pos < buffer.limit()) buffer.get(pos) else 0
            }
        }
        val selected = cameraMode
        if (selected == CameraMode.RAW) {
            previousCameraLuma = luma
            return
        }
        val previous = previousCameraLuma
        val pixels = IntArray(width * height)
        var lowLightBlack = 0
        var lowLightRange = 255
        var lowLightGamma = 0.62f
        if (selected == CameraMode.LOW_LIGHT && luma.isNotEmpty()) {
            val histogram = IntArray(256)
            var totalLuma = 0L
            luma.forEach { sample ->
                val value = sample.toInt() and 0xff
                histogram[value]++
                totalLuma += value
            }
            fun percentile(target: Int): Int {
                var accumulated = 0
                for (value in histogram.indices) {
                    accumulated += histogram[value]
                    if (accumulated >= target) return value
                }
                return 255
            }
            lowLightBlack = percentile((luma.size * 0.06f).toInt()).coerceIn(0, 24)
            val white = percentile((luma.size * 0.96f).toInt()).coerceAtLeast(lowLightBlack + 32)
            lowLightRange = (white - lowLightBlack).coerceAtLeast(32)
            val mean = totalLuma.toFloat() / luma.size / 255f
            lowLightGamma = (0.58f + mean * 0.38f).coerceIn(0.42f, 0.82f)
        }
        for (i in luma.indices) {
            val current = luma[i].toInt() and 0xff
            pixels[i] = when (selected) {
                CameraMode.RAW -> Color.rgb(current, current, current)
                CameraMode.LOW_LIGHT -> {
                    val stretched = ((current - lowLightBlack).toFloat() / lowLightRange)
                        .coerceIn(0f, 1f)
                    val lifted = (stretched.pow(lowLightGamma) * 255f).toInt().coerceIn(0, 255)
                    val phosphor = (lifted * 0.92f).toInt().coerceIn(0, 255)
                    Color.rgb((phosphor * 0.28f).toInt(), phosphor, (phosphor * 0.42f).toInt())
                }
                CameraMode.MOTION -> {
                    val old = previous?.get(i)?.toInt()?.and(0xff) ?: current
                    val diff = abs(current - old)
                    val glow = if (diff < 12) 0 else ((diff - 12) * 7).coerceIn(0, 255)
                    Color.rgb(glow, (glow * 0.72f).toInt(), (glow * 0.08f).toInt())
                }
            }
        }
        previousCameraLuma = luma
        val sourceBitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val rotation = image.imageInfo.rotationDegrees
        val bitmap = if (rotation == 0) {
            sourceBitmap
        } else {
            val transform = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(sourceBitmap, 0, 0, width, height, transform, true).also {
                if (it !== sourceBitmap) sourceBitmap.recycle()
            }
        }
        runOnUiThread {
            if (cameraEnabled && cameraMode == selected && ::cameraProcessedImage.isInitialized) {
                val savedFrame = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                latestProcessedCameraBitmap?.recycle()
                latestProcessedCameraBitmap = savedFrame
                cameraProcessedImage.setImageBitmap(bitmap)
                cameraProcessedImage.visibility = View.VISIBLE
            } else bitmap.recycle()
        }
    }

    private fun updateCameraTelemetry() {
        if (!cameraEnabled) return
        val time = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
        cameraStatusOverlay.text = getString(R.string.camera_active_overlay, cameraMode.label)
        cameraTelemetryLabel.text = getString(
            R.string.camera_live_telemetry,
            String.format(Locale.US, "%.2f µT", latestMagneticDeviation),
            String.format(Locale.US, "%02d%%", (inputLevel * 100f).toInt().coerceIn(0, 100)),
            time
        )
    }

    private fun captureCameraSnapshot() {
        if (!cameraEnabled || imageCapture == null) {
            toast(getString(R.string.turn_camera_on_for_snapshot))
            return
        }
        val selectedMode = cameraMode
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date())
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())
        val metadata = String.format(Locale.US,
            "GHOST HUNTER PHOTO\\nTime: %s\\nCamera mode: %s\\nMagnetic deviation: %.2f µT\\nAudio input level: %d%%\\nSaved using the selected in-app camera display mode.",
            time, selectedMode.label, latestMagneticDeviation, (inputLevel * 100f).toInt().coerceIn(0, 100))
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "GHOST_HUNTER_$stamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GhostHunter")
            put(MediaStore.Images.Media.DESCRIPTION, metadata)
        }
        if (selectedMode == CameraMode.RAW) {
            val capture = imageCapture ?: return
            val options = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
            capture.takePicture(options, ContextCompat.getMainExecutor(this),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        addInvestigationLog("SNAPSHOT", "RAW photo saved: GHOST_HUNTER_$stamp.jpg")
                        toast(getString(R.string.snapshot_saved))
                    }
                    override fun onError(exception: ImageCaptureException) {
                        Log.e("GHOST_HUNTER", "RAW snapshot failed", exception)
                        toast(getString(R.string.snapshot_failed, exception.message ?: "camera error"))
                    }
                })
            return
        }
        val frame = latestProcessedCameraBitmap?.copy(Bitmap.Config.ARGB_8888, false)
        if (frame == null || frame.isRecycled) {
            toast("WAIT FOR THE PROCESSED CAMERA IMAGE")
            return
        }
        try {
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create gallery item")
            val output = contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open gallery item")
            output.use { stream ->
                if (!frame.compress(Bitmap.CompressFormat.JPEG, 95, stream)) throw IllegalStateException("JPEG encoding failed")
            }
            addInvestigationLog("SNAPSHOT", selectedMode.label + " photo saved: GHOST_HUNTER_" + stamp + ".jpg")
            toast(getString(R.string.snapshot_saved))
        } catch (error: Exception) {
            Log.e("GHOST_HUNTER", "Processed snapshot failed", error)
            toast(getString(R.string.snapshot_failed, error.message ?: "save error"))
        } finally {
            frame.recycle()
        }
    }

    private fun createAudioRecord(): AudioRecord? {
        val inputRate = INPUT_SAMPLE_RATE
        val minimum = AudioRecord.getMinBufferSize(
            inputRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minimum <= 0) return null
        val bufferSize = max(minimum * 2, 8192)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        )
        for (source in sources) {
            val candidate = try {
                AudioRecord(
                    source,
                    inputRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (_: Exception) {
                null
            }
            if (candidate != null) {
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    try {
                        candidate.startRecording()
                        if (candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            actualInputSampleRate = candidate.sampleRate.takeIf { it > 0 } ?: inputRate
                            candidate.stop()
                            return candidate
                        }
                    } catch (_: Exception) {
                    }
                }
                candidate.release()
            }
        }
        return null
    }

    private fun startRecording() {
        if (recording) return
        if (recordThread?.isAlive == true) {
            toast(getString(R.string.previous_recording_finishing))
            return
        }
        val selectedMode = mode
        val recordingFolder = folder
        val recorder = createAudioRecord()
        if (recorder == null) {
            toast(getString(R.string.microphone_unavailable))
            return
        }
        val target = try {
            newRecordingFile(recordingFolder).also {
                check(it.parentFile?.name == recordingFolder) { "Recording folder mismatch" }
            }
        } catch (error: Exception) {
            recorder.release()
            toast(getString(R.string.file_create_failed, error.message ?: "storage error"))
            return
        }
        val writer = try {
            ImaAdpcmWaveWriter(target, selectedMode.sampleRate)
        } catch (error: Exception) {
            recorder.release()
            target.delete()
            toast(getString(R.string.wav_create_failed, error.message ?: "unknown"))
            return
        }

        audioRecord = recorder
        adpcmWriter = writer
        selectedFile = target
        recordedMillis = 0L
        inputLevel = 0f
        recordingStartedAt = SystemClock.elapsedRealtime()
        recording = true
        lcd.isRecording = true
        addInvestigationLog("REC START", getString(R.string.log_manual_started), target)
        refreshFiles()

        try {
            recorder.startRecording()
        } catch (error: Exception) {
            recording = false
            recorder.release()
            audioRecord = null
            writer.close()
            target.delete()
            toast(getString(R.string.recording_start_failed, error.message ?: "unknown"))
            return
        }

        recordThread = Thread {
            val autoCapture = EvpAutoCapture(selectedMode.sampleRate)
            val captureRate = actualInputSampleRate
            val processor = when (selectedMode) {
                RecordMode.WIDE -> Dr60Dsp(captureRate, selectedMode.sampleRate, 11200.0)
                RecordMode.LP -> Dr60Dsp(captureRate, selectedMode.sampleRate, 1700.0)
                RecordMode.SP -> Dr60Dsp(captureRate, selectedMode.sampleRate, 2500.0)
            }
            val wideProcessor = if (selectedMode == RecordMode.WIDE) {
                WideSpectrumHeterodyne(captureRate)
            } else {
                null
            }
            val input = ShortArray(1024)
            try {
                while (recording) {
                    val count = recorder.read(input, 0, input.size, AudioRecord.READ_BLOCKING)
                    if (count > 0 && recording) {
                        val dspInput = if (wideProcessor != null) {
                            wideProcessor.process(input, count)
                        } else {
                            input
                        }
                        val processed = processor.process(dspInput, count)
                        if (processed.isNotEmpty()) {
                            writer.writeSamples(processed, processed.size)
                            if (::evpSpectrumView.isInitialized) {
                                evpSpectrumView.submit(processed, selectedMode.sampleRate)
                            }
                            if (autoCaptureEnabled) {
                                val capture = autoCapture.process(processed, processed.size)
                                if (capture.started) {
                                    ui.post {
                                        if (::autoCaptureStatus.isInitialized) autoCaptureStatus.text = "EVENT DETECTED • buffering audio"
                                        addInvestigationLog("EVP DETECTED", getString(R.string.log_audio_trigger))
                                    }
                                }
                                val clip = capture.completed
                                if (clip != null && clip.isNotEmpty()) {
                                    try {
                                        val eventFile = newRecordingFile(recordingFolder)
                                        check(eventFile.parentFile?.name == recordingFolder) { "Auto-capture folder mismatch" }
                                        val eventWriter = ImaAdpcmWaveWriter(eventFile, selectedMode.sampleRate)
                                        eventWriter.writeSamples(clip, clip.size)
                                        eventWriter.finish()
                                        ui.post {
                                            if (::autoCaptureStatus.isInitialized) autoCaptureStatus.text = "EVENT SAVED • " + eventFile.name
                                            addInvestigationLog("EVP AUTO", getString(R.string.log_auto_saved), eventFile)
                                            refreshFiles()
                                            toast("EVP event saved: " + eventFile.name)
                                        }
                                    } catch (_: Exception) {
                                        ui.post {
                                            if (::autoCaptureStatus.isInitialized) autoCaptureStatus.text = "EVENT SAVE ERROR"
                                        }
                                    }
                                }
                            }
                        }
                        inputLevel = processor.lastLevel
                        recordedMillis = (SystemClock.elapsedRealtime() - recordingStartedAt)
                            .coerceAtLeast(0L)
                    } else if (count < 0 && recording) {
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                recording = false
                try {
                    writer.finish()
                } catch (_: Exception) {
                    try {
                        writer.close()
                    } catch (_: Exception) {
                    }
                }
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                recorder.release()
                if (audioRecord === recorder) audioRecord = null
                adpcmWriter = null
                ui.post {
                    recordedMillis = (SystemClock.elapsedRealtime() - recordingStartedAt)
                        .coerceAtLeast(0L)
                    selectedFile = RecordingSelectionPolicy.selectSavedRecording(target, folder) ?: target
                    addInvestigationLog("REC SAVED", getString(R.string.log_manual_saved), target)
                    playbackData = null
                    playbackPosition = 0
                    val metadata = try { ImaAdpcmWaveReader.readMetadata(target) } catch (error: Exception) {
                        Log.e("GHOST_HUNTER", "Could not inspect saved recording", error)
                        null
                    }
                    playbackSampleCount = metadata?.sampleCount ?: 0
                    playbackRate = metadata?.sampleRate ?: selectedMode.sampleRate
                    refreshFiles()
                    toast(getString(R.string.recording_saved_selected, target.name))
                }
            }
        }.apply {
            name = "DR60-AudioRecord"
            start()
        }
        toast(getString(R.string.recording_started, selectedMode.label))
    }

    private fun stopAll() {
        if (recording || recordThread?.isAlive == true) {
            try {
                audioRecord?.stop()
            } catch (_: Exception) {
            }
            // Wait briefly for the recording thread to finalize the WAV header
            // before PLAY can open the just-recorded file.
            try {
                recordThread?.join(2500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            recording = false
            refreshFiles()
        }
        stopPlayback()
    }

    private fun stopPlayback() {
        playbackStopRequested = true
        playbackPaused = false
        val activeThread = playbackThread
        try {
            playbackTrack?.pause()
            playbackTrack?.flush()
        } catch (_: Exception) {
        }
        // The playback worker owns and releases its AudioTrack. Do not release it
        // from the UI thread while a blocking write may still be in progress.
        if (activeThread != null && activeThread !== Thread.currentThread()) {
            try {
                activeThread.join(1200L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        if (activeThread == null || !activeThread.isAlive) {
            playbackData = null
            playbackSampleCount = 0
            pendingSeekSample = -1
            playbackPosition = 0
            playbackThread = null
            if (::playbackTimeLabel.isInitialized) playbackTimeLabel.text = "00:00 / --:--"
        }
        if (::seekBar.isInitialized) seekBar.progress = 0
        if (::lcd.isInitialized) {
            lcd.isPlaying = false
            lcd.elapsedMillis = 0L
            lcd.invalidate()
        }
    }

    private fun togglePlayback() {
        if (recording) {
            toast(getString(R.string.stop_recording_first))
            return
        }
        val activeThread = playbackThread
        if (activeThread != null && activeThread.isAlive) {
            if (playbackStopRequested) {
                toast(getString(R.string.playback_stopping))
                return
            }
            playbackPaused = !playbackPaused
            if (playbackPaused) {
                try {
                    playbackTrack?.pause()
                } catch (_: Exception) {
                }
                toast(getString(R.string.pause))
            } else {
                try {
                    playbackTrack?.play()
                } catch (_: Exception) {
                }
                toast(getString(R.string.play))
            }
            return
        }
        val file = selectedFile
        if (file == null || !file.exists()) {
            toast(getString(R.string.select_recording))
            return
        }
        playbackStopRequested = false
        playbackPaused = false
        pendingSeekSample = -1
        playbackPosition = 0
        playbackThread = Thread {
            var track: AudioTrack? = null
            var completedNormally = false
            try {
                val decoded = ImaAdpcmWaveReader.decode(file)
                playbackData = decoded.samples
                playbackRate = decoded.sampleRate
                playbackSampleCount = decoded.samples.size
                val minimum = AudioTrack.getMinBufferSize(
                    decoded.sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minimum <= 0) throw IllegalStateException("AudioTrack sample rate unsupported")
                val bufferBytes = max(minimum * 2, 4096)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(decoded.sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioTrack initialization failed")
                }
                playbackTrack = track
                track.play()
                ui.post {
                    lcd.isPlaying = true
                    toast("PLAY — " + file.name)
                }

                val enhancer = AudioPlaybackEnhancer(decoded.sampleRate)
                val selectedEnhancement = playbackEnhancement.ordinal
                var position = 0
                while (!playbackStopRequested && position < decoded.samples.size) {
                    val seek = pendingSeekSample
                    if (seek >= 0) {
                        position = seek.coerceIn(0, max(0, decoded.samples.lastIndex))
                        pendingSeekSample = -1
                        track.pause()
                        track.flush()
                        if (!playbackPaused) track.play()
                    }
                    if (playbackPaused) {
                        Thread.sleep(45L)
                        continue
                    }
                    val count = min(1024, decoded.samples.size - position)
                    val playbackChunk = enhancer.process(decoded.samples, position, count, selectedEnhancement)
                    val written = track.write(
                        playbackChunk,
                        0,
                        playbackChunk.size,
                        AudioTrack.WRITE_BLOCKING
                    )
                    if (written < 0) throw IllegalStateException("AudioTrack write error " + written)
                    if (written == 0) {
                        Thread.sleep(8L)
                    } else {
                        position += written
                        playbackPosition = position
                    }
                }
                if (!playbackStopRequested) {
                    track.stop()
                    playbackPosition = decoded.samples.size
                    completedNormally = true
                }
            } catch (error: Exception) {
                ui.post { toast(getString(R.string.playback_error, error.message ?: "unknown")) }
            } finally {
                try {
                    track?.release()
                } catch (_: Exception) {
                }
                if (playbackTrack === track) playbackTrack = null
                playbackData = null
                if (!completedNormally) {
                    playbackSampleCount = 0
                    playbackPosition = 0
                    pendingSeekSample = -1
                }
                playbackPaused = false
                playbackStopRequested = false
                ui.post {
                    lcd.isPlaying = false
                    if (!completedNormally) {
                        seekBar.progress = 0
                        playbackTimeLabel.text = "00:00 / --:--"
                        lcd.elapsedMillis = 0L
                    } else {
                        seekBar.progress = 1000
                    }
                    playbackThread = null
                    lcd.invalidate()
                }
            }
        }.apply {
            name = "DR60-AudioPlayback"
            start()
        }
    }

    private fun currentElapsedMillis(): Long {
        return when {
            recording -> (SystemClock.elapsedRealtime() - recordingStartedAt).coerceAtLeast(0L)
            playbackSampleCount > 0 -> playbackPosition.toLong() * 1000L / max(1, playbackRate)
            else -> recordedMillis
        }
    }

    private fun formatTime(milliseconds: Long): String {
        val seconds = milliseconds / 1000L
        val minutes = seconds / 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds % 60L)
    }

    private fun toast(message: String) {
        currentToast?.cancel()
        currentToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun updateBatteryIndicator(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - batteryRefreshAt < 30_000L) return
        batteryRefreshAt = now
        val manager = getSystemService(BATTERY_SERVICE) as BatteryManager
        val capacity = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        batteryLevel = capacity.takeIf { it in 0..100 } ?: -1
        if (::lcd.isInitialized) lcd.invalidate()
    }

    companion object {
        private const val INPUT_SAMPLE_RATE = 48000
    }

    private inner class LcdView(context: android.content.Context) : View(context) {
        var elapsedMillis = 0L
        var level = 0f
        var modeLabel = "SP"
        var folderLabel = "A"
        var fileNumber = 0
        var isRecording = false
        var isPlaying = false

        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(164, 176, 154) // #A4B09A classic LCD
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
            color = Color.rgb(125, 130, 124)
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 32, 22) // #182016
            typeface = Typeface.create("monospace", Typeface.BOLD)
        }
        private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 32, 22) // #182016
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = dp(10).toFloat()
        }

        init {
            isClickable = true
            contentDescription = "DR-60 LCD status. Tap the HOLD area to lock or unlock controls."
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val holdArea = event.x in (width * 0.32f)..(width * 0.66f) &&
                event.y in 0f..dp(36).toFloat()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> return holdArea || super.onTouchEvent(event)
                MotionEvent.ACTION_UP -> {
                    if (holdArea) {
                        holdEnabled = !holdEnabled
                        toast(getString(if (holdEnabled) R.string.hold_enabled else R.string.hold_disabled))
                        invalidate()
                        performClick()
                        return true
                    }
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val box = RectF(dp(5).toFloat(), dp(5).toFloat(), width - dp(5).toFloat(), height - dp(5).toFloat())
            backgroundPaint.color = Color.rgb(164, 176, 154) // #A4B09A
            backgroundPaint.shader = null
            canvas.drawRoundRect(box, dp(7).toFloat(), dp(7).toFloat(), backgroundPaint)
            canvas.drawRoundRect(box, dp(7).toFloat(), dp(7).toFloat(), borderPaint)

            smallPaint.textSize = dp(10).toFloat()
            canvas.drawText(if (isRecording) "REC  ●" else if (isPlaying) "PLAY  ▶" else "STOP", dp(18).toFloat(), dp(25).toFloat(), smallPaint)
            canvas.drawText(if (holdEnabled) "HOLD ON" else "HOLD OFF", width * 0.36f, dp(25).toFloat(), smallPaint)
            val batteryText = if (batteryLevel >= 0) "BAT ${batteryLevel}%" else "BAT --"
            canvas.drawText(batteryText, width - dp(72).toFloat(), dp(25).toFloat(), smallPaint)

            textPaint.textSize = dp(47).toFloat()
            val seconds = elapsedMillis / 1000L
            val time = String.format(Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)
            canvas.drawText(time, dp(18).toFloat(), height * 0.60f, textPaint)

            textPaint.textSize = dp(16).toFloat()
            canvas.drawText(modeLabel, width - dp(56).toFloat(), height * 0.60f, textPaint)
            smallPaint.textSize = dp(10).toFloat()
            canvas.drawText("FOLDER " + folderLabel, dp(18).toFloat(), height - dp(18).toFloat(), smallPaint)
            canvas.drawText("FILE " + String.format(Locale.US, "%03d", fileNumber), width * 0.45f, height - dp(18).toFloat(), smallPaint)

            val meterLeft = width * 0.55f
            val meterTop = dp(39).toFloat()
            val meterWidth = width * 0.38f
            val bars = 8
            for (i in 0 until bars) {
                val barWidth = meterWidth / bars * 0.72f
                val x = meterLeft + i * meterWidth / bars
                val active = level > (i + 1) / bars.toFloat() * 0.75f
                backgroundPaint.color = if (active) Color.rgb(47, 75, 48) else Color.argb(55, 42, 57, 45)
                canvas.drawRect(
                    x,
                    meterTop + dp(2).toFloat(),
                    x + barWidth,
                    meterTop + dp(10 + i % 2 * 2).toFloat(),
                    backgroundPaint
                )
            }
            backgroundPaint.color = Color.TRANSPARENT
        }
    }
}

/**
 * Playback-only EVP filters. Source WAV/ADPCM recordings are never modified.
 * NORMAL passes samples through; VOICE and DETAIL use gentle band-pass filtering
 * with bounded gain compensation to make quiet details easier to audition.
 */
private class AudioPlaybackEnhancer(private val sampleRate: Int) {
    private var lowState = 0f
    private var highState = 0f
    private var envelope = 450f
    private var gain = 1f

    fun process(source: ShortArray, offset: Int, count: Int, mode: Int): ShortArray {
        if (mode == 0) return source.copyOfRange(offset, offset + count)
        val output = ShortArray(count)
        val lowCut = if (mode == 1) 180.0 else 700.0
        val highCut = min(if (mode == 1) 3000.0 else 7200.0, sampleRate * 0.44)
        val lowAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * lowCut / sampleRate)).toFloat()
        val highAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * highCut / sampleRate)).toFloat()
        for (i in 0 until count) {
            val input = source[offset + i].toFloat()
            lowState += lowAlpha * (input - lowState)
            highState += highAlpha * (input - highState)
            val band = (highState - lowState) * if (mode == 1) 1.65f else 1.9f
            val magnitude = abs(band)
            envelope += (magnitude - envelope) * if (magnitude > envelope) 0.08f else 0.012f
            val targetGain = (5200f / max(90f, envelope)).coerceIn(0.8f, 4.5f)
            gain += (targetGain - gain) * if (targetGain > gain) 0.025f else 0.008f
            val amplified = band * gain
            val limited = amplified / (1f + abs(amplified) / 26000f)
            output[i] = limited.coerceIn(-32768f, 32767f).toInt().toShort()
        }
        return output
    }
}

/**
 * WIDE-mode heterodyne front end.
 *
 * The 48 kHz microphone stream is split into a low band and a high band.
 * The low band remains at its original frequencies. The high band (roughly
 * 16–24 kHz) is multiplied by a 12 kHz local oscillator, translating its
 * lower sideband into approximately 4–12 kHz. The combined signal is then
 * sent through the same DR60 AGC/gate/IMA-ADPCM path.
 *
 * At 48 kHz, 24 kHz is the Nyquist limit, not a guaranteed microphone response.
 * Real usable bandwidth depends on the handset microphone, analog front end,
 * Android audio HAL and any hardware filtering.
 */
private class WideSpectrumHeterodyne(
    private val sampleRate: Int
) {
    private val splitAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 15500.0 / sampleRate)).toFloat()
    private var lowBandState = 0f
    private var oscillatorPhase = 0.0
    private val oscillatorStep = 2.0 * PI * 12000.0 / sampleRate

    fun process(input: ShortArray, count: Int): ShortArray {
        val output = ShortArray(count)
        for (i in 0 until count) {
            val raw = input[i].toFloat()
            lowBandState += splitAlpha * (raw - lowBandState)
            val lowBand = lowBandState
            val highBand = raw - lowBandState

            // A cosine heterodyne moves ultrasonic energy down by 12 kHz.
            val translatedHigh = highBand * sin(oscillatorPhase).toFloat()
            oscillatorPhase += oscillatorStep
            if (oscillatorPhase >= 2.0 * PI) oscillatorPhase -= 2.0 * PI

            // Keep headroom before the shared nonlinear AGC and IMA encoder.
            val mixed = (lowBand * 0.72f) + (translatedHigh * 0.72f)
            output[i] = mixed.coerceIn(-32768f, 32767f).toInt().toShort()
        }
        return output
    }
}

/**
 * One-pole tone shaping, sample-rate conversion by sample selection,
 * fast nonlinear AGC, hard gate and intentionally subtle analogue-like artifacts.
 * The weak one-pole roll-off leaves audible aliasing instead of using a steep AA filter.
 */
private class Dr60Dsp(
    private val inputRate: Int,
    private val outputRate: Int,
    cutoffHz: Double = 2800.0
) {
    private val cutoffAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * cutoffHz / inputRate)).toFloat()
    private var lowPass = 0f
    private var envelope = 900f
    private var gain = 1f
    private var phase = 0
    var lastLevel = 0f
        private set

    fun process(input: ShortArray, count: Int): ShortArray {
        val output = ShortArray(ceil(count.toDouble() * outputRate / inputRate).toInt() + 4)
        var outIndex = 0
        var peak = 0f

        for (i in 0 until count) {
            // UNPROCESSED can be exceptionally quiet on some Samsung audio paths.
            // Apply 12x analogue-style input gain, then a smooth pre-AGC limiter.
            val raw = input[i].toFloat()
            // Amplify only the real microphone samples. No synthetic noise is added.
            val amplified = raw * 12.0f
            val preLimited = amplified / (1.0f + abs(amplified) / 30000.0f)

            val magnitude = abs(preLimited)
            envelope += (magnitude - envelope) * if (magnitude > envelope) 0.085f else 0.012f

            // Strong upward AGC: the release remains active in pauses, lifting
            // room tone, microphone hiss and deliberately generated codec texture.
            val wantedGain = (14500.0f / max(24.0f, envelope)).coerceIn(0.75f, 26.0f)
            gain += (wantedGain - gain) * if (wantedGain > gain) 0.20f else 0.035f

            lowPass += cutoffAlpha * (preLimited - lowPass)
            var shaped = lowPass * gain

            // Soft saturation retains loud speech while avoiding abrupt digital clipping.
            shaped = shaped / (1.0f + abs(shaped) / 19000.0f) * 1.42f

            phase += outputRate
            if (phase >= inputRate) {
                phase -= inputRate

                // Output contains only processed microphone audio.
                val sample = shaped.coerceIn(-32768f, 32767f)
                output[outIndex++] = sample.toInt().toShort()
                peak = max(peak, abs(sample))
            }
        }

        lastLevel = (peak / 18000f).coerceIn(0f, 1f)
        return output.copyOf(outIndex)
    }
}

/**
 * RIFF/WAVE writer using Microsoft IMA ADPCM (format tag 0x0011), mono blocks.
 * Each block carries one 16-bit predictor, one step-index byte and 256 4-bit deltas.
 */
internal class ImaAdpcmWaveWriter(
    private val file: File,
    private val sampleRate: Int
) {
    companion object {
        private const val BLOCK_ALIGN = 132
        private const val SAMPLES_PER_BLOCK = 257
        private const val DATA_OFFSET = 60
    }

    private val raf = RandomAccessFile(file, "rw")
    private val pending = ShortArray(SAMPLES_PER_BLOCK)
    private var pendingCount = 0
    private var samplesWritten = 0L
    private var finished = false

    init {
        file.parentFile?.mkdirs()
        raf.setLength(0)
        writeFourCc("RIFF")
        writeIntLE(0)
        writeFourCc("WAVE")
        writeFourCc("fmt ")
        writeIntLE(20)
        writeShortLE(0x0011)
        writeShortLE(1)
        writeIntLE(sampleRate)
        writeIntLE(sampleRate * BLOCK_ALIGN / SAMPLES_PER_BLOCK)
        writeShortLE(BLOCK_ALIGN)
        writeShortLE(4)
        writeShortLE(2)
        writeShortLE(SAMPLES_PER_BLOCK)
        writeFourCc("fact")
        writeIntLE(4)
        writeIntLE(0)
        writeFourCc("data")
        writeIntLE(0)
        check(raf.filePointer == DATA_OFFSET.toLong())
    }

    @Synchronized
    fun writeSamples(samples: ShortArray, count: Int) {
        if (finished || count <= 0) return
        var offset = 0
        while (offset < count) {
            val copyCount = min(SAMPLES_PER_BLOCK - pendingCount, count - offset)
            System.arraycopy(samples, offset, pending, pendingCount, copyCount)
            pendingCount += copyCount
            offset += copyCount
            samplesWritten += copyCount.toLong()
            if (pendingCount == SAMPLES_PER_BLOCK) writeBlock()
        }
    }

    @Synchronized
    fun finish() {
        if (finished) return
        if (pendingCount > 0) {
            val last = pending[pendingCount - 1]
            for (i in pendingCount until SAMPLES_PER_BLOCK) pending[i] = last
            writeBlock()
        }
        val fileLength = raf.length()
        raf.seek(4)
        writeIntLE((fileLength - 8L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        raf.seek(48)
        writeIntLE(samplesWritten.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        raf.seek(56)
        writeIntLE((fileLength - DATA_OFFSET).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        raf.fd.sync()
        raf.close()
        finished = true
    }

    @Synchronized
    fun close() {
        if (!finished) {
            try {
                raf.close()
            } catch (_: Exception) {
            }
            finished = true
        }
    }

    private fun writeBlock() {
        if (pendingCount <= 0) return
        var predictor = pending[0].toInt()
        var index = 0
        writeShortLE(predictor)
        writeByte(index)
        writeByte(0)
        var lowNibble = -1
        for (i in 1 until SAMPLES_PER_BLOCK) {
            val encoded = ImaAdpcmCodec.encodeNibble(pending[i].toInt(), predictor, index)
            predictor = encoded.predictor
            index = encoded.index
            val nibble = encoded.nibble
            if (lowNibble < 0) {
                lowNibble = nibble
            } else {
                writeByte((nibble shl 4) or lowNibble)
                lowNibble = -1
            }
        }
        if (lowNibble >= 0) writeByte(lowNibble)
        pendingCount = 0
    }

    private fun writeFourCc(value: String) {
        value.forEach { raf.writeByte(it.code) }
    }

    private fun writeByte(value: Int) {
        raf.write(value and 0xff)
    }

    private fun writeShortLE(value: Int) {
        writeByte(value)
        writeByte(value ushr 8)
    }

    private fun writeIntLE(value: Int) {
        writeByte(value)
        writeByte(value ushr 8)
        writeByte(value ushr 16)
        writeByte(value ushr 24)
    }
}

private data class EncodedNibble(
    val nibble: Int,
    val predictor: Int,
    val index: Int
)

internal data class ImaDecodedAudio(
    val sampleRate: Int,
    val samples: ShortArray
)

internal data class ImaWaveMetadata(
    val sampleRate: Int,
    val sampleCount: Int
)

private object ImaAdpcmCodec {
    private val stepTable = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
        34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
        157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544,
        598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878,
        2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894,
        6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818,
        18500, 20350, 22385, 24623, 27086, 29794, 32767
    )
    private val indexTable = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)

    fun encodeNibble(sample: Int, predictorStart: Int, indexStart: Int): EncodedNibble {
        var predictor = predictorStart
        var index = indexStart
        val step = stepTable[index]
        var difference = sample - predictor
        var nibble = 0
        if (difference < 0) {
            nibble = 8
            difference = -difference
        }
        var delta = step shr 3
        if (difference >= step) {
            nibble = nibble or 4
            difference -= step
            delta += step
        }
        if (difference >= (step shr 1)) {
            nibble = nibble or 2
            difference -= step shr 1
            delta += step shr 1
        }
        if (difference >= (step shr 2)) {
            nibble = nibble or 1
            delta += step shr 2
        }
        predictor += if ((nibble and 8) != 0) -delta else delta
        predictor = predictor.coerceIn(-32768, 32767)
        index = (index + indexTable[nibble]).coerceIn(0, 88)
        return EncodedNibble(nibble, predictor, index)
    }

    fun decodeNibble(nibble: Int, predictorStart: Int, indexStart: Int): EncodedNibble {
        val step = stepTable[indexStart]
        var delta = step shr 3
        if ((nibble and 4) != 0) delta += step
        if ((nibble and 2) != 0) delta += step shr 1
        if ((nibble and 1) != 0) delta += step shr 2
        val predictor = (
            predictorStart + if ((nibble and 8) != 0) -delta else delta
        ).coerceIn(-32768, 32767)
        val index = (indexStart + indexTable[nibble]).coerceIn(0, 88)
        return EncodedNibble(nibble, predictor, index)
    }
}

internal object ImaAdpcmWaveReader {
    /** Reads WAV timing metadata without allocating the decoded PCM buffer. */
    fun readMetadata(file: File): ImaWaveMetadata {
        RandomAccessFile(file, "r").use { raf ->
            require(readFourCc(raf) == "RIFF") { "Not a RIFF file" }
            readIntLE(raf)
            require(readFourCc(raf) == "WAVE") { "Not a WAV file" }
            var formatTag = -1
            var channels = 0
            var sampleRate = 0
            var bitsPerSample = 0
            var blockAlign = 0
            var samplesPerBlock = 0
            var declaredSamples = -1L
            var dataLength = -1L
            while (raf.filePointer + 8 <= raf.length()) {
                val id = readFourCc(raf)
                val size = readIntLE(raf).toLong() and 0xffffffffL
                val start = raf.filePointer
                when (id) {
                    "fmt " -> {
                        formatTag = readShortLE(raf)
                        channels = readShortLE(raf)
                        sampleRate = readIntLE(raf)
                        readIntLE(raf)
                        blockAlign = readShortLE(raf)
                        bitsPerSample = readShortLE(raf)
                        if (size >= 20) {
                            val extraSize = readShortLE(raf)
                            if (extraSize >= 2) samplesPerBlock = readShortLE(raf)
                        }
                    }
                    "fact" -> if (size >= 4) declaredSamples = readIntLE(raf).toLong() and 0xffffffffL
                    "data" -> dataLength = size
                }
                raf.seek(start + size + (size and 1L))
            }
            require(formatTag == 0x0011 && channels == 1 && bitsPerSample == 4) { "Unsupported WAV encoding" }
            require(sampleRate > 0 && blockAlign >= 5 && samplesPerBlock >= 2 && dataLength >= 0L) {
                "Invalid IMA ADPCM WAV header"
            }
            val blocks = ceil(dataLength.toDouble() / blockAlign.toDouble()).toLong()
            val maximum = blocks * samplesPerBlock
            val samples = if (declaredSamples >= 0L) min(maximum, declaredSamples) else maximum
            return ImaWaveMetadata(sampleRate, samples.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }

    fun decode(file: File): ImaDecodedAudio {
        RandomAccessFile(file, "r").use { raf ->
            if (readFourCc(raf) != "RIFF") throw IllegalArgumentException("Not a RIFF file")
            readIntLE(raf)
            if (readFourCc(raf) != "WAVE") throw IllegalArgumentException("Not a WAV file")

            var formatTag = -1
            var channels = 0
            var sampleRate = 0
            var bitsPerSample = 0
            var blockAlign = 0
            var samplesPerBlock = 0
            var declaredSamples = -1L
            var dataOffset = -1L
            var dataLength = -1L

            while (raf.filePointer + 8 <= raf.length()) {
                val chunkId = readFourCc(raf)
                val chunkSize = readIntLE(raf).toLong() and 0xffffffffL
                val chunkStart = raf.filePointer
                when (chunkId) {
                    "fmt " -> {
                        formatTag = readShortLE(raf)
                        channels = readShortLE(raf)
                        sampleRate = readIntLE(raf)
                        readIntLE(raf)
                        blockAlign = readShortLE(raf)
                        bitsPerSample = readShortLE(raf)
                        if (chunkSize >= 20) {
                            val extraSize = readShortLE(raf)
                            if (extraSize >= 2) samplesPerBlock = readShortLE(raf)
                        }
                    }
                    "fact" -> {
                        if (chunkSize >= 4) declaredSamples = readIntLE(raf).toLong() and 0xffffffffL
                    }
                    "data" -> {
                        dataOffset = chunkStart
                        dataLength = chunkSize
                    }
                }
                raf.seek(chunkStart + chunkSize + (chunkSize and 1L))
            }

            if (formatTag != 0x0011 || channels != 1 || bitsPerSample != 4) {
                throw IllegalArgumentException("Unsupported WAV encoding")
            }
            if (sampleRate <= 0 || blockAlign < 5 || samplesPerBlock < 2 ||
                dataOffset < 0 || dataLength < 0
            ) {
                throw IllegalArgumentException("Invalid IMA ADPCM WAV header")
            }
            val blockCount = ceil(dataLength.toDouble() / blockAlign.toDouble()).toInt()
            val maximumSamples = blockCount.toLong() * samplesPerBlock
            val sampleCount = if (declaredSamples >= 0) min(maximumSamples, declaredSamples).toInt()
                else maximumSamples.toInt()
            val output = ShortArray(sampleCount)
            raf.seek(dataOffset)
            var outputIndex = 0

            repeat(blockCount) {
                val remainingBytes = (raf.length() - raf.filePointer).toInt()
                if (remainingBytes < 4) return@repeat
                var predictor = readShortSignedLE(raf)
                var index = raf.readUnsignedByte().coerceIn(0, 88)
                raf.readUnsignedByte()
                if (outputIndex < output.size) output[outputIndex++] = predictor.toShort()

                var bytesInBlock = min(blockAlign - 4, (raf.length() - raf.filePointer).toInt())
                while (bytesInBlock > 0 && outputIndex < output.size) {
                    val packed = raf.readUnsignedByte()
                    bytesInBlock--
                    val low = packed and 0x0f
                    val decodedLow = ImaAdpcmCodec.decodeNibble(low, predictor, index)
                    predictor = decodedLow.predictor
                    index = decodedLow.index
                    output[outputIndex++] = predictor.toShort()
                    if (outputIndex < output.size) {
                        val high = (packed ushr 4) and 0x0f
                        val decodedHigh = ImaAdpcmCodec.decodeNibble(high, predictor, index)
                        predictor = decodedHigh.predictor
                        index = decodedHigh.index
                        output[outputIndex++] = predictor.toShort()
                    }
                }
                val blockEnd = min(dataOffset + dataLength, dataOffset + (it + 1L) * blockAlign)
                if (raf.filePointer < blockEnd) raf.seek(blockEnd)
            }
            if (outputIndex < output.size) return ImaDecodedAudio(sampleRate, output.copyOf(outputIndex))
            return ImaDecodedAudio(sampleRate, output)
        }
    }

    private fun readFourCc(raf: RandomAccessFile): String {
        val bytes = ByteArray(4)
        raf.readFully(bytes)
        return String(bytes, Charsets.US_ASCII)
    }

    private fun readIntLE(raf: RandomAccessFile): Int {
        val b0 = raf.readUnsignedByte()
        val b1 = raf.readUnsignedByte()
        val b2 = raf.readUnsignedByte()
        val b3 = raf.readUnsignedByte()
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private fun readShortLE(raf: RandomAccessFile): Int {
        val b0 = raf.readUnsignedByte()
        val b1 = raf.readUnsignedByte()
        return b0 or (b1 shl 8)
    }

    private fun readShortSignedLE(raf: RandomAccessFile): Int {
        return readShortLE(raf).toShort().toInt()
    }
}


private class EvpSpectrumView(context: android.content.Context) : View(context) {
    private val density = resources.displayMetrics.density
    @Volatile private var bars = FloatArray(24)
    @Volatile private var voiceLike = false
    @Volatile private var hasSignal = false
    private var voiceVotes = 0
    private var lastUiUpdate = 0L
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(35, 92, 54)
        strokeWidth = 1f * density
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(100, 255, 125)
        style = Paint.Style.FILL
        setShadowLayer(5f * density, 0f, 0f, Color.rgb(35, 210, 80))
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(140, 220, 150)
        textSize = 9f * density
        typeface = Typeface.MONOSPACE
    }
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(75, 135, 88)
        textSize = 8f * density
        typeface = Typeface.MONOSPACE
    }

    fun submit(samples: ShortArray, sampleRate: Int) {
        val count = min(256, samples.size)
        if (count < 64 || sampleRate <= 0) return
        val nyquistLimit = sampleRate * 0.45f
        val lowFrequency = 100f
        val highFrequency = min(6500f, nyquistLimit).coerceAtLeast(250f)
        val levels = FloatArray(24)
        val powers = FloatArray(24)
        for (band in 0 until 24) {
            val fraction = band / 23f
            val frequency = lowFrequency * (highFrequency / lowFrequency).pow(fraction)
            val omega = 2.0 * Math.PI * frequency / sampleRate
            val coefficient = 2.0 * kotlin.math.cos(omega)
            var previous = 0.0
            var previous2 = 0.0
            for (i in 0 until count) {
                val sample = samples[samples.size - count + i].toDouble()
                val window = 0.5 - 0.5 * kotlin.math.cos(2.0 * Math.PI * i / (count - 1))
                val current = sample * window + coefficient * previous - previous2
                previous2 = previous
                previous = current
            }
            val power = (previous * previous + previous2 * previous2 -
                coefficient * previous * previous2).coerceAtLeast(0.0)
            powers[band] = power.toFloat()
            val amplitude = kotlin.math.sqrt(power) / (count * 16384.0)
            val db = 20.0 * Math.log10(amplitude.coerceAtLeast(0.000003))
            levels[band] = ((db + 88.0) / 62.0).toFloat().coerceIn(0.025f, 1f)
        }

        var sumSquares = 0.0
        var crossings = 0
        var previousSign = samples[samples.size - count].toInt() >= 0
        for (i in samples.size - count until samples.size) {
            val value = samples[i].toInt()
            sumSquares += value.toDouble() * value
            val sign = value >= 0
            if (sign != previousSign) crossings++
            previousSign = sign
        }
        val rms = kotlin.math.sqrt(sumSquares / count) / 32768.0
        val zeroCrossingRate = crossings.toFloat() / count
        var speechPower = 0.0
        var totalPower = 0.0
        for (band in 0 until 24) {
            val fraction = band / 23f
            val frequency = lowFrequency * (highFrequency / lowFrequency).pow(fraction)
            totalPower += powers[band]
            if (frequency in 250f..min(3400f, nyquistLimit)) speechPower += powers[band]
        }
        val speechRatio = if (totalPower > 0.0) speechPower / totalPower else 0.0
        val candidate = rms > 0.008 && zeroCrossingRate in 0.012f..0.30f && speechRatio > 0.52
        voiceVotes = (voiceVotes + if (candidate) 1 else -1).coerceIn(0, 3)
        val detected = voiceVotes >= 2
        val now = SystemClock.elapsedRealtime()
        if (now - lastUiUpdate < 90L) return
        lastUiUpdate = now
        post {
            bars = levels
            voiceLike = detected
            hasSignal = rms > 0.0015
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(2, 15, 8))
        val left = 10f * density
        val right = width - 10f * density
        val top = 29f * density
        val bottom = height - 27f * density
        val plotHeight = (bottom - top).coerceAtLeast(1f)
        canvas.drawText("SPECTRUM 100 Hz — 6.5 kHz*", left, 15f * density, textPaint)
        canvas.drawText(if (hasSignal) "LIVE" else "WAIT", right - 34f * density, 15f * density, dimPaint)
        for (i in 0..3) {
            val y = top + plotHeight * i / 3f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        val gap = 2f * density
        val barWidth = ((right - left) - gap * 23f) / 24f
        val values = bars
        for (i in values.indices) {
            val barHeight = max(2f * density, values[i] * plotHeight)
            val x = left + i * (barWidth + gap)
            canvas.drawRoundRect(
                RectF(x, bottom - barHeight, x + barWidth, bottom),
                2f * density, 2f * density, barPaint
            )
        }
        canvas.drawText("LOW", left, height - 7f * density, dimPaint)
        canvas.drawText("MID", (left + right) / 2f - 9f * density, height - 7f * density, dimPaint)
        canvas.drawText("HIGH", right - 27f * density, height - 7f * density, dimPaint)
        val status = if (voiceLike) "VOICE-LIKE PATTERN: POSSIBLE" else "VOICE-LIKE PATTERN: NOT DETECTED"
        textPaint.color = if (voiceLike) Color.rgb(255, 190, 85) else Color.rgb(140, 220, 150)
        canvas.drawText(status, left, height - 17f * density, textPaint)
    }
}

private class MagneticRadarView(context: android.content.Context) : View(context) {
    private data class Anomaly(val angle: Float, val radius: Float, val strength: Float, val createdAt: Long)
    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(45, 115, 68); style = Paint.Style.STROKE; strokeWidth = 1.1f * density
    }
    private val labels = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(130, 205, 145); textSize = 10f * density; typeface = Typeface.MONOSPACE
    }
    private val beam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(75, 255, 120); strokeWidth = 2.2f * density; strokeCap = Paint.Cap.ROUND
        setShadowLayer(9f * density, 0f, 0f, Color.rgb(40, 255, 95))
    }
    private val beamGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(34, 65, 255, 105); style = Paint.Style.FILL
    }
    private val blipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val blipGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val anomalies = ArrayList<Anomaly>()
    private var sweepAngle = -Math.PI.toFloat() / 2f
    private var live = false
    private var lastEventAt = 0L
    private var currentDeviation = 0f
    private val frame = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (!live && anomalies.isEmpty()) {
                invalidate()
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (live) {
                sweepAngle = ((now % 3000L).toFloat() / 3000f) * (2f * Math.PI.toFloat()) - Math.PI.toFloat() / 2f
            }
            anomalies.removeAll { now - it.createdAt > 4500L }
            invalidate()
            handler.postDelayed(this, 33L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(frame)
        handler.post(frame)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(frame)
        super.onDetachedFromWindow()
    }

    fun setDetection(x: Float, y: Float, value: Float, anomalyConfirmed: Boolean) {
        val wasLive = live
        live = true
        if (!wasLive && isAttachedToWindow) {
            handler.removeCallbacks(frame)
            handler.post(frame)
        }
        currentDeviation = value.coerceAtLeast(0f)
        val now = SystemClock.elapsedRealtime()
        if (anomalyConfirmed && RadarDetectionPolicy.isAnomaly(value) && now - lastEventAt >= 650L) {
            val angle = kotlin.math.atan2(x, -y)
            val normalizedRadius = 0.30f + (value / 24f).coerceIn(0f, 1f) * 0.58f
            anomalies.add(Anomaly(angle, normalizedRadius, value, now))
            while (anomalies.size > 8) anomalies.removeAt(0)
            lastEventAt = now
        }
        invalidate()
    }

    fun clearDetection() {
        live = false
        currentDeviation = 0f
        anomalies.clear()
        handler.removeCallbacks(frame)
        invalidate()
    }

    fun setScanning(scanning: Boolean) {
        live = scanning
        if (scanning && isAttachedToWindow) {
            handler.removeCallbacks(frame)
            handler.post(frame)
        } else {
            currentDeviation = 0f
            handler.removeCallbacks(frame)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(3, 16, 9))
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width * 0.43f, height * 0.43f)
        if (radius <= 0f) return
        for (i in 1..4) canvas.drawCircle(cx, cy, radius * i / 4f, grid)
        canvas.drawLine(cx - radius, cy, cx + radius, cy, grid)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, grid)
        canvas.drawText("N", cx - 4f * density, cy - radius - 6f * density, labels)
        canvas.drawText("S", cx - 4f * density, cy + radius + 15f * density, labels)
        canvas.drawText("W", cx - radius - 15f * density, cy + 4f * density, labels)
        canvas.drawText("E", cx + radius + 5f * density, cy + 4f * density, labels)

        val sweepRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        val sweepDegrees = Math.toDegrees(sweepAngle.toDouble()).toFloat()
        canvas.drawArc(sweepRect, sweepDegrees - 17f, 17f, true, beamGlow)
        val beamX = cx + kotlin.math.cos(sweepAngle) * radius
        val beamY = cy + kotlin.math.sin(sweepAngle) * radius
        canvas.drawLine(cx, cy, beamX, beamY, beam)
        canvas.drawCircle(cx, cy, 3.5f * density, beam)

        val now = SystemClock.elapsedRealtime()
        anomalies.forEach { anomaly ->
            val age = now - anomaly.createdAt
            val fade = (1f - age / 4500f).coerceIn(0f, 1f)
            val angularDistance = abs((((sweepAngle - anomaly.angle + Math.PI.toFloat()) %
                (2f * Math.PI.toFloat())) + 2f * Math.PI.toFloat()) % (2f * Math.PI.toFloat()) - Math.PI.toFloat())
            val crossed = angularDistance < 0.105f
            val x = cx + kotlin.math.cos(anomaly.angle) * radius * anomaly.radius
            val y = cy + kotlin.math.sin(anomaly.angle) * radius * anomaly.radius
            val baseAlpha = (fade * if (crossed) 255f else 175f).toInt().coerceIn(0, 255)
            blipGlow.color = Color.argb((baseAlpha * 0.30f).toInt(), 255, 35, 35)
            blipPaint.color = Color.argb(baseAlpha, 255, if (crossed) 75 else 25, 35)
            val dotRadius = (4.5f + (anomaly.strength / 15f).coerceIn(0f, 1f) * 2.5f) * density
            canvas.drawCircle(x, y, dotRadius * (if (crossed) 2.6f else 2f), blipGlow)
            canvas.drawCircle(x, y, dotRadius * (if (crossed) 1.35f else 1f), blipPaint)
        }
        canvas.drawText(context.getString(if (live) R.string.sonar_live else R.string.sonar_standby), 10f * density, 17f * density, labels)
        canvas.drawText(context.getString(R.string.sonar_sweep), 10f * density, height - 8f * density, labels)
        canvas.drawText(context.getString(R.string.sonar_blips, anomalies.size), width - 82f * density, height - 8f * density, labels)
        if (live) canvas.drawText(String.format(Locale.US, "Δ %.1f µT", currentDeviation), cx - 29f * density, cy + radius * 0.76f, labels)
        else canvas.drawText(context.getString(R.string.sonar_waiting), cx - 72f * density, cy + 5f * density, labels)
    }
}

private class MagneticGraphView(context: android.content.Context) : View(context) {
    private val values = ArrayList<Float>()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(95, 112, 98)
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(55, 105, 63)
        strokeWidth = 3f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(65, 78, 66)
        textSize = 10f * resources.displayMetrics.scaledDensity
        typeface = Typeface.MONOSPACE
    }

    fun addSample(value: Float) {
        values.add(value)
        if (values.size > 90) values.removeAt(0)
        postInvalidate()
    }

    fun clear() {
        values.clear()
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = 12f
        val top = 12f
        val right = width - 12f
        val bottom = height - 20f
        val plotHeight = bottom - top
        val plotWidth = right - left
        canvas.drawColor(Color.rgb(205, 218, 194))
        for (i in 0..4) {
            val y = top + plotHeight * i / 4f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        canvas.drawText("FIELD DEVIATION • µT", left, height - 5f, textPaint)
        if (values.isEmpty() || plotWidth <= 0f || plotHeight <= 0f) return
        val peak = max(10f, values.maxOrNull() ?: 10f) * 1.15f
        val path = android.graphics.Path()
        values.forEachIndexed { index, value ->
            val x = if (values.size == 1) right else left + plotWidth * index / (values.size - 1).toFloat()
            val y = bottom - (value.coerceIn(0f, peak) / peak) * plotHeight
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)
        canvas.drawText(String.format(Locale.US, "MAX %.1f", peak / 1.15f), right - 65f, top - 1f + textPaint.textSize, textPaint)
    }
}

private data class AutoCaptureResult(val started: Boolean, val completed: ShortArray?)

private class EvpAutoCapture(private val sampleRate: Int) {
    private val preBuffer = ShortArray((sampleRate * 1.5f).toInt())
    private var preWrite = 0
    private var preCount = 0
    private var baselineRms = 0.006f
    private val clipBuffer = ShortArray(sampleRate * 4)
    private var clipCount = 0
    private var postRemaining = 0
    private var cooldownRemaining = 0

    @Synchronized
    fun process(samples: ShortArray, count: Int): AutoCaptureResult {
        if (count <= 0) return AutoCaptureResult(false, null)
        var sum = 0.0
        for (i in 0 until count) {
            val value = samples[i].toInt()
            sum += value.toDouble() * value
        }
        val rms = (kotlin.math.sqrt(sum / count) / 32768.0).toFloat()
        var started = false

        if (postRemaining <= 0 && cooldownRemaining <= 0 &&
            rms > max(0.025f, baselineRms * 2.8f) && rms > 0.018f
        ) {
            clipCount = 0
            for (i in 0 until preCount) {
                val index = (preWrite - preCount + i + preBuffer.size) % preBuffer.size
                if (clipCount < clipBuffer.size) clipBuffer[clipCount++] = preBuffer[index]
            }
            postRemaining = sampleRate * 2
            started = true
        }

        if (postRemaining > 0) {
            val copy = min(count, min(postRemaining, clipBuffer.size - clipCount))
            if (copy > 0) {
                System.arraycopy(samples, 0, clipBuffer, clipCount, copy)
                clipCount += copy
                postRemaining -= copy
            }
            if (postRemaining <= 0 || clipCount >= clipBuffer.size) {
                val result = clipBuffer.copyOf(clipCount)
                postRemaining = 0
                cooldownRemaining = sampleRate * 2
                return AutoCaptureResult(started, result)
            }
        } else {
            baselineRms = (baselineRms * 0.985f + rms * 0.015f).coerceIn(0.002f, 0.25f)
        }

        if (postRemaining <= 0) {
            for (i in 0 until count) {
                preBuffer[preWrite] = samples[i]
                preWrite = (preWrite + 1) % preBuffer.size
                if (preCount < preBuffer.size) preCount++
            }
        }
        if (cooldownRemaining > 0) cooldownRemaining = (cooldownRemaining - count).coerceAtLeast(0)
        return AutoCaptureResult(started, null)
    }
}
