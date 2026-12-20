package br.com.vobconverterpro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/**
 * CPGA-Net low-light enhancement runtime.
 *
 * This is an image-level model. Video orchestration must call enhanceFrame() for
 * decoded frames and keep the returned frames in presentation order.
 */
object AiLightingRuntime {
    const val MODEL_FILE = "cpga_fp16.tflite"
    const val MODEL_URL = "https://huggingface.co/litert-community/CPGA-Net-LowLight-LiteRT/resolve/8a38f9f/cpga_fp16.tflite"
    const val MODEL_SHA256 = "8b125569618cbc342b3c0a095f712dfc899ac739e896208baf13cb1769c4c319"
    private const val INPUT_SIZE = 256
    private val busy = AtomicBoolean(false)

    @Volatile private var interpreter: Interpreter? = null
    @Volatile private var gpuDelegate: GpuDelegate? = null
    @Volatile private var backend = "não inicializado"
    @Volatile private var status = "Modelo de iluminação ainda não instalado."

    fun modelFile(context: Context): File = File(context.filesDir, "ai_models/$MODEL_FILE")

    fun installModel(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val target = modelFile(context)
        if (target.isFile && sha256(target) == MODEL_SHA256) {
            status = "CPGA-Net verificado • SHA-256 válido."
            return target
        }
        target.parentFile?.let { check(it.exists() || it.mkdirs()) { "Não foi possível criar a pasta do modelo de iluminação." } }
        val temporary = File(target.parentFile, "$MODEL_FILE.download")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "DVDConversorPro/0.1")
            }
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Download do modelo CPGA-Net falhou (HTTP ${connection.responseCode})."
            }
            val expected = connection.contentLengthLong
            var received = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        onProgress(received, expected)
                    }
                    output.fd.sync()
                }
            }
            check(received in 1L..(2L * 1024L * 1024L)) {
                "Tamanho inesperado do modelo CPGA-Net: $received bytes."
            }
            val actualHash = sha256(temporary)
            check(actualHash == MODEL_SHA256) {
                "Integridade do CPGA-Net inválida. SHA-256 recebido: $actualHash. O arquivo foi descartado."
            }
            if (target.exists()) target.delete()
            check(temporary.renameTo(target)) { "Não foi possível finalizar a instalação do CPGA-Net." }
            status = "CPGA-Net instalado e SHA-256 verificado."
            return target
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    @Synchronized
    fun initialize(modelPath: String): String {
        if (interpreter != null) return status
        val model = File(modelPath)
        require(model.isFile && model.length() > 0L) { "Modelo CPGA-Net não encontrado." }
        val mapped = FileInputStream(model).channel.use { channel ->
            channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, channel.size())
        }
        var candidate: Interpreter? = null
        var delegate: GpuDelegate? = null
        var gpuError = ""
        try {
            delegate = GpuDelegate(GpuDelegate.Options().setPrecisionLossAllowed(true))
            candidate = Interpreter(mapped, Interpreter.Options().addDelegate(delegate).setNumThreads(2))
            validate(candidate)
            gpuDelegate = delegate
            interpreter = candidate
            backend = "GPU Adreno / TensorFlow Lite GPU Delegate"
            status = "CPGA-Net pronto • $backend."
            return status
        } catch (error: Exception) {
            gpuError = error.localizedMessage ?: error.javaClass.simpleName
            runCatching { candidate?.close() }
            runCatching { delegate?.close() }
            candidate = null
            delegate = null
        }

        try {
            // The published fp16 graph is not accepted by XNNPACK on all devices.
            // Reference CPU kernels are retained as a compatibility fallback only.
            candidate = Interpreter(mapped, Interpreter.Options().setNumThreads(2).setUseXNNPACK(false))
            validate(candidate)
            interpreter = candidate
            backend = "CPU compatibilidade (sem XNNPACK)"
            status = "CPGA-Net pronto • $backend. GPU indisponível: $gpuError"
            return status
        } catch (error: Exception) {
            runCatching { candidate?.close() }
            status = "Falha ao inicializar CPGA-Net. GPU: $gpuError • CPU: ${error.localizedMessage ?: error.javaClass.simpleName}"
            throw IllegalStateException(status, error)
        }
    }

    private fun validate(candidate: Interpreter) {
        val input = candidate.getInputTensor(0)
        val output = candidate.getOutputTensor(0)
        require(input.dataType() == org.tensorflow.lite.DataType.FLOAT32 &&
            input.shape().contentEquals(intArrayOf(1, 3, INPUT_SIZE, INPUT_SIZE))) {
            "Entrada CPGA-Net incompatível: ${input.dataType()} ${input.shape().contentToString()}."
        }
        require(output.dataType() == org.tensorflow.lite.DataType.FLOAT32 &&
            output.shape().contentEquals(intArrayOf(1, 3, INPUT_SIZE, INPUT_SIZE))) {
            "Saída CPGA-Net incompatível: ${output.dataType()} ${output.shape().contentToString()}."
        }
    }

    /**
     * Enhances a single RGB frame. Bright frames are passed through untouched;
     * highlights are progressively protected and the neural result is blended
     * with the original to avoid uncontrolled exposure changes.
     */
    fun enhanceFrame(source: Bitmap, strength: Float = 0.68f): Bitmap {
        val active = interpreter ?: error("CPGA-Net não inicializado.")
        check(busy.compareAndSet(false, true)) { "CPGA-Net já está processando outro quadro." }
        try {
            val inputBitmap = Bitmap.createScaledBitmap(source, INPUT_SIZE, INPUT_SIZE, true)
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            inputBitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            val input = Array(1) { Array(3) { Array(INPUT_SIZE) { FloatArray(INPUT_SIZE) } } }
            var luminanceSum = 0.0
            for (y in 0 until INPUT_SIZE) for (x in 0 until INPUT_SIZE) {
                val color = pixels[y * INPUT_SIZE + x]
                val r = Color.red(color) / 255f
                val g = Color.green(color) / 255f
                val b = Color.blue(color) / 255f
                input[0][0][y][x] = r
                input[0][1][y][x] = g
                input[0][2][y][x] = b
                luminanceSum += 0.2126 * r + 0.7152 * g + 0.0722 * b
            }
            val averageLuma = luminanceSum / (INPUT_SIZE * INPUT_SIZE)
            if (averageLuma >= 0.48) {
                if (inputBitmap !== source) inputBitmap.recycle()
                return source
            }
            val output = Array(1) { Array(3) { Array(INPUT_SIZE) { FloatArray(INPUT_SIZE) } } }
            active.run(input, output)
            val enhancedPixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            val mix = strength.coerceIn(0f, 1f)
            for (y in 0 until INPUT_SIZE) for (x in 0 until INPUT_SIZE) {
                val index = y * INPUT_SIZE + x
                val original = pixels[index]
                val r = output[0][0][y][x].coerceIn(0f, 1f)
                val g = output[0][1][y][x].coerceIn(0f, 1f)
                val b = output[0][2][y][x].coerceIn(0f, 1f)
                val originalLuma = 0.2126f * Color.red(original) / 255f +
                    0.7152f * Color.green(original) / 255f +
                    0.0722f * Color.blue(original) / 255f
                val highlightProtection = smoothStep(0.58f, 0.88f, originalLuma)
                val amount = mix * (1f - highlightProtection)
                val outR = (Color.red(original) / 255f * (1f - amount) + r * amount).coerceIn(0f, 1f)
                val outG = (Color.green(original) / 255f * (1f - amount) + g * amount).coerceIn(0f, 1f)
                val outB = (Color.blue(original) / 255f * (1f - amount) + b * amount).coerceIn(0f, 1f)
                enhancedPixels[index] = Color.rgb((outR * 255f).toInt(), (outG * 255f).toInt(), (outB * 255f).toInt())
            }
            val small = Bitmap.createBitmap(enhancedPixels, INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
            val result = Bitmap.createScaledBitmap(small, source.width, source.height, true)
            small.recycle()
            if (inputBitmap !== source) inputBitmap.recycle()
            return result
        } finally {
            busy.set(false)
        }
    }

    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun diagnostics(): String = "Modelo: CPGA-Net • Backend: $backend • Status: $status • Entrada: RGB 256×256 NCHW • Proteção de realces: ativa."

    @Synchronized
    fun close() {
        runCatching { interpreter?.close() }
        runCatching { gpuDelegate?.close() }
        interpreter = null
        gpuDelegate = null
        backend = "não inicializado"
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
