package br.com.vobconverterpro

/**
 * Native capability probes for the staged NCNN/Real-ESRGAN Android backend.
 * A successful probe is not an AI inference test.
 */
object AiUpscaleNative {
    @Volatile private var activeScale: Int = 4
    private val libraryLoaded: Boolean = runCatching {
        System.loadLibrary("ai_upscale_native")
    }.isSuccess

    fun probeVulkan(): String {
        if (!libraryLoaded) {
            return "Módulo nativo indisponível nesta instalação. A conversão normal continua funcionando."
        }
        return runCatching { nativeProbeVulkan() }
            .getOrElse { "Falha ao consultar Vulkan: ${it.localizedMessage ?: it.javaClass.simpleName}" }
    }

    fun probeNcnn(): String {
        if (!libraryLoaded) {
            return "Módulo nativo indisponível nesta instalação."
        }
        return runCatching { nativeProbeNcnn() }
            .getOrElse { "Falha ao consultar NCNN: ${it.localizedMessage ?: it.javaClass.simpleName}" }
    }

    /**
     * Initializes the native Real-ESRGAN session from NCNN .param/.bin files.
     * The caller must keep the model files available for the duration of the session.
     */
    fun initializeModel(paramPath: String, modelPath: String, tileSize: Int = 128, scale: Int = 4): String {
        if (!libraryLoaded) return "Módulo nativo indisponível nesta instalação."
        if (scale !in 2..4) return "Fator de escala inválido. Use 2x, 3x ou 4x."
        val message = runCatching { nativeInit(paramPath, modelPath, tileSize, scale) }
            .getOrElse { "Falha ao inicializar Real-ESRGAN: ${it.localizedMessage ?: it.javaClass.simpleName}" }
        if (message.contains("carregado com sucesso", ignoreCase = true)) activeScale = scale
        return message
    }

    /**
     * Upscales one packed RGB24 frame using the currently loaded model scale. Returns null on failure.
     * This is a frame-level native API; video frame extraction/reassembly is not connected yet.
     */
    fun upscaleRgbFrame(rgb: ByteArray, width: Int, height: Int): ByteArray? {
        if (!libraryLoaded) return null
        return runCatching { nativeUpscaleRgb(rgb, width, height) }.getOrNull()
    }

    fun currentScale(): Int = activeScale

    fun lastUpscaleError(): String {
        if (!libraryLoaded) return "Módulo nativo indisponível."
        return runCatching { nativeLastError() }.getOrDefault("Erro nativo não disponível.")
    }

    fun shutdownUpscale() {
        if (libraryLoaded) runCatching { nativeShutdown() }
    }

    private external fun nativeProbeVulkan(): String
    private external fun nativeProbeNcnn(): String
    private external fun nativeInit(paramPath: String, modelPath: String, tileSize: Int, scale: Int): String
    private external fun nativeUpscaleRgb(inputRgb: ByteArray, width: Int, height: Int): ByteArray?
    private external fun nativeLastError(): String
    private external fun nativeShutdown()
}
