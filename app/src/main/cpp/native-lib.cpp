#include <jni.h>

#include <algorithm>
#include <sstream>
#include <string>
#include <vector>
#include <memory>
#include <mutex>
#include <limits>
#include <exception>

#if defined(VOB_REALESRGAN_CORE_COMPILED)
#include "realesrgan.h"
#endif

#if defined(VOB_NCNN_LINKED)
#include <gpu.h>
#endif

namespace {

#if defined(VOB_REALESRGAN_CORE_COMPILED)
std::mutex g_upscaleMutex;
std::unique_ptr<RealESRGAN> g_realesrgan;
bool g_gpuInstanceCreated = false;
int g_upscaleScale = 4;
std::string g_upscaleError = "Modelo Real-ESRGAN ainda não inicializado.";
std::string g_upscaleRecovery;

void releaseUpscaleSession() {
    g_realesrgan.reset();
    if (g_gpuInstanceCreated) {
        ncnn::destroy_gpu_instance();
        g_gpuInstanceCreated = false;
    }
}
#endif

} // namespace

std::string probeVulkan();



extern "C" JNIEXPORT jstring JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeProbeVulkan(JNIEnv* env, jobject /* thiz */) {
    const std::string result = probeVulkan();
    return env->NewStringUTF(result.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeProbeNcnn(JNIEnv* env, jobject /* thiz */) {
#if defined(VOB_NCNN_LINKED)
    std::ostringstream out;
#if defined(VOB_REALESRGAN_CORE_COMPILED)
    {
        std::lock_guard<std::mutex> lock(g_upscaleMutex);
        if (g_gpuInstanceCreated) {
            out << "NCNN vinculado e instância Vulkan ativa. GPUs reconhecidas: "
                << ncnn::get_gpu_count() << ". A verificação não executa inferência.";
        } else {
            const int initResult = ncnn::create_gpu_instance();
            if (initResult != 0) {
                out << "NCNN vinculado, mas a inicialização Vulkan falhou (código "
                    << initResult << ").";
            } else {
                const int count = ncnn::get_gpu_count();
                ncnn::destroy_gpu_instance();
                out << "NCNN vinculado. GPUs Vulkan reconhecidas: " << count
                    << ". A verificação não carrega modelo nem executa inferência.";
            }
        }
    }
#else
    out << "NCNN vinculado sem núcleo Real-ESRGAN nesta arquitetura.";
#endif
    return env->NewStringUTF(out.str().c_str());
#else
    return env->NewStringUTF(
        "NCNN não está vinculado para esta ABI. O diagnóstico Vulkan não equivale à execução do NCNN.");
#endif
}


#if defined(VOB_REALESRGAN_CORE_COMPILED)
extern "C" JNIEXPORT jstring JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeInit(
    JNIEnv* env, jobject /* thiz */, jstring paramPath, jstring modelPath, jint tileSize, jint requestedScale) {
    std::lock_guard<std::mutex> lock(g_upscaleMutex);
    releaseUpscaleSession();
    g_upscaleRecovery.clear();
    g_upscaleError = "Inicializando sessão Real-ESRGAN.";

    if (requestedScale != 2 && requestedScale != 3 && requestedScale != 4) {
        g_upscaleError = "Fator de escala inválido. Use 2x, 3x ou 4x.";
        return env->NewStringUTF(g_upscaleError.c_str());
    }
    if (!paramPath || !modelPath) {
        g_upscaleError = "Caminhos dos arquivos do modelo não foram informados.";
        return env->NewStringUTF(g_upscaleError.c_str());
    }

    const char* paramChars = env->GetStringUTFChars(paramPath, nullptr);
    const char* modelChars = env->GetStringUTFChars(modelPath, nullptr);
    if (!paramChars || !modelChars) {
        if (paramChars) env->ReleaseStringUTFChars(paramPath, paramChars);
        if (modelChars) env->ReleaseStringUTFChars(modelPath, modelChars);
        g_upscaleError = "Não foi possível ler os caminhos dos arquivos do modelo.";
        return env->NewStringUTF(g_upscaleError.c_str());
    }
    const std::string paramFile(paramChars);
    const std::string modelFile(modelChars);
    env->ReleaseStringUTFChars(paramPath, paramChars);
    env->ReleaseStringUTFChars(modelPath, modelChars);

    const int gpuInitResult = ncnn::create_gpu_instance();
    if (gpuInitResult != 0) {
        g_upscaleError = "NCNN não conseguiu inicializar o driver Vulkan (código " +
            std::to_string(gpuInitResult) + ").";
        return env->NewStringUTF(g_upscaleError.c_str());
    }
    g_gpuInstanceCreated = true;

    const int gpuCount = ncnn::get_gpu_count();
    if (gpuCount <= 0) {
        g_upscaleError = "NCNN não encontrou uma GPU Vulkan compatível neste aparelho.";
        releaseUpscaleSession();
        return env->NewStringUTF(g_upscaleError.c_str());
    }

    try {
        g_realesrgan = std::make_unique<RealESRGAN>(0, false);
    } catch (const std::exception& error) {
        g_upscaleError = std::string("Memória insuficiente ao criar o motor Real-ESRGAN: ") + error.what();
        releaseUpscaleSession();
        return env->NewStringUTF(g_upscaleError.c_str());
    } catch (...) {
        g_upscaleError = "Falha inesperada ao criar o motor Real-ESRGAN.";
        releaseUpscaleSession();
        return env->NewStringUTF(g_upscaleError.c_str());
    }
    g_realesrgan->scale = requestedScale;
    g_upscaleScale = requestedScale;
    g_realesrgan->tilesize = std::max(32, std::min(static_cast<int>(tileSize), 512));
    g_realesrgan->prepadding = 10;

    const int loadResult = g_realesrgan->load(paramFile, modelFile);
    if (loadResult != 0) {
        g_upscaleError = "Falha ao carregar o modelo Real-ESRGAN (código " +
            std::to_string(loadResult) + "). Verifique os arquivos .param e .bin.";
        releaseUpscaleSession();
        return env->NewStringUTF(g_upscaleError.c_str());
    }

    const ncnn::GpuInfo& selectedGpu = ncnn::get_gpu_info(0);
    std::ostringstream gpuReport;
    gpuReport << "Real-ESRGAN carregado com sucesso."
              << " GPU NCNN 0: " << selectedGpu.device_name()
              << "; Vulkan compute: ativo"
              << "; FP16 packed: " << (selectedGpu.support_fp16_packed() ? "sim" : "não")
              << "; FP16 storage: " << (selectedGpu.support_fp16_storage() ? "sim" : "não")
              << "; FP16 arithmetic: "
              << (selectedGpu.support_fp16_storage() && selectedGpu.support_fp16_arithmetic() ? "ativo" : "não suportado")
              << "; INT8 storage: " << (selectedGpu.support_int8_storage() ? "sim" : "não")
              << "; INT8 arithmetic: desativado para preservar qualidade"
              << "; saída " << g_upscaleScale << "x"
              << "; tile inicial " << g_realesrgan->tilesize << " px"
              << ".";
    g_upscaleError.clear();
    return env->NewStringUTF(gpuReport.str().c_str());
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeUpscaleRgb(
    JNIEnv* env, jobject /* thiz */, jbyteArray inputRgb, jint width, jint height) {
    std::lock_guard<std::mutex> lock(g_upscaleMutex);
    if (!g_realesrgan) {
        g_upscaleError = "Inicialize um modelo Real-ESRGAN antes de processar frames.";
        return nullptr;
    }
    if (!inputRgb || width <= 0 || height <= 0 || width > 8192 || height > 8192) {
        g_upscaleError = "Frame RGB inválido ou fora do limite de 8192 × 8192.";
        return nullptr;
    }

    const jlong expectedInput = static_cast<jlong>(width) * height * 3;
    const jlong outputWidth = static_cast<jlong>(width) * g_upscaleScale;
    const jlong outputHeight = static_cast<jlong>(height) * g_upscaleScale;
    const jlong expectedOutput = outputWidth * outputHeight * 3;
    if (expectedInput != env->GetArrayLength(inputRgb) ||
        expectedInput > 64LL * 1024 * 1024 ||
        expectedOutput <= 0 || expectedOutput > 512LL * 1024 * 1024 ||
        expectedOutput > std::numeric_limits<jsize>::max()) {
        g_upscaleError = "Tamanho do buffer RGB inválido ou saída excede o limite do Android.";
        return nullptr;
    }

    std::vector<unsigned char> pixels;
    try {
        pixels.resize(static_cast<size_t>(expectedInput));
    } catch (const std::exception& error) {
        g_upscaleError = std::string("Memória insuficiente para copiar o frame: ") + error.what();
        return nullptr;
    } catch (...) {
        g_upscaleError = "Falha inesperada ao reservar memória para o frame.";
        return nullptr;
    }
    env->GetByteArrayRegion(inputRgb, 0, static_cast<jsize>(expectedInput),
                            reinterpret_cast<jbyte*>(pixels.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        g_upscaleError = "Não foi possível copiar o frame RGB para o módulo nativo.";
        return nullptr;
    }

    ncnn::Mat input(width, height, pixels.data(), static_cast<size_t>(3), 3);
    ncnn::Mat output(static_cast<int>(outputWidth), static_cast<int>(outputHeight),
                     static_cast<size_t>(3), 3);
    if (input.empty() || output.empty()) {
        g_upscaleError = "Memória insuficiente para preparar o frame de upscale.";
        return nullptr;
    }

    int processResult = -1;
    int initialTileSize = g_realesrgan->tilesize;
    int successfulTileSize = initialTileSize;
    std::string retryDetails;
    try {
        // A Vulkan allocation can fail on a large tile even when the source
        // frame itself fits the Android heap. Retry with smaller tiles before
        // failing the whole video; every process() call reclaims its NCNN
        // blob/staging allocators before returning.
        for (int attempt = 0; attempt < 3; ++attempt) {
            processResult = g_realesrgan->process(input, output);
            if (processResult == 0 && !output.empty()) {
                successfulTileSize = g_realesrgan->tilesize;
                break;
            }
            if (attempt == 2 || g_realesrgan->tilesize <= 32) break;
            const int nextTile = std::max(32, g_realesrgan->tilesize / 2);
            retryDetails += " tile " + std::to_string(g_realesrgan->tilesize) +
                " falhou (código " + std::to_string(processResult) +
                "); tentando " + std::to_string(nextTile) + "px.";
            g_realesrgan->tilesize = nextTile;
        }
    } catch (const std::exception& error) {
        g_upscaleError = std::string("Exceção durante a inferência Real-ESRGAN: ") + error.what();
        return nullptr;
    } catch (...) {
        g_upscaleError = "Falha inesperada durante a inferência Real-ESRGAN.";
        return nullptr;
    }
    if (processResult != 0 || output.empty()) {
        g_upscaleError = "A inferência Real-ESRGAN falhou (código " +
            std::to_string(processResult) + "). Tentativas com tiles menores:" + retryDetails;
        return nullptr;
    }
    if (successfulTileSize != initialTileSize && g_upscaleRecovery.empty()) {
        g_upscaleRecovery = "GPU_RECOVERY: inferência recuperada automaticamente; tile reduzido de " +
            std::to_string(initialTileSize) + "px para " +
            std::to_string(successfulTileSize) + "px." + retryDetails;
    }
    if (output.w != static_cast<int>(outputWidth) ||
        output.h != static_cast<int>(outputHeight) ||
        output.elempack != 3 || output.elemsize != static_cast<size_t>(3)) {
        g_upscaleError = "A inferência retornou formato inesperado: " +
            std::to_string(output.w) + "x" + std::to_string(output.h) +
            ", pack " + std::to_string(output.elempack) +
            ", elemento " + std::to_string(output.elemsize) +
            ". Esperado RGB24 " + std::to_string(outputWidth) + "x" +
            std::to_string(outputHeight) + ".";
        return nullptr;
    }

    jbyteArray result = env->NewByteArray(static_cast<jsize>(expectedOutput));
    if (!result) {
        g_upscaleError = "Memória insuficiente para devolver o frame ampliado ao Android.";
        return nullptr;
    }
    env->SetByteArrayRegion(result, 0, static_cast<jsize>(expectedOutput),
                            reinterpret_cast<const jbyte*>(output.data));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        g_upscaleError = "Falha ao copiar o frame ampliado para o Android.";
        return nullptr;
    }

    g_upscaleError.clear();
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeLastError(
    JNIEnv* env, jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_upscaleMutex);
    std::string status = g_upscaleError;
    if (!g_upscaleRecovery.empty()) {
        if (!status.empty()) status += "\n";
        status += g_upscaleRecovery;
    }
    return env->NewStringUTF(status.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeShutdown(
    JNIEnv* /* env */, jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_upscaleMutex);
    releaseUpscaleSession();
    g_upscaleError = "Sessão Real-ESRGAN encerrada.";
    g_upscaleRecovery.clear();
}
#endif
