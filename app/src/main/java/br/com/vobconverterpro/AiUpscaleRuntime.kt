package br.com.vobconverterpro

import org.tensorflow.lite.DataType
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * IMDN_RTC runtime with reusable direct tensor buffers.
 * Reusing buffers avoids allocating ~20 MB for every processed frame.
 */
object AiUpscaleRuntime {
    const val MODEL_INFERENCE_SCALE = 2
    private const val IW = 480
    private const val IH = 720
    private const val OW = 960
    private const val OH = 1440
    private const val C = 3
    private const val FLOAT_BYTES = 4

    @Volatile private var interpreter: Interpreter? = null
    @Volatile private var gpu: GpuDelegate? = null
    @Volatile private var qnnDelegate: Delegate? = null
    @Volatile private var backend = "não inicializado"
    @Volatile private var errorText = "IMDN_RTC ainda não carregado."
    @Volatile private var lastInferenceMs = 0L
    @Volatile private var lastPreparationMs = 0L
    @Volatile private var lastOutputMs = 0L
    @Volatile private var lastTotalMs = 0L
    @Volatile private var lastTensorStats = "estatísticas ainda não disponíveis"

    // Direct FloatBuffers are allocated once and reused for every frame.
    private var inputBuffer: FloatBuffer? = null
    private var outputBuffer: FloatBuffer? = null
    private var inputValues: FloatArray? = null
    private var outputValues: FloatArray? = null
    private val lock = Any()

    fun initializeModel(path: String, profile: String = "BALANCED", backendPreference: String = "GPU", skelLibraryDir: String = ""): String = synchronized(lock) {
        closeLocked()
        val file = File(path)
        require(AiModelIntegrity.matches(file)) { "Checkpoint IMDN_RTC ausente ou inválido." }
        val mapped = file.inputStream().channel.use {
            it.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.size())
        }

        var qnnError = ""
        if (backendPreference == "QNN") {
            try {
                val dollar = "$"
                val delegateClass = Class.forName("com.qualcomm.qti.QnnDelegate")
                val optionsClass = Class.forName("com.qualcomm.qti.QnnDelegate" + dollar + "Options")
                val backendClass = Class.forName("com.qualcomm.qti.QnnDelegate" + dollar + "Options" + dollar + "BackendType")
                val options = optionsClass.getDeclaredConstructor().newInstance()
                val htp = backendClass.enumConstants.firstOrNull { (it as Enum<*>).name == "HTP_BACKEND" } ?: error("Backend HTP indisponível.")
                optionsClass.getMethod("setBackendType", backendClass).invoke(options, htp)
                optionsClass.getMethod("setSkelLibraryDir", String::class.java).invoke(options, skelLibraryDir)
                val delegate = delegateClass.getConstructor(optionsClass).newInstance(options) as Delegate
                try {
                    val candidate = Interpreter(mapped, Interpreter.Options().addDelegate(delegate).setNumThreads(if (profile == "QUALITY") 4 else 2))
                    validate(candidate)
                    qnnDelegate = delegate
                    interpreter = candidate
                    inputBuffer = allocateTensor(IH * IW * C)
                    outputBuffer = allocateTensor(OH * OW * C)
                    inputValues = FloatArray(IH * IW * C)
                    outputValues = FloatArray(OH * OW * C)
                    backend = "Qualcomm QNN - Hexagon HTP"
                    errorText = "IMDN_RTC pronto - NPU Qualcomm QNN/HTP - neural 2x."
                    return@synchronized errorText
                } catch (failure: Throwable) {
                    runCatching { delegate.close() }
                    throw failure
                }
            } catch (failure: Throwable) {
                backend = "QNN indisponível; tentando GPU Adreno"
                qnnError = "Falha ao iniciar NPU Qualcomm: " + (failure.cause?.localizedMessage ?: failure.localizedMessage ?: failure.javaClass.simpleName)
                errorText = "$qnnError. Tentando GPU Adreno automaticamente."
            }
        }

        var gpuError = "delegate indisponível"
        try {
            val delegateOptions = GpuDelegate.Options().setPrecisionLossAllowed(profile == "TURBO")
            val delegate = GpuDelegate(delegateOptions)
            var candidate: Interpreter? = null
            try {
                val createdInterpreter = Interpreter(mapped, Interpreter.Options().addDelegate(delegate).setNumThreads(if (profile == "QUALITY") 4 else 2))
                candidate = createdInterpreter
                validate(createdInterpreter)
                val input = allocateTensor(IH * IW * C)
                val output = allocateTensor(OH * OW * C)
                gpu = delegate
                interpreter = createdInterpreter
                inputBuffer = input
                outputBuffer = output
                inputValues = FloatArray(IH * IW * C)
                outputValues = FloatArray(OH * OW * C)
                backend = if (qnnError.isNotBlank()) "GPU Adreno (fallback após falha QNN)" else "GPU Adreno"
                errorText = "IMDN_RTC pronto • TensorFlow Lite • $backend • neural 2x." + if (qnnError.isNotBlank()) "\n$qnnError" else ""
                return@synchronized errorText
            } catch (error: Throwable) {
                // If tensor validation/allocation fails after Interpreter creation,
                // release it before falling back to CPU so GPU resources don't leak.
                runCatching { candidate?.close() }
                runCatching { delegate.close() }
                gpuError = error.localizedMessage ?: error.javaClass.simpleName
            }
        } catch (error: Throwable) {
            gpuError = error.localizedMessage ?: error.javaClass.simpleName
        }

        val cpu = Interpreter(mapped, Interpreter.Options().setNumThreads(if (profile == "BALANCED") 2 else 4))
        try {
            validate(cpu)
            inputBuffer = allocateTensor(IH * IW * C)
            outputBuffer = allocateTensor(OH * OW * C)
            inputValues = FloatArray(IH * IW * C)
            outputValues = FloatArray(OH * OW * C)
            interpreter = cpu
            backend = "CPU fallback"
            errorText = "IMDN_RTC pronto • TensorFlow Lite • CPU fallback. " + (if (qnnError.isNotBlank()) "$qnnError. " else "") + "GPU: $gpuError"
            errorText
        } catch (error: Throwable) {
            runCatching { cpu.close() }
            closeLocked()
            throw error
        }
    }

    private fun allocateTensor(elements: Int): FloatBuffer =
        ByteBuffer.allocateDirect(elements * FLOAT_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

    private fun validate(candidate: Interpreter) {
        require(candidate.getInputTensor(0).shape().contentEquals(intArrayOf(1, IH, IW, C))) {
            "Entrada IMDN_RTC inesperada."
        }
        require(candidate.getOutputTensor(0).shape().contentEquals(intArrayOf(1, OH, OW, C))) {
            "Saída IMDN_RTC inesperada."
        }
        require(
            candidate.getInputTensor(0).dataType() == DataType.FLOAT32 &&
                candidate.getOutputTensor(0).dataType() == DataType.FLOAT32
        ) { "Checkpoint IMDN_RTC não está em float32." }
    }

    fun probeVulkan(): String = synchronized(lock) {
        if (gpu != null) {
            "GPU TensorFlow Lite ativa para IMDN_RTC."
        } else {
            try {
                val delegate = GpuDelegate()
                delegate.close()
                "Delegate GPU disponível; carregue o modelo para validar inferência."
            } catch (error: Throwable) {
                "GPU indisponível: ${error.localizedMessage ?: error.javaClass.simpleName}. CPU poderá ser usada."
            }
        }
    }

    fun probeRuntime() =
        "Modelo IMDN_RTC • TensorFlow Lite • backend ativo: $backend • precisão do modelo: FP32 • escala neural: 2x • último quadro: total ${lastTotalMs} ms (preparo ${lastPreparationMs} ms, IA ${lastInferenceMs} ms, saída ${lastOutputMs} ms).\\n$lastTensorStats"

    private fun channelStats(values: FloatArray): String {
        val minimum = FloatArray(3) { Float.POSITIVE_INFINITY }
        val maximum = FloatArray(3) { Float.NEGATIVE_INFINITY }
        val sums = DoubleArray(3)
        var index = 0
        while (index + 2 < values.size) {
            for (channel in 0..2) {
                val value = values[index + channel]
                if (value < minimum[channel]) minimum[channel] = value
                if (value > maximum[channel]) maximum[channel] = value
                sums[channel] += value.toDouble()
            }
            index += 3
        }
        val count = (values.size / 3).coerceAtLeast(1)
        return (0..2).joinToString(" / ") { channel ->
            val mean = sums[channel] / count
            String.format(java.util.Locale.US, "%s min=%.4f max=%.4f média=%.4f",
                "RGB"[channel].toString(), minimum[channel], maximum[channel], mean)
        }
    }

    fun backendName() = backend
    fun currentScale() = MODEL_INFERENCE_SCALE
    fun lastUpscaleError() = errorText

    fun upscaleRgbFrame(rgb: ByteArray, width: Int, height: Int): ByteArray? = synchronized(lock) {
        val activeInterpreter = interpreter ?: run {
            errorText = "Carregue IMDN_RTC antes de processar."
            return@synchronized null
        }
        if (width <= 0 || height <= 0 || rgb.size.toLong() != width.toLong() * height * C) {
            errorText = "Quadro RGB inválido."
            return@synchronized null
        }

        try {
            val totalStarted = System.nanoTime()
            val input = inputBuffer ?: error("Buffer de entrada IMDN_RTC não inicializado.")
            val output = outputBuffer ?: error("Buffer de saída IMDN_RTC não inicializado.")
            val inputArray = inputValues ?: error("Array de entrada IMDN_RTC não inicializado.")
            val outputArray = outputValues ?: error("Array de saída IMDN_RTC não inicializado.")
            input.clear()
            output.clear()

            val fit = min(IW.toDouble() / height, IH.toDouble() / width)
            val left = (IW - height * fit) / 2.0
            val top = (IH - width * fit) / 2.0

            // Precompute coordinate transforms once per frame instead of doing
            // divisions and bounds checks for every individual RGB channel.
            // Use pixel-center coordinates in both directions to avoid half-pixel drift.
            val sourceXByTensorY = IntArray(IH) { y ->
                (((y + 0.5 - top) / fit) - 0.5).roundToInt()
            }
            val sourceYByTensorX = IntArray(IW) { x ->
                (height - 0.5 - (x + 0.5 - left) / fit).roundToInt()
            }
            val sourceXValidByTensorY = BooleanArray(IH) { y ->
                val coordinate = ((y + 0.5 - top) / fit) - 0.5
                coordinate >= 0.0 && coordinate <= width - 1.0
            }
            val sourceYValidByTensorX = BooleanArray(IW) { x ->
                val coordinate = height - 0.5 - (x + 0.5 - left) / fit
                coordinate >= 0.0 && coordinate <= height - 1.0
            }
            val preparationStarted = System.nanoTime()
            var inputIndex = 0
            for (y in 0 until IH) {
                val sx = sourceXByTensorY[y]
                val rowValid = sourceXValidByTensorY[y]
                for (x in 0 until IW) {
                    val sy = sourceYByTensorX[x]
                    if (rowValid && sourceYValidByTensorX[x]) {
                        val pixel = (sy * width + sx) * C
                        inputArray[inputIndex++] = (rgb[pixel].toInt() and 255) / 255f
                        inputArray[inputIndex++] = (rgb[pixel + 1].toInt() and 255) / 255f
                        inputArray[inputIndex++] = (rgb[pixel + 2].toInt() and 255) / 255f
                    } else {
                        inputArray[inputIndex++] = 0f
                        inputArray[inputIndex++] = 0f
                        inputArray[inputIndex++] = 0f
                    }
                }
            }
            input.put(inputArray)
            input.rewind()
            output.rewind()
            lastPreparationMs = (System.nanoTime() - preparationStarted) / 1_000_000L

            val inferenceStarted = System.nanoTime()
            activeInterpreter.run(input, output)
            lastInferenceMs = (System.nanoTime() - inferenceStarted) / 1_000_000L

            val outputWidth = width * MODEL_INFERENCE_SCALE
            val outputHeight = height * MODEL_INFERENCE_SCALE
            val result = ByteArray(outputWidth * outputHeight * C)
            val modelXByOutputY = IntArray(outputHeight) { y ->
                val oy = (y + 0.5) / MODEL_INFERENCE_SCALE
                ((left + (height - 0.5 - oy) * fit) * 2).roundToInt().coerceIn(0, OW - 1)
            }
            val modelYByOutputX = IntArray(outputWidth) { x ->
                val ox = (x + 0.5) / MODEL_INFERENCE_SCALE
                ((top + ox * fit) * 2).toInt().coerceIn(0, OH - 1)
            }
            val outputStarted = System.nanoTime()
            // FloatBuffer.get(index) performs an absolute buffer access for every
            // channel (millions of JNI/ bounds-checked calls per frame). Copy the
            // tensor to a primitive array once, then do plain array reads in the
            // pixel remap loop. This stage was dominating frame time on Adreno.
            output.rewind()
            output.get(outputArray)
            lastTensorStats = "entrada RGB normalizada: " + channelStats(inputArray) +
                "; saída do modelo: " + channelStats(outputArray)
            for (y in 0 until outputHeight) {
                val modelRow = modelXByOutputY[y]
                val destinationRow = y * outputWidth * C
                for (x in 0 until outputWidth) {
                    val source = (modelYByOutputX[x] * OW + modelRow) * C
                    val destination = destinationRow + x * C
                    result[destination] = (outputArray[source].coerceIn(0f, 1f) * 255).roundToInt().toByte()
                    result[destination + 1] = (outputArray[source + 1].coerceIn(0f, 1f) * 255).roundToInt().toByte()
                    result[destination + 2] = (outputArray[source + 2].coerceIn(0f, 1f) * 255).roundToInt().toByte()
                }
            }
            lastOutputMs = (System.nanoTime() - outputStarted) / 1_000_000L
            lastTotalMs = (System.nanoTime() - totalStarted) / 1_000_000L
            errorText = "IMDN_RTC inferência 2x concluída • $backend • $lastInferenceMs ms."
            result
        } catch (error: OutOfMemoryError) {
            errorText = "Memória insuficiente durante IMDN_RTC."
            throw error
        } catch (error: Throwable) {
            errorText = "Falha IMDN_RTC: ${error.localizedMessage ?: error.javaClass.simpleName}"
            null
        }
    }

    fun shutdownUpscale() = synchronized(lock) { closeLocked() }

    private fun closeLocked() {
        runCatching { interpreter?.close() }
        interpreter = null
        runCatching { gpu?.close() }
        gpu = null
        runCatching { qnnDelegate?.close() }
        qnnDelegate = null
        inputBuffer = null
        outputBuffer = null
        inputValues = null
        outputValues = null
        lastInferenceMs = 0L
        lastPreparationMs = 0L
        lastOutputMs = 0L
        lastTotalMs = 0L
        lastTensorStats = "estatísticas ainda não disponíveis"
        backend = "não inicializado"
    }
}
