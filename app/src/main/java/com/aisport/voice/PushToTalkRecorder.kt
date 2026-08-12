package com.aisport.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.max

/**
 * Push-to-talk microphone capture for the host. Records 16 kHz mono PCM while the button
 * is held, then hands the samples to the [AsrDecoder] (Sherpa) on the recorder thread and
 * delivers recognized text on the main thread.
 *
 * Push-to-talk (rather than always-on VAD) is deliberate: on a noisy bus it only listens
 * while the host holds the button, which is far more robust.
 */
class PushToTalkRecorder(
    private val decoderProvider: () -> AsrDecoder
) {
    companion object {
        private const val TAG = "PushToTalkRecorder"
        const val SAMPLE_RATE = 16000
        private const val TAIL_PADDING_MS = 400
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var thread: Thread? = null
    @Volatile private var recording = false
    @Volatile private var onResult: ((String) -> Unit)? = null

    fun isAvailable(): Boolean = decoderProvider().isReady()

    @SuppressLint("MissingPermission")
    fun start() {
        if (recording) return
        val decoder = decoderProvider()
        if (!decoder.isReady()) {
            Log.i(TAG, "decoder not ready, ignoring start")
            return
        }
        recording = true
        thread = Thread {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = max(minBuf, SAMPLE_RATE) // ~1s buffer
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            } catch (e: SecurityException) {
                Log.e(TAG, "RECORD_AUDIO not granted", e)
                recording = false
                deliver("")
                return@Thread
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord init failed")
                record.release()
                recording = false
                deliver("")
                return@Thread
            }

            val chunks = ArrayList<ShortArray>()
            var total = 0
            val tmp = ShortArray(bufSize)
            record.startRecording()
            while (recording) {
                val n = record.read(tmp, 0, tmp.size)
                if (n > 0) {
                    chunks.add(tmp.copyOf(n))
                    total += n
                }
            }
            record.stop()
            record.release()

            if (total == 0) {
                deliver("")
                return@Thread
            }
            val tailPaddingSamples = SAMPLE_RATE * TAIL_PADDING_MS / 1000
            val samples = FloatArray(total + tailPaddingSamples)
            var idx = 0
            for (c in chunks) {
                for (s in c) {
                    samples[idx++] = s / 32768f
                }
            }
            val speechSeconds = total.toDouble() / SAMPLE_RATE
            Log.i(
                TAG,
                "captured $total samples (${String.format("%.2f", speechSeconds)} s), padding=$tailPaddingSamples"
            )
            val text = try {
                decoder.decode(samples, SAMPLE_RATE)
            } catch (t: Throwable) {
                Log.e(TAG, "decode failed", t)
                ""
            }
            Log.i(TAG, "recognized ${text.length} chars from $total samples")
            deliver(text)
        }.also { it.start() }
    }

    /** Stop recording; [onResult] receives the recognized text on the main thread. */
    fun stop(onResult: (String) -> Unit) {
        this.onResult = onResult
        recording = false
    }

    private fun deliver(text: String) {
        val cb = onResult
        mainHandler.post { cb?.invoke(text) }
    }
}
