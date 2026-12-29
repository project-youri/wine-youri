cmake_minimum_required(VERSION 3.22.1)

project(Winlator)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")

add_subdirectory(patchelf)
add_subdirectory(adrenotools)

# The host of Winedroid: the Rust part (winehost/rust) and the compositors, still C, in one libwinehost.so
find_program(CARGO_EXECUTABLE cargo REQUIRED)
set(WINEHOST_RUST_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winehost/rust)
set(WINEHOST_RUST_LIB ${CMAKE_CURRENT_BINARY_DIR}/winehost-rust/aarch64-linux-android/release/libwinehost.a)
file(GLOB WINEHOST_RUST_SOURCES CONFIGURE_DEPENDS ${WINEHOST_RUST_DIR}/src/*.rs)
add_custom_command(
    OUTPUT ${WINEHOST_RUST_LIB}
    COMMAND ${CARGO_EXECUTABLE} build --locked --release --target aarch64-linux-android
            --target-dir ${CMAKE_CURRENT_BINARY_DIR}/winehost-rust
    DEPENDS ${WINEHOST_RUST_SOURCES} ${WINEHOST_RUST_DIR}/Cargo.toml
    WORKING_DIRECTORY ${WINEHOST_RUST_DIR}
    VERBATIM
)
add_custom_target(winehost_rust_build DEPENDS ${WINEHOST_RUST_LIB})

add_library(winehost SHARED winehost/compositor.c winehost/sc_compositor.c winehost/vkprobe.c)
add_dependencies(winehost winehost_rust_build)
# the whole archive: Java is the only caller of its functions
target_link_libraries(winehost -Wl,--whole-archive ${WINEHOST_RUST_LIB} -Wl,--no-whole-archive log android EGL GLESv2)
target_link_options(winehost PRIVATE -Wl,--gc-sections)

add_library(gpuusage SHARED gpuusage/kgsl_busy.c)

# Shaders for Winlator Labs' offscreen rotating 3D cube benchmark.
# Generated only at build time; no impact on normal VulkanRendererContext.
add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_vert.h
    COMMAND glslangValidator -V --vn labs_cube_vert_code -x
            -o ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_vert.h
            ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.vert
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.vert
)
add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_frag.h
    COMMAND glslangValidator -V --vn labs_cube_frag_code -x
            -o ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_frag.h
            ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.frag
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.frag
)
add_custom_target(labs_cube_shaders DEPENDS
    ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_vert.h
    ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_frag.h
)

# Add Winlator shared library
add_library(winlator SHARED
        winlator/process_helper.c
        winlator/vulkan.c
)

add_dependencies(winlator labs_cube_shaders)
target_include_directories(winlator PRIVATE ${CMAKE_CURRENT_BINARY_DIR})
target_compile_options(winlator PRIVATE -Wall -Wextra)
target_compile_features(winlator PRIVATE cxx_std_17)
target_include_directories(winlator PRIVATE winlator/renderer winlator/renderer/effectcomposer winlator/include)

target_link_libraries(winlator
        log
        m
        android
        jnigraphics
        EGL
        GLESv2
        GLESv3
        adrenotools
        vulkan
)

# Add Fake Input library for controller emulation (loaded via LD_PRELOAD)
add_library(fakeinput SHARED
        winlator/fakeinput.cpp
)

target_compile_options(fakeinput PRIVATE -Wall -Wextra -fvisibility=hidden)

target_link_libraries(fakeinput
        log
        dl
)

# Keep the Pypetto DisplayX/EGL target above untouched.  The optional Vulkan
# renderer is a separate JNI library so selecting it cannot change the native
# presentation path used by DisplayX or EGL.
set(VULKAN_RENDERER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/vulkan)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
    COMMAND glslangValidator -V --vn window_vert_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
            ${VULKAN_RENDERER_DIR}/window.vert
    DEPENDS ${VULKAN_RENDERER_DIR}/window.vert
    COMMENT "Compiling window.vert -> window_vert.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
    COMMAND glslangValidator -V --vn window_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
            ${VULKAN_RENDERER_DIR}/window.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window.frag
    COMMENT "Compiling window.frag -> window_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
    COMMAND glslangValidator -V --vn window_sgsr_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
            ${VULKAN_RENDERER_DIR}/window_sgsr.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_sgsr.frag
    COMMENT "Compiling window_sgsr.frag -> window_sgsr_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
    COMMAND glslangValidator -V --vn window_fsr1_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
            ${VULKAN_RENDERER_DIR}/window_fsr1.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_fsr1.frag
    COMMENT "Compiling single-pass FSR -> window_fsr1_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
    COMMAND glslangValidator -V --vn window_lanczos_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
            ${VULKAN_RENDERER_DIR}/window_lanczos.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_lanczos.frag
    COMMENT "Compiling Lanczos 2 -> window_lanczos_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
    COMMAND glslangValidator -V --vn window_stretch_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
            ${VULKAN_RENDERER_DIR}/window_stretch.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_stretch.frag
    COMMENT "Compiling window_stretch.frag -> window_stretch_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
    COMMAND glslangValidator -V --vn window_postfx_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
            ${VULKAN_RENDERER_DIR}/window_postfx.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_postfx.frag
    COMMENT "Compiling window_postfx.frag -> window_postfx_frag.h"
)

set(VULKAN_CONTEXT_SOURCE ${VULKAN_RENDERER_DIR}/VulkanRendererContext.cpp)
set(VULKAN_CONTEXT_LEGACY ${CMAKE_CURRENT_BINARY_DIR}/VulkanRendererContext_legacy.cpp)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${VULKAN_CONTEXT_SOURCE})
file(READ ${VULKAN_CONTEXT_SOURCE} VULKAN_CONTEXT_TEXT)

set(PIPELINE_OPT_INCLUDE_MARKER "#include <dlfcn.h>\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_INCLUDE_MARKER}" PIPELINE_OPT_INCLUDE_POS)
if(PIPELINE_OPT_INCLUDE_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt include marker not found")
endif()
string(REPLACE
    "${PIPELINE_OPT_INCLUDE_MARKER}"
    "#include <dlfcn.h>\n#include \"VulkanRendererPipelineOpt.h\"\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(PIPELINE_OPT_DESTROY_MARKER "    vk_.DeviceWaitIdle(device);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_DESTROY_MARKER}" PIPELINE_OPT_DESTROY_POS)
if(PIPELINE_OPT_DESTROY_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt destroy marker not found")
endif()
string(REPLACE
    "${PIPELINE_OPT_DESTROY_MARKER}"
    "    vk_.DeviceWaitIdle(device);\n    VulkanRendererDestroyOpaquePipeline(this);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(LANCZOS_DESTROY_MARKER "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${LANCZOS_DESTROY_MARKER}" LANCZOS_DESTROY_POS)
if(LANCZOS_DESTROY_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: Lanczos destroy marker not found")
endif()
string(REPLACE
    "${LANCZOS_DESTROY_MARKER}"
    "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n    if (lanczosPipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, lanczosPipeline, nullptr);\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(RECORD_CMD_MARKER "void VulkanRendererContext::recordCmdBuf(VkCommandBuffer cb, uint32_t imgIdx,")
set(RENDER_LOOP_MARKER "\nvoid VulkanRendererContext::renderLoop() {")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${RECORD_CMD_MARKER}" RECORD_CMD_POS)
string(FIND "${VULKAN_CONTEXT_TEXT}" "${RENDER_LOOP_MARKER}" RENDER_LOOP_POS)
if(RECORD_CMD_POS EQUAL -1 OR RENDER_LOOP_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: unable to isolate legacy recordCmdBuf")
endif()
string(REPLACE
    "${RECORD_CMD_MARKER}"
    "#if 0\n${RECORD_CMD_MARKER}"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")
string(REPLACE
    "${RENDER_LOOP_MARKER}"
    "\n#endif\n${RENDER_LOOP_MARKER}"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(FILTER_CREATE_MARKER "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${FILTER_CREATE_MARKER}" FILTER_CREATE_POS)
if(FILTER_CREATE_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: filter creation marker not found")
endif()
string(REPLACE
    "${FILTER_CREATE_MARKER}"
    "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n    if (mode == 4 && lanczosPipeline == VK_NULL_HANDLE) createLanczosPipeline();\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

string(REPLACE
    "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR1\":\"LINEAR\"; };"
    "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR\":m==4?\"LANCZOS2\":m==5?\"COLOR_BOOST\":\"LINEAR\"; };"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")
string(REPLACE
    "filterMode, filterMode==3?\"FSR1\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
    "filterMode, filterMode==5?\"COLOR_BOOST\":filterMode==4?\"LANCZOS2\":filterMode==3?\"FSR\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

file(WRITE ${VULKAN_CONTEXT_LEGACY} "${VULKAN_CONTEXT_TEXT}")

include_directories(
        ${CMAKE_CURRENT_BINARY_DIR}
        ${VULKAN_RENDERER_DIR}
)

add_subdirectory(wfg)
add_subdirectory(lsfg-import)

add_library(vulkan_renderer SHARED
        winlator/renderer/vulkan/vulkan_jni.cpp
        winlator/renderer/vulkan/fx_bridge.cpp
        ${VULKAN_CONTEXT_LEGACY}
        winlator/renderer/vulkan/VulkanRendererFilters.cpp
        winlator/renderer/vulkan/VulkanRendererWfg.cpp
        winlator/renderer/vulkan/VulkanRendererPipelineOpt.cpp
        winlator/renderer/vulkan/vk_dispatch.c

        winlator/renderer/vulkan/lsfg/lsfg_dll.c
        winlator/renderer/vulkan/lsfg/lsfg_common.cpp
        winlator/renderer/vulkan/lsfg/lsfg_shaders.cpp
        winlator/renderer/vulkan/lsfg/lsfg_mipmaps.cpp
        winlator/renderer/vulkan/lsfg/lsfg_generate.cpp
        winlator/renderer/vulkan/lsfg/lsfg_alpha.cpp
        winlator/renderer/vulkan/lsfg/lsfg_beta.cpp
        winlator/renderer/vulkan/lsfg/lsfg_gamma.cpp
        winlator/renderer/vulkan/lsfg/lsfg_delta.cpp
        winlator/renderer/vulkan/lsfg/lsfg_chain.cpp
        winlator/renderer/vulkan/lsfg/lsfg_pacer.cpp
        winlator/renderer/vulkan/lsfg/vkr_lsfg.cpp
        winlator/renderer/vulkan/lsfg/lsfg_jni.c

        winlator/renderer/vulkan/view_transformation.cpp
        winlator/renderer/vulkan/xform.cpp

        ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
)

set_target_properties(vulkan_renderer PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF
)

target_compile_options(vulkan_renderer PRIVATE
        -Wall -Wextra -fvisibility=hidden
)

target_compile_definitions(vulkan_renderer PRIVATE LSFG_DXBC_TRANSLATION=1)

target_link_libraries(vulkan_renderer
        mediandk
        lsfg_dxbc
        wfg
        log
        android
        vulkan
        adrenotools
        dl
        atomic
)




add_subdirectory(ludashi-steam-client)
add_dependencies(winlator ludashisteam_rust_build)
# Package the optional backend through a separate native target. The emulator core
# must not load Steam as a DT_NEEDED dependency when the feature is disabled.
add_library(steam_optional SHARED steam_optional.c)
target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(steam_optional ludashisteam)
add_dependencies(steam_optional ludashisteam_rust_build)

# The screens written in Rust (../rust/youri-ui), packaged the same way: libyouriui.so is loaded only by
# the native activity that shows them.
set(YOURIUI_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../rust/youri-ui)
file(GLOB_RECURSE YOURIUI_SOURCES CONFIGURE_DEPENDS ${YOURIUI_DIR}/src/*.rs ${YOURIUI_DIR}/ui/*.slint)
set(YOURIUI_OUT ${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libyouriui.so)
# Skia's prebuilt library needs the C++ library of NDK 30 (std::__hash_memory): this crate is linked with
# it, and -z defs makes a missing symbol fail the build instead of the screen on the device.
set(YOURIUI_NDK ${ANDROID_NDK}/../30.0.16248370)
if(NOT EXISTS ${YOURIUI_NDK})
    message(FATAL_ERROR "The Rust screens need NDK 30.0.16248370 next to ${ANDROID_NDK}")
endif()
set(YOURIUI_BIN ${YOURIUI_NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin)
set(YOURIUI_CLANG ${YOURIUI_BIN}/aarch64-linux-android28-clang)
add_custom_command(
    OUTPUT ${YOURIUI_OUT}
    COMMAND ${CMAKE_COMMAND} -E env
            ANDROID_NDK_HOME=${YOURIUI_NDK}
            CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=${YOURIUI_CLANG}
            CC_aarch64_linux_android=${YOURIUI_CLANG}
            CXX_aarch64_linux_android=${YOURIUI_CLANG}++
            AR_aarch64_linux_android=${YOURIUI_BIN}/llvm-ar
            ${CARGO_EXECUTABLE} rustc --locked --release --target aarch64-linux-android
            --target-dir ${CMAKE_CURRENT_BINARY_DIR}/youriui-rust --lib -- -Clink-arg=-Wl,-soname,libyouriui.so -Clink-arg=-Wl,-z,defs
    COMMAND ${CMAKE_COMMAND} -E copy_if_different
            ${CMAKE_CURRENT_BINARY_DIR}/youriui-rust/aarch64-linux-android/release/libyouriui.so ${YOURIUI_OUT}
    DEPENDS ${YOURIUI_SOURCES} ${YOURIUI_DIR}/Cargo.toml ${YOURIUI_DIR}/Cargo.lock ${YOURIUI_DIR}/build.rs
    WORKING_DIRECTORY ${YOURIUI_DIR}
    VERBATIM
)
add_custom_target(youriui_rust_build DEPENDS ${YOURIUI_OUT})
add_library(youriui SHARED IMPORTED GLOBAL)
set_target_properties(youriui PROPERTIES IMPORTED_LOCATION ${YOURIUI_OUT} IMPORTED_SONAME libyouriui.so)
add_dependencies(youriui youriui_rust_build)
add_library(youriui_optional SHARED steam_optional.c)
target_link_options(youriui_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(youriui_optional youriui)
add_dependencies(youriui_optional youriui_rust_build)
