package com.retro.dr60

import android.Manifest
import android.content.ContentValues
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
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
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import android.graphics.drawable.GradientDrawable
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class MainActivity : Activity(), SensorEventListener, LifecycleOwner {

    private enum class RecordMode(val sampleRate: Int, val label: String) {
        SP(6000, "SP"),
        LP(4000, "LP"),
        WIDE(24000, "WIDE")
    }

    private enum class OpticalMode(val label: String) {
        RAW("RAW"),
        IR_BOOST("IR / LOW-LIGHT BOOST"),
        MOTION_DIFF("MOTION / LIGHT DIFF")
    }

    private lateinit var lcd: LcdView
    private lateinit var selectedLabel: TextView
    private lateinit var filesContainer: LinearLayout
    private lateinit var seekBar: SeekBar

    private val ui = Handler(Looper.getMainLooper())
    private val cameraLifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = cameraLifecycleRegistry

    private val cameraExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GHOST-HUNTER-OPTICAL").apply { isDaemon = true }
    }
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var opticalCameraEnabled = false
    private var opticalPermissionPending = false
    private var opticalActivityResumed = false
    private var opticalNeedsRebind = false
    private var opticalStartToken = 0
    private var lastOpticalFrameProcessedAt = 0L
    @Volatile private var opticalMode = OpticalMode.RAW
    @Volatile private var latestOpticalBitmap: Bitmap? = null
    @Volatile private var previousOpticalLuma: IntArray? = null
    @Volatile private var currentMagneticDelta = 0f

    private lateinit var opticalPreviewView: PreviewView
    private lateinit var opticalProcessedImage: ImageView
    private lateinit var opticalStatusLabel: TextView
    private lateinit var opticalTelemetryOverlay: TextView
    private lateinit var opticalCameraButton: Button
    private lateinit var opticalSnapshotButton: Button
    private lateinit var opticalRawButton: Button
    private lateinit var opticalIrButton: Button
    private lateinit var opticalMotionButton: Button

    private var mode = RecordMode.SP
    private var folder = "A"
    private var selectedFile: File? = null

    @Volatile private var recording = false
    @Volatile private var recordingStartedAt = 0L
    @Volatile private var recordedMillis = 0L
    @Volatile private var inputLevel = 0f
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var adpcmWriter: ImaAdpcmWaveWriter? = null
    private var pendingPermissionStart = false

    private lateinit var sensorManager: SensorManager
    private var sensorScanActive = false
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
    private var lastRadarBlipAt = 0L
    private var lastMagneticSampleAt = 0L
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
    private val sensorLogEntries = mutableListOf<String>()
    private val sensorHealthTicker = object : Runnable {
        override fun run() {
            if (!sensorScanActive) return
            val now = SystemClock.elapsedRealtime()
            val stale = lastMagneticSampleAt == 0L || now - lastMagneticSampleAt > 3000L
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
            lcd.fileNumber = selectedFile?.let { fileNumber(it.name) } ?: 0
            lcd.isRecording = recording
            lcd.isPlaying = playbackThread?.isAlive == true && !playbackPaused
            val total = playbackSampleCount
            if (total > 0 && !recording && playbackData != null && !seekBar.isPressed) {
                seekBar.progress = ((playbackPosition.toFloat() / total) * 1000f)
                    .toInt().coerceIn(0, 1000)
            }
            lcd.invalidate()
            ui.postDelayed(this, 180L)
        }
    }

    private val opticalTelemetryTicker = object : Runnable {
        override fun run() {
            if (!opticalCameraEnabled || !::opticalTelemetryOverlay.isInitialized) return
            opticalTelemetryOverlay.text = buildOpticalTelemetryText()
            ui.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        magneticSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        buildInterface()
        refreshFiles()
        ui.post(clockUpdater)
    }

    override fun onStart() {
        super.onStart()
        cameraLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    }

    override fun onResume() {
        super.onResume()
        cameraLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        opticalActivityResumed = true
        if (opticalCameraEnabled && opticalNeedsRebind) {
            opticalNeedsRebind = false
            cameraProvider?.let { bindOpticalCameraUseCases(it) }
        }
    }

    override fun onPause() {
        opticalActivityResumed = false
        if (opticalCameraEnabled && cameraProvider != null) {
            releaseOpticalUseCases()
            opticalNeedsRebind = true
        }
        cameraLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onPause()
    }

    override fun onStop() {
        cameraLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onStop()
    }

    override fun onDestroy() {
        ui.removeCallbacks(clockUpdater)
        ui.removeCallbacks(opticalTelemetryTicker)
        stopOpticalCamera(updateUi = false)
        cameraExecutor.shutdownNow()
        cameraLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        stopSensorScan()
        recording = false
        playbackStopRequested = true
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            recordThread?.join(1200L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        stopPlayback()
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
            setPadding(dp(16), dp(12), dp(16), dp(22))
        }
        page.addView(column)
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, windowInsets ->
            val statusBarInset = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val navigationBarInset = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            column.setPadding(
                dp(16),
                dp(12) + statusBarInset,
                dp(16),
                dp(42) + navigationBarInset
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

        val folderCaption = caption("FOLDER")
        column.addView(folderCaption, fullWidth(24))
        val folders = horizontalRow()
        listOf("A", "B", "C", "D").forEach { name ->
            folders.addView(makeButton(name, Color.rgb(96, 101, 104), Color.WHITE) {
                if (recording) {
                    toast("Остановите запись перед сменой папки")
                } else {
                    stopPlayback()
                    folder = name
                    selectedFile = null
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
                        toast("Режим нельзя менять во время записи")
                    } else {
                        mode = option
                        lcd.modeLabel = mode.label
                        toast(
                            when (mode) {
                                RecordMode.SP -> "SP — 6000 Hz"
                                RecordMode.LP -> "LP — 4000 Hz"
                                RecordMode.WIDE -> "WIDE — 24000 Hz WAV, 48000 Hz capture"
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
            makeButton("REC", Color.rgb(154, 47, 43), Color.WHITE) { requestRecordPermissionAndStart() },
            equalWeight()
        )
        recordControls.addView(
            makeButton("STOP", Color.rgb(65, 68, 70), Color.WHITE) { stopAll() },
            equalWeight()
        )
        recordControls.addView(
            makeButton("PLAY / PAUSE", Color.rgb(82, 105, 84), Color.WHITE) { togglePlayback() },
            equalWeight()
        )
        column.addView(recordControls, fullWidth(58))

        val navigation = horizontalRow()
        navigation.addView(
            makeButton("PREV", Color.rgb(111, 115, 117), Color.WHITE) { moveSelection(-1) },
            equalWeight()
        )
        navigation.addView(
            makeButton("NEXT", Color.rgb(111, 115, 117), Color.WHITE) { moveSelection(1) },
            equalWeight()
        )
        navigation.addView(
            makeButton("ERASE", Color.rgb(119, 73, 61), Color.WHITE) { confirmErase() },
            equalWeight()
        )
        column.addView(navigation, fullWidth(54))

        // REAL SENSOR SCANNER: only hardware readings supplied by Android sensors.
        val scannerTitle = caption("REAL SENSOR SCANNER  •  HARDWARE DATA")
        column.addView(scannerTitle, fullWidth(30))
        sensorStatusLabel = TextView(this).apply {
            text = "SCANNER STOPPED"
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
            text = "EVENT: waiting for scan"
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
        column.addView(caption("COMPASS RADAR • MAGNETIC FIELD CHANGE"), fullWidth(28))
        radarView = MagneticRadarView(this)
        column.addView(radarView, fullWidth(270))
        radarDirectionLabel = sensorValueText("DIRECTION: WAITING FOR CALIBRATION")
        column.addView(radarDirectionLabel, fullWidth(30))
        val sensorControls = horizontalRow()
        sensorControls.addView(
            makeButton("START SCAN", Color.rgb(72, 105, 79), Color.WHITE) { startSensorScan() },
            equalWeight()
        )
        sensorControls.addView(
            makeButton("CALIBRATE 20s", Color.rgb(105, 91, 57), Color.WHITE) { beginMagneticCalibration() },
            equalWeight()
        )
        sensorControls.addView(
            makeButton("STOP", Color.rgb(65, 68, 70), Color.WHITE) { stopSensorScan() },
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
            text = "Calibration averages the magnetic field vector for 20 seconds. Graph shows deviation from that baseline. Movement, magnets, metal, chargers and nearby electronics can cause changes; this is not a paranormal detector."
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), dp(10))
        }
        column.addView(sensorNote, fullWidth(68))

        // Third instrument block: optical camera viewfinder.
        column.addView(caption("OPTICAL & IR SENSOR  •  LIVE CAMERA ANALYSIS"), fullWidth(30))
        opticalStatusLabel = sensorValueText("CAMERA OFF • PRESS CAM ON")
        column.addView(opticalStatusLabel, fullWidth(26))

        val opticalFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(3, 13, 9))
            clipToOutline = true
            background = GradientDrawable().apply {
                setColor(Color.rgb(3, 13, 9))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(2), Color.rgb(65, 116, 78))
            }
        }
        opticalPreviewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            setBackgroundColor(Color.BLACK)
        }
        opticalFrame.addView(
            opticalPreviewView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        opticalProcessedImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        opticalFrame.addView(
            opticalProcessedImage,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        opticalTelemetryOverlay = TextView(this).apply {
            text = "TIME --:--:--\nΔ -- µT  •  MIC IDLE"
            textSize = 9f
            letterSpacing = 0.02f
            setTextColor(Color.rgb(151, 255, 165))
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.argb(205, 0, 10, 4))
                cornerRadius = dp(4).toFloat()
            }
        }
        opticalFrame.addView(
            opticalTelemetryOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                setMargins(dp(7), dp(7), dp(7), 0)
            }
        )
        column.addView(
            opticalFrame,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(225)
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(5)
            }
        )

        val opticalModes = horizontalRow()
        opticalRawButton = makeButton("RAW", Color.rgb(74, 103, 78), Color.WHITE) {
            setOpticalMode(OpticalMode.RAW)
        }.apply { textSize = 9f }
        opticalIrButton = makeButton("IR / LOW-LIGHT", Color.rgb(58, 68, 60), Color.WHITE) {
            setOpticalMode(OpticalMode.IR_BOOST)
        }.apply { textSize = 9f }
        opticalMotionButton = makeButton("MOTION / DIFF", Color.rgb(58, 68, 60), Color.WHITE) {
            setOpticalMode(OpticalMode.MOTION_DIFF)
        }.apply { textSize = 9f }
        opticalModes.addView(opticalRawButton, equalWeight())
        opticalModes.addView(opticalIrButton, equalWeight())
        opticalModes.addView(opticalMotionButton, equalWeight())
        column.addView(opticalModes, fullWidth(48))

        val opticalControls = horizontalRow()
        opticalCameraButton = makeButton("CAM ON", Color.rgb(54, 100, 65), Color.WHITE) {
            toggleOpticalCamera()
        }
        opticalControls.addView(opticalCameraButton, equalWeight())
        opticalSnapshotButton = makeButton("SNAPSHOT", Color.rgb(92, 90, 58), Color.WHITE) {
            saveOpticalSnapshot()
        }
        opticalControls.addView(opticalSnapshotButton, equalWeight())
        column.addView(opticalControls, fullWidth(48))

        val opticalNote = TextView(this).apply {
            text = "LOW-LIGHT is digital brightness enhancement, not thermal imaging. Near-IR LED visibility depends on the phone camera sensor and its IR-cut filter. MIC telemetry uses the DR-60 level only while REC is active."
            textSize = 9f
            setTextColor(Color.rgb(155, 164, 158))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(3), dp(4), dp(8))
        }
        column.addView(opticalNote, fullWidth(58))
        setOpticalMode(OpticalMode.RAW)

        val seekCaption = caption("PLAYBACK POSITION")
        column.addView(seekCaption, fullWidth(26))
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
            text = "Нет выбранной записи"
            textSize = 12f
            setTextColor(Color.rgb(220, 222, 220))
            gravity = Gravity.CENTER_VERTICAL
            typeface = Typeface.MONOSPACE
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        column.addView(selectedLabel, fullWidth(34))

        val listTitle = caption("RECORDINGS")
        column.addView(listTitle, fullWidth(28))
        filesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(filesContainer, fullWidth(0))

        val note = TextView(this).apply {
            text = "SP 6000 Hz  •  LP 4000 Hz  •  WIDE 24000 Hz\nWIDE: 48 kHz capture + ultrasonic heterodyne\nIMA ADPCM 4-bit WAV  •  Internal storage"
            textSize = 10f
            setTextColor(Color.rgb(165, 170, 169))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        column.addView(note, fullWidth(48))

        val serviceDiagnostics = makeButton(
            "MIC DIAGNOSTICS",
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

        setContentView(page)
        ViewCompat.requestApplyInsets(page)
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
            sensorStatusLabel.text = "SCANNER ALREADY RUNNING"
            sensorEventLabel.text = "EVENT: scanner is active"
            return
        }
        sensorScanActive = true
        lastMagneticSampleAt = 0L
        magneticDataStale = false
        ui.removeCallbacks(sensorHealthTicker)
        ui.post(sensorHealthTicker)
        previousMagnetic = null
        baselineReady = false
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
            if (rotationRegistered) "SCANNING • MAG + COMPASS" else "SCANNING • MAG ONLY"
        } else "ERROR: NO MAGNETOMETER"
        sensorEventLabel.text = if (magneticRegistered) "EVENT: calibrate before monitoring" else "EVENT: this device has no magnetometer"
        magneticBaselineLabel.text = if (magneticRegistered) "BASELINE: press CALIBRATE 20s" else "BASELINE: unavailable"
        addSensorLog(if (magneticRegistered) "Scan started" else "Scan failed: no magnetometer")
        if (!magneticRegistered) {
            sensorManager.unregisterListener(this)
            sensorScanActive = false
        }
    }

    private fun beginMagneticCalibration() {
        if (!sensorScanActive) startSensorScan()
        if (!sensorScanActive || magneticSensor == null) {
            sensorEventLabel.text = "EVENT: magnetometer unavailable"
            Toast.makeText(this, "Magnetometer is unavailable on this device", Toast.LENGTH_LONG).show()
            return
        }
        calibrationStartedAt = SystemClock.elapsedRealtime()
        currentMagneticDelta = 0f
        lastRadarBlipAt = 0L
        radarView.clearDetection()
        filteredEarthFieldReady = false
        calibrationCount = 0
        calibrationX = 0.0
        calibrationY = 0.0
        calibrationZ = 0.0
        calibrationMagnitudeSum = 0.0
        baselineReady = false
        magneticBaselineLabel.text = "CALIBRATING: keep phone still (20s)"
        sensorEventLabel.text = "EVENT: collecting background field"
        addSensorLog("20s calibration started")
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
        ui.removeCallbacks(sensorHealthTicker)
        ui.removeCallbacks(calibrationTicker)
        calibrationStartedAt = 0L
        if (::sensorStatusLabel.isInitialized) sensorStatusLabel.text = "SCANNER STOPPED"
        if (::sensorEventLabel.isInitialized) sensorEventLabel.text = "EVENT: scan stopped"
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
                } else if (baselineReady) {
                    // Magnitude of the magnetic vector is invariant to handset rotation.
                    val currentMagnitude = kotlin.math.sqrt(ex * ex + ey * ey + ez * ez)
                    // Use the calibrated horizontal vector as the radar displacement.
                    // In world coordinates X points east and Y points north.
                    val dx = ex - baselineX
                    val dy = ey - baselineY
                    val deviation = kotlin.math.sqrt(dx * dx + dy * dy)
                    currentMagneticDelta = deviation
                    magneticGraph.addSample(deviation)
                    magneticBaselineLabel.text = String.format(Locale.US, "HORIZONTAL VECTOR Δ: %.2f µT", deviation)
                    val candidate = deviation >= 4.5f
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
                    radarView.setDetection(dx, dy, deviation)
                    radarDirectionLabel.text = when {
                        bearing == null -> "DIR: -- • FIELD STABLE"
                        active -> String.format(Locale.US, "AZIMUTH: %.0f° %s • CHANGE %.2f µT", bearing, compassDirection(bearing), deviation)
                        else -> String.format(Locale.US, "DIR: %.0f° %s • MONITORING", bearing, compassDirection(bearing))
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (SonarRadarMath.shouldCreateBlip(active, deviation, bearing != null) &&
                        now - lastRadarBlipAt >= 900L
                    ) {
                        bearing?.let { radarView.addAnomaly(it, deviation, now) }
                        lastRadarBlipAt = now
                    }
                    if (active && now - lastMagneticEventAt >= 3000L) {
                        sensorEventLabel.text = String.format(Locale.US, "FIELD CHANGE: %.2f µT", deviation)
                        addSensorLog(String.format(Locale.US, "Magnitude change %.2f µT", deviation))
                        lastMagneticEventAt = now
                    }
                } else { magneticBaselineLabel.text = "BASELINE: not calibrated" }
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
            setPadding(dp(3), dp(4), dp(3), dp(4))
            setOnClickListener {
                try {
                    action()
                } catch (error: Exception) {
                    Log.e("GHOST_HUNTER", "Button action failed: $label", error)
                    Toast.makeText(context, "Operation failed: ${error.message ?: "sensor error"}", Toast.LENGTH_LONG).show()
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

    private fun folderDirectory(): File = File(rootFolder(), folder).apply {
        if (!exists()) mkdirs()
    }

    private fun filesInFolder(): List<File> {
        return folderDirectory().listFiles()
            ?.filter { it.isFile && it.extension.equals("wav", true) }
            ?.sortedBy { fileNumber(it.name) }
            ?: emptyList()
    }

    private fun fileNumber(name: String): Int {
        return Regex("_(\\d+)").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun newRecordingFile(): File {
        val next = (filesInFolder().maxOfOrNull { fileNumber(it.name) } ?: 0) + 1
        return File(folderDirectory(), "DR60_" + String.format(Locale.US, "%03d", next) + ".wav")
    }

    private fun refreshFiles() {
        if (!::filesContainer.isInitialized) return
        filesContainer.removeAllViews()
        val list = filesInFolder()
        if (selectedFile != null && !selectedFile!!.exists()) selectedFile = null

        if (list.isEmpty()) {
            filesContainer.addView(TextView(this).apply {
                text = "Папка " + folder + " пуста"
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
                    playbackPosition = 0
                    playbackSampleCount = 0
                    playbackData = null
                    seekBar.progress = 0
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
        lcd.folderLabel = folder
        lcd.fileNumber = selectedFile?.let { fileNumber(it.name) } ?: 0
        lcd.invalidate()
    }

    private fun fileSizeLabel(file: File): String {
        val kb = file.length() / 1024L
        return kb.toString() + " KB"
    }

    private fun updateSelectedLabel() {
        if (!::selectedLabel.isInitialized) return
        selectedLabel.text = selectedFile?.let {
            "SELECTED: " + it.name + "  (" + fileSizeLabel(it) + ")"
        } ?: "Нет выбранной записи"
    }

    private fun moveSelection(delta: Int) {
        if (recording) {
            toast("Сначала остановите запись")
            return
        }
        val list = filesInFolder()
        if (list.isEmpty()) {
            toast("В папке нет записей")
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
        playbackData = null
        playbackSampleCount = 0
        playbackPosition = 0
        seekBar.progress = 0
        refreshFiles()
    }

    private fun confirmErase() {
        val file = selectedFile
        if (file == null || !file.exists()) {
            toast("Нет выбранной записи")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Удалить запись?")
            .setMessage("Файл " + file.name + " будет удалён без возможности восстановления.")
            .setNegativeButton("ОТМЕНА", null)
            .setPositiveButton("УДАЛИТЬ") { _, _ ->
                stopPlayback()
                if (file.delete()) {
                    selectedFile = null
                    playbackData = null
                    playbackSampleCount = 0
                    refreshFiles()
                    toast("Запись удалена")
                } else {
                    toast("Не удалось удалить файл")
                }
            }
            .show()
    }

    private fun setOpticalMode(mode: OpticalMode) {
        opticalMode = mode
        previousOpticalLuma = null
        lastOpticalFrameProcessedAt = 0L
        latestOpticalBitmap = null

        if (::opticalProcessedImage.isInitialized) {
            opticalProcessedImage.setImageDrawable(null)
            opticalProcessedImage.visibility = if (mode == OpticalMode.RAW) View.GONE else View.VISIBLE
        }
        if (::opticalRawButton.isInitialized) {
            styleOpticalModeButton(opticalRawButton, mode == OpticalMode.RAW)
            styleOpticalModeButton(opticalIrButton, mode == OpticalMode.IR_BOOST)
            styleOpticalModeButton(opticalMotionButton, mode == OpticalMode.MOTION_DIFF)
        }
        if (::opticalStatusLabel.isInitialized && opticalCameraEnabled) {
            opticalStatusLabel.text = "CAMERA LIVE • ${mode.label}"
        }
    }

    private fun styleOpticalModeButton(button: Button, selected: Boolean) {
        button.setBackgroundColor(
            if (selected) Color.rgb(72, 111, 78) else Color.rgb(58, 68, 60)
        )
        button.setTextColor(if (selected) Color.WHITE else Color.rgb(204, 216, 204))
    }

    private fun toggleOpticalCamera() {
        if (opticalCameraEnabled) {
            stopOpticalCamera()
            return
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startOpticalCamera()
        } else {
            opticalPermissionPending = true
            opticalStatusLabel.text = "CAMERA PERMISSION REQUIRED"
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        }
    }

    private fun startOpticalCamera() {
        if (opticalCameraEnabled) return
        opticalCameraEnabled = true
        opticalPermissionPending = false
        opticalStartToken++
        val startToken = opticalStartToken
        opticalCameraButton.text = "CAM OFF"
        opticalStatusLabel.text = "INITIALIZING CAMERA..."
        previousOpticalLuma = null
        lastOpticalFrameProcessedAt = 0L
        ui.removeCallbacks(opticalTelemetryTicker)
        ui.post(opticalTelemetryTicker)

        try {
            val providerFuture = ProcessCameraProvider.getInstance(this)
            providerFuture.addListener({
                if (!opticalCameraEnabled || startToken != opticalStartToken || isFinishing) {
                    return@addListener
                }
                try {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    if (opticalActivityResumed) {
                        bindOpticalCameraUseCases(provider)
                    } else {
                        opticalNeedsRebind = true
                    }
                } catch (error: Exception) {
                    Log.e("GHOST_HUNTER", "CameraX initialization failed", error)
                    opticalCameraEnabled = false
                    opticalNeedsRebind = false
                    cameraProvider = null
                    ui.removeCallbacks(opticalTelemetryTicker)
                    opticalCameraButton.text = "CAM ON"
                    opticalStatusLabel.text = "CAMERA ERROR • VIEWFINDER OFF"
                    toast("Не удалось запустить камеру: ${error.message ?: "unknown"}")
                }
            }, ContextCompat.getMainExecutor(this))
        } catch (error: Exception) {
            opticalCameraEnabled = false
            opticalCameraButton.text = "CAM ON"
            opticalStatusLabel.text = "CAMERA ERROR • VIEWFINDER OFF"
            ui.removeCallbacks(opticalTelemetryTicker)
            toast("Ошибка камеры: ${error.message ?: "unknown"}")
        }
    }

    private fun bindOpticalCameraUseCases(provider: ProcessCameraProvider) {
        if (!opticalCameraEnabled || !opticalActivityResumed || isFinishing) {
            opticalNeedsRebind = opticalCameraEnabled
            return
        }
        try {
            releaseOpticalUseCases()
            val targetRotation = opticalPreviewView.display?.rotation ?: Surface.ROTATION_0

            val preview = Preview.Builder()
                .setTargetRotation(targetRotation)
                .build()
            preview.setSurfaceProvider(opticalPreviewView.surfaceProvider)

            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(640, 480))
                .setTargetRotation(targetRotation)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                try {
                    processOpticalFrame(imageProxy)
                } catch (error: Exception) {
                    Log.e("GHOST_HUNTER", "Optical frame processing failed", error)
                    runOnUiThread {
                        if (opticalCameraEnabled && ::opticalStatusLabel.isInitialized) {
                            opticalStatusLabel.text = "IMAGE ANALYSIS ERROR"
                        }
                    }
                } finally {
                    imageProxy.close()
                }
            }

            provider.bindToLifecycle(
                this,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                analysis
            )
            cameraProvider = provider
            imageAnalysis = analysis
            opticalNeedsRebind = false
            opticalStatusLabel.text = "CAMERA LIVE • ${opticalMode.label}"
            ui.removeCallbacks(opticalTelemetryTicker)
            ui.post(opticalTelemetryTicker)
        } catch (error: Exception) {
            Log.e("GHOST_HUNTER", "CameraX binding failed", error)
            try {
                provider.unbindAll()
            } catch (_: Exception) {
            }
            imageAnalysis = null
            opticalNeedsRebind = false
            opticalCameraEnabled = false
            cameraProvider = null
            ui.removeCallbacks(opticalTelemetryTicker)
            opticalCameraButton.text = "CAM ON"
            opticalStatusLabel.text = "CAMERA UNAVAILABLE"
            toast("Камера недоступна: ${error.message ?: "unknown"}")
        }
    }

    private fun releaseOpticalUseCases() {
        try {
            imageAnalysis?.clearAnalyzer()
            cameraProvider?.unbindAll()
        } catch (error: Exception) {
            Log.w("GHOST_HUNTER", "CameraX release warning", error)
        }
        imageAnalysis = null
    }

    private fun stopOpticalCamera(updateUi: Boolean = true) {
        opticalPermissionPending = false
        opticalCameraEnabled = false
        opticalNeedsRebind = false
        opticalStartToken++
        ui.removeCallbacks(opticalTelemetryTicker)
        releaseOpticalUseCases()
        cameraProvider = null
        latestOpticalBitmap = null
        previousOpticalLuma = null
        lastOpticalFrameProcessedAt = 0L

        if (::opticalProcessedImage.isInitialized) opticalProcessedImage.setImageDrawable(null)
        if (updateUi) {
            if (::opticalCameraButton.isInitialized) opticalCameraButton.text = "CAM ON"
            if (::opticalStatusLabel.isInitialized) opticalStatusLabel.text = "CAMERA OFF • PRESS CAM ON"
            if (::opticalTelemetryOverlay.isInitialized) {
                opticalTelemetryOverlay.text = "TIME --:--:--\nΔ -- µT  •  MIC IDLE"
            }
        }
    }

    private fun processOpticalFrame(imageProxy: ImageProxy) {
        if (!opticalCameraEnabled) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastOpticalFrameProcessedAt < 66L) return
        lastOpticalFrameProcessedAt = now

        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 0 || height <= 0) return

        val plane = imageProxy.planes.firstOrNull() ?: return
        val buffer = plane.buffer.duplicate()
        val basePosition = buffer.position()
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val pixelCount = width * height
        val outputPixels = IntArray(pixelCount)
        val currentLuma = IntArray(pixelCount)
        val modeForFrame = opticalMode
        val previousFrame = previousOpticalLuma?.takeIf { it.size == pixelCount }

        var index = 0
        for (y in 0 until height) {
            val rowOffset = basePosition + y * rowStride
            for (x in 0 until width) {
                val offset = rowOffset + x * pixelStride
                if (offset + 2 >= buffer.limit()) {
                    outputPixels[index] = Color.BLACK
                    currentLuma[index] = 0
                    index++
                    continue
                }
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                val alpha = if (pixelStride >= 4 && offset + 3 < buffer.limit()) {
                    buffer.get(offset + 3).toInt() and 0xff
                } else 255
                val luma = (red * 299 + green * 587 + blue * 114) / 1000
                currentLuma[index] = luma

                outputPixels[index] = when (modeForFrame) {
                    OpticalMode.RAW -> Color.argb(alpha, red, green, blue)
                    OpticalMode.IR_BOOST -> {
                        val lifted = OpticalPixelProcessor.boostLuma(luma)
                        Color.rgb(
                            (lifted * 0.34f).toInt(),
                            lifted,
                            (lifted * 0.48f).toInt()
                        )
                    }
                    OpticalMode.MOTION_DIFF -> {
                        val intensity = OpticalPixelProcessor.motionIntensity(
                            luma,
                            previousFrame?.get(index),
                            threshold = 14
                        )
                        Color.rgb(intensity, (intensity * 0.16f).toInt(), 0)
                    }
                }
                index++
            }
        }
        previousOpticalLuma = currentLuma

        val rawBitmap = Bitmap.createBitmap(outputPixels, width, height, Bitmap.Config.ARGB_8888)
        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val displayBitmap = if (rotationDegrees % 360 != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                matrix,
                true
            ).also { rotated ->
                if (rotated !== rawBitmap) rawBitmap.recycle()
            }
        } else {
            rawBitmap
        }

        latestOpticalBitmap = displayBitmap
        if (modeForFrame != OpticalMode.RAW) {
            runOnUiThread {
                if (opticalCameraEnabled && opticalMode == modeForFrame &&
                    ::opticalProcessedImage.isInitialized
                ) {
                    opticalProcessedImage.setImageBitmap(displayBitmap)
                }
            }
        }
    }

    private fun buildOpticalTelemetryText(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val field = if (baselineReady && !magneticDataStale) {
            String.format(Locale.US, "Δ %.2f µT", currentMagneticDelta)
        } else {
            "Δ -- µT"
        }
        val mic = if (recording) {
            String.format(Locale.US, "MIC %.0f%%", (inputLevel * 100f).coerceIn(0f, 100f))
        } else {
            "MIC IDLE"
        }
        return "$time  •  ${opticalMode.label}\n$field  •  $mic"
    }

    private fun saveOpticalSnapshot() {
        val source = latestOpticalBitmap
        if (source == null) {
            toast(if (opticalCameraEnabled) "Ожидаю первый кадр камеры" else "Сначала включите CAM ON")
            return
        }

        val snapshot = try {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } catch (error: Exception) {
            null
        }
        if (snapshot == null) {
            toast("Не удалось подготовить снимок")
            return
        }

        try {
            val canvas = Canvas(snapshot)
            val bannerHeight = max(62f, snapshot.height * 0.16f)
            val bannerTop = snapshot.height - bannerHeight
            val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(218, 0, 9, 3)
                style = Paint.Style.FILL
            }
            canvas.drawRect(0f, bannerTop, snapshot.width.toFloat(), snapshot.height.toFloat(), bannerPaint)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(185, 255, 190)
                typeface = Typeface.MONOSPACE
                textSize = max(12f, snapshot.width * 0.025f)
            }
            val lineSpacing = textPaint.textSize * 1.35f
            canvas.drawText("GHOST HUNTER • ${opticalMode.label}", 12f, bannerTop + lineSpacing, textPaint)
            val telemetryLines = buildOpticalTelemetryText().split("\n")
            telemetryLines.forEachIndexed { line, value ->
                canvas.drawText(
                    value,
                    12f,
                    bannerTop + lineSpacing * (line + 2),
                    textPaint
                )
            }

            val fileName = "GHOST_HUNTER_" +
                SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/GhostHunter"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore did not create an image")
                try {
                    val output = contentResolver.openOutputStream(uri, "w")
                        ?: throw IllegalStateException("Cannot open snapshot output")
                    output.use {
                        check(snapshot.compress(Bitmap.CompressFormat.JPEG, 94, it)) {
                            "JPEG encoder failed"
                        }
                    }
                    val completed = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, completed, null, null)
                    toast("Снимок сохранён: Pictures/GhostHunter")
                } catch (error: Exception) {
                    contentResolver.delete(uri, null, null)
                    throw error
                }
            } else {
                val directory = File(
                    getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                    "GhostHunter"
                )
                if (!directory.exists() && !directory.mkdirs()) {
                    throw IllegalStateException("Cannot create app Pictures folder")
                }
                val file = File(directory, fileName)
                FileOutputStream(file).use {
                    check(snapshot.compress(Bitmap.CompressFormat.JPEG, 94, it)) {
                        "JPEG encoder failed"
                    }
                }
                toast("Снимок сохранён в памяти приложения")
            }
        } catch (error: Exception) {
            Log.e("GHOST_HUNTER", "Snapshot save failed", error)
            toast("Не удалось сохранить снимок: ${error.message ?: "unknown"}")
        } finally {
            snapshot.recycle()
        }
    }

    private fun requestRecordPermissionAndStart() {
        if (recording) {
            toast("Запись уже идёт")
            return
        }
        if (playbackThread?.isAlive == true) stopPlayback()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            pendingPermissionStart = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted && pendingPermissionStart) {
                pendingPermissionStart = false
                startRecording()
            } else {
                pendingPermissionStart = false
                toast("Разрешение на микрофон не предоставлено")
            }
        } else if (requestCode == REQUEST_CAMERA) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            val shouldStartCamera = opticalPermissionPending
            opticalPermissionPending = false
            if (granted && shouldStartCamera) {
                startOpticalCamera()
            } else if (::opticalStatusLabel.isInitialized) {
                opticalStatusLabel.text = "CAMERA PERMISSION DENIED • VIEWFINDER OFF"
                toast("Разрешение на камеру не предоставлено")
            }
        }
    }

    private fun showMicrophoneDiagnostics() {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val report = StringBuilder()
        report.append("GHOST HUNTER • INPUT DIAGNOSTICS\n\n")
        report.append("APP CAPTURE: 48000 Hz • PCM 16-bit • MONO\n")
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
                report.append("Sensitivity: ${mic.sensitivity} dBFS/Pa • max SPL: ${mic.maxSpl} dB • min SPL: ${mic.minSpl} dB\n")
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
            toast("Предыдущая запись ещё завершается")
            return
        }
        val target = newRecordingFile()
        val recorder = createAudioRecord()
        if (recorder == null) {
            toast("Не удалось открыть микрофон")
            return
        }
        val writer = try {
            ImaAdpcmWaveWriter(target, mode.sampleRate)
        } catch (error: Exception) {
            recorder.release()
            toast("Ошибка создания WAV: " + (error.message ?: "unknown"))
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
        refreshFiles()

        try {
            recorder.startRecording()
        } catch (error: Exception) {
            recording = false
            recorder.release()
            audioRecord = null
            writer.close()
            target.delete()
            toast("Не удалось начать запись: " + (error.message ?: "unknown"))
            return
        }

        recordThread = Thread {
            val selectedMode = mode
            val processor = when (selectedMode) {
                RecordMode.WIDE -> Dr60Dsp(INPUT_SAMPLE_RATE, selectedMode.sampleRate, 11200.0)
                RecordMode.LP -> Dr60Dsp(INPUT_SAMPLE_RATE, selectedMode.sampleRate, 1700.0)
                RecordMode.SP -> Dr60Dsp(INPUT_SAMPLE_RATE, selectedMode.sampleRate, 2500.0)
            }
            val wideProcessor = if (selectedMode == RecordMode.WIDE) {
                WideSpectrumHeterodyne(INPUT_SAMPLE_RATE)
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
                        if (processed.isNotEmpty()) writer.writeSamples(processed, processed.size)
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
                    selectedFile = target
                    playbackData = null
                    playbackSampleCount = 0
                    playbackPosition = 0
                    refreshFiles()
                    toast("Запись сохранена и выбрана: " + target.name)
                }
            }
        }.apply {
            name = "DR60-AudioRecord"
            start()
        }
        toast("REC — запись началась (" + mode.label + ")")
    }

    private fun stopAll() {
        if (recording) {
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
        }
        if (::seekBar.isInitialized) seekBar.progress = 0
        if (::lcd.isInitialized) lcd.isPlaying = false
    }

    private fun togglePlayback() {
        if (recording) {
            toast("Сначала остановите запись")
            return
        }
        val activeThread = playbackThread
        if (activeThread != null && activeThread.isAlive) {
            if (playbackStopRequested) {
                toast("Остановка воспроизведения…")
                return
            }
            playbackPaused = !playbackPaused
            if (playbackPaused) {
                try {
                    playbackTrack?.pause()
                } catch (_: Exception) {
                }
                toast("PAUSE")
            } else {
                try {
                    playbackTrack?.play()
                } catch (_: Exception) {
                }
                toast("PLAY")
            }
            return
        }
        val file = selectedFile
        if (file == null || !file.exists()) {
            toast("Выберите запись")
            return
        }
        playbackStopRequested = false
        playbackPaused = false
        pendingSeekSample = -1
        playbackPosition = 0
        playbackThread = Thread {
            var track: AudioTrack? = null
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
                    val written = track.write(
                        decoded.samples,
                        position,
                        count,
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
                }
            } catch (error: Exception) {
                ui.post { toast("Ошибка воспроизведения: " + (error.message ?: "unknown")) }
            } finally {
                try {
                    track?.release()
                } catch (_: Exception) {
                }
                if (playbackTrack === track) playbackTrack = null
                playbackData = null
                playbackSampleCount = 0
                playbackPaused = false
                playbackStopRequested = false
                ui.post {
                    lcd.isPlaying = false
                    seekBar.progress = 0
                    playbackThread = null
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
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQUEST_AUDIO = 501
        private const val REQUEST_CAMERA = 502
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

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val box = RectF(dp(5).toFloat(), dp(5).toFloat(), width - dp(5).toFloat(), height - dp(5).toFloat())
            backgroundPaint.color = Color.rgb(164, 176, 154) // #A4B09A
            backgroundPaint.shader = null
            canvas.drawRoundRect(box, dp(7).toFloat(), dp(7).toFloat(), backgroundPaint)
            canvas.drawRoundRect(box, dp(7).toFloat(), dp(7).toFloat(), borderPaint)

            smallPaint.textSize = dp(10).toFloat()
            canvas.drawText(if (isRecording) "REC  ●" else if (isPlaying) "PLAY  ▶" else "STOP", dp(18).toFloat(), dp(25).toFloat(), smallPaint)
            canvas.drawText("HOLD", width * 0.42f, dp(25).toFloat(), smallPaint)
            canvas.drawText("BAT  ▰▰", width - dp(72).toFloat(), dp(25).toFloat(), smallPaint)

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
private class ImaAdpcmWaveWriter(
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

private data class ImaDecodedAudio(
    val sampleRate: Int,
    val samples: ShortArray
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

private object ImaAdpcmWaveReader {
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

internal object SonarRadarMath {
    fun normalizeBearing(angle: Float): Float {
        if (!angle.isFinite()) return 0f
        return ((angle % 360f) + 360f) % 360f
    }

    fun angularDistance(first: Float, second: Float): Float {
        val difference = abs(normalizeBearing(first) - normalizeBearing(second))
        return min(difference, 360f - difference)
    }

    fun isSweepOverBlip(sweepAngle: Float, bearing: Float, tolerance: Float): Boolean {
        return angularDistance(sweepAngle, bearing) <= tolerance.coerceAtLeast(0f)
    }

    fun radiusForStrength(strength: Float, radius: Float): Float {
        if (!strength.isFinite() || !radius.isFinite() || strength <= 0f || radius <= 0f) return 0f
        return radius * (strength / 25f).coerceIn(0f, 0.88f)
    }

    fun shouldCreateBlip(active: Boolean, deviation: Float, hasBearing: Boolean): Boolean {
        return active && hasBearing && deviation.isFinite() && deviation >= 5.0f
    }
}

internal object OpticalPixelProcessor {
    fun boostLuma(luma: Int): Int {
        val bounded = luma.coerceIn(0, 255)
        if (bounded == 0 || bounded == 255) return bounded
        val normalized = bounded / 255.0
        return (Math.pow(normalized, 0.58) * 255.0).toInt().coerceIn(0, 255)
    }

    fun motionIntensity(currentLuma: Int, previousLuma: Int?, threshold: Int = 14): Int {
        if (previousLuma == null) return 0
        val difference = abs(currentLuma.coerceIn(0, 255) - previousLuma.coerceIn(0, 255))
        val safeThreshold = threshold.coerceIn(0, 254)
        if (difference <= safeThreshold) return 0
        return (((difference - safeThreshold) * 255f) / (255 - safeThreshold))
            .toInt()
            .coerceIn(0, 255)
    }
}

private class MagneticRadarView(context: android.content.Context) : View(context) {
    private data class AnomalyBlip(
        val bearing: Float,
        val strength: Float,
        val createdAt: Long
    )

    private val density = resources.displayMetrics.density
    private val sweepStartedAt = SystemClock.elapsedRealtime()
    private val blips = ArrayList<AnomalyBlip>(8)
    private var currentBearing: Float? = null
    private var strength = 0f
    private var hasReading = false

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(52, 116, 72)
        style = Paint.Style.STROKE
        strokeWidth = 1.15f * density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(151, 232, 160)
        textSize = 10f * resources.displayMetrics.scaledDensity
        typeface = Typeface.MONOSPACE
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val sweepGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(105, 76, 255, 126)
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val sweepBeamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(166, 255, 184)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(102, 255, 145)
        style = Paint.Style.FILL
    }
    private val redGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val redRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
    }
    private val redCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 62, 62)
        style = Paint.Style.FILL
    }

    fun setDetection(x: Float, y: Float, value: Float) {
        strength = value.coerceAtLeast(0f)
        currentBearing = if (strength >= 0.15f) {
            val degrees = Math.toDegrees(kotlin.math.atan2(x.toDouble(), y.toDouble())).toFloat()
            SonarRadarMath.normalizeBearing(degrees)
        } else null
        hasReading = true
        postInvalidateOnAnimation()
    }

    fun addAnomaly(bearing: Float, value: Float, now: Long) {
        blips.add(
            AnomalyBlip(
                SonarRadarMath.normalizeBearing(bearing),
                value.coerceAtLeast(0f),
                now
            )
        )
        while (blips.size > 8) blips.removeAt(0)
        postInvalidateOnAnimation()
    }

    fun clearDetection() {
        currentBearing = null
        strength = 0f
        hasReading = false
        blips.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.elapsedRealtime()
        val blipLifetimeMs = 4500L
        val iterator = blips.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().createdAt >= blipLifetimeMs) iterator.remove()
        }

        canvas.drawColor(Color.rgb(4, 19, 11))
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width * 0.39f, height * 0.39f)
        if (radius <= 0f) return

        val circle = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        for (ring in 1..4) {
            canvas.drawCircle(cx, cy, radius * ring / 4f, gridPaint)
        }
        canvas.drawLine(cx - radius, cy, cx + radius, cy, gridPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, gridPaint)
        canvas.drawText("N", cx - 3.5f * density, cy - radius - 7f * density, textPaint)
        canvas.drawText("S", cx - 3.5f * density, cy + radius + 15f * density, textPaint)
        canvas.drawText("W", cx - radius - 16f * density, cy + 4f * density, textPaint)
        canvas.drawText("E", cx + radius + 7f * density, cy + 4f * density, textPaint)

        val sweepBearing = ((now - sweepStartedAt) % 3000L).toFloat() / 3000f * 360f
        drawSweepTrail(canvas, cx, cy, radius, circle, sweepBearing)

        blips.forEach { contact ->
            val age = (now - contact.createdAt).coerceAtLeast(0L)
            val fade = (1f - age.toFloat() / blipLifetimeMs.toFloat()).coerceIn(0f, 1f)
            val distance = SonarRadarMath.radiusForStrength(contact.strength, radius)
            val bearingRadians = Math.toRadians(contact.bearing.toDouble())
            val x = cx + kotlin.math.sin(bearingRadians).toFloat() * distance
            val y = cy - kotlin.math.cos(bearingRadians).toFloat() * distance

            val angularGap = SonarRadarMath.angularDistance(sweepBearing, contact.bearing)
            val sweepFlash = (1f - angularGap / 8f).coerceIn(0f, 1f)
            val alpha = (255f * fade * (0.62f + 0.38f * sweepFlash)).toInt().coerceIn(0, 255)
            val contactRadius = (3.8f + (contact.strength / 25f).coerceIn(0f, 1f) * 2.2f) * density
            val haloRadius = (12f + (contact.strength / 25f).coerceIn(0f, 1f) * 5f + sweepFlash * 8f) * density

            redGlowPaint.shader = android.graphics.RadialGradient(
                x,
                y,
                haloRadius,
                intArrayOf(
                    Color.argb((alpha * 0.92f).toInt(), 255, 45, 45),
                    Color.argb((alpha * 0.48f).toInt(), 255, 22, 30),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, y, haloRadius, redGlowPaint)
            redGlowPaint.shader = null

            redRingPaint.color = Color.argb(alpha, 255, 82, 82)
            canvas.drawCircle(x, y, contactRadius + (2f + sweepFlash * 2.5f) * density, redRingPaint)
            redCorePaint.color = Color.argb(alpha, 255, 46 + (sweepFlash * 25f).toInt(), 46)
            canvas.drawCircle(x, y, contactRadius + sweepFlash * 1.5f * density, redCorePaint)
            if (sweepFlash > 0.55f) {
                centerPaint.color = Color.argb((alpha * sweepFlash).toInt(), 255, 225, 205)
                canvas.drawCircle(x, y, 1.5f * density, centerPaint)
                centerPaint.color = Color.rgb(102, 255, 145)
            }
        }

        drawSweepBeam(canvas, cx, cy, radius, sweepBearing)
        canvas.drawCircle(cx, cy, 3.2f * density, centerPaint)

        if (!hasReading) {
            textPaint.color = Color.rgb(113, 172, 124)
            textPaint.textSize = 9f * resources.displayMetrics.scaledDensity
            canvas.drawText("NO LIVE READING", cx - 43f * density, cy + 5f * density, textPaint)
            textPaint.color = Color.rgb(151, 232, 160)
            textPaint.textSize = 10f * resources.displayMetrics.scaledDensity
        }

        val azimuthText = currentBearing?.let {
            String.format(Locale.US, "AZ %03.0f°", it)
        } ?: "AZ ---"
        val contactText = azimuthText + "   CONTACTS " + blips.size
        canvas.drawText(contactText, cx - 69f * density, cy + radius * 0.73f, textPaint)
        canvas.drawText(
            String.format(Locale.US, "DELTA %.2f µT", strength),
            cx - 43f * density,
            cy + radius * 0.88f,
            textPaint
        )

        if (isAttachedToWindow) postInvalidateOnAnimation()
    }

    private fun drawSweepTrail(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        circle: RectF,
        sweepBearing: Float
    ) {
        val tailDegrees = 44f
        val slices = 22
        val sliceDegrees = tailDegrees / slices
        for (index in 0 until slices) {
            val progress = (index + 1f) / slices
            val alpha = (5f + 78f * progress * progress).toInt()
            trailPaint.color = Color.argb(alpha, 42, 255, 112)

            val startCanvasAngle = sweepBearing - 90f - tailDegrees + index * sliceDegrees
            val path = android.graphics.Path().apply {
                moveTo(cx, cy)
                val startRadians = Math.toRadians(startCanvasAngle.toDouble())
                lineTo(
                    cx + kotlin.math.cos(startRadians).toFloat() * radius,
                    cy + kotlin.math.sin(startRadians).toFloat() * radius
                )
                arcTo(circle, startCanvasAngle, sliceDegrees + 0.25f, false)
                close()
            }
            canvas.drawPath(path, trailPaint)
        }
    }

    private fun drawSweepBeam(canvas: Canvas, cx: Float, cy: Float, radius: Float, sweepBearing: Float) {
        val canvasAngle = Math.toRadians((sweepBearing - 90f).toDouble())
        val endX = cx + kotlin.math.cos(canvasAngle).toFloat() * radius
        val endY = cy + kotlin.math.sin(canvasAngle).toFloat() * radius
        canvas.drawLine(cx, cy, endX, endY, sweepGlowPaint)
        canvas.drawLine(cx, cy, endX, endY, sweepBeamPaint)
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
