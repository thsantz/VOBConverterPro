package br.com.vobconverterpro

/**
 * Native capability probes for the staged NCNN/Real-ESRGAN Android backend.
 * A successful probe is not an AI inference test.
 */
object AiUpscaleNative {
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

    private external fun nativeProbeVulkan(): String
    private external fun nativeProbeNcnn(): String
}
