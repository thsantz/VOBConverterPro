package br.com.vobconverterpro

/**
 * Native Vulkan capability probe used to identify Android devices that may run
 * the future NCNN/Real-ESRGAN backend. This does not perform AI inference.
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

    private external fun nativeProbeVulkan(): String
}
