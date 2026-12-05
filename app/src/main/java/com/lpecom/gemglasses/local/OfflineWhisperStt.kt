package com.lpecom.gemglasses.local

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Silent, 100% offline, hands-free speech-to-text using:
 * raw [AudioRecord] (`VOICE_RECOGNITION`) -> Silero neural VAD (`silero_vad.onnx`) ->
 * on-device `sherpa-onnx` Whisper `base.en` INT8 (`assets/whisper/`).
 *
 * Unlike Android's `SpeechRecognizer`, this never plays system start/stop beeps and never
 * hits Google network services.
 */
class OfflineWhisperStt(
    private val context: Context,
) {
    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private var audioRecord: AudioRecord? = null
    private var loopJob: Job? = null

    @Volatile private var running = false
    @Volatile private var paused = false

    fun init() {
        if (vad == null) {
            val sileroConfig = SileroVadModelConfig(
                model = "whisper/silero_vad.onnx",
                threshold = 0.50f,
                minSilenceDuration = 0.55f,
                minSpeechDuration = 0.25f,
                windowSize = WINDOW_SIZE,
                maxSpeechDuration = 12.0f,
            )
            val vadConfig = VadModelConfig(
                sileroVadModelConfig = sileroConfig,
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
            )
            vad = Vad(context.assets, vadConfig)
        }
        if (recognizer == null) {
            val whisperConfig = OfflineWhisperModelConfig(
                encoder = "whisper/base.en-encoder.int8.onnx",
                decoder = "whisper/base.en-decoder.int8.onnx",
                language = "en",
                task = "transcribe",
            )
            val modelConfig = OfflineModelConfig(
                whisper = whisperConfig,
                tokens = "whisper/base.en-tokens.txt",
                numThreads = 4,
                modelType = "whisper",
            )
            val config = OfflineRecognizerConfig(modelConfig = modelConfig)
            recognizer = OfflineRecognizer(context.assets, config)
        }
        Log.i(TAG, "Silero VAD + Whisper base.en INT8 initialized")
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onTranscript: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (running) return
        running = true
        loopJob = scope.launch(Dispatchers.IO) {
            try {
                init()
            } catch (e: Exception) {
                Log.e(TAG, "Whisper/VAD init failed", e)
                running = false
                onError("Offline Whisper init failed: ${e.message ?: "unknown"}")
                return@launch
            }

            val vadEngine = vad ?: return@launch
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(WINDOW_SIZE * 8)

            val record = createAudioRecord(minBuf)
            if (record == null) {
                running = false
                onError("Microphone unavailable for offline speech.")
                return@launch
            }
            audioRecord = record
            record.startRecording()
            Log.i(TAG, "Silent AudioRecord + Silero VAD started")

            val pcmFrame = ShortArray(WINDOW_SIZE)
            try {
                while (isActive && running) {
                    val read = record.read(pcmFrame, 0, WINDOW_SIZE)
                    if (read <= 0) continue

                    if (paused) {
                        vadEngine.clear()
                        continue
                    }

                    val floatFrame = FloatArray(read)
                    for (i in 0 until read) {
                        floatFrame[i] = pcmFrame[i] / 32768.0f
                    }
                    vadEngine.acceptWaveform(floatFrame)

                    while (!vadEngine.empty() && !paused && running) {
                        val segment = vadEngine.front()
                        vadEngine.pop()
                        val samples = segment.samples
                        if (samples.size < MIN_UTTERANCE_SAMPLES) continue

                        Log.i(TAG, "Silero VAD segment: ${samples.size / 16000f}s -> decoding…")
                        val text = decode(samples)
                        Log.i(TAG, "Whisper base.en decoded: '$text'")
                        if (text.isNotEmpty()) {
                            onTranscript(text)
                        }
                    }
                }
            } finally {
                runCatching { record.stop(); record.release() }
                audioRecord = null
            }
        }
    }

    fun setPaused(pause: Boolean) {
        paused = pause
        if (pause) {
            runCatching { vad?.clear() }
        }
    }

    fun stop() {
        running = false
        paused = false
        loopJob?.cancel()
        loopJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        val rec = recognizer
        val vadRef = vad
        recognizer = null
        vad = null
        if (rec != null || vadRef != null) {
            Thread {
                runCatching { vadRef?.release() }
                runCatching { rec?.release() }
            }.start()
        }
    }

    private fun decode(samples: FloatArray): String {
        val rec = recognizer ?: return ""
        val stream = rec.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            rec.decode(stream)
            val raw = rec.getResult(stream).text.trim()
            cleanWhisperText(raw)
        } catch (e: Exception) {
            Log.e(TAG, "Whisper decode error", e)
            ""
        } finally {
            runCatching { stream.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSize: Int): AudioRecord? {
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val rec = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec
            }
            rec?.release()
        }
        return null
    }

    private fun cleanWhisperText(raw: String): String {
        val stripped = raw
            .replace(Regex("\\[[^\\]]*\\]|\\([^)]*\\)|\\[[^\\]]*$"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (stripped.length < 2) return ""
        val normalized = stripped.lowercase().trimEnd('.', ',', '!', '?')
        if (normalized in SILENCE_HALLUCINATIONS) return ""
        return stripped
    }

    companion object {
        private const val TAG = "OfflineWhisperStt"
        private const val SAMPLE_RATE = 16_000
        private const val WINDOW_SIZE = 512 // 32 ms Silero VAD window at 16 kHz
        private const val MIN_UTTERANCE_SAMPLES = SAMPLE_RATE * 35 / 100 // 350 ms
        private val SILENCE_HALLUCINATIONS = setOf(
            "you",
            "thank you",
            "thank you, thank you",
            "thanks",
            "thanks for watching",
            "bye",
            "bye-bye",
            "okay",
            "hmm",
            "uh",
        )
    }
}
