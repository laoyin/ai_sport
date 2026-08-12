package com.aisport.voice

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import java.io.File

/**
 * Reflection-based adapter for sherpa-mnn offline ASR.
 *
 * This keeps the app buildable even when the sherpa runtime/API sources are not bundled yet.
 * Once `sherpa-mnn-jni` plus the Kotlin API classes (`com.k2fsa.sherpa.mnn.*`) are present,
 * and `assets/sherpa-asr/` contains a supported offline MNN/ONNX model, voice input auto-enables.
 */
class SherpaAsrDecoder private constructor(
    private val recognizer: Any,
    private val classes: SherpaClasses
) : AsrDecoder {

    override fun isReady(): Boolean = true

    override fun decode(samples: FloatArray, sampleRate: Int): String {
        val stream = classes.createStream(recognizer)
        return try {
            classes.acceptWaveform(stream, samples, sampleRate)
            classes.decode(recognizer, stream)
            val text = classes.resultText(recognizer, stream).trim()
            Log.i(TAG, "decode(): sampleRate=$sampleRate samples=${samples.size} textLen=${text.length}")
            if (text.isEmpty()) {
                Log.i(TAG, "decode(): empty text; ${classes.resultDebug(recognizer, stream)}")
            }
            text
        } finally {
            classes.releaseStream(stream)
        }
    }

    override fun release() {
        runCatching { classes.releaseRecognizer(recognizer) }
    }

    companion object {
        private const val TAG = "SherpaAsrDecoder"
        private const val ASSET_DIR = "sherpa-asr"

        fun createOrFallback(context: Context): AsrDecoder {
            return runCatching { create(context) }
                .onFailure { Log.w(TAG, "Sherpa ASR unavailable", it) }
                .getOrElse { UnavailableDecoder }
        }

        private fun create(context: Context): AsrDecoder {
            Log.i(TAG, "create(): start")
            SherpaNativeBootstrap.ensureLoaded(context)
            val assetManager = context.assets
            val files = assetManager.list(ASSET_DIR).orEmpty().toSet()
            Log.i(TAG, "create(): assets/$ASSET_DIR files=${files.sorted()}")
            require(files.isNotEmpty()) { "assets/$ASSET_DIR is empty" }

            val modelFile = when {
                "model.mnn" in files -> "model.mnn"
                "model.onnx" in files -> "model.onnx"
                "model.int8.onnx" in files -> "model.int8.onnx"
                else -> error("No supported offline model found in assets/$ASSET_DIR")
            }
            require("tokens.txt" in files) { "assets/$ASSET_DIR/tokens.txt missing" }
            Log.i(TAG, "create(): selected model=$modelFile")

            Log.i(TAG, "create(): loading sherpa classes")
            val classes = SherpaClasses.load()
            val modelDir = stageAssetsToFilesDir(context, listOf(modelFile, "tokens.txt"))
            Log.i(TAG, "create(): staged ASR assets into ${modelDir.absolutePath}")
            Log.i(TAG, "create(): building recognizer config")
            val recognizerConfig = buildParaformerConfig(
                classes = classes,
                modelPath = File(modelDir, modelFile).absolutePath,
                tokensPath = File(modelDir, "tokens.txt").absolutePath
            )
            Log.i(TAG, "create(): creating recognizer from files")
            val recognizer = classes.newRecognizer(recognizerConfig)
            Log.i(TAG, "Sherpa ASR ready with ${File(modelDir, modelFile).absolutePath}")
            return SherpaAsrDecoder(recognizer, classes)
        }

        private fun buildParaformerConfig(
            classes: SherpaClasses,
            modelPath: String,
            tokensPath: String
        ): Any {
            val featureConfig = classes.featureConfigClass.getDeclaredConstructor().newInstance().apply {
                classes.setInt(this, "sampleRate", 16000)
                classes.setInt(this, "featureDim", 80)
            }
            val paraformerConfig = classes.paraformerConfigClass.getDeclaredConstructor().newInstance().apply {
                classes.setString(this, "model", modelPath)
            }
            val modelConfig = classes.offlineModelConfigClass.getDeclaredConstructor().newInstance().apply {
                classes.setValue(this, "paraformer", paraformerConfig)
                classes.setString(this, "tokens", tokensPath)
                classes.setString(this, "modelType", "paraformer")
                classes.setInt(this, "numThreads", 2)
                classes.setString(this, "provider", "cpu")
                classes.setBoolean(this, "debug", false)
            }
            return classes.offlineRecognizerConfigClass.getDeclaredConstructor().newInstance().apply {
                classes.setValue(this, "featConfig", featureConfig)
                classes.setValue(this, "modelConfig", modelConfig)
            }
        }

        private fun stageAssetsToFilesDir(context: Context, requiredFiles: List<String>): File {
            val dir = File(context.filesDir, ASSET_DIR)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            for (name in requiredFiles) {
                val dst = File(dir, name)
                if (dst.isFile && dst.length() > 0L) {
                    continue
                }
                Log.i(TAG, "create(): copying asset $ASSET_DIR/$name -> ${dst.absolutePath}")
                context.assets.open("$ASSET_DIR/$name").use { input ->
                    dst.outputStream().use { output -> input.copyTo(output) }
                }
            }
            return dir
        }
    }
}

private object SherpaNativeBootstrap {
    private const val TAG = "SherpaAsrDecoder"
    @Volatile
    private var ready = false

    fun ensureLoaded(context: Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            val nativeDir = context.applicationInfo.nativeLibraryDir.orEmpty()
            Log.i(TAG, "nativeLibDir=$nativeDir")
            logNativeLib(nativeDir, "libMNN.so")
            logNativeLib(nativeDir, "libMNN_Express.so")
            logNativeLib(nativeDir, "libMNNConvertDeps.so")
            logNativeLib(nativeDir, "libsherpa-mnn-jni.so")

            // Load in dependency order so both plain MNN models and fallback ONNX models
            // have their native dependencies available before sherpa JNI bootstraps.
            loadLibrary("MNN")
            loadLibrary("MNN_Express")
            loadLibrary("MNNConvertDeps")
            loadLibrary("sherpa-mnn-jni")
            ready = true
        }
    }

    private fun logNativeLib(nativeDir: String, fileName: String) {
        val file = File(nativeDir, fileName)
        Log.i(
            TAG,
            "native lib check: ${file.absolutePath} exists=${file.exists()} size=${file.length()}"
        )
    }

    private fun loadLibrary(name: String) {
        runCatching {
            Log.i(TAG, "System.loadLibrary($name)")
            System.loadLibrary(name)
        }.getOrElse { throwable ->
            throw IllegalStateException("Failed to load native library: $name", throwable)
        }
    }
}

private class SherpaClasses private constructor(
    val featureConfigClass: Class<*>,
    val paraformerConfigClass: Class<*>,
    val offlineModelConfigClass: Class<*>,
    val offlineRecognizerConfigClass: Class<*>,
    private val offlineRecognizerClass: Class<*>,
    private val offlineStreamClass: Class<*>
) {
    private val recognizerCtor =
        offlineRecognizerClass.getConstructor(AssetManager::class.java, offlineRecognizerConfigClass)
    private val createStreamMethod = offlineRecognizerClass.getMethod("createStream")
    private val decodeMethod = offlineRecognizerClass.getMethod("decode", offlineStreamClass)
    private val getResultMethod = offlineRecognizerClass.getMethod("getResult", offlineStreamClass)
    private val releaseRecognizerMethod = offlineRecognizerClass.getMethod("release")
    private val acceptWaveformMethod = offlineStreamClass.getMethod("acceptWaveform", FloatArray::class.java, Int::class.javaPrimitiveType)
    private val releaseStreamMethod = offlineStreamClass.getMethod("release")
    private val textGetter = getResultMethod.returnType.getMethod("getText")
    private val tokensGetter = runCatching { getResultMethod.returnType.getMethod("getTokens") }.getOrNull()
    private val langGetter = runCatching { getResultMethod.returnType.getMethod("getLang") }.getOrNull()
    private val emotionGetter = runCatching { getResultMethod.returnType.getMethod("getEmotion") }.getOrNull()
    private val eventGetter = runCatching { getResultMethod.returnType.getMethod("getEvent") }.getOrNull()

    fun newRecognizer(assetManager: AssetManager, config: Any): Any =
        recognizerCtor.newInstance(assetManager, config)

    fun newRecognizer(config: Any): Any =
        recognizerCtor.newInstance(null, config)

    fun createStream(recognizer: Any): Any = createStreamMethod.invoke(recognizer)!!

    fun acceptWaveform(stream: Any, samples: FloatArray, sampleRate: Int) {
        acceptWaveformMethod.invoke(stream, samples, sampleRate)
    }

    fun decode(recognizer: Any, stream: Any) {
        decodeMethod.invoke(recognizer, stream)
    }

    fun resultText(recognizer: Any, stream: Any): String {
        val result = getResultMethod.invoke(recognizer, stream)
        return textGetter.invoke(result) as? String ?: ""
    }

    fun resultDebug(recognizer: Any, stream: Any): String {
        val result = getResultMethod.invoke(recognizer, stream)
        val tokenCount = (tokensGetter?.invoke(result) as? Array<*>)?.size ?: -1
        val lang = langGetter?.invoke(result) as? String ?: ""
        val emotion = emotionGetter?.invoke(result) as? String ?: ""
        val event = eventGetter?.invoke(result) as? String ?: ""
        return "tokens=$tokenCount lang=$lang emotion=$emotion event=$event"
    }

    fun releaseRecognizer(recognizer: Any) {
        releaseRecognizerMethod.invoke(recognizer)
    }

    fun releaseStream(stream: Any) {
        releaseStreamMethod.invoke(stream)
    }

    fun setString(target: Any, property: String, value: String) = setValue(target, property, value)
    fun setInt(target: Any, property: String, value: Int) = setValue(target, property, value)
    fun setBoolean(target: Any, property: String, value: Boolean) = setValue(target, property, value)

    fun setValue(target: Any, property: String, value: Any) {
        val field = target.javaClass.getDeclaredField(property)
        field.isAccessible = true
        field.set(target, value)
    }

    companion object {
        fun load(): SherpaClasses {
            Log.i("SherpaAsrDecoder", "SherpaClasses.load(): FeatureConfig")
            val featureConfig = Class.forName("com.k2fsa.sherpa.mnn.FeatureConfig")
            Log.i("SherpaAsrDecoder", "SherpaClasses.load(): OfflineParaformerModelConfig")
            val paraformerConfig = Class.forName("com.k2fsa.sherpa.mnn.OfflineParaformerModelConfig")
            Log.i("SherpaAsrDecoder", "SherpaClasses.load(): OfflineModelConfig")
            val offlineModelConfig = Class.forName("com.k2fsa.sherpa.mnn.OfflineModelConfig")
            Log.i("SherpaAsrDecoder", "SherpaClasses.load(): OfflineRecognizerConfig")
            val recognizerConfig = Class.forName("com.k2fsa.sherpa.mnn.OfflineRecognizerConfig")
            Log.i("SherpaAsrDecoder", "SherpaClasses.load(): OfflineRecognizer")
            val recognizer = Class.forName("com.k2fsa.sherpa.mnn.OfflineRecognizer")
            Log.i("SherpaAsrDecoder", "SherpaClasses.load(): OfflineStream")
            val stream = Class.forName("com.k2fsa.sherpa.mnn.OfflineStream")
            return SherpaClasses(
                featureConfigClass = featureConfig,
                paraformerConfigClass = paraformerConfig,
                offlineModelConfigClass = offlineModelConfig,
                offlineRecognizerConfigClass = recognizerConfig,
                offlineRecognizerClass = recognizer,
                offlineStreamClass = stream
            )
        }
    }
}
