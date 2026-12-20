/* Reports what a Vulkan library offers, to find out why DXVK does not start: the instance extensions, and which
 * of the features Direct3D 10 needs the first GPU has. Written to stderr (Wine's log). */
#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>

#define P(...) do { fprintf(stderr, __VA_ARGS__); fputc(10, stderr); } while (0)

static void feature(const char *name, VkBool32 v) { P("vkprobe:   %-28s %s", name, v ? "yes" : "NO"); }

static void probe(const char *lib)
{
    P("vkprobe: ===== %s =====", lib);
    void *h = dlopen(lib, RTLD_NOW | RTLD_LOCAL);
    if (!h) { P("vkprobe: dlopen failed: %s", dlerror()); return; }
    PFN_vkGetInstanceProcAddr gipa = (PFN_vkGetInstanceProcAddr)dlsym(h, "vkGetInstanceProcAddr");
    if (!gipa) { P("vkprobe: no vkGetInstanceProcAddr"); return; }

    PFN_vkEnumerateInstanceExtensionProperties eiep =
        (PFN_vkEnumerateInstanceExtensionProperties)gipa(NULL, "vkEnumerateInstanceExtensionProperties");
    PFN_vkCreateInstance ci = (PFN_vkCreateInstance)gipa(NULL, "vkCreateInstance");
    if (!eiep || !ci) { P("vkprobe: missing global entry points"); return; }

    uint32_t n = 0;
    eiep(NULL, &n, NULL);
    VkExtensionProperties *ex = calloc(n ? n : 1, sizeof *ex);
    eiep(NULL, &n, ex);
    int surface = 0;
    P("vkprobe: %u instance extensions:", n);
    for (uint32_t i = 0; i < n; i++) {
        P("vkprobe:   %s", ex[i].extensionName);
        if (!strcmp(ex[i].extensionName, "VK_KHR_surface")) surface = 1;
    }
    free(ex);
    P("vkprobe: VK_KHR_surface %s", surface ? "present" : "MISSING");

    VkApplicationInfo app = { .sType = VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion = VK_MAKE_VERSION(1, 1, 0) };
    VkInstanceCreateInfo info = { .sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app };
    VkInstance inst = NULL;
    VkResult r = ci(&info, NULL, &inst);
    if (r != VK_SUCCESS || !inst) { P("vkprobe: vkCreateInstance failed: %d", (int)r); return; }

    PFN_vkEnumeratePhysicalDevices epd = (PFN_vkEnumeratePhysicalDevices)gipa(inst, "vkEnumeratePhysicalDevices");
    PFN_vkGetPhysicalDeviceProperties gpp = (PFN_vkGetPhysicalDeviceProperties)gipa(inst, "vkGetPhysicalDeviceProperties");
    PFN_vkGetPhysicalDeviceFeatures gpf = (PFN_vkGetPhysicalDeviceFeatures)gipa(inst, "vkGetPhysicalDeviceFeatures");
    PFN_vkEnumerateDeviceExtensionProperties edep =
        (PFN_vkEnumerateDeviceExtensionProperties)gipa(inst, "vkEnumerateDeviceExtensionProperties");
    uint32_t count = 0;
    if (!epd || epd(inst, &count, NULL) != VK_SUCCESS || count == 0) { P("vkprobe: no physical device"); return; }
    VkPhysicalDevice pd[8];
    if (count > 8) count = 8;
    epd(inst, &count, pd);

    VkPhysicalDeviceProperties pr;
    gpp(pd[0], &pr);
    P("vkprobe: GPU %s, Vulkan %u.%u.%u, driver 0x%x", pr.deviceName, VK_VERSION_MAJOR(pr.apiVersion),
      VK_VERSION_MINOR(pr.apiVersion), VK_VERSION_PATCH(pr.apiVersion), pr.driverVersion);

    VkPhysicalDeviceFeatures f;
    gpf(pd[0], &f);
    P("vkprobe: features Direct3D 10 and 11 ask DXVK for:");
    feature("geometryShader", f.geometryShader);
    feature("textureCompressionBC", f.textureCompressionBC);
    feature("multiViewport", f.multiViewport);
    feature("shaderClipDistance", f.shaderClipDistance);
    feature("shaderCullDistance", f.shaderCullDistance);
    feature("depthClamp", f.depthClamp);
    feature("depthBiasClamp", f.depthBiasClamp);
    feature("fillModeNonSolid", f.fillModeNonSolid);
    feature("sampleRateShading", f.sampleRateShading);
    feature("independentBlend", f.independentBlend);
    feature("fullDrawIndexUint32", f.fullDrawIndexUint32);
    feature("shaderImageGatherExtended", f.shaderImageGatherExtended);
    feature("occlusionQueryPrecise", f.occlusionQueryPrecise);
    feature("dualSrcBlend", f.dualSrcBlend);
    feature("imageCubeArray", f.imageCubeArray);
    feature("drawIndirectFirstInstance", f.drawIndirectFirstInstance);
    feature("fragmentStoresAndAtomics", f.fragmentStoresAndAtomics);
    feature("multiDrawIndirect", f.multiDrawIndirect);
    feature("tessellationShader", f.tessellationShader);
    feature("shaderStorageImageWriteWithoutFormat", f.shaderStorageImageWriteWithoutFormat);
    feature("robustBufferAccess", f.robustBufferAccess);

    if (edep) {
        uint32_t dn = 0;
        edep(pd[0], NULL, &dn, NULL);
        VkExtensionProperties *de = calloc(dn ? dn : 1, sizeof *de);
        edep(pd[0], NULL, &dn, de);
        static const char *want[] = { "VK_EXT_transform_feedback", "VK_EXT_depth_clip_enable", "VK_KHR_swapchain",
                                      "VK_EXT_robustness2", "VK_EXT_custom_border_color", "VK_KHR_timeline_semaphore",
                                      "VK_EXT_host_query_reset", "VK_KHR_shader_draw_parameters", NULL };
        for (int w = 0; want[w]; w++) {
            int found = 0;
            for (uint32_t i = 0; i < dn; i++) if (!strcmp(de[i].extensionName, want[w])) found = 1;
            P("vkprobe:   device extension %-32s %s", want[w], found ? "yes" : "NO");
        }
        free(de);
    }
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_vkProbe(JNIEnv *env, jclass cls, jstring lib)
{
    const char *s = (*env)->GetStringUTFChars(env, lib, NULL);
    if (s) { probe(s); (*env)->ReleaseStringUTFChars(env, lib, s); }
    fflush(stderr);
}
