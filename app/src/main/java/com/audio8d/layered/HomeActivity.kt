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
  private var bassAmount = 0; private var tone = 50; private var depth = 100; private var speed = 50; private var boost: android.media.audiofx.BassBoost? = null; private var eq: android.media.audiofx.Equalizer? = null
  private var ready = false; private var playing = false; private var orbit = true; private var phase = 0.0
  private val handler = Handler(Looper.getMainLooper())
  private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
  private lateinit var status: TextView; private lateinit var song: TextView; private lateinit var play: Button; private lateinit var effect: Button
  private val focusListener = AudioManager.OnAudioFocusChangeListener { if (it <= 0) pauseSong() }
  private val tick = object : Runnable {
    override fun run() {
      val p = player ?: return
      if (!playing) return
      val pan = if (orbit) sin(phase) * depth / 100.0 else 0.0
      try { p.setVolume((0.8 * (1.0 - max(0.0, pan))).toFloat(), (0.8 * (1.0 + min(0.0, pan))).toFloat()) } catch (_: IllegalStateException) { return }
      phase += Math.PI / (120.0 - speed * 0.9)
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
    effect = button("8D stereo orbit: ON", Color.rgb(49, 62, 88), white) { orbit = !orbit; effect.text = if (orbit) "8D stereo orbit: ON" else "8D stereo orbit: OFF" }; add(panel, effect, 8)
    soundControls(panel, white, muted, teal, bg)
    add(panel, label("No microphone or screen permission for your chosen file. Playback pauses when you leave this screen.", 13f, muted), 8)
    add(root, panel, 20)
    add(root, label("LISTENING FROM ANOTHER APP?", 13f, teal, true), 8)
    add(root, label("Live effects use Android playback capture. Android asks for recording and screen-sharing access; some apps block capture.", 14f, muted), 12)
    add(root, button("Open live effects", card, white) { pauseSong(); startActivity(Intent(this, MainActivity::class.java)) }, 8)
  }
  private fun releaseTone() { try { boost?.release() } catch (_: Exception) {}; boost = null; try { eq?.release() } catch (_: Exception) {}; eq = null }
  private fun initTone(p: MediaPlayer) { releaseTone(); try { boost = android.media.audiofx.BassBoost(0, p.audioSessionId) } catch (_: Exception) {}; try { eq = android.media.audiofx.Equalizer(0, p.audioSessionId) } catch (_: Exception) {}; applyTone(); if (boost == null || eq == null) status.text = "Some sound controls are unavailable on this device" }
  private fun applyTone() { try { boost?.let { it.setEnabled(bassAmount > 0); if (bassAmount > 0) it.setStrength((bassAmount * 10).toShort()) } } catch (_: Exception) {}; try { eq?.let { e -> e.setEnabled(tone != 50); val n = e.numberOfBands.toInt(); val range = e.bandLevelRange; for (i in 0 until n) { val tilt = if (n < 2) 0.0 else 2.0 * i / (n - 1) - 1.0; val gain = ((tone - 50) * tilt * 12.0).toInt().coerceIn(range[0].toInt(), range[1].toInt()); e.setBandLevel(i.toShort(), gain.toShort()) } } } catch (_: Exception) {} }
  private fun soundControls(panel: LinearLayout, white: Int, muted: Int, teal: Int, bg: Int) {
    add(panel, label("SOUND MODES", 13f, teal, true), 8); add(panel, label("8D uses a moving stereo balance. Use headphones. Bass and tone depend on device support.", 13f, muted), 8)
    val presets = linkedMapOf("Natural" to "0,0,50,100,50", "8D Orbit" to "1,0,50,100,50", "Gentle 8D" to "1,0,50,55,20", "Fast 8D" to "1,0,50,100,85", "Bass" to "0,65,45,100,50", "Bass + 8D" to "1,65,45,90,50", "Warm" to "0,20,25,100,50", "Bright" to "0,0,75,100,50", "Warm 8D" to "1,20,25,75,35", "Bright 8D" to "1,0,75,85,60")
    val saved = getSharedPreferences("sounds", Context.MODE_PRIVATE); val custom = try { org.json.JSONObject(saved.getString("custom", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }; val names = presets.keys.toMutableList(); val keys = custom.keys(); while (keys.hasNext()) names.add("My: " + keys.next())
    val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names) { override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = super.getView(position, convertView, parent).also { (it as TextView).setTextColor(white) } }; val modes = Spinner(this); modes.adapter = adapter; modes.setSelection(1); add(panel, modes, 8)
    fun slider(title: String, initial: Int, set: (Int) -> Unit): SeekBar { val caption = label("$title: $initial", 14f, white); add(panel, caption, 0); val bar = SeekBar(this); bar.max = 100; bar.progress = initial; bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(view: SeekBar?, value: Int, fromUser: Boolean) { caption.text = "$title: $value"; set(value) }; override fun onStartTrackingTouch(view: SeekBar?) {}; override fun onStopTrackingTouch(view: SeekBar?) {} }); add(panel, bar, 8); return bar }
    val bassBar = slider("Bass", bassAmount) { bassAmount = it; applyTone() }; val toneBar = slider("Tone (warm to bright)", tone) { tone = it; applyTone() }; val depthBar = slider("8D depth", depth) { depth = it }; val speedBar = slider("8D speed", speed) { speed = it }
    modes.onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onNothingSelected(parent: AdapterView<*>?) {} ; override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { val name = names[position]; val data = presets[name] ?: custom.optString(name.removePrefix("My: "), ""); val v = data.split(",").map { it.toIntOrNull() ?: 0 }; if (v.size == 5) { orbit = v[0] == 1; effect.text = if (orbit) "8D stereo orbit: ON" else "8D stereo orbit: OFF"; bassBar.progress = v[1].coerceIn(0, 100); toneBar.progress = v[2].coerceIn(0, 100); depthBar.progress = v[3].coerceIn(0, 100); speedBar.progress = v[4].coerceIn(0, 100) } } }
    val input = EditText(this).apply { hint = "Name your sound"; setTextColor(white); setHintTextColor(muted); setSingleLine(true) }; add(panel, input, 8)
    add(panel, button("Save my sound", teal, bg) { val name = input.text.toString().trim().take(40); if (name.isEmpty()) { Toast.makeText(this, "Enter a name first", Toast.LENGTH_SHORT).show() } else { custom.put(name, "${if (orbit) 1 else 0},$bassAmount,$tone,$depth,$speed"); saved.edit().putString("custom", custom.toString()).apply(); val item = "My: $name"; if (!names.contains(item)) names.add(item); adapter.notifyDataSetChanged(); modes.setSelection(names.indexOf(item)); input.setText(""); Toast.makeText(this, "Sound saved", Toast.LENGTH_SHORT).show() } }, 8)
    add(panel, button("Delete selected custom sound", Color.rgb(49, 62, 88), white) { val name = modes.selectedItem?.toString() ?: ""; if (name.startsWith("My: ")) { android.app.AlertDialog.Builder(this).setMessage("Delete $name?").setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ -> custom.remove(name.removePrefix("My: ")); saved.edit().putString("custom", custom.toString()).apply(); names.remove(name); modes.setSelection(1); adapter.notifyDataSetChanged() }.show() } else { Toast.makeText(this, "Select a saved sound first", Toast.LENGTH_SHORT).show() } }, 8)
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
      initTone(p)
      p.setOnPreparedListener { if (player === it) { ready = true; play.isEnabled = true; status.text = if (boost == null || eq == null) "Ready - some sound controls unavailable" else "Ready - tap Play" } }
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
    releaseTone()
    pauseSong(); handler.removeCallbacks(tick); player?.release(); player = null; ready = false; play.isEnabled = false; play.text = "Play"; audio.abandonAudioFocus(focusListener)
  }
  override fun onStop() { pauseSong(); super.onStop() }
  override fun onDestroy() { releasePlayer(); super.onDestroy() }
}
