/* Effects path of the Winedroid screen: Wine presents into an AImageReader, and each of its
 * hardware buffers is handed to the Vulkan renderer as a texture (no copies). The renderer draws
 * it on the real screen with the upscaler, post effects and frame generation. */
#include "VulkanRendererContext.h"
#include <jni.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <media/NdkImageReader.h>
#include <poll.h>
#include <atomic>
#include <unistd.h>
#include <deque>
#include <mutex>
#include <set>

namespace {

constexpr int64_t CONTENT_ID = 1;
constexpr int MAX_IMAGES = 5;   /* two held back for the GPU, the rest for Wine */

struct Bridge {
    VulkanRendererContext* renderer = nullptr;
    AImageReader* reader = nullptr;
    int screenW = 0, screenH = 0;
    std::mutex lock;
    bool stopped = false;
    std::deque<AImage*> held;
    std::set<AHardwareBuffer*> known;
    int imageW = 0, imageH = 0;
    std::atomic<uint64_t> frames{0};
};

void onImage(void* context, AImageReader* reader)
{
    auto* b = static_cast<Bridge*>(context);
    std::lock_guard<std::mutex> guard(b->lock);
    if (b->stopped) return;

    AImage* image = nullptr;
    int fence = -1;
    if (AImageReader_acquireLatestImageAsync(reader, &image, &fence) != AMEDIA_OK || !image) return;
    if (fence >= 0) {
        /* wait until Wine's GPU work on this buffer is done */
        pollfd p{fence, POLLIN, 0};
        poll(&p, 1, 1000);
        close(fence);
    }
    AHardwareBuffer* buffer = nullptr;
    int32_t w = 0, h = 0;
    AImage_getWidth(image, &w);
    AImage_getHeight(image, &h);
    if (AImage_getHardwareBuffer(image, &buffer) != AMEDIA_OK || !buffer) {
        AImage_delete(image);
        return;
    }
    AHardwareBuffer_Desc desc{};
    AHardwareBuffer_describe(buffer, &desc);
    w = static_cast<int32_t>(desc.width);
    h = static_cast<int32_t>(desc.height);

    /* a new swapchain brings new buffers: let the renderer drop the old imports */
    const bool resized = w != b->imageW || h != b->imageH;
    if (resized || (!b->known.count(buffer) && b->known.size() >= 12)) {
        b->renderer->removeWindow(CONTENT_ID);
        b->known.clear();
    }
    b->known.insert(buffer);
    b->imageW = w;
    b->imageH = h;

    b->renderer->setFrameGenerationSourceCount(++b->frames);
    b->renderer->updateWindowContentAHB(CONTENT_ID, buffer, static_cast<short>(w), static_cast<short>(h), 0, 0);
    /* the whole image covers the whole screen, like the direct path */
    b->renderer->setTransform(0.f, 0.f, static_cast<float>(b->screenW) / w, static_cast<float>(b->screenH) / h);
    const int64_t id = CONTENT_ID;
    const int zero = 0;
    b->renderer->setRenderList(&id, &zero, &zero, 1);

    b->held.push_back(image);
    while (b->held.size() > 3) {
        AImage_delete(b->held.front());
        b->held.pop_front();
    }
}

Bridge* bridge(jlong handle) { return reinterpret_cast<Bridge*>(handle); }

}  // namespace

#define FX(ret, name) extern "C" JNIEXPORT ret JNICALL Java_org_projectyouri_winehost_FxRenderer_##name

FX(jlong, create)(JNIEnv* env, jclass, jobject surface, jint width, jint height)
{
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (!window) return 0;
    auto* b = new Bridge();
    b->screenW = width;
    b->screenH = height;
    try {
        b->renderer = new VulkanRendererContext(window, width, height, nullptr, false);
    } catch (...) {
        __android_log_print(ANDROID_LOG_ERROR, "winehost", "effects renderer failed to start");
        ANativeWindow_release(window);
        delete b;
        return 0;
    }
    b->renderer->setCursorVisible(false);
    if (AImageReader_newWithUsage(width, height, AIMAGE_FORMAT_PRIVATE,
                                  AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, MAX_IMAGES, &b->reader) != AMEDIA_OK) {
        delete b->renderer;
        delete b;
        return 0;
    }
    AImageReader_ImageListener listener{b, onImage};
    AImageReader_setImageListener(b->reader, &listener);
    return reinterpret_cast<jlong>(b);
}

FX(jobject, inputSurface)(JNIEnv* env, jclass, jlong handle)
{
    ANativeWindow* window = nullptr;
    if (AImageReader_getWindow(bridge(handle)->reader, &window) != AMEDIA_OK || !window) return nullptr;
    return ANativeWindow_toSurface(env, window);
}

FX(void, destroy)(JNIEnv*, jclass, jlong handle)
{
    Bridge* b = bridge(handle);
    {
        std::lock_guard<std::mutex> guard(b->lock);
        b->stopped = true;
    }
    AImageReader_setImageListener(b->reader, nullptr);
    delete b->renderer;
    for (AImage* image : b->held) AImage_delete(image);
    AImageReader_delete(b->reader);
    delete b;
}

FX(void, detach)(JNIEnv*, jclass, jlong handle) { bridge(handle)->renderer->detachSurface(); }

FX(void, attach)(JNIEnv* env, jclass, jlong handle, jobject surface)
{
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window) bridge(handle)->renderer->reattachSurface(window);
}

FX(void, resize)(JNIEnv*, jclass, jlong handle, jint width, jint height)
{
    bridge(handle)->renderer->onSurfaceResized(width, height);
}

FX(void, effects)(JNIEnv*, jclass, jlong handle, jint filter, jint postFx, jfloat sharpness)
{
    VulkanRendererContext* r = bridge(handle)->renderer;
    r->setFilterMode(filter);
    r->setPostFXMode(postFx);
    r->setSharpness(sharpness);
}

FX(jboolean, frameGeneration)(JNIEnv* env, jclass, jlong handle, jint engine, jboolean enabled, jstring cache,
                              jint multiplier, jint targetRate, jint flowScale, jfloat refreshRate)
{
    VulkanRendererContext* r = bridge(handle)->renderer;
    r->setFrameGenerationEngine(engine);
    const bool on = enabled && r->isFrameGenerationSupported();
    const char* path = cache ? env->GetStringUTFChars(cache, nullptr) : nullptr;
    r->configureFrameGeneration(on, path, multiplier, targetRate, flowScale, refreshRate);
    if (path) env->ReleaseStringUTFChars(cache, path);
    return on && r->isFrameGenerationEnabled();
}

FX(jlong, generatedFrames)(JNIEnv*, jclass, jlong handle)
{
    return static_cast<jlong>(bridge(handle)->renderer->getGeneratedFrameCount());
}

/* frames Wine has presented so far */
FX(jlong, inputFrames)(JNIEnv*, jclass, jlong handle)
{
    return static_cast<jlong>(bridge(handle)->frames.load());
}
