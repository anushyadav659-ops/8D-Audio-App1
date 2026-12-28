package com.audio8d.layered

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import android.view.*
import android.widget.*
import kotlin.math.*
class HomeActivity : Activity() {
  private var player: MediaPlayer? = null
  private var ready = false; private var playing = false; private var orbit = true; private var phase = 0.0
  private val handler = Handler(Looper.getMainLooper())
  private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
  private lateinit var status: TextView; private lateinit var song: TextView; private lateinit var play: Button; private lateinit var effect: Button
  private val focusListener = AudioManager.OnAudioFocusChangeListener { if (it <= 0) pauseSong() }
  private val tick = object : Runnable {
    override fun run() {
      val p = player ?: return
      if (!playing) return
      val pan = if (orbit) sin(phase) else 0.0
      try { p.setVolume((0.8 * (1.0 - max(0.0, pan))).toFloat(), (0.8 * (1.0 + min(0.0, pan))).toFloat()) } catch (_: IllegalStateException) { return }
      phase += Math.PI / 60.0
      handler.postDelayed(this, 50)
    }
  }
  private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
  private fun shape(color: Int, border: Int = color) = GradientDrawable().apply { setColor(color); cornerRadius = dp(18).toFloat(); setStroke(dp(1), border) }
  private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    text = value; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
  }
  private fun add(root: LinearLayout, view: View, gap: Int = 12) {
    root.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(gap) })
  }
  private fun button(value: String, color: Int, ink: Int, action: () -> Unit) = Button(this).apply {
    text = value; isAllCaps = false; textSize = 16f; setTextColor(ink); minHeight = dp(54); background = shape(color); setOnClickListener { action() }
  }
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val bg = Color.rgb(10, 15, 31); val card = Color.rgb(21, 29, 51); val white = Color.rgb(244, 247, 255); val muted = Color.rgb(180, 193, 213); val teal = Color.rgb(100, 228, 216)
    window.statusBarColor = bg; window.navigationBarColor = bg
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(24), dp(22), dp(24)); setBackgroundColor(bg) }
    val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }; setContentView(scroll)
    val mark = ImageView(this).apply { setImageResource(R.drawable.ic_orbit); contentDescription = "Orbit Audio logo" }
    root.addView(mark, LinearLayout.LayoutParams(dp(76), dp(76)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) })
    add(root, label("Orbit Audio", 30f, white, true).apply { gravity = Gravity.CENTER }, 4)
    add(root, label("Give your music room to move", 15f, muted).apply { gravity = Gravity.CENTER }, 24)
    val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(8)); background = shape(card) }
    add(panel, label("YOUR MUSIC", 13f, teal, true), 8)
    add(panel, label("Pick an audio file for a gentle stereo orbit. Headphones work best.", 15f, muted), 16)
    song = label("No song selected", 18f, white, true); add(panel, song, 4)
    status = label("Choose a song to begin", 14f, muted); add(panel, status, 14)
    add(panel, button("Choose a song", teal, bg) { chooseSong() }, 8)
    play = button("Play", Color.rgb(49, 62, 88), white) { if (playing) pauseSong() else playSong() }; play.isEnabled = false; add(panel, play, 8)
    effect = button("Stereo orbit: ON", Color.rgb(49, 62, 88), white) { orbit = !orbit; effect.text = if (orbit) "Stereo orbit: ON" else "Stereo orbit: OFF" }; add(panel, effect, 8)
    add(panel, label("No microphone or screen permission for your chosen file. Playback pauses when you leave this screen.", 13f, muted), 8)
    add(root, panel, 20)
    add(root, label("LISTENING FROM ANOTHER APP?", 13f, teal, true), 8)
    add(root, label("Live effects use Android playback capture. Android asks for recording and screen-sharing access; some apps block capture.", 14f, muted), 12)
    add(root, button("Open live effects", card, white) { pauseSong(); startActivity(Intent(this, MainActivity::class.java)) }, 8)
  }
  private fun chooseSong() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*" }
    try { startActivityForResult(intent, 501) } catch (_: Exception) { status.text = "No file picker available" }
  }
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == 501 && resultCode == RESULT_OK) data?.data?.let { loadSong(it) }
  }
  private fun displayName(uri: Uri): String = try {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Selected song"
  } catch (_: Exception) { "Selected song" }
  private fun loadSong(uri: Uri) {
    stopService(Intent(this, AudioCaptureService::class.java)); releasePlayer()
    song.text = displayName(uri); status.text = "Loading..."; phase = 0.0
    val p = MediaPlayer(); player = p
    try {
      p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
      p.setDataSource(this, uri)
      p.setOnPreparedListener { if (player === it) { ready = true; play.isEnabled = true; status.text = "Ready - tap Play" } }
      p.setOnCompletionListener { playing = false; handler.removeCallbacks(tick); audio.abandonAudioFocus(focusListener); play.text = "Play again"; status.text = "Finished" }
      p.setOnErrorListener { _, _, _ -> releasePlayer(); status.text = "Cannot play this file. Choose another."; true }
      p.prepareAsync()
    } catch (_: Exception) { releasePlayer(); status.text = "Cannot open this file. Choose another." }
  }
  private fun playSong() {
    val p = player ?: return
    if (!ready) return
    if (audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { status.text = "Audio is busy. Try again."; return }
    try { p.start(); playing = true; play.text = "Pause"; status.text = "Playing"; handler.removeCallbacks(tick); handler.post(tick) } catch (_: Exception) { releasePlayer(); status.text = "Playback failed. Choose another file." }
  }
  private fun pauseSong() {
    if (playing) { try { player?.pause() } catch (_: IllegalStateException) { }; playing = false; handler.removeCallbacks(tick); audio.abandonAudioFocus(focusListener); play.text = "Play"; status.text = "Paused" }
  }
  private fun releasePlayer() {
    pauseSong(); handler.removeCallbacks(tick); player?.release(); player = null; ready = false; play.isEnabled = false; play.text = "Play"; audio.abandonAudioFocus(focusListener)
  }
  override fun onStop() { pauseSong(); super.onStop() }
  override fun onDestroy() { releasePlayer(); super.onDestroy() }
}
