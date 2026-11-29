#include <jni.h>
#include <vulkan/vulkan.h>

#include <dlfcn.h>
#include <algorithm>
#include <sstream>
#include <string>
#include <vector>
#include <memory>
#include <mutex>
#include <limits>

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
std::string g_upscaleError = "Modelo Real-ESRGAN ainda não inicializado.";

void releaseUpscaleSession() {
    g_realesrgan.reset();
    if (g_gpuInstanceCreated) {
        ncnn::destroy_gpu_instance();
        g_gpuInstanceCreated = false;
    }
}
#endif

const char* deviceTypeName(VkPhysicalDeviceType type) {
    switch (type) {
        case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU: return "GPU integrada";
        case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU: return "GPU dedicada";
        case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU: return "GPU virtual";
        case VK_PHYSICAL_DEVICE_TYPE_CPU: return "implementação CPU";
        default: return "tipo desconhecido";
    }
}

std::string probeVulkan() {
    void* vulkan = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!vulkan) {
        return "Este Android não disponibilizou o loader Vulkan. O upscale por IA não poderá ser ativado; a conversão comum permanece disponível.";
    }

    auto getProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
        dlsym(vulkan, "vkGetInstanceProcAddr"));
    if (!getProcAddr) {
        dlclose(vulkan);
        return "Loader Vulkan encontrado, mas vkGetInstanceProcAddr não está disponível.";
    }

    auto createInstance = reinterpret_cast<PFN_vkCreateInstance>(
        getProcAddr(VK_NULL_HANDLE, "vkCreateInstance"));
    if (!createInstance) {
        dlclose(vulkan);
        return "O driver Vulkan não disponibilizou vkCreateInstance.";
    }

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "VOBConverterPro";
    appInfo.applicationVersion = 1;
    appInfo.pEngineName = "AI Upscale capability probe";
    appInfo.engineVersion = 1;
    appInfo.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;

    VkInstance instance = VK_NULL_HANDLE;
    const VkResult createResult = createInstance(&createInfo, nullptr, &instance);
    if (createResult != VK_SUCCESS) {
        dlclose(vulkan);
        std::ostringstream message;
        message << "Vulkan está presente, mas não foi possível inicializar o driver (código "
                << static_cast<int>(createResult) << "). A conversão comum continua disponível.";
        return message.str();
    }

    auto enumerateDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(
        getProcAddr(instance, "vkEnumeratePhysicalDevices"));
    auto getProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
        getProcAddr(instance, "vkGetPhysicalDeviceProperties"));
    auto getFeatures = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures>(
        getProcAddr(instance, "vkGetPhysicalDeviceFeatures"));
    auto getQueueFamilies = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(
        getProcAddr(instance, "vkGetPhysicalDeviceQueueFamilyProperties"));
    auto getMemoryProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceMemoryProperties>(
        getProcAddr(instance, "vkGetPhysicalDeviceMemoryProperties"));
    auto destroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(
        getProcAddr(instance, "vkDestroyInstance"));

    std::ostringstream out;
    if (!enumerateDevices || !getProperties || !getFeatures || !getQueueFamilies ||
        !getMemoryProperties || !destroyInstance) {
        out << "Instância Vulkan criada, mas o driver não disponibilizou todas as consultas de capacidade.";
    } else {
        uint32_t count = 0;
        VkResult result = enumerateDevices(instance, &count, nullptr);
        if (result != VK_SUCCESS || count == 0) {
            out << "Driver Vulkan inicializado, mas nenhuma GPU Vulkan foi enumerada.";
        } else {
            std::vector<VkPhysicalDevice> devices(count);
            result = enumerateDevices(instance, &count, devices.data());
            if (result != VK_SUCCESS) {
                out << "Falha ao enumerar dispositivos Vulkan (código "
                    << static_cast<int>(result) << ").";
            } else {
                bool foundCompute = false;
                for (uint32_t index = 0; index < count; ++index) {
                    VkPhysicalDeviceProperties properties{};
                    VkPhysicalDeviceFeatures features{};
                    VkPhysicalDeviceMemoryProperties memory{};
                    getProperties(devices[index], &properties);
                    getFeatures(devices[index], &features);
                    getMemoryProperties(devices[index], &memory);

                    uint32_t familyCount = 0;
                    getQueueFamilies(devices[index], &familyCount, nullptr);
                    std::vector<VkQueueFamilyProperties> families(familyCount);
                    if (familyCount > 0) {
                        getQueueFamilies(devices[index], &familyCount, families.data());
                    }

                    bool computeQueue = false;
                    bool graphicsQueue = false;
                    for (const auto& family : families) {
                        if (family.queueCount == 0) continue;
                        if ((family.queueFlags & VK_QUEUE_COMPUTE_BIT) != 0) computeQueue = true;
                        if ((family.queueFlags & VK_QUEUE_GRAPHICS_BIT) != 0) graphicsQueue = true;
                    }

                    VkDeviceSize deviceLocalBytes = 0;
                    for (uint32_t heap = 0; heap < memory.memoryHeapCount; ++heap) {
                        if ((memory.memoryHeaps[heap].flags & VK_MEMORY_HEAP_DEVICE_LOCAL_BIT) != 0) {
                            deviceLocalBytes += memory.memoryHeaps[heap].size;
                        }
                    }

                    if (index > 0) out << "\n\n";
                    out << "Dispositivo " << (index + 1) << ": " << properties.deviceName
                        << " (" << deviceTypeName(properties.deviceType) << ")"
                        << "\nAPI Vulkan: " << VK_VERSION_MAJOR(properties.apiVersion) << "."
                        << VK_VERSION_MINOR(properties.apiVersion) << "."
                        << VK_VERSION_PATCH(properties.apiVersion)
                        << "\nFila de computação: " << (computeQueue ? "sim" : "não")
                        << " | fila gráfica: " << (graphicsQueue ? "sim" : "não")
                        << "\nTextura máxima: " << properties.limits.maxImageDimension2D << " px"
                        << " | memória local anunciada: " << (deviceLocalBytes / (1024 * 1024)) << " MB"
                        << "\nLimite compute: " << properties.limits.maxComputeWorkGroupInvocations
                        << " invocações por grupo"
                        << " | memória compartilhada: "
                        << properties.limits.maxComputeSharedMemorySize / 1024 << " KB"
                        << "\nShader int16: " << (features.shaderInt16 ? "sim" : "não")
                        << " | storage image extended formats: "
                        << (features.shaderStorageImageExtendedFormats ? "sim" : "não");

                    if (computeQueue && !foundCompute) foundCompute = true;
                }

                out << "\n\nResultado preliminar: "
                    << (foundCompute
                        ? "há pelo menos uma fila Vulkan de computação."
                        : "nenhuma fila Vulkan de computação foi encontrada.")
                    << " Isso ainda não confirma compatibilidade com NCNN/Real-ESRGAN nem executa upscale por IA.";
            }
        }
    }

    if (destroyInstance) destroyInstance(instance, nullptr);
    dlclose(vulkan);
    return out.str();
}

} // namespace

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
            const int count = ncnn::get_gpu_count();
            out << "NCNN vinculado e instância Vulkan ativa. GPUs reconhecidas: " << count
                << ". A verificação não executa inferência.";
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
    const int count = ncnn::get_gpu_count();
    out << "NCNN Android foi vinculado ao módulo nativo. GPUs reconhecidas pelo NCNN: "
        << count << ". Esta verificação ainda não carrega modelo nem executa inferência.";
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
    JNIEnv* env, jobject /* thiz */, jstring paramPath, jstring modelPath, jint tileSize) {
    std::lock_guard<std::mutex> lock(g_upscaleMutex);
    releaseUpscaleSession();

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

    g_realesrgan = std::make_unique<RealESRGAN>(0, false);
    g_realesrgan->scale = 4;
    g_realesrgan->tilesize = std::max(32, std::min(static_cast<int>(tileSize), 512));
    g_realesrgan->prepadding = 10;

    const int loadResult = g_realesrgan->load(paramFile, modelFile);
    if (loadResult != 0) {
        g_upscaleError = "Falha ao carregar o modelo Real-ESRGAN (código " +
            std::to_string(loadResult) + "). Verifique os arquivos .param e .bin.";
        releaseUpscaleSession();
        return env->NewStringUTF(g_upscaleError.c_str());
    }

    g_upscaleError.clear();
    return env->NewStringUTF(
        ("Real-ESRGAN carregado com sucesso. GPU NCNN 0; saída 4x; tile " +
         std::to_string(g_realesrgan->tilesize) + " px.").c_str());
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
    const jlong outputWidth = static_cast<jlong>(width) * 4;
    const jlong outputHeight = static_cast<jlong>(height) * 4;
    const jlong expectedOutput = outputWidth * outputHeight * 3;
    if (expectedInput != env->GetArrayLength(inputRgb) ||
        expectedInput > 64LL * 1024 * 1024 ||
        expectedOutput <= 0 || expectedOutput > 512LL * 1024 * 1024 ||
        expectedOutput > std::numeric_limits<jsize>::max()) {
        g_upscaleError = "Tamanho do buffer RGB inválido ou saída 4x excede o limite do Android.";
        return nullptr;
    }

    std::vector<unsigned char> pixels(static_cast<size_t>(expectedInput));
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

    const int processResult = g_realesrgan->process(input, output);
    if (processResult != 0 || output.empty()) {
        g_upscaleError = "A inferência Real-ESRGAN falhou (código " +
            std::to_string(processResult) + ").";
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
    return env->NewStringUTF(g_upscaleError.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeShutdown(
    JNIEnv* /* env */, jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_upscaleMutex);
    releaseUpscaleSession();
    g_upscaleError = "Sessão Real-ESRGAN encerrada.";
}
#endif
