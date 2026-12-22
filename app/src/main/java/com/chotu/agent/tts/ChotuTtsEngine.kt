package com.chotu.agent.tts

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * Native Android ONNX Runtime streaming engine for KingNish/Chotu-TTS-v0.3 (0.97 MB INT8 ONNX).
 * Uses USAGE_MEDIA AudioTrack so playback works reliably on Realme/Oppo/OnePlus/Vivo speakers.
 */
class ChotuTtsEngine(private val context: Context) {

    companion object {
        const val SAMPLE_RATE = 24000
        private const val CHUNK_SIZE = 2
        private const val LOOKAHEAD = 2
        private const val CHUNK_GROWTH = 8
        private const val VOICE_DIM = 224
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null
    private var g2p: EnglishG2p? = null
    private val voiceCache = HashMap<String, FloatArray>()
    private val isSpeaking = AtomicBoolean(false)
    private var currentTrack: AudioTrack? = null

    @Synchronized
    fun ensureInitialized() {
        if (session != null && g2p != null) return

        val modelFile = File(context.filesDir, "chotu_tts_v0_3_int8_all.onnx")
        if (!modelFile.exists() || modelFile.length() == 0L) {
            context.assets.open("chotu_tts/chotu_tts_v0_3_int8_all.onnx").use { input ->
                modelFile.outputStream().use { output -> input.copyTo(output) }
            }
        }

        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        session = env.createSession(modelFile.absolutePath, opts)
        g2p = EnglishG2p(context)
    }

    fun stop() {
        isSpeaking.set(false)
        try {
            currentTrack?.pause()
            currentTrack?.flush()
            currentTrack?.release()
        } catch (_: Exception) {
        } finally {
            currentTrack = null
        }
    }

    fun speakBlocking(text: String, voiceName: String = "af_heart") {
        stop()
        ensureInitialized()

        val sess = session ?: throw IllegalStateException("ONNX session not initialized")
        val converter = g2p ?: throw IllegalStateException("G2P not initialized")
        val ids = converter.textToPhonemeIds(text)
        if (ids.size <= 2) throw IllegalArgumentException("No English phonemes for input")

        val voiceVec = loadVoice(voiceName)
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, SAMPLE_RATE))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw IllegalStateException("AudioTrack failed to initialize (state=${track.state})")
        }

        currentTrack = track
        isSpeaking.set(true)
        track.play()

        val states = LinkedHashMap<String, OnnxTensor>()
        try {
            for ((name, nodeInfo) in sess.inputInfo) {
                if (name == "phoneme_chunk" || name == "voice_vec" || name == "commit_len") continue
                val tInfo = nodeInfo.info as TensorInfo
                val shape = LongArray(tInfo.shape.size) { idx ->
                    val d = tInfo.shape[idx]
                    if (d > 0) d else 1L
                }
                val numElements = shape.fold(1L) { acc, v -> acc * v }.toInt()
                val tensor = if (tInfo.type == OnnxJavaType.INT64) {
                    OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(numElements)), shape)
                } else {
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(numElements)), shape)
                }
                states[name] = tensor
            }

            val voiceTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(voiceVec), longArrayOf(1, VOICE_DIM.toLong()))
            val outputNames = sess.outputNames.toList()
            var totalSamplesWritten = 0

            try {
                var pos = 0
                var chunk = CHUNK_SIZE
                while (pos < ids.size && isSpeaking.get()) {
                    val commit = min(chunk, ids.size - pos)
                    val end = min(ids.size, pos + commit + LOOKAHEAD)
                    val window = ids.copyOfRange(pos, end)

                    val chunkTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(window),
                        longArrayOf(1L, window.size.toLong())
                    )
                    val commitTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(longArrayOf(commit.toLong())),
                        longArrayOf(1L)
                    )

                    val inputs = LinkedHashMap<String, OnnxTensor>()
                    inputs["phoneme_chunk"] = chunkTensor
                    inputs["voice_vec"] = voiceTensor
                    inputs["commit_len"] = commitTensor
                    inputs.putAll(states)

                    val result = sess.run(inputs)
                    chunkTensor.close()
                    commitTensor.close()

                    val audioTensor = result[0] as OnnxTensor
                    val floatBuf = audioTensor.floatBuffer
                    val sampleCount = floatBuf.remaining()
                    if (sampleCount > 0 && isSpeaking.get()) {
                        val pcm = ByteArray(sampleCount * 2)
                        for (i in 0 until sampleCount) {
                            val clamped = floatBuf.get().coerceIn(-1.0f, 1.0f)
                            val s = (clamped * 32767.0f).toInt().toShort()
                            pcm[i * 2] = (s.toInt() and 0xFF).toByte()
                            pcm[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
                        }
                        track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                        totalSamplesWritten += sampleCount
                    }

                    val nextStates = LinkedHashMap<String, OnnxTensor>()
                    for (stateKey in states.keys) {
                        val outName = "new_$stateKey"
                        val outIdx = outputNames.indexOf(outName)
                        if (outIdx >= 0) {
                            val outTensor = result[outIdx] as OnnxTensor
                            val tInfo = outTensor.info
                            val cloned = if (tInfo.type == OnnxJavaType.INT64) {
                                val buf = outTensor.longBuffer
                                val arr = LongArray(buf.remaining())
                                buf.get(arr)
                                OnnxTensor.createTensor(env, LongBuffer.wrap(arr), tInfo.shape)
                            } else {
                                val buf = outTensor.floatBuffer
                                val arr = FloatArray(buf.remaining())
                                buf.get(arr)
                                OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), tInfo.shape)
                            }
                            nextStates[stateKey] = cloned
                        }
                    }

                    result.close()
                    for ((k, oldTensor) in states) {
                        if (nextStates.containsKey(k)) {
                            oldTensor.close()
                        }
                    }
                    states.putAll(nextStates)

                    pos += commit
                    chunk += CHUNK_GROWTH
                }

                // Allow final buffered audio to drain cleanly before stopping track
                if (isSpeaking.get() && totalSamplesWritten > 0) {
                    Thread.sleep(250L)
                }
            } finally {
                voiceTensor.close()
            }
        } catch (t: Throwable) {
            Log.e("ChotuTtsEngine", "ONNX synthesis failed", t)
            throw t
        } finally {
            for (t in states.values) {
                try { t.close() } catch (_: Exception) {}
            }
            isSpeaking.set(false)
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {}
            if (currentTrack === track) currentTrack = null
        }
    }

    private fun loadVoice(voiceName: String): FloatArray {
        voiceCache[voiceName]?.let { return it }
        val safeName = if (voiceName == "am_michael") "am_michael" else "af_heart"
        val bytes = context.assets.open("chotu_tts/voices/$safeName.bin").use { it.readBytes() }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val arr = FloatArray(VOICE_DIM)
        buf.get(arr, 0, min(arr.size, buf.remaining()))
        voiceCache[safeName] = arr
        return arr
    }
}
