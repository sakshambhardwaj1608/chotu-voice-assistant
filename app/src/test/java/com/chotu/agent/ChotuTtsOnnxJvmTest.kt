package com.chotu.agent

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.min

class ChotuTtsOnnxJvmTest {

    @Test
    fun testExactChotuTtsEngineOnnxLoop() {
        val modelFile = File("src/main/assets/chotu_tts/chotu_tts_v0_3_int8_all.onnx")
        val voiceFile = File("src/main/assets/chotu_tts/voices/af_heart.bin")
        assertTrue("Model missing", modelFile.exists())
        assertTrue("Voice missing", voiceFile.exists())

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val sess = env.createSession(modelFile.absolutePath, opts)

        val voiceBytes = voiceFile.readBytes()
        val voiceVec = FloatArray(224)
        ByteBuffer.wrap(voiceBytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(voiceVec)

        // "hello" phoneme IDs: BOS=0, h=50, ə=83, l=54, ˈ=156, O=31, EOS=0
        val ids = longArrayOf(0L, 50L, 83L, 54L, 156L, 31L, 0L)

        val states = LinkedHashMap<String, OnnxTensor>()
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

        val voiceTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(voiceVec), longArrayOf(1, 224))
        val outputNames = sess.outputNames.toList()
        var totalSamples = 0
        var pos = 0
        var chunk = 2
        val lookahead = 2

        while (pos < ids.size) {
            val commit = min(chunk, ids.size - pos)
            val end = min(ids.size, pos + commit + lookahead)
            val window = ids.copyOfRange(pos, end)

            val chunkTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(window), longArrayOf(1L, window.size.toLong()))
            val commitTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(commit.toLong())), longArrayOf(1L))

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
            totalSamples += floatBuf.remaining()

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
                if (nextStates.containsKey(k)) oldTensor.close()
            }
            states.putAll(nextStates)
            pos += commit
            chunk += 8
        }

        println("JVM ONNX Test totalSamples=$totalSamples")
        assertTrue("Expected > 1000 audio samples, got $totalSamples", totalSamples > 1000)
        voiceTensor.close()
        states.values.forEach { it.close() }
        sess.close()
    }
}
