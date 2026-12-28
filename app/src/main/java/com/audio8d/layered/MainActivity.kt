package com.audio8d.layered

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private companion object {
        const val REQ_RECORD_AUDIO = 1001
        const val REQ_MEDIA_PROJECTION = 1002
        const val BG_COLOR = 0xFF0B0F17.toInt()
        const val CARD_IDLE_BG = 0xFF131B28.toInt()
        const val CARD_IDLE_BORDER = 0xFF263347.toInt()
        const val DOT_IDLE = 0xFF36455C.toInt()
        const val TEXT_IDLE = 0xFFAEBCD1.toInt()
    }

    private val modeCards = mutableMapOf<AudioMode, Pair<LinearLayout, Pair<View, TextView>>>()
    private var pendingMode: AudioMode? = null
    private lateinit var statusText: TextView

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val mode = AudioMode.fromId(intent?.getStringExtra(AudioCaptureService.EXTRA_MODE))
            renderActiveMode(mode)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildMinimalDarkUi())
        renderActiveMode(AudioCaptureService.currentMode)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(AudioCaptureService.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(stateReceiver, filter)
        }
        renderActiveMode(AudioCaptureService.currentMode)
    }

    override fun onStop() {
        super.onStop()
        try { unregisterReceiver(stateReceiver) } catch (_: Throwable) {}
    }

    private fun buildMinimalDarkUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG_COLOR)
            setPadding(dp(22), dp(22), dp(22), dp(22))
        }
        statusText = TextView(this).apply { textSize = 15f; setTextColor(TEXT_IDLE); gravity = Gravity.CENTER }
        root.addView(statusText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

        // Row 1: Full-width flagship 7000D LAYERED button
        val flagship = makeModeButton(AudioMode.LAYERED_7000D, horizontal = true)
        root.addView(
            flagship,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)).apply {
                bottomMargin = dp(12)
            }
        )

        // Row 2: 8D HALL | 3D THEATER
        root.addView(makeRow(AudioMode.HALL_8D, AudioMode.THEATER_3D, bottomMarginDp = 12))

        // Row 3: OLD SONG REMASTER | OFF
        root.addView(makeRow(AudioMode.OLD_SONG_REMASTER, AudioMode.OFF, bottomMarginDp = 0))

        root.addView(TextView(this).apply { text = "Choose a mode and allow capture when asked. You can leave the app in the background. Tap OFF to stop. Some apps may block audio capture."; textSize = 14f; setTextColor(TEXT_IDLE); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        return android.widget.ScrollView(this).apply { isFillViewport = true; addView(root) }
    }

    private fun makeRow(left: AudioMode, right: AudioMode, bottomMarginDp: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(
            makeModeButton(left, horizontal = false),
            LinearLayout.LayoutParams(0, dp(88), 1f).apply { marginEnd = dp(6) }
        )
        row.addView(
            makeModeButton(right, horizontal = false),
            LinearLayout.LayoutParams(0, dp(88), 1f).apply { marginStart = dp(6) }
        )
        row.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(bottomMarginDp)
        }
        return row
    }

    private fun makeModeButton(mode: AudioMode, horizontal: Boolean): LinearLayout {
        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                if (horizontal) marginEnd = dp(10) else bottomMargin = dp(8)
            }
        }
        val label = TextView(this).apply {
            text = mode.label
            textSize = if (horizontal) 15f else 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = if (horizontal) 0.06f else 0.04f
            gravity = Gravity.CENTER
            setTextColor(TEXT_IDLE)
        }
        val container = LinearLayout(this).apply {
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            isFocusable = true
            addView(dot)
            addView(label)
            setOnClickListener { onModeClicked(mode) }
        }
        modeCards[mode] = Pair(container, Pair(dot, label))
        return container
    }

    private fun renderActiveMode(active: AudioMode) {
        statusText.text = if (active == AudioMode.OFF) "Status: OFF" else "Active: ${active.label}"
        for ((mode, views) in modeCards) {
            val (container, inner) = views
            val (dot, label) = inner
            val selected = mode == active

            container.background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(if (selected) mode.activeBgHex else CARD_IDLE_BG)
                setStroke(dp(1), if (selected) mode.activeBorderHex else CARD_IDLE_BORDER)
            }
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (selected) mode.activeDotHex else DOT_IDLE)
            }
            label.setTextColor(if (selected) mode.activeTextHex else TEXT_IDLE)
            container.contentDescription = if (selected) "${mode.label}, active" else "Switch to ${mode.label}"
        }
    }

    private fun onModeClicked(mode: AudioMode) {
        if (mode == AudioMode.OFF) {
            pendingMode = null
            startService(Intent(this, AudioCaptureService::class.java).setAction(AudioCaptureService.ACTION_STOP))
            renderActiveMode(AudioMode.OFF)
            return
        }

        if (AudioCaptureService.isRunning) {
            startService(
                Intent(this, AudioCaptureService::class.java)
                    .setAction(AudioCaptureService.ACTION_SET_MODE)
                    .putExtra(AudioCaptureService.EXTRA_MODE, mode.id)
            )
            renderActiveMode(mode)
            return
        }

        pendingMode = mode
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
            return
        }
        requestProjection()
    }

    private fun requestProjection() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQ_MEDIA_PROJECTION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (pendingMode != null) requestProjection()
        } else {
            pendingMode = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_MEDIA_PROJECTION) return
        val mode = pendingMode ?: AudioMode.DEFAULT
        pendingMode = null
        if (resultCode != RESULT_OK || data == null) return

        val serviceIntent = Intent(this, AudioCaptureService::class.java)
            .setAction(AudioCaptureService.ACTION_START)
            .putExtra(AudioCaptureService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(AudioCaptureService.EXTRA_RESULT_DATA, data)
            .putExtra(AudioCaptureService.EXTRA_MODE, mode.id)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        renderActiveMode(mode)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
