package com.example.morseglyph

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.annotation.SuppressLint
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Toast
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.nothing.ketchum.Common
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphFrame
import com.nothing.ketchum.GlyphManager

/**
 * Type a message, press Play, and the Nothing Phone (4b) Glyph strip blinks it in Morse code.
 * All 4 segments flash together: short flash = dot, 3x longer flash = dash.
 *
 * The Glyph SDK only works while this app is on screen, so the screen stays on and
 * playback stops if you leave the app.
 */
class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())

    private var glyphManager: GlyphManager? = null
    private var callback: GlyphManager.Callback? = null
    private var allSegmentsFrame: GlyphFrame? = null
    private var glyphReady = false
    private var glyphMessage = "Connecting to Glyph service…"

    // Playback state
    private var encoded: Morse.Encoded = Morse.encode("")
    private var playing = false
    private var stepIndex = 0
    private var lightState = LIGHT_OFF
    private var dotFrame: GlyphFrame? = null
    /** true: dot = one segment, dash = whole strip. false: both flash the whole strip. */
    private var singleDot = true

    private lateinit var styleButton: MaterialButton
    private lateinit var messageInput: EditText
    private lateinit var skippedText: TextView
    private lateinit var morseText: TextView
    private lateinit var progressText: TextView
    private lateinit var speedLabel: TextView
    private lateinit var speedSlider: Slider
    private lateinit var loopSwitch: MaterialSwitch
    private lateinit var playButton: MaterialButton
    private lateinit var statusText: TextView
    private lateinit var segViews: List<View>
    private lateinit var vibrateSwitch: MaterialSwitch
    private lateinit var progressBar: LinearProgressIndicator
    private var vibrator: Vibrator? = null
    private lateinit var soundSwitch: MaterialSwitch
    private lateinit var keyedText: TextView
    // "My pattern" mode: grid[row][col], row 0 = top segment (A_1), row 3 = bottom (A_4)
    private val grid = Array(4) { BooleanArray(COLS) }
    private val cells = ArrayList<View>()
    private var patPlaying = false
    private var patCol = -1
    private val frameCache = HashMap<Int, GlyphFrame>()
    private lateinit var morsePanel: View
    private lateinit var patternPanel: View
    private lateinit var patPlayButton: MaterialButton
    private lateinit var patSpeedLabel: TextView
    private lateinit var patSpeedSlider: Slider
    private val patRunnable = Runnable { runPatternStep() }
    private val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)

    // Hand keying state
    private var pressAt = 0L
    private var releaseAt = 0L
    private val keyedCode = StringBuilder()
    private val keyedMsg = StringBuilder()

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        messageInput = findViewById(R.id.messageInput)
        skippedText = findViewById(R.id.skippedText)
        morseText = findViewById(R.id.morseText)
        progressText = findViewById(R.id.progressText)
        speedLabel = findViewById(R.id.speedLabel)
        speedSlider = findViewById(R.id.speedSlider)
        loopSwitch = findViewById(R.id.loopSwitch)
        playButton = findViewById(R.id.playButton)
        styleButton = findViewById(R.id.styleButton)
        statusText = findViewById(R.id.statusText)
        segViews = listOf(R.id.seg1, R.id.seg2, R.id.seg3, R.id.seg4).map { findViewById(it) }
        segViews.forEach { round(it) }

        vibrateSwitch = findViewById(R.id.vibrateSwitch)
        progressBar = findViewById(R.id.progressBar)
        vibrator = (getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator

        soundSwitch = findViewById(R.id.soundSwitch)
        keyedText = findViewById(R.id.keyedText)
        setupKeyer()

        val presets = findViewById<ChipGroup>(R.id.presetGroup)
        PRESETS.forEach { text ->
            presets.addView(Chip(this).apply {
                this.text = text
                setOnClickListener { messageInput.setText(text); messageInput.setSelection(text.length) }
            })
        }
        findViewById<MaterialButton>(R.id.copyButton).setOnClickListener {
            if (encoded.display.isEmpty()) return@setOnClickListener
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Morse", encoded.display))
            Toast.makeText(this, "Morse copied", Toast.LENGTH_SHORT).show()
        }

        val prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        prefs.getString("text", null)?.let { messageInput.setText(it) }
        speedSlider.value = prefs.getFloat("wpm", 8f).coerceIn(3f, 20f)
        loopSwitch.isChecked = prefs.getBoolean("loop", false)
        singleDot = prefs.getBoolean("singleDot", true)
        updateStyleButton()
        styleButton.setOnClickListener {
            stopPlayback()
            singleDot = !singleDot
            prefs.edit().putBoolean("singleDot", singleDot).apply()
            updateStyleButton()
        }

        messageInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                stopPlayback()
                prefs.edit().putString("text", s?.toString().orEmpty()).apply()
                refreshPreview()
            }
        })
        messageInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { startPlayback(); true } else false
        }
        speedSlider.addOnChangeListener { _, value, _ ->
            prefs.edit().putFloat("wpm", value).apply()
            updateSpeedLabel()
            if (!playing) updateIdleStatus()
        }
        soundSwitch.isChecked = prefs.getBoolean("sound", false)
        soundSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("sound", checked).apply()
        }
        vibrateSwitch.isChecked = prefs.getBoolean("vibrate", false)
        vibrateSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("vibrate", checked).apply()
        }
        loopSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("loop", checked).apply()
        }
        playButton.setOnClickListener { if (playing) stopPlayback() else startPlayback() }

        setupPattern(prefs)
        updateSpeedLabel()
        refreshPreview()
        drawSegments(LIGHT_OFF)

        callback = object : GlyphManager.Callback {
            override fun onServiceConnected(componentName: ComponentName) {
                runOnUiThread { onGlyphServiceConnected() }
            }

            override fun onServiceDisconnected(componentName: ComponentName) {
                glyphReady = false
                runOnUiThread {
                    glyphMessage = "Glyph service disconnected."
                    if (!playing) updateIdleStatus()
                }
            }
        }
        glyphManager = GlyphManager.getInstance(applicationContext).also { it.init(callback) }
    }

    override fun onStop() {
        stopPattern()
        // Glyph only works for foreground apps, so stop and turn the lights off.
        stopPlayback()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { glyphManager?.turnOff() }
        runCatching { glyphManager?.closeSession() }
        glyphManager?.unInit()
        tone.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ glyph

    private fun onGlyphServiceConnected() {
        val manager = glyphManager ?: return
        if (!Common.is25131()) {
            glyphMessage = "This phone is not a Nothing Phone (4b), so only the on-screen strip will flash."
            updateIdleStatus()
            return
        }
        val registered = try {
            manager.register(Glyph.DEVICE_25131)
        } catch (e: Exception) {
            Log.e(TAG, "register failed", e); false
        }
        if (!registered) {
            glyphMessage = "Glyph registration refused. Did you enable debug mode with adb? (see README)"
            updateIdleStatus()
            return
        }
        try {
            manager.openSession()
            var builder = manager.glyphFrameBuilder
            if (builder == null) {
                glyphMessage = "Could not create a Glyph frame."
                updateIdleStatus()
                return
            }
            builder = builder
                .buildChannel(Glyph.Code_25131.A_1)
                .buildChannel(Glyph.Code_25131.A_2)
                .buildChannel(Glyph.Code_25131.A_3)
                .buildChannel(Glyph.Code_25131.A_4)
            allSegmentsFrame = builder.build()
            // A dot lights just the bottom segment (A_4).
            dotFrame = manager.glyphFrameBuilder?.buildChannel(Glyph.Code_25131.A_4)?.build()
        } catch (e: Exception) {
            Log.e(TAG, "openSession failed", e)
            glyphMessage = "Could not open a Glyph session: ${e.message}"
            updateIdleStatus()
            return
        }
        frameCache.clear()
        glyphReady = true
        glyphMessage = "Glyph: connected to Phone (4b)."
        if (!playing) updateIdleStatus()
    }

    private fun setLight(state: Int) {
        if (state == lightState) return
        lightState = state
        drawSegments(state)
        if (state == LIGHT_OFF) tone.stopTone()
        else if (soundSwitch.isChecked) tone.startTone(ToneGenerator.TONE_DTMF_5)
        if (state == LIGHT_OFF) vibrator?.cancel()
        else if (vibrateSwitch.isChecked) {
            // ponytail: buzz length is a fixed upper bound; the off step cancels it.
            vibrator?.vibrate(VibrationEffect.createOneShot(5000, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        val manager = glyphManager ?: return
        if (!glyphReady) return
        try {
            when {
                state == LIGHT_OFF -> manager.turnOff()
                state == LIGHT_DOT && singleDot -> (dotFrame ?: allSegmentsFrame)?.let { manager.toggle(it) }
                else -> allSegmentsFrame?.let { manager.toggle(it) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Glyph call failed", e)
            glyphMessage = "Glyph error: ${e.message}"
        }
    }

    /** segViews[0] is the top segment (A_1), segViews[3] the bottom one (A_4). */
    private fun drawSegments(state: Int) {
        val off = Color.parseColor("#2A2A2A")
        segViews.forEachIndexed { index, view ->
            val lit = when (state) {
                LIGHT_OFF -> false
                LIGHT_DOT -> !singleDot || index == 3
                else -> true
            }
            paint(view, if (lit) Color.WHITE else off)
        }
    }

    private fun round(v: View) {
        v.background = GradientDrawable().apply { cornerRadius = 8 * resources.displayMetrics.density }
    }

    private fun paint(v: View, color: Int) {
        (v.background as GradientDrawable).setColor(color)
    }

    private fun updateStyleButton() {
        styleButton.text = if (singleDot) {
            "Style: dot = 1 light, dash = all lights"
        } else {
            "Style: every signal = all lights"
        }
    }

    // ------------------------------------------------------------------ my pattern

    private fun setupPattern(prefs: android.content.SharedPreferences) {
        morsePanel = findViewById(R.id.morsePanel)
        patternPanel = findViewById(R.id.patternPanel)
        patPlayButton = findViewById(R.id.patPlayButton)
        patSpeedLabel = findViewById(R.id.patSpeedLabel)
        patSpeedSlider = findViewById(R.id.patSpeedSlider)

        val modes = findViewById<MaterialButtonToggleGroup>(R.id.modeGroup)
        modes.check(R.id.modeMorse)
        modes.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            stopPlayback(); stopPattern()
            val pattern = id == R.id.modePattern
            morsePanel.visibility = if (pattern) View.GONE else View.VISIBLE
            patternPanel.visibility = if (pattern) View.VISIBLE else View.GONE
            updateIdleStatus()
        }

        val saved = prefs.getString("pattern", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
        applyColumns(saved?.takeIf { it.size == COLS } ?: PATTERNS.getValue("Chase"))
        val grid = findViewById<GridLayout>(R.id.patternGrid)
        for (r in 0 until 4) for (c in 0 until COLS) {
            val cell = View(this)
            cell.layoutParams = GridLayout.LayoutParams(GridLayout.spec(r), GridLayout.spec(c, 1f)).apply {
                width = 0; height = (44 * resources.displayMetrics.density).toInt(); setMargins(3, 3, 3, 3)
            }
            cell.setOnClickListener {
                this.grid[r][c] = !this.grid[r][c]
                savePattern(prefs); drawGrid()
            }
            round(cell)
            cells += cell
            grid.addView(cell)
        }

        val chips = findViewById<ChipGroup>(R.id.patternPresetGroup)
        PATTERNS.forEach { (name, columns) ->
            chips.addView(Chip(this).apply {
                text = name
                setOnClickListener {
                    applyColumns(if (name == "Random") List(COLS) { (0..15).random() } else columns)
                    savePattern(prefs); drawGrid()
                }
            })
        }

        patSpeedSlider.value = prefs.getFloat("patMs", 200f).coerceIn(60f, 1000f)
        patSpeedSlider.addOnChangeListener { _, v, _ ->
            prefs.edit().putFloat("patMs", v).apply(); updatePatSpeedLabel()
        }
        patPlayButton.setOnClickListener { if (patPlaying) stopPattern() else startPattern() }
        updatePatSpeedLabel()
        drawGrid()
    }

    private fun applyColumns(columns: List<Int>) {
        for (c in 0 until COLS) for (r in 0 until 4) grid[r][c] = (columns.getOrElse(c) { 0 } shr r) and 1 == 1
    }

    private fun columnMask(c: Int): Int = (0 until 4).sumOf { if (grid[it][c]) 1 shl it else 0 }

    private fun savePattern(prefs: android.content.SharedPreferences) {
        prefs.edit().putString("pattern", (0 until COLS).joinToString(",") { columnMask(it).toString() }).apply()
    }

    private fun updatePatSpeedLabel() {
        patSpeedLabel.text = "Step length: ${patSpeedSlider.value.toInt()} ms"
    }

    /** Cells show your pattern; the column being played right now glows amber. */
    private fun drawGrid() {
        cells.forEachIndexed { i, view ->
            val r = i / COLS
            val c = i % COLS
            val now = patPlaying && c == patCol
            paint(
                view,
                when {
                    grid[r][c] && now -> Color.parseColor("#FFB74D")
                    grid[r][c] -> Color.parseColor("#E0E0E0")
                    now -> Color.parseColor("#555555")
                    else -> Color.parseColor("#2A2A2A")
                },
            )
        }
    }

    /** Lights exactly the segments in [mask] (bit 0 = top .. bit 3 = bottom). */
    private fun setMask(mask: Int) {
        val manager = glyphManager ?: return
        if (!glyphReady) return
        try {
            if (mask == 0) manager.turnOff()
            else frameCache.getOrPut(mask) {
                var b = manager.glyphFrameBuilder ?: error("no frame builder")
                for (r in 0 until 4) if ((mask shr r) and 1 == 1) b = b.buildChannel(CHANNELS[r])
                b.build()
            }.let { manager.toggle(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Glyph call failed", e)
            glyphMessage = "Glyph error: ${e.message}"
        }
    }

    private fun startPattern() {
        stopPlayback()
        patPlaying = true
        patCol = -1
        patPlayButton.text = "Stop"
        statusText.text = "Playing your pattern…"
        handler.removeCallbacks(patRunnable)
        handler.post(patRunnable)
    }

    private fun stopPattern() {
        handler.removeCallbacks(patRunnable)
        val was = patPlaying
        patPlaying = false
        if (glyphReady) runCatching { glyphManager?.turnOff() }
        patPlayButton.text = "Play pattern"
        drawGrid()
        if (was) updateIdleStatus()
    }

    private fun runPatternStep() {
        if (!patPlaying) return
        patCol = (patCol + 1) % COLS
        setMask(columnMask(patCol))
        drawGrid()
        handler.postDelayed(patRunnable, patSpeedSlider.value.toLong())
    }

    // ------------------------------------------------------------------ hand keying

    /** Hold the on-screen strip to light the Glyph yourself; presses are decoded into letters. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupKeyer() {
        keyedText.text = KEY_HINT
        keyedText.setOnClickListener { keyedCode.clear(); keyedMsg.clear(); keyedText.text = KEY_HINT }
        findViewById<View>(R.id.keyStrip).setOnTouchListener { _, e ->
            val unit = Morse.unitMs(currentWpm())
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (playing) stopPlayback()
                    val gap = SystemClock.uptimeMillis() - releaseAt
                    if (keyedCode.isNotEmpty() && gap > 3 * unit) flushLetter(gap > 7 * unit)
                    pressAt = SystemClock.uptimeMillis()
                    setLight(LIGHT_DASH)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    keyedCode.append(if (SystemClock.uptimeMillis() - pressAt >= 2 * unit) '-' else '.')
                    releaseAt = SystemClock.uptimeMillis()
                    setLight(LIGHT_OFF)
                    // Show the pending letter now, and settle it if no more presses follow.
                    keyedText.text = "$keyedMsg [$keyedCode]"
                    handler.removeCallbacks(settleKey)
                    handler.postDelayed(settleKey, 3 * unit + 50)
                }
            }
            true
        }
    }

    private val settleKey = Runnable { if (keyedCode.isNotEmpty()) flushLetter(false) }

    private fun flushLetter(addSpace: Boolean) {
        keyedMsg.append(Morse.decode(keyedCode.toString()) ?: '?')
        if (addSpace) keyedMsg.append(' ')
        keyedCode.clear()
        keyedText.text = keyedMsg
    }

    // ------------------------------------------------------------------ playback

    private fun startPlayback() {
        encoded = Morse.encode(messageInput.text.toString())
        if (encoded.steps.isEmpty()) {
            statusText.text = "Type something with letters or numbers first."
            return
        }
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(messageInput.windowToken, 0)
        playing = true
        stepIndex = 0
        playButton.text = "Stop"
        handler.removeCallbacks(stepRunnable)
        handler.post(stepRunnable)
    }

    private fun stopPlayback() {
        handler.removeCallbacks(stepRunnable)
        val wasPlaying = playing
        playing = false
        setLight(LIGHT_OFF)
        // Make sure the hardware is off even if our state thought it already was.
        if (glyphReady) runCatching { glyphManager?.turnOff() }
        playButton.text = "Play on Glyph"
        if (wasPlaying) {
            refreshPreview()
            updateIdleStatus()
        }
    }

    private val stepRunnable = Runnable { runStep() }

    private fun runStep() {
        if (!playing) return
        val steps = encoded.steps

        if (stepIndex >= steps.size) {
            setLight(LIGHT_OFF)
            if (loopSwitch.isChecked) {
                stepIndex = 0
                handler.postDelayed(stepRunnable, 7 * Morse.unitMs(currentWpm()))
            } else {
                stopPlayback()
                statusText.text = "Done."
            }
            return
        }

        val step = steps[stepIndex]
        setLight(
            when {
                !step.on -> LIGHT_OFF
                step.units >= 3 -> LIGHT_DASH
                else -> LIGHT_DOT
            }
        )
        if (step.on) {
            val sent = steps.take(stepIndex + 1).count { it.on }
            val total = steps.count { it.on }
            highlight(step.displayIndex)
            progressText.text = "Sending ${step.letter}\n$sent of $total signals"
            progressBar.setProgressCompat(sent * 100 / total, true)
            statusText.text = "Sending…"
        }
        stepIndex++
        handler.postDelayed(stepRunnable, step.units * Morse.unitMs(currentWpm()))
    }

    // ------------------------------------------------------------------ ui

    private fun currentWpm(): Int = speedSlider.value.toInt()

    private fun updateSpeedLabel() {
        val wpm = currentWpm()
        speedLabel.text = "Speed: $wpm WPM (one dot = ${Morse.unitMs(wpm)} ms)"
    }

    private fun refreshPreview() {
        encoded = Morse.encode(messageInput.text.toString())
        morseText.text = if (encoded.display.isEmpty()) "(nothing to send yet)" else encoded.display
        if (encoded.skipped.isEmpty()) {
            skippedText.visibility = View.GONE
        } else {
            skippedText.visibility = View.VISIBLE
            skippedText.text = "No Morse code for: ${encoded.skipped} (left out)"
        }
        progressText.text = ""
        progressBar.setProgressCompat(0, false)
        updateIdleStatus()
    }

    private fun updateIdleStatus() {
        val seconds = encoded.totalUnits * Morse.unitMs(currentWpm()) / 1000.0
        val timing = if (encoded.steps.isEmpty() || patternPanel.visibility == View.VISIBLE) "" else "\nTakes about %.1f s.".format(seconds)
        statusText.text = glyphMessage + timing
    }

    /** Played part is white, the signal being sent right now is a white block. */
    private fun highlight(displayIndex: Int) {
        val text = SpannableString(encoded.display)
        text.setSpan(
            android.text.style.ForegroundColorSpan(Color.WHITE),
            0, displayIndex, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        text.setSpan(
            android.text.style.BackgroundColorSpan(Color.WHITE),
            displayIndex, displayIndex + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        text.setSpan(
            android.text.style.ForegroundColorSpan(Color.BLACK),
            displayIndex, displayIndex + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        morseText.text = text
    }

    private companion object {
        const val COLS = 8
        val CHANNELS = listOf(
            Glyph.Code_25131.A_1, Glyph.Code_25131.A_2, Glyph.Code_25131.A_3, Glyph.Code_25131.A_4,
        )
        /** Column masks, bit 0 = top segment .. bit 3 = bottom. "Random" is filled in on tap. */
        val PATTERNS = linkedMapOf(
            "Chase" to listOf(1, 2, 4, 8, 4, 2, 1, 0),
            "Fill" to listOf(8, 12, 14, 15, 15, 7, 3, 1),
            "Heartbeat" to listOf(15, 0, 15, 0, 0, 0, 0, 0),
            "Strobe" to listOf(15, 0, 15, 0, 15, 0, 15, 0),
            "Alternate" to listOf(5, 10, 5, 10, 5, 10, 5, 10),
            "Random" to List(8) { 0 },
            "Clear" to List(8) { 0 },
        )
        val PRESETS = listOf("SOS", "HELLO", "I LOVE YOU", "OK", "CQ CQ", "HAPPY BIRTHDAY")
        const val KEY_HINT = "Hold the light strip above to key Morse by hand. Tap here to clear."
        const val TAG = "MorseGlyph"
        const val LIGHT_OFF = 0
        const val LIGHT_DOT = 1
        const val LIGHT_DASH = 2
    }
}
