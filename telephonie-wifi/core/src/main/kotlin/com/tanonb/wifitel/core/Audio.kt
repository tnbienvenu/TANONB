package com.tanonb.wifitel.core

/** Format audio des appels : 16 kHz mono, trames de 20 ms. */
const val SAMPLE_RATE = 16_000
const val FRAME_SAMPLES = SAMPLE_RATE / 50

/** Micro et écouteur, fournis par la plateforme (ou simulés dans les tests). */
interface AudioDevice {
    /**
     * [capture] reçoit chaque trame du micro ; [playback] est appelé à chaque fois que
     * l'écouteur a besoin de la trame suivante (la cadence est donnée par le matériel).
     */
    fun start(capture: (ShortArray) -> Unit, playback: () -> ShortArray)
    fun stop()
}

/** Compression G.711 µ-law : 1 octet par échantillon. */
object G711 {
    private const val BIAS = 0x84
    private const val CLIP = 32_635

    fun encode(pcm: ShortArray): ByteArray = ByteArray(pcm.size) { i ->
        var s = pcm[i].toInt()
        val sign = if (s < 0) 0x80 else 0
        if (s < 0) s = -s
        s = minOf(s, CLIP) + BIAS
        val exponent = 24 - Integer.numberOfLeadingZeros(s)
        val mantissa = (s shr (exponent + 3)) and 0x0F
        (sign or (exponent shl 4) or mantissa).inv().toByte()
    }

    fun decode(data: ByteArray): ShortArray = ShortArray(data.size) { i ->
        val u = data[i].toInt().inv() and 0xFF
        val magnitude = ((((u and 0x0F) shl 3) + BIAS) shl ((u shr 4) and 0x07)) - BIAS
        (if (u and 0x80 != 0) -magnitude else magnitude).toShort()
    }
}

/** Remet les trames réseau dans l'ordre et absorbe la gigue du Wi-Fi. */
class JitterBuffer(private val prefill: Int = 3, private val maxDepth: Int = 10) {
    private val frames = java.util.TreeMap<Int, ShortArray>()
    private var next = 0
    private var playing = false

    @Synchronized
    fun push(seq: Int, frame: ShortArray) {
        if (playing && seq < next) return // arrivée trop tard
        frames[seq] = frame
        // Retard accumulé : on saute les plus anciennes pour rester proche du direct.
        if (frames.size > maxDepth) {
            while (frames.size > prefill) frames.pollFirstEntry()
            next = frames.firstKey()
        }
    }

    @Synchronized
    fun pop(): ShortArray {
        if (!playing) {
            if (frames.size < prefill) return ShortArray(FRAME_SAMPLES)
            next = frames.firstKey()
            playing = true
        }
        if (frames.isEmpty()) {
            playing = false
            return ShortArray(FRAME_SAMPLES)
        }
        return frames.remove(next++) ?: ShortArray(FRAME_SAMPLES)
    }
}
