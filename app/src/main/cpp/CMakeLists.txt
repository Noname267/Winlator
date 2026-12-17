cmake_minimum_required(VERSION 3.22.1)

project(Winlator)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")
set(GLSLC "${CMAKE_ANDROID_NDK}/shader-tools/linux-x86_64/glslc")

add_subdirectory(OpenXR-SDK)
add_subdirectory(adrenotools)

set(SHADERS color_swap crt hdr vivid anime filmic gameclarity)
set(SHADER_DIR ${CMAKE_SOURCE_DIR}/winlator/renderer/effectcomposer/shaders)

foreach(SHADER ${SHADERS})
    add_custom_command(OUTPUT "${CMAKE_BINARY_DIR}/${SHADER}_spv.h"
        COMMAND ${GLSLC} "${SHADER_DIR}/${SHADER}.comp" -o "${CMAKE_BINARY_DIR}/${SHADER}.spv"
        COMMAND xxd -i -n "${SHADER}_spv" "${CMAKE_BINARY_DIR}/${SHADER}.spv" "${CMAKE_BINARY_DIR}/${SHADER}_spv.h"
        
        DEPENDS "${SHADER_DIR}/${SHADER}.comp"
        VERBATIM)
        
    list(APPEND SHADER_HEADERS ${CMAKE_BINARY_DIR}/${SHADER}_spv.h)
 endforeach()
 
 add_custom_target(generate_shaders DEPENDS ${SHADER_HEADERS})   

# Add Winlator shared library
add_library(winlator SHARED
        xr/engine.c
        xr/framebuffer.c
        xr/input.c
        xr/main.c
        xr/math.c
        xr/renderer.c
        winlator/drawable.c
        winlator/gpu_image.c
        winlator/sysvshared_memory.c
        winlator/xconnector_epoll.c
        winlator/xinput_stream.c
        winlator/xoutput_stream.c
        winlator/arrays.c
        winlator/vulkan.c
        winlator/renderer/egl.cpp
        winlator/renderer/renderer_jni.cpp
        winlator/renderer/shader.cpp
        winlator/renderer/window.cpp
        winlator/renderer/cursor.cpp
        winlator/renderer/xform.cpp
        winlator/renderer/view_transformation.cpp
        winlator/renderer/displayx.cpp
        winlator/renderer/displayx_swapchain.cpp
        winlator/renderer/displayx_present_queue.cpp
        winlator/renderer/displayx_complete_context.cpp
        winlator/renderer/xserver.cpp 
        winlator/renderer/effectcomposer/effect_composer.cpp
        winlator/renderer/effectcomposer/effect_composer_pool.cpp
        winlator/renderer/effectcomposer/effects/color_swap_effect.cpp
        winlator/renderer/effectcomposer/effects/crt_effect.cpp
        winlator/renderer/effectcomposer/effects/hdr_effect.cpp
        winlator/renderer/effectcomposer/effects/vivid_effect.cpp
        winlator/renderer/effectcomposer/effects/anime_effect.cpp
        winlator/renderer/effectcomposer/effects/filmic_effect.cpp
        winlator/renderer/effectcomposer/effects/gameclarity_effect.cpp
)

target_compile_options(winlator PRIVATE -Wall -Wextra)
add_dependencies(winlator generate_shaders)
target_include_directories(winlator PRIVATE winlator/renderer winlator/renderer/effectcomposer winlator/renderer/effectcomposer/effects winlator/include ${CMAKE_BINARY_DIR})

target_link_libraries(winlator
        log
        android
        jnigraphics
        openxr_loader
        aaudio
        EGL
        GLESv2
        GLESv3
        adrenotools
        vulkan
)

set(VULKAN_RENDERER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/vulkan)
set(VULKAN_SHADER_OUT ${CMAKE_CURRENT_BINARY_DIR}/vulkan_shaders)
file(MAKE_DIRECTORY ${VULKAN_SHADER_OUT})

set(VULKAN_SHADERS
    window.vert window.frag window_sgsr.frag window_fsr1.frag
    window_lanczos.frag window_stretch.frag window_postfx.frag)

foreach(VK_SHADER ${VULKAN_SHADERS})
    string(REPLACE "." "_" VK_SHADER_NAME ${VK_SHADER})
    add_custom_command(
        OUTPUT ${VULKAN_SHADER_OUT}/${VK_SHADER_NAME}.inc
        COMMAND ${GLSLC} -mfmt=c ${VULKAN_RENDERER_DIR}/${VK_SHADER}
                -o ${VULKAN_SHADER_OUT}/${VK_SHADER_NAME}.inc
        DEPENDS ${VULKAN_RENDERER_DIR}/${VK_SHADER}
        VERBATIM)
    list(APPEND VULKAN_SHADER_INCS ${VULKAN_SHADER_OUT}/${VK_SHADER_NAME}.inc)
endforeach()

add_custom_target(generate_vulkan_shaders DEPENDS ${VULKAN_SHADER_INCS})

add_library(vulkan_renderer SHARED
        winlator/renderer/vulkan/vulkan_jni.cpp
        winlator/renderer/vulkan/VulkanRendererContext.cpp
        winlator/renderer/vulkan/VulkanRendererFilters.cpp
        winlator/renderer/vulkan/VulkanRendererPipelineOpt.cpp
        winlator/renderer/vulkan/vk_dispatch.c
        winlator/renderer/vulkan/view_transformation.cpp
        winlator/renderer/vulkan/xform.cpp
)

add_dependencies(vulkan_renderer generate_vulkan_shaders)

set_target_properties(vulkan_renderer PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF
)

target_include_directories(vulkan_renderer PRIVATE
        ${VULKAN_RENDERER_DIR}
        ${VULKAN_SHADER_OUT}
)

target_compile_options(vulkan_renderer PRIVATE -fvisibility=hidden)

target_link_libraries(vulkan_renderer
        log
        android
        vulkan
        adrenotools
        dl
        atomic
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