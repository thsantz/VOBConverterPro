#include <jni.h>
#include <vulkan/vulkan.h>

#include <dlfcn.h>
#include <sstream>
#include <string>
#include <vector>

extern "C" JNIEXPORT jstring JNICALL
Java_br_com_vobconverterpro_AiUpscaleNative_nativeProbeVulkan(JNIEnv* env, jobject /* thiz */) {
    void* vulkan = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!vulkan) {
        const std::string message =
            "Este Android não disponibilizou o loader Vulkan. O upscale por IA não poderá ser ativado; a conversão comum permanece disponível.";
        return env->NewStringUTF(message.c_str());
    }

    auto getProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
        dlsym(vulkan, "vkGetInstanceProcAddr"));
    if (!getProcAddr) {
        dlclose(vulkan);
        const std::string message = "Loader Vulkan encontrado, mas vkGetInstanceProcAddr não está disponível.";
        return env->NewStringUTF(message.c_str());
    }

    auto createInstance = reinterpret_cast<PFN_vkCreateInstance>(
        getProcAddr(VK_NULL_HANDLE, "vkCreateInstance"));
    if (!createInstance) {
        dlclose(vulkan);
        const std::string message = "O driver Vulkan não disponibilizou vkCreateInstance.";
        return env->NewStringUTF(message.c_str());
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
        std::ostringstream out;
        out << "Vulkan está presente, mas não foi possível inicializar o driver (código "
            << static_cast<int>(createResult)
            << "). A conversão comum continua disponível.";
        return env->NewStringUTF(out.str().c_str());
    }

    auto enumerateDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(
        getProcAddr(instance, "vkEnumeratePhysicalDevices"));
    auto getProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
        getProcAddr(instance, "vkGetPhysicalDeviceProperties"));
    auto destroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(
        getProcAddr(instance, "vkDestroyInstance"));

    std::ostringstream out;
    if (!enumerateDevices || !getProperties || !destroyInstance) {
        out << "Instância Vulkan criada, mas faltam funções para consultar a GPU física.";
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
                VkPhysicalDeviceProperties properties{};
                getProperties(devices[0], &properties);
                out << "Vulkan detectado: " << properties.deviceName
                    << " | API " << VK_VERSION_MAJOR(properties.apiVersion) << "."
                    << VK_VERSION_MINOR(properties.apiVersion) << "."
                    << VK_VERSION_PATCH(properties.apiVersion)
                    << " | limite de textura " << properties.limits.maxImageDimension2D
                    << " px. Esta é apenas uma verificação de compatibilidade; o motor Real-ESRGAN ainda não está integrado.";
            }
        }
    }

    if (destroyInstance) {
        destroyInstance(instance, nullptr);
    }
    dlclose(vulkan);
    return env->NewStringUTF(out.str().c_str());
}
