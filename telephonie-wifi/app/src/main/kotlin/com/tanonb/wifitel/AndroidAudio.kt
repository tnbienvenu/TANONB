package com.tanonb.wifitel

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import com.tanonb.wifitel.core.AudioDevice
import com.tanonb.wifitel.core.FRAME_SAMPLES
import com.tanonb.wifitel.core.SAMPLE_RATE
import kotlin.concurrent.thread

/** Micro et écouteur du téléphone, réglés pour la voix (avec annulation d'écho). */
class AndroidAudio : AudioDevice {
    @Volatile private var running = false
    private val threads = mutableListOf<Thread>()

    @SuppressLint("MissingPermission") // vérifiée avant tout appel ; sinon l'ouverture échoue proprement
    override fun start(capture: (ShortArray) -> Unit, playback: () -> ShortArray) {
        val inputSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(inputSize, FRAME_SAMPLES * 4),
        )
        check(record.state == AudioRecord.STATE_INITIALIZED) { "Micro indisponible" }

        val outputSize = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(outputSize, FRAME_SAMPLES * 4))
            .build()

        val echo = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId) else null
        echo?.enabled = true
        val noise = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null
        noise?.enabled = true

        record.startRecording()
        track.play()
        running = true

        threads += thread(name = "audio-capture") {
            val frame = ShortArray(FRAME_SAMPLES)
            while (running) {
                var read = 0
                while (running && read < frame.size) {
                    val n = record.read(frame, read, frame.size - read)
                    if (n <= 0) break
                    read += n
                }
                if (read == frame.size) capture(frame) else Thread.sleep(5)
            }
            echo?.release()
            noise?.release()
            record.release()
        }
        threads += thread(name = "audio-playback") {
            while (running) {
                val frame = playback()
                if (track.write(frame, 0, frame.size) < 0) Thread.sleep(5)
            }
            track.release()
        }
    }

    override fun stop() {
        running = false
        threads.forEach { it.join(500) }
        threads.clear()
    }
}
