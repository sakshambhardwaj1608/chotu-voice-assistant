package com.chotu.agent.stt

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.Model
import java.io.File

/**
 * Unpacks and caches offline Vosk ASR models (Indian English bundled in APK, Hindi optional).
 * Works 100% offline on every Android phone without Google App or OEM speech service.
 */
object VoskModelManager {

    private val mutex = Mutex()
    @Volatile
    private var enModel: Model? = null
    @Volatile
    private var hiModel: Model? = null

    fun isHindiDownloaded(context: Context): Boolean {
        val dir = File(context.filesDir, "vosk_models/hi")
        return File(dir, ".ready").exists()
    }

    suspend fun getModel(context: Context, langTag: String): Model? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val wantHindi = langTag.startsWith("hi", ignoreCase = true) && isHindiDownloaded(context)
            if (wantHindi) {
                hiModel?.let { return@withLock it }
                val hiDir = File(context.filesDir, "vosk_models/hi")
                return@withLock try {
                    Model(hiDir.absolutePath).also { hiModel = it }
                } catch (e: Throwable) {
                    Log.e("VoskModelManager", "Failed to load Hindi Vosk model", e)
                    null
                }
            }

            enModel?.let { return@withLock it }
            val enDir = File(context.filesDir, "vosk_models/en-in")
            val marker = File(enDir, ".ready_v1")
            if (!marker.exists()) {
                enDir.deleteRecursively()
                enDir.mkdirs()
                copyAssetFolder(context, "model-en-in", enDir)
                marker.writeText("ok")
            }
            return@withLock try {
                Model(enDir.absolutePath).also { enModel = it }
            } catch (e: Throwable) {
                Log.e("VoskModelManager", "Failed to load EN-IN Vosk model", e)
                null
            }
        }
    }

    private fun copyAssetFolder(context: Context, assetPath: String, destDir: File) {
        val list = context.assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            // It's a file
            destDir.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                destDir.outputStream().use { out -> input.copyTo(out) }
            }
        } else {
            destDir.mkdirs()
            for (child in list) {
                copyAssetFolder(context, "$assetPath/$child", File(destDir, child))
            }
        }
    }
}
