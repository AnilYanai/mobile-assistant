package com.lpecom.gemglasses.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread

/**
 * Plays the assistant's PCM (16-bit / 24 kHz / mono). Uses a tight hardware
 * buffer and a generation-tagged queue so [flush] cuts off playback almost
 * instantaneously when the user starts speaking (barge-in).
 */
@Singleton
class SpeakerSink @Inject constructor() {

    private data class Chunk(val pcm: ByteArray, val gen: Int)

    private var track: AudioTrack? = null
    private val queue = LinkedBlockingQueue<Chunk>(512)
    private val running = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private var writerThread: Thread? = null

    private val minBuffer = AudioTrack.getMinBufferSize(
        AudioSpec.OUTPUT_SAMPLE_RATE,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    )

    fun open() {
        if (track != null) return
        queue.clear()
        // Keep the hardware buffer tight (~125ms) so barge-in flush feels instant.
        val bufferBytes = maxOf(minBuffer, AudioSpec.OUTPUT_SAMPLE_RATE / 4)
        val created = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(AudioSpec.OUTPUT_SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.play() }

        track = created
        running.set(true)
        writerThread = thread(name = "speaker-writer") {
            while (running.get()) {
                val item = try {
                    queue.take()
                } catch (_: InterruptedException) {
                    break
                }
                if (item.pcm.isEmpty() || item.gen != generation.get()) continue
                writeChunkInterruptibly(created, item)
            }
        }
        Log.i(TAG, "speaker opened (buf=$bufferBytes)")
    }

    private fun writeChunkInterruptibly(audioTrack: AudioTrack, item: Chunk) {
        var offset = 0
        while (running.get() && offset < item.pcm.size && item.gen == generation.get()) {
            val len = minOf(WRITE_SLICE_BYTES, item.pcm.size - offset)
            val written = runCatching {
                audioTrack.write(item.pcm, offset, len, AudioTrack.WRITE_BLOCKING)
            }.getOrDefault(-1)
            if (written <= 0) break
            offset += written
        }
    }

    /** Queues a chunk of assistant audio for playback. */
    fun write(pcm: ByteArray) {
        if (!running.get() || pcm.isEmpty()) return
        val item = Chunk(pcm, generation.get())
        if (!queue.offer(item)) {
            queue.poll()
            queue.offer(item)
        }
    }

    /** Barge-in: invalidate queued chunks and flush hardware audio immediately. */
    fun flush() {
        generation.incrementAndGet()
        queue.clear()
        val t = track ?: return
        runCatching {
            t.pause()
            t.flush()
            t.play()
        }
    }

    fun close() {
        running.set(false)
        generation.incrementAndGet()
        writerThread?.interrupt()
        writerThread?.join(300)
        writerThread = null
        queue.clear()
        track?.let {
            runCatching { it.pause(); it.flush(); it.stop() }
            it.release()
        }
        track = null
    }

    private companion object {
        const val TAG = "SpeakerSink"
        const val WRITE_SLICE_BYTES = 1920 // ~40ms slices for fast barge-in abort
    }
}
