package com.suchock.handmic

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Streams the phone's built-in mic straight to the Bluetooth speaker.
 *
 * The output stream stays open (playing silence) while the engine runs, so the
 * Bluetooth link is already awake when you press the button. The mic only opens
 * while [talking] is true.
 */
class AudioEngine(
    private val onLevel: (Float) -> Unit,
    private val onError: (String) -> Unit,
) {
    @Volatile var talking = false
    @Volatile var gain = 1f
    @Volatile private var running = false
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    fun start(input: AudioDeviceInfo?, output: AudioDeviceInfo?) {
        if (running) return
        running = true
        thread = Thread({ loop(input, output) }, "handmic-audio").also {
            it.priority = Thread.MAX_PRIORITY
            it.start()
        }
    }

    fun stop() {
        running = false
        talking = false
        thread?.let {
            try {
                it.join(400)
            } catch (e: InterruptedException) {
            }
        }
        thread = null
    }

    private fun fail(message: String) {
        if (running) {
            running = false
            onError(message)
        }
    }

    private fun loop(input: AudioDeviceInfo?, output: AudioDeviceInfo?) {
        var track: AudioTrack? = null
        var record: AudioRecord? = null
        try {
            val outMin = AudioTrack.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val inMin = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (outMin <= 0 || inMin <= 0) {
                fail("This phone cannot open the audio stream")
                return
            }

            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(outMin, CHUNK * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            track = t
            if (output != null) t.setPreferredDevice(output)

            val r = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(inMin, CHUNK * 4)
            )
            record = r
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                fail("Microphone is busy or unavailable")
                return
            }
            if (input != null) r.setPreferredDevice(input)

            t.play()

            val buf = ShortArray(CHUNK)
            val silence = ShortArray(CHUNK)
            var wasTalking = false

            while (running) {
                val now = talking

                if (now && !wasTalking) {
                    // Drop the silence that is already queued so speech starts right away.
                    t.pause()
                    t.flush()
                    t.play()
                    r.startRecording()
                    if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        fail("Microphone is busy or unavailable")
                        return
                    }
                } else if (!now && wasTalking) {
                    try {
                        r.stop()
                    } catch (e: IllegalStateException) {
                    }
                    if (running) onLevel(0f)
                }
                wasTalking = now

                if (now) {
                    val n = r.read(buf, 0, buf.size)
                    if (n <= 0) {
                        fail("Microphone stopped responding")
                        return
                    }

                    var sum = 0.0
                    val g = gain
                    for (i in 0 until n) {
                        val s = buf[i].toInt()
                        sum += abs(s).toDouble() * abs(s).toDouble()
                        buf[i] = (s * g).toInt().coerceIn(-32768, 32767).toShort()
                    }
                    val rms = sqrt(sum / n).toFloat() / 32768f
                    if (running) onLevel((rms * 8f).coerceAtMost(1f))

                    t.write(buf, 0, n)
                } else {
                    t.write(silence, 0, silence.size)
                }
            }
        } catch (e: SecurityException) {
            fail("Microphone permission was withdrawn")
        } catch (e: Exception) {
            fail("Audio error: ${e.message ?: "unknown"}")
        } finally {
            try {
                record?.stop()
            } catch (e: Exception) {
            }
            record?.release()
            try {
                track?.stop()
            } catch (e: Exception) {
            }
            track?.release()
        }
    }

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val CHUNK = 1024 // shorts, about 23 ms
    }
}
