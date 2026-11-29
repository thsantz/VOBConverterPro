#include <jni.h>
#include <vulkan/vulkan.h>

#include <dlfcn.h>
#include <sstream>
#include <string>
#include <vector>

#if defined(VOB_NCNN_LINKED)
#include <gpu.h>
#endif

namespace {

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
    const int count = ncnn::get_gpu_count();
    std::ostringstream out;
    out << "NCNN Android foi vinculado ao módulo nativo. GPUs reconhecidas pelo NCNN: "
        << count << ". Esta verificação ainda não carrega modelo nem executa inferência.";
    return env->NewStringUTF(out.str().c_str());
#else
    return env->NewStringUTF(
        "NCNN não está vinculado para esta ABI. O diagnóstico Vulkan não equivale à execução do NCNN.");
#endif
}
