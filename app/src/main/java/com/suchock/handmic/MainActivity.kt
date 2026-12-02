package com.suchock.handmic

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private enum class UiState { NEED_PERMISSION, NO_SPEAKER, READY, LIVE, ERROR }

    private lateinit var audioManager: AudioManager
    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())

    private lateinit var mic: MicButtonView
    private lateinit var dot: View
    private lateinit var speakerName: TextView
    private lateinit var speakerMeta: TextView
    private lateinit var action: TextView
    private lateinit var stateLabel: TextView
    private lateinit var hint: TextView
    private val boostChips = mutableListOf<TextView>()

    private var engine: AudioEngine? = null
    private var engineOutputId = -1
    private var speaker: AudioDeviceInfo? = null
    private var talking = false
    private var locked = false
    private var errorText: String? = null
    private var actionHandler: (() -> Unit)? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
    }

    // region lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        prefs = getSharedPreferences("handmic", MODE_PRIVATE)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioManager.registerAudioDeviceCallback(deviceCallback, main)
        errorText = null
        refresh()
    }

    override fun onPause() {
        super.onPause()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        talking = false
        locked = false
        stopEngine()
        mic.setLevel(0f)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    // endregion

    // region audio routing

    private fun hasMicPermission() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun findSpeaker(): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { d ->
            d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 &&
                    (d.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }

    private fun findPhoneMic(): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

    private fun speakerLabel(): String =
        speaker?.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth speaker"

    private fun startEngine(out: AudioDeviceInfo) {
        stopEngine()
        val e = AudioEngine(
            onLevel = { v -> main.post { mic.setLevel(v) } },
            onError = { msg -> main.post { handleError(msg) } },
        )
        e.gain = currentBoost().toFloat()
        e.start(findPhoneMic(), out)
        engine = e
        engineOutputId = out.id
    }

    private fun stopEngine() {
        engine?.stop()
        engine = null
        engineOutputId = -1
    }

    private fun handleError(message: String) {
        stopEngine()
        talking = false
        locked = false
        errorText = message
        mic.setLevel(0f)
        render()
    }

    private fun refresh() {
        speaker = findSpeaker()
        val sp = speaker
        if (!hasMicPermission() || sp == null) {
            talking = false
            locked = false
            stopEngine()
        } else if (errorText == null && (engine == null || engineOutputId != sp.id)) {
            startEngine(sp)
        }
        render()
    }

    // endregion

    // region hold to talk

    private fun onHoldStart() {
        when {
            errorText != null -> {
                errorText = null
                refresh()
            }
            !hasMicPermission() -> requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            speaker != null && engine != null -> {
                talking = true
                engine?.talking = true
                mic.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                render()
            }
        }
    }

    private fun onLock() {
        if (!talking) return
        locked = true
        mic.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        render()
    }

    private fun onLockedTap() {
        locked = false
        talking = false
        engine?.talking = false
        mic.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        render()
    }

    private fun onHoldEnd() {
        if (!talking || locked) return
        talking = false
        engine?.talking = false
        mic.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        render()
    }

    // endregion

    // region boost

    private fun currentBoost() = prefs.getInt("boost", 2)

    private fun setBoost(value: Int) {
        prefs.edit().putInt("boost", value).apply()
        engine?.gain = value.toFloat()
        updateChips()
    }

    private fun updateChips() {
        val selected = currentBoost()
        boostChips.forEachIndexed { i, chip ->
            val on = (i + 1) == selected
            chip.background = rounded(if (on) Palette.SELECTED else 0, 8)
            chip.setTextColor(if (on) Palette.TEXT else Palette.TEXT_2)
        }
    }

    // endregion

    // region render

    private fun currentState(): UiState = when {
        errorText != null -> UiState.ERROR
        !hasMicPermission() -> UiState.NEED_PERMISSION
        speaker == null -> UiState.NO_SPEAKER
        talking -> UiState.LIVE
        else -> UiState.READY
    }

    private fun render() {
        val state = currentState()
        var actionText: String? = null
        actionHandler = null

        when (state) {
            UiState.NEED_PERMISSION -> {
                dot.background = rounded(Palette.MUTED, 4)
                speakerName.text = "Microphone is off"
                speakerMeta.text = "Needed to hear you"
                stateLabel.text = "Allow microphone"
                stateLabel.setTextColor(Palette.TEXT)
                hint.text = "Tap the button to grant access"
                mic.mode = MicButtonView.Mode.IDLE
                actionText = "App settings"
                actionHandler = {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", packageName, null)
                        }
                    )
                }
            }
            UiState.NO_SPEAKER -> {
                dot.background = rounded(Palette.MUTED, 4)
                speakerName.text = "No speaker connected"
                speakerMeta.text = "Pair it, then come back here"
                stateLabel.text = "Waiting for a speaker"
                stateLabel.setTextColor(Palette.TEXT)
                hint.text = "Connect a Bluetooth speaker to this phone"
                mic.mode = MicButtonView.Mode.DISABLED
                actionText = "Bluetooth"
                actionHandler = {
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            }
            UiState.READY -> {
                dot.background = rounded(Palette.OK, 4)
                speakerName.text = speakerLabel()
                speakerMeta.text = "Connected"
                stateLabel.text = "Hold to talk"
                stateLabel.setTextColor(Palette.TEXT)
                hint.text = "Hold and speak, or hold and slide up to lock the mic on"
                mic.mode = MicButtonView.Mode.IDLE
            }
            UiState.LIVE -> {
                dot.background = rounded(Palette.ACCENT, 4)
                speakerName.text = speakerLabel()
                speakerMeta.text = "Live"
                stateLabel.text = "Live"
                stateLabel.setTextColor(Palette.ACCENT)
                if (locked) {
                    speakerMeta.text = "Live, locked"
                    stateLabel.text = "Locked"
                    hint.text = "Speak freely. Tap the button to stop."
                    mic.mode = MicButtonView.Mode.LOCKED
                } else {
                    hint.text = "Slide up to lock, or release to stop"
                    mic.mode = MicButtonView.Mode.LIVE
                }
            }
            UiState.ERROR -> {
                dot.background = rounded(Palette.ERROR, 4)
                speakerName.text = "Audio problem"
                speakerMeta.text = errorText ?: ""
                stateLabel.text = "Tap to retry"
                stateLabel.setTextColor(Palette.TEXT)
                hint.text = ""
                mic.mode = MicButtonView.Mode.IDLE
            }
        }

        if (actionText != null) {
            action.text = actionText
            action.visibility = View.VISIBLE
        } else {
            action.visibility = View.GONE
        }
        if (state != UiState.LIVE) mic.setLevel(0f)
    }

    // endregion

    // region ui

    private fun text(
        sizeSp: Float,
        color: Int,
        medium: Boolean = false,
        mono: Boolean = false,
    ) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = when {
            mono -> Typeface.MONOSPACE
            medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.SANS_SERIF
        }
        includeFontPadding = false
    }

    /** Top and bottom system bar heights as a pair. */
    @Suppress("DEPRECATION")
    private fun barInsets(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars())
            Pair(b.top, b.bottom)
        } else {
            Pair(insets.systemWindowInsetTop, insets.systemWindowInsetBottom)
        }

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(24))
        }
        root.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = barInsets(insets)
            content.setPadding(dp(24), bars.first + dp(16), dp(24), bars.second + dp(24))
            insets
        }

        // Title
        content.addView(
            text(20f, Palette.TEXT, medium = true).apply { this.text = "Handmic" },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        // Speaker status card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Palette.SURFACE, 16, Palette.HAIRLINE, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        dot = View(this)
        card.addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(12) })

        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        speakerName = text(16f, Palette.TEXT, medium = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        speakerMeta = text(12f, Palette.MUTED, mono = true).apply { maxLines = 1 }
        names.addView(speakerName)
        names.addView(
            speakerMeta,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        )
        card.addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        action = text(14f, Palette.TEXT, medium = true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Palette.RAISED, 10)
            setOnClickListener { actionHandler?.invoke() }
            visibility = View.GONE
        }
        card.addView(action)

        content.addView(
            card,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        )

        // Spacer above the button
        content.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))

        // The mic button
        mic = MicButtonView(this).apply {
            contentDescription = "Hold to talk"
            onHoldStart = { this@MainActivity.onHoldStart() }
            onHoldEnd = { this@MainActivity.onHoldEnd() }
            onLock = { this@MainActivity.onLock() }
            onLockedTap = { this@MainActivity.onLockedTap() }
        }
        content.addView(
            mic,
            LinearLayout.LayoutParams(dp(272), dp(336)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )

        stateLabel = text(24f, Palette.TEXT, medium = true).apply { gravity = Gravity.CENTER }
        content.addView(
            stateLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        )

        hint = text(14f, Palette.TEXT_2).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
            minLines = 2
        }
        content.addView(
            hint,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                marginStart = dp(16)
                marginEnd = dp(16)
            }
        )

        // Spacer below the button
        content.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))

        // Boost row
        val boostRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        boostRow.addView(
            text(14f, Palette.TEXT_2).apply { this.text = "Boost" },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val segmented = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(Palette.SURFACE, 12, Palette.HAIRLINE, 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        for (i in 1..3) {
            val chip = text(14f, Palette.TEXT_2, mono = true).apply {
                this.text = "${i}x"
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { setBoost(i) }
            }
            boostChips.add(chip)
            segmented.addView(chip)
        }
        boostRow.addView(segmented)
        content.addView(
            boostRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        updateChips()

        return root
    }

    // endregion
}
