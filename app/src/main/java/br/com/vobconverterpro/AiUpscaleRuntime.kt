package br.com.vobconverterpro

import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
    @Volatile private var backend = "não inicializado"
    @Volatile private var errorText = "IMDN_RTC ainda não carregado."
    @Volatile private var lastInferenceMs = 0L

    // Allocate once per model session, then clear/reuse for every frame.
    private var inputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer? = null
    private val lock = Any()

    fun initializeModel(path: String): String = synchronized(lock) {
        closeLocked()
        val file = File(path)
        require(AiModelIntegrity.matches(file)) { "Checkpoint IMDN_RTC ausente ou inválido." }
        val mapped = file.inputStream().channel.use {
            it.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.size())
        }

        var gpuError = "delegate indisponível"
        try {
            val delegate = GpuDelegate()
            var candidate: Interpreter? = null
            try {
                val createdInterpreter = Interpreter(mapped, Interpreter.Options().addDelegate(delegate).setNumThreads(4))
                candidate = createdInterpreter
                validate(createdInterpreter)
                val input = allocateTensor(IH * IW * C)
                val output = allocateTensor(OH * OW * C)
                gpu = delegate
                interpreter = createdInterpreter
                inputBuffer = input
                outputBuffer = output
                backend = "GPU delegate"
                errorText = "IMDN_RTC pronto • TensorFlow Lite • GPU • neural 2x."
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

        val cpu = Interpreter(mapped, Interpreter.Options().setNumThreads(4))
        try {
            validate(cpu)
            inputBuffer = allocateTensor(IH * IW * C)
            outputBuffer = allocateTensor(OH * OW * C)
            interpreter = cpu
            backend = "CPU fallback"
            errorText = "IMDN_RTC pronto • TensorFlow Lite • CPU fallback. GPU: $gpuError"
            errorText
        } catch (error: Throwable) {
            runCatching { cpu.close() }
            closeLocked()
            throw error
        }
    }

    private fun allocateTensor(elements: Int): ByteBuffer =
        ByteBuffer.allocateDirect(elements * FLOAT_BYTES).order(ByteOrder.nativeOrder())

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
        "Modelo IMDN_RTC • TensorFlow Lite • backend: $backend • escala neural: 2x • última inferência: ${lastInferenceMs} ms."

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
            val input = inputBuffer ?: error("Buffer de entrada IMDN_RTC não inicializado.")
            val output = outputBuffer ?: error("Buffer de saída IMDN_RTC não inicializado.")
            input.clear()
            output.clear()

            val fit = min(IW.toDouble() / height, IH.toDouble() / width)
            val left = (IW - height * fit) / 2.0
            val top = (IH - width * fit) / 2.0

            for (y in 0 until IH) {
                for (x in 0 until IW) {
                    val rx = (x + 0.5 - left) / fit
                    val ry = (y + 0.5 - top) / fit
                    if (rx >= 0 && rx < height && ry >= 0 && ry < width) {
                        val sx = ry.toInt().coerceIn(0, width - 1)
                        val sy = (height - 1 - rx).toInt().coerceIn(0, height - 1)
                        val pixel = (sy * width + sx) * C
                        input.putFloat((rgb[pixel].toInt() and 255) / 255f)
                        input.putFloat((rgb[pixel + 1].toInt() and 255) / 255f)
                        input.putFloat((rgb[pixel + 2].toInt() and 255) / 255f)
                    } else {
                        input.putFloat(0f)
                        input.putFloat(0f)
                        input.putFloat(0f)
                    }
                }
            }

            input.rewind()
            output.rewind()
            val started = System.nanoTime()
            activeInterpreter.run(input, output)
            lastInferenceMs = (System.nanoTime() - started) / 1_000_000L

            val outputWidth = width * MODEL_INFERENCE_SCALE
            val outputHeight = height * MODEL_INFERENCE_SCALE
            val result = ByteArray(outputWidth * outputHeight * C)
            for (y in 0 until outputHeight) {
                val oy = (y + 0.5) / MODEL_INFERENCE_SCALE
                val mx = ((left + (height - oy) * fit) * 2).toInt().coerceIn(0, OW - 1)
                for (x in 0 until outputWidth) {
                    val ox = (x + 0.5) / MODEL_INFERENCE_SCALE
                    val my = ((top + ox * fit) * 2).toInt().coerceIn(0, OH - 1)
                    val destination = (y * outputWidth + x) * C
                    val source = (my * OW + mx) * C * FLOAT_BYTES
                    for (channel in 0 until C) {
                        result[destination + channel] =
                            (output.getFloat(source + channel * FLOAT_BYTES).coerceIn(0f, 1f) * 255)
                                .roundToInt().toByte()
                    }
                }
            }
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
        inputBuffer = null
        outputBuffer = null
        lastInferenceMs = 0L
        backend = "não inicializado"
    }
}
