package com.audio8d.layered

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat

class AudioCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.audio8d.layered.ACTION_START"
        const val ACTION_SET_MODE = "com.audio8d.layered.ACTION_SET_MODE"
        const val ACTION_STOP = "com.audio8d.layered.ACTION_STOP"
        const val ACTION_STATE_CHANGED = "com.audio8d.layered.ACTION_STATE_CHANGED"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_MODE = "extra_mode"

        private const val CHANNEL_ID = "audio_8d_capture_channel"
        private const val NOTIFICATION_ID = 7001
        private const val SAMPLE_RATE = 48000
        private const val FRAMES_PER_BLOCK = 256

        @Volatile
        var currentMode: AudioMode = AudioMode.OFF
            private set

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var dspEngine: DspEngine? = null
    private var audioThread: Thread? = null

    @Volatile
    private var keepRunning = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCapture()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val mode = AudioMode.fromId(intent.getStringExtra(EXTRA_MODE))
                val targetMode = if (mode == AudioMode.OFF) AudioMode.DEFAULT else mode
                startForegroundCompat(targetMode)
                if (resultData != null) {
                    startCapture(resultCode, resultData, targetMode)
                } else if (isRunning) {
                    switchMode(targetMode)
                }
            }

            ACTION_SET_MODE -> {
                val mode = AudioMode.fromId(intent.getStringExtra(EXTRA_MODE))
                if (mode == AudioMode.OFF) {
                    stopCapture()
                    stopSelf()
                } else if (isRunning) {
                    switchMode(mode)
                }
            }

            ACTION_STOP -> {
                stopCapture()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(mode: AudioMode) {
        val notification = buildNotification(mode)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun switchMode(mode: AudioMode) {
        currentMode = mode
        dspEngine?.setMode(mode)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(mode))
        broadcastState()
    }

    private fun startCapture(resultCode: Int, resultData: Intent, mode: AudioMode) {
        // Ensure zero duplicate capture threads/streams.
        stopCapture()

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            stopSelf()
            return
        }
        projection.registerCallback(projectionCallback, null)
        mediaProjection = projection

        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid())
            .build()

        val inputFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()

        val minRecordBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAMES_PER_BLOCK * 4 * 4)

        val record = try {
            AudioRecord.Builder()
                .setAudioFormat(inputFormat)
                .setBufferSizeInBytes(minRecordBytes * 2)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
        } catch (_: Throwable) {
            stopCapture()
            stopSelf()
            return
        }

        val outputFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val minTrackBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAMES_PER_BLOCK * 4 * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(outputFormat)
            .setBufferSizeInBytes(minTrackBytes * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        val engine = DspEngine(SAMPLE_RATE)
        engine.setMode(mode)

        audioRecord = record
        audioTrack = track
        dspEngine = engine
        currentMode = mode
        keepRunning = true
        isRunning = true
        broadcastState()

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val pcmBuffer = ShortArray(FRAMES_PER_BLOCK * 2)
            val floatBuffer = FloatArray(FRAMES_PER_BLOCK * 2)
            try {
                record.startRecording()
                track.play()
                while (keepRunning) {
                    val readShorts = record.read(pcmBuffer, 0, pcmBuffer.size)
                    if (readShorts <= 0) continue
                    val usableShorts = readShorts and 1.inv()
                    val frames = usableShorts / 2
                    if (frames <= 0) continue

                    for (i in 0 until usableShorts) {
                        floatBuffer[i] = pcmBuffer[i] / 32768f
                    }
                    engine.processInterleaved(floatBuffer, frames)
                    for (i in 0 until usableShorts) {
                        val s = (floatBuffer[i].coerceIn(-1f, 1f) * 32767f).toInt()
                        pcmBuffer[i] = s.toShort()
                    }
                    track.write(pcmBuffer, 0, usableShorts)
                }
            } catch (_: Throwable) {
                // Exit cleanly on stop or system revocation.
            }
        }, "Audio8D-DSP")
        audioThread = thread
        thread.start()
    }

    private fun stopCapture() {
        keepRunning = false
        isRunning = false
        currentMode = AudioMode.OFF

        try { audioRecord?.stop() } catch (_: Throwable) {}
        try { audioTrack?.stop() } catch (_: Throwable) {}
        try { audioThread?.join(500) } catch (_: Throwable) {}
        audioThread = null

        try { audioRecord?.release() } catch (_: Throwable) {}
        audioRecord = null
        try { audioTrack?.release() } catch (_: Throwable) {}
        audioTrack = null
        dspEngine?.reset()
        dspEngine = null

        mediaProjection?.let { projection ->
            try { projection.unregisterCallback(projectionCallback) } catch (_: Throwable) {}
            try { projection.stop() } catch (_: Throwable) {}
        }
        mediaProjection = null

        broadcastState()
    }

    private fun broadcastState() {
        sendBroadcast(
            Intent(ACTION_STATE_CHANGED)
                .setPackage(packageName)
                .putExtra(EXTRA_MODE, currentMode.id)
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(mode: AudioMode): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(if (mode == AudioMode.OFF) "Idle" else "${mode.label} active")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, getString(R.string.notification_stop), stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }
}
