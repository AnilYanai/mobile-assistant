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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Silent, 100% offline, hands-free speech-to-text using raw [AudioRecord] + energy VAD +
 * on-device `sherpa-onnx` Whisper (`tiny.en` INT8 in `assets/whisper/`).
 *
 * Unlike Android's `SpeechRecognizer`, this never plays system start/stop beeps and never
 * hits Google network services.
 */
class OfflineWhisperStt(
    private val context: Context,
) {
    private var recognizer: OfflineRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var loopJob: Job? = null

    @Volatile private var running = false
    @Volatile private var paused = false

    fun init() {
        if (recognizer != null) return
        val whisperConfig = OfflineWhisperModelConfig(
            encoder = "whisper/tiny.en-encoder.int8.onnx",
            decoder = "whisper/tiny.en-decoder.int8.onnx",
            language = "en",
            task = "transcribe",
        )
        val modelConfig = OfflineModelConfig(
            whisper = whisperConfig,
            tokens = "whisper/tiny.en-tokens.txt",
            numThreads = 4,
            modelType = "whisper",
        )
        val config = OfflineRecognizerConfig(modelConfig = modelConfig)
        recognizer = OfflineRecognizer(context.assets, config)
        Log.i(TAG, "Offline Whisper tiny.en initialized")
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
                Log.e(TAG, "Whisper init failed", e)
                running = false
                onError("Offline Whisper init failed: ${e.message ?: "unknown"}")
                return@launch
            }

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(FRAME_SAMPLES * 8)

            val record = createAudioRecord(minBuf)
            if (record == null) {
                running = false
                onError("Microphone unavailable for offline speech.")
                return@launch
            }
            audioRecord = record
            record.startRecording()
            Log.i(TAG, "Silent AudioRecord + Whisper VAD started")

            val pcmFrame = ShortArray(FRAME_SAMPLES)
            val preRoll = ArrayDeque<FloatArray>(PRE_ROLL_FRAMES)
            val speechSamples = ArrayList<Float>(SAMPLE_RATE * 4)

            var inSpeech = false
            var loudFrames = 0
            var silentFrames = 0
            var noiseFloor = 0.002f
            var frameCount = 0

            try {
                while (isActive && running) {
                    val read = record.read(pcmFrame, 0, FRAME_SAMPLES)
                    if (read <= 0) continue

                    if (paused) {
                        inSpeech = false
                        loudFrames = 0
                        silentFrames = 0
                        speechSamples.clear()
                        preRoll.clear()
                        continue
                    }

                    val floatFrame = FloatArray(read)
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = pcmFrame[i] / 32768.0f
                        floatFrame[i] = s
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    frameCount++
                    if (frameCount % 150 == 0) {
                        Log.d(TAG, "Mic alive: rms=$rms floor=$noiseFloor inSpeech=$inSpeech")
                    }

                    val threshold = (noiseFloor * 2.6f).coerceIn(MIN_RMS_THRESHOLD, MAX_RMS_THRESHOLD)

                    if (!inSpeech) {
                        noiseFloor = noiseFloor * 0.96f + rms * 0.04f
                        if (preRoll.size >= PRE_ROLL_FRAMES) preRoll.removeFirst()
                        preRoll.addLast(floatFrame)

                        if (rms >= threshold) {
                            loudFrames++
                            if (loudFrames >= TRIGGER_FRAMES) {
                                inSpeech = true
                                silentFrames = 0
                                speechSamples.clear()
                                preRoll.forEach { frame -> for (v in frame) speechSamples.add(v) }
                                preRoll.clear()
                                Log.i(TAG, "Speech started (rms=$rms, thresh=$threshold)")
                            }
                        } else {
                            loudFrames = 0
                        }
                    } else {
                        for (v in floatFrame) speechSamples.add(v)
                        if (rms < threshold * 0.85f) {
                            silentFrames++
                        } else {
                            silentFrames = 0
                        }

                        val tooLong = speechSamples.size >= MAX_UTTERANCE_SAMPLES
                        val endBySilence = silentFrames >= SILENCE_END_FRAMES
                        if (endBySilence || tooLong) {
                            inSpeech = false
                            loudFrames = 0
                            silentFrames = 0
                            if (speechSamples.size >= MIN_UTTERANCE_SAMPLES) {
                                val audio = speechSamples.toFloatArray()
                                speechSamples.clear()
                                Log.i(TAG, "Decoding ${audio.size / 16000f}s of speech…")
                                val text = decode(audio)
                                Log.i(TAG, "Whisper decoded: '$text'")
                                if (text.isNotEmpty()) {
                                    onTranscript(text)
                                }
                            } else {
                                speechSamples.clear()
                            }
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
    }

    fun stop() {
        running = false
        paused = false
        loopJob?.cancel()
        loopJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        val rec = recognizer
        recognizer = null
        if (rec != null) {
            Thread { runCatching { rec.release() } }.start()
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
        private const val FRAME_SAMPLES = 320 // 20 ms
        private const val PRE_ROLL_FRAMES = 15 // 300 ms
        private const val TRIGGER_FRAMES = 3 // 60 ms
        private const val SILENCE_END_FRAMES = 35 // 700 ms
        private const val MIN_UTTERANCE_SAMPLES = SAMPLE_RATE * 4 / 10 // 400 ms
        private const val MAX_UTTERANCE_SAMPLES = SAMPLE_RATE * 10 // 10 s
        private const val MIN_RMS_THRESHOLD = 0.008f
        private const val MAX_RMS_THRESHOLD = 0.035f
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
