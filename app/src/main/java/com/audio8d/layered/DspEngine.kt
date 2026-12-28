package com.audio8d.layered

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TWO_PI = 2.0 * PI
private const val INV_SQRT2 = 0.7071067811865476
private val CEILING_LINEAR = 10.0.pow(-1.0 / 20.0).toFloat()
private val PRE_GAIN_MINUS_3DB = 10.0.pow(-3.0 / 20.0).toFloat()
private const val INPUT_TRIM = 0.55f

class DspEngine(private val sampleRate: Int) {

    @Volatile
    private var activeMode: AudioMode = AudioMode.DEFAULT
    private var lastMode: AudioMode = AudioMode.DEFAULT

    private var sampleFrame: Long = 0L
    private var fadeGain: Float = 0f

    // 7000D LAYERED
    private val layeredBass = StereoBiquad()
    private val layeredPresence = StereoBiquad()
    private val layeredReverb = StereoReverb(sampleRate)

    // 8D HALL
    private val hallDelayL = FractionalDelay(sampleRate, 0.004)
    private val hallDelayR = FractionalDelay(sampleRate, 0.004)
    private val hallShadowL = MonoBiquad()
    private val hallShadowR = MonoBiquad()
    private val hallBass = StereoBiquad()
    private val hallPresence = StereoBiquad()
    private val hallReverb = StereoReverb(sampleRate)

    // 3D THEATER
    private val theaterBass = StereoBiquad()
    private val theaterVocal = StereoBiquad()
    private val theaterReverb = StereoReverb(sampleRate)

    // OLD SONG REMASTER
    private val remasterBass = StereoBiquad()
    private val remasterPresence = StereoBiquad()
    private val remasterAir = StereoBiquad()
    private val remasterReverb = StereoReverb(sampleRate)

    // Master -1.0 dBFS lookahead peak limiter (matches limiter-worklet.js)
    private val limiter = LookaheadLimiter(sampleRate, CEILING_LINEAR, lookaheadSamples = 256)

    init {
        configurePresets()
    }

    private fun configurePresets() {
        val sr = sampleRate.toDouble()

        // 7000D LAYERED: +3.5 dB @ 68 Hz, -1.5 dB @ 3.5 kHz, 6.5% damped reverb (20 ms pre-delay, 5.5 kHz LPF)
        layeredBass.setLowShelf(sr, 68.0, 3.5)
        layeredPresence.setPeaking(sr, 3500.0, 0.9, -1.5)
        layeredReverb.configure(predelayMs = 20.0, roomScale = 0.72f, feedback = 0.74f, dampHz = 5500.0, outDampHz = 5500.0)

        // 8D HALL: +3.5 dB @ 70 Hz, -2.0 dB @ 3.5 kHz, 30% warm hall reverb (35 ms pre-delay, 5.5 kHz LPF)
        hallBass.setLowShelf(sr, 70.0, 3.5)
        hallPresence.setPeaking(sr, 3500.0, 0.75, -2.0)
        hallReverb.configure(predelayMs = 35.0, roomScale = 1.0f, feedback = 0.85f, dampHz = 5500.0, outDampHz = 5500.0)

        // 3D THEATER: +4.0 dB @ 68 Hz, +1.5 dB @ 2.5 kHz, 22% dark theater reverb (42 ms pre-delay, 3.2 kHz LPF)
        theaterBass.setLowShelf(sr, 68.0, 4.0)
        theaterVocal.setPeaking(sr, 2500.0, 1.0, 1.5)
        theaterReverb.configure(predelayMs = 42.0, roomScale = 1.15f, feedback = 0.87f, dampHz = 3600.0, outDampHz = 3200.0)

        // OLD SONG REMASTER: +4.5 dB @ 75 Hz, -1.5 dB @ 3.5 kHz, +2.0 dB @ 8 kHz, 12% room warmth (18 ms pre-delay)
        remasterBass.setLowShelf(sr, 75.0, 4.5)
        remasterPresence.setPeaking(sr, 3500.0, 0.9, -1.5)
        remasterAir.setHighShelf(sr, 8000.0, 2.0)
        remasterReverb.configure(predelayMs = 18.0, roomScale = 0.78f, feedback = 0.76f, dampHz = 4800.0, outDampHz = 4800.0)
    }

    fun setMode(mode: AudioMode) {
        activeMode = mode
    }

    fun getMode(): AudioMode = activeMode

    fun reset() {
        sampleFrame = 0L
        fadeGain = 0f
        layeredBass.reset(); layeredPresence.reset(); layeredReverb.reset()
        hallDelayL.reset(); hallDelayR.reset(); hallShadowL.reset(); hallShadowR.reset()
        hallBass.reset(); hallPresence.reset(); hallReverb.reset()
        theaterBass.reset(); theaterVocal.reset(); theaterReverb.reset()
        remasterBass.reset(); remasterPresence.reset(); remasterAir.reset(); remasterReverb.reset()
        limiter.reset()
    }

    /**
     * Processes interleaved stereo float samples in-place, bounded by -1.0 dBFS limiter.
     * Frame count = buffer.size / 2.
     */
    fun processInterleaved(samples: FloatArray, frameCount: Int) {
        val mode = activeMode
        if (mode != lastMode) {
            // Reset target mode state and gently fade in so switches never click or double.
            lastMode = mode
            fadeGain = 0f
            when (mode) {
                AudioMode.LAYERED_7000D -> {
                    layeredBass.reset(); layeredPresence.reset(); layeredReverb.reset()
                }
                AudioMode.HALL_8D -> {
                    hallDelayL.reset(); hallDelayR.reset(); hallShadowL.reset(); hallShadowR.reset()
                    hallBass.reset(); hallPresence.reset(); hallReverb.reset()
                }
                AudioMode.THEATER_3D -> {
                    theaterBass.reset(); theaterVocal.reset(); theaterReverb.reset()
                }
                AudioMode.OLD_SONG_REMASTER -> {
                    remasterBass.reset(); remasterPresence.reset(); remasterAir.reset(); remasterReverb.reset()
                }
                AudioMode.OFF -> Unit
            }
        }

        val sr = sampleRate.toDouble()
        val fadeStep = 1f / max(1f, sampleRate * 0.035f) // 35 ms click-free fade-in

        for (i in 0 until frameCount) {
            val idx = i shl 1
            val inL = samples[idx] * INPUT_TRIM
            val inR = samples[idx + 1] * INPUT_TRIM
            val t = sampleFrame / sr
            sampleFrame++

            if (fadeGain < 1f) fadeGain = min(1f, fadeGain + fadeStep)

            var outL = 0f
            var outR = 0f

            when (mode) {
                AudioMode.OFF -> {
                    outL = 0f
                    outR = 0f
                }

                AudioMode.LAYERED_7000D -> {
                    // Pure Mid/Side separation (NO Haas delay, pure equal-power StereoPanner math)
                    val mid = 0.5f * (inL + inR)
                    val side = 0.5f * (inL - inR)

                    // Mid (vocals): 6.5s sine orbit, depth +/-0.95
                    val midPan = (0.95 * sin(TWO_PI * t / 6.5)).toFloat()
                    // Side (background music): 4.8s opposite cosine orbit, depth +/-1.0
                    val sidePan = (1.0 * cos(TWO_PI * t / 4.8)).toFloat()

                    val midAngle = (midPan + 1f) * 0.25f * PI.toFloat()
                    val sideAngle = (sidePan + 1f) * 0.25f * PI.toFloat()

                    val sumL = (mid * cos(midAngle) + side * cos(sideAngle)) * PRE_GAIN_MINUS_3DB
                    val sumR = (mid * sin(midAngle) + side * sin(sideAngle)) * PRE_GAIN_MINUS_3DB

                    // +3.5 dB deep sub-bass @ 68 Hz, -1.5 dB de-harsh @ 3.5 kHz
                    val eq = layeredBass.process(sumL, sumR).let { layeredPresence.process(it.first, it.second) }
                    // 6.5% wet short-tail damped reverb (20 ms pre-delay, LPF 5.5 kHz)
                    val wet = layeredReverb.process(0.5f * (eq.first + eq.second))
                    outL = eq.first * 0.935f + wet.first * 0.065f
                    outR = eq.second * 0.935f + wet.second * 0.065f
                }

                AudioMode.HALL_8D -> {
                    // Stereo focus (width 0.30)
                    val same = 0.65f
                    val opp = 0.35f
                    val fL = inL * same + inR * opp
                    val fR = inR * same + inL * opp

                    // 10s smooth sine left-right orbit + subtle 0..1.2 ms Haas delay + rear shadow
                    val pan = sin(TWO_PI * t / 10.0).toFloat()
                    val rear = cos(TWO_PI * t / 10.0).toFloat()
                    val x = (pan + 1f) * 0.5f
                    val panAngle = x * (PI.toFloat() * 0.5f)
                    val pL = fL * cos(panAngle)
                    val pR = fR * sin(panAngle)

                    val delayL = max(pan, 0f) * 0.0012 * sr
                    val delayR = max(-pan, 0f) * 0.0012 * sr
                    val dL = hallDelayL.process(pL, delayL)
                    val dR = hallDelayR.process(pR, delayR)

                    val shadowDb = -2.5 * max(-rear.toDouble(), 0.0)
                    hallShadowL.setHighShelf(sr, 4500.0, shadowDb)
                    hallShadowR.setHighShelf(sr, 4500.0, shadowDb)
                    val sL = hallShadowL.process(dL)
                    val sR = hallShadowR.process(dR)

                    val wet = hallReverb.process(0.5f * (sL + sR))
                    val mL = sL * 0.70f + wet.first * 0.30f
                    val mR = sR * 0.70f + wet.second * 0.30f
                    val eq = hallBass.process(mL, mR).let { hallPresence.process(it.first, it.second) }
                    outL = eq.first
                    outR = eq.second
                }

                AudioMode.THEATER_3D -> {
                    // NO spinning: Mid/Side widening (sideWidth = 1.65)
                    val same = 1.325f
                    val opp = -0.325f
                    val wL = inL * same + inR * opp
                    val wR = inR * same + inL * opp
                    val wet = theaterReverb.process(0.5f * (wL + wR))
                    val mL = wL * 0.78f + wet.first * 0.22f
                    val mR = wR * 0.78f + wet.second * 0.22f
                    val eq = theaterBass.process(mL, mR).let { theaterVocal.process(it.first, it.second) }
                    outL = eq.first
                    outR = eq.second
                }

                AudioMode.OLD_SONG_REMASTER -> {
                    // NO spinning: light Mid/Side widening (sideWidth = 1.25)
                    val same = 1.125f
                    val opp = -0.125f
                    val wL = inL * same + inR * opp
                    val wR = inR * same + inL * opp
                    val wet = remasterReverb.process(0.5f * (wL + wR))
                    val mL = wL * 0.88f + wet.first * 0.12f
                    val mR = wR * 0.88f + wet.second * 0.12f
                    val eq = remasterBass.process(mL, mR).let { remasterPresence.process(it.first, it.second) }.let { remasterAir.process(it.first, it.second) }
                    outL = eq.first
                    outR = eq.second
                }
            }

            val limited = limiter.process(outL * fadeGain, outR * fadeGain)
            samples[idx] = limited.first
            samples[idx + 1] = limited.second
        }
    }
}

private class MonoBiquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var z1 = 0.0
    private var z2 = 0.0

    fun setLowPass(sampleRate: Double, freq: Double, q: Double = INV_SQRT2) {
        val w0 = TWO_PI * min(freq, sampleRate * 0.45) / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = ((1.0 - cosW) * 0.5) / a0
        b1 = (1.0 - cosW) / a0
        b2 = ((1.0 - cosW) * 0.5) / a0
        a1 = (-2.0 * cosW) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun setPeaking(sampleRate: Double, freq: Double, q: Double, gainDb: Double) {
        val amp = 10.0.pow(gainDb / 40.0)
        val w0 = TWO_PI * min(freq, sampleRate * 0.45) / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha / amp
        b0 = (1.0 + alpha * amp) / a0
        b1 = (-2.0 * cosW) / a0
        b2 = (1.0 - alpha * amp) / a0
        a1 = (-2.0 * cosW) / a0
        a2 = (1.0 - alpha / amp) / a0
    }

    fun setLowShelf(sampleRate: Double, freq: Double, gainDb: Double) {
        val amp = 10.0.pow(gainDb / 40.0)
        val w0 = TWO_PI * min(freq, sampleRate * 0.45) / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) * INV_SQRT2
        val twoSqrtAAlpha = 2.0 * sqrt(amp) * alpha
        val a0 = (amp + 1.0) + (amp - 1.0) * cosW + twoSqrtAAlpha
        b0 = (amp * ((amp + 1.0) - (amp - 1.0) * cosW + twoSqrtAAlpha)) / a0
        b1 = (2.0 * amp * ((amp - 1.0) - (amp + 1.0) * cosW)) / a0
        b2 = (amp * ((amp + 1.0) - (amp - 1.0) * cosW - twoSqrtAAlpha)) / a0
        a1 = (-2.0 * ((amp - 1.0) + (amp + 1.0) * cosW)) / a0
        a2 = ((amp + 1.0) + (amp - 1.0) * cosW - twoSqrtAAlpha) / a0
    }

    fun setHighShelf(sampleRate: Double, freq: Double, gainDb: Double) {
        val amp = 10.0.pow(gainDb / 40.0)
        val w0 = TWO_PI * min(freq, sampleRate * 0.45) / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) * INV_SQRT2
        val twoSqrtAAlpha = 2.0 * sqrt(amp) * alpha
        val a0 = (amp + 1.0) - (amp - 1.0) * cosW + twoSqrtAAlpha
        b0 = (amp * ((amp + 1.0) + (amp - 1.0) * cosW + twoSqrtAAlpha)) / a0
        b1 = (-2.0 * amp * ((amp - 1.0) + (amp + 1.0) * cosW)) / a0
        b2 = (amp * ((amp + 1.0) + (amp - 1.0) * cosW - twoSqrtAAlpha)) / a0
        a1 = (2.0 * ((amp - 1.0) - (amp + 1.0) * cosW)) / a0
        a2 = ((amp + 1.0) - (amp - 1.0) * cosW - twoSqrtAAlpha) / a0
    }

    fun process(input: Float): Float {
        val x = if (input.isFinite()) input.toDouble() else 0.0
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y.toFloat()
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }
}

private class StereoBiquad {
    private val left = MonoBiquad()
    private val right = MonoBiquad()

    fun setLowShelf(sampleRate: Double, freq: Double, gainDb: Double) {
        left.setLowShelf(sampleRate, freq, gainDb)
        right.setLowShelf(sampleRate, freq, gainDb)
    }

    fun setHighShelf(sampleRate: Double, freq: Double, gainDb: Double) {
        left.setHighShelf(sampleRate, freq, gainDb)
        right.setHighShelf(sampleRate, freq, gainDb)
    }

    fun setPeaking(sampleRate: Double, freq: Double, q: Double, gainDb: Double) {
        left.setPeaking(sampleRate, freq, q, gainDb)
        right.setPeaking(sampleRate, freq, q, gainDb)
    }

    fun process(l: Float, r: Float): Pair<Float, Float> =
        Pair(left.process(l), right.process(r))

    fun reset() {
        left.reset()
        right.reset()
    }
}

private class FractionalDelay(sampleRate: Int, maxSeconds: Double) {
    private val buffer = FloatArray(max(8, (sampleRate * maxSeconds).toInt() + 4))
    private var writeIndex = 0

    fun process(input: Float, delaySamples: Double): Float {
        buffer[writeIndex] = if (input.isFinite()) input else 0f
        val d = delaySamples.coerceIn(0.0, (buffer.size - 2).toDouble())
        var readPos = writeIndex - d
        if (readPos < 0.0) readPos += buffer.size
        val i0 = readPos.toInt()
        val i1 = (i0 + 1) % buffer.size
        val frac = (readPos - i0).toFloat()
        val out = buffer[i0] * (1f - frac) + buffer[i1] * frac
        writeIndex = (writeIndex + 1) % buffer.size
        return out
    }

    fun reset() {
        buffer.fill(0f)
        writeIndex = 0
    }
}

private class CombFilter(size: Int) {
    private val buffer = FloatArray(max(16, size))
    private var index = 0
    private var filterStore = 0f

    fun process(input: Float, feedback: Float, damp: Float): Float {
        val output = buffer[index]
        filterStore = output * (1f - damp) + filterStore * damp
        buffer[index] = input + filterStore * feedback
        index = (index + 1) % buffer.size
        return output
    }

    fun reset() {
        buffer.fill(0f)
        index = 0
        filterStore = 0f
    }
}

private class AllPassFilter(size: Int) {
    private val buffer = FloatArray(max(8, size))
    private var index = 0

    fun process(input: Float): Float {
        val bufOut = buffer[index]
        val output = -input + bufOut
        buffer[index] = input + bufOut * 0.5f
        index = (index + 1) % buffer.size
        return output
    }

    fun reset() {
        buffer.fill(0f)
        index = 0
    }
}

private class StereoReverb(private val sampleRate: Int) {
    private var predelay = FloatArray(max(16, (sampleRate * 0.060).toInt()))
    private var predelaySamples = 0
    private var predelayIndex = 0
    private var feedback = 0.80f
    private var dampCoeff = 0.35f

    private var combsL: Array<CombFilter> = emptyArray()
    private var combsR: Array<CombFilter> = emptyArray()
    private val allPassL = arrayOf(
        AllPassFilter((sampleRate * 0.0126).toInt()),
        AllPassFilter((sampleRate * 0.0100).toInt())
    )
    private val allPassR = arrayOf(
        AllPassFilter((sampleRate * 0.0131).toInt()),
        AllPassFilter((sampleRate * 0.0106).toInt())
    )
    private val outDampL = MonoBiquad()
    private val outDampR = MonoBiquad()

    fun configure(predelayMs: Double, roomScale: Float, feedback: Float, dampHz: Double, outDampHz: Double) {
        this.predelaySamples = ((sampleRate * predelayMs) / 1000.0).toInt().coerceIn(0, predelay.size - 1)
        this.feedback = feedback
        this.dampCoeff = exp(-TWO_PI * dampHz / sampleRate).toFloat().coerceIn(0.05f, 0.92f)
        val scale = (sampleRate / 44100.0) * roomScale
        val baseL = intArrayOf(1116, 1277, 1422, 1617)
        val spread = 23
        combsL = Array(baseL.size) { CombFilter((baseL[it] * scale).toInt()) }
        combsR = Array(baseL.size) { CombFilter(((baseL[it] + spread) * scale).toInt()) }
        outDampL.setLowPass(sampleRate.toDouble(), outDampHz, INV_SQRT2)
        outDampR.setLowPass(sampleRate.toDouble(), outDampHz, INV_SQRT2)
    }

    fun process(monoInput: Float): Pair<Float, Float> {
        val x = if (monoInput.isFinite()) monoInput * 0.28f else 0f
        predelay[predelayIndex] = x
        val readIdx = (predelayIndex - predelaySamples + predelay.size) % predelay.size
        val delayed = predelay[readIdx]
        predelayIndex = (predelayIndex + 1) % predelay.size

        var sumL = 0f
        var sumR = 0f
        for (i in combsL.indices) {
            sumL += combsL[i].process(delayed, feedback, dampCoeff)
            sumR += combsR[i].process(delayed, feedback, dampCoeff)
        }
        var outL = sumL
        var outR = sumR
        for (i in allPassL.indices) {
            outL = allPassL[i].process(outL)
            outR = allPassR[i].process(outR)
        }
        return Pair(outDampL.process(outL), outDampR.process(outR))
    }

    fun reset() {
        predelay.fill(0f)
        predelayIndex = 0
        for (c in combsL) c.reset()
        for (c in combsR) c.reset()
        for (a in allPassL) a.reset()
        for (a in allPassR) a.reset()
        outDampL.reset()
        outDampR.reset()
    }
}

private class LookaheadLimiter(sampleRate: Int, private val ceiling: Float, private val lookaheadSamples: Int = 256) {
    private val ringSize = lookaheadSamples + 1
    private val delayL = FloatArray(ringSize)
    private val delayR = FloatArray(ringSize)
    private val queueSize = lookaheadSamples + 3
    private val indices = LongArray(queueSize)
    private val peaks = FloatArray(queueSize)
    private var head = 0
    private var tail = 0
    private var frame = 0L
    private var gain = 1f
    private val release = exp(-1.0 / (sampleRate * 0.12)).toFloat()

    fun process(inL: Float, inR: Float): Pair<Float, Float> {
        val l = if (inL.isFinite()) inL else 0f
        val r = if (inR.isFinite()) inR else 0f
        val write = (frame % ringSize).toInt()
        delayL[write] = l
        delayR[write] = r
        val peak = max(abs(l), abs(r))

        while (head != tail && indices[head] < frame - lookaheadSamples) {
            head = (head + 1) % queueSize
        }
        while (head != tail) {
            val prev = (tail - 1 + queueSize) % queueSize
            if (peaks[prev] > peak) break
            tail = prev
        }
        indices[tail] = frame
        peaks[tail] = peak
        tail = (tail + 1) % queueSize

        val maximum = peaks[head]
        val required = if (maximum > 0f) min(1f, ceiling / maximum) else 1f
        gain = min(required, 1f - (1f - gain) * release)

        val read = ((frame - lookaheadSamples + ringSize) % ringSize).toInt()
        val out = if (frame < lookaheadSamples) Pair(0f, 0f) else Pair(delayL[read] * gain, delayR[read] * gain)
        frame++
        return out
    }

    fun reset() {
        delayL.fill(0f)
        delayR.fill(0f)
        indices.fill(0L)
        peaks.fill(0f)
        head = 0
        tail = 0
        frame = 0L
        gain = 1f
    }
}
