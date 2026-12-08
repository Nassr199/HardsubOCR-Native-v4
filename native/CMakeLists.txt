cmake_minimum_required(VERSION 3.22)
project(hardsub_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_NO_CMAKE_FIND_ROOT_PATH REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_program(GLSLC_EXECUTABLE
    NAMES glslc
    HINTS
        "$ENV{ANDROID_NDK_HOME}/shader-tools/linux-x86_64"
        "$ENV{ANDROID_NDK_HOME}/shader-tools/darwin-x86_64"
        "$ENV{ANDROID_NDK_HOME}/shader-tools/windows-x86_64"
        "$ENV{VULKAN_SDK}/bin"
    NO_CMAKE_FIND_ROOT_PATH REQUIRED
)

set(GENERATED_SHADER_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated_shaders")
file(MAKE_DIRECTORY "${GENERATED_SHADER_DIR}")

function(compile_spv_inc SHADER_NAME TARGET_ENV)
    set(SRC "${CMAKE_CURRENT_SOURCE_DIR}/shaders/${SHADER_NAME}.comp")
    set(OUT "${GENERATED_SHADER_DIR}/${SHADER_NAME}.spv.inc")
    add_custom_command(
        OUTPUT "${OUT}"
        COMMAND "${GLSLC_EXECUTABLE}"
            -fshader-stage=compute
            "--target-env=${TARGET_ENV}"
            -O
            -mfmt=num
            -o "${OUT}"
            "${SRC}"
        DEPENDS "${SRC}"
        COMMENT "Compiling ${SHADER_NAME}.comp -> SPIR-V (${TARGET_ENV})"
        VERBATIM
    )
    set(SPV_OUTPUTS ${SPV_OUTPUTS} "${OUT}" PARENT_SCOPE)
endfunction()

compile_spv_inc(classify vulkan1.1)
compile_spv_inc(letters vulkan1.1)
compile_spv_inc(ahb_roi_extract vulkan1.1)

add_custom_target(hardsub_shaders DEPENDS ${SPV_OUTPUTS})

add_library(hardsub_native STATIC
    src/vk_engine.cpp
    src/media_decoder.cpp
    src/android_bridge.cpp
)
add_dependencies(hardsub_native hardsub_shaders)

target_include_directories(hardsub_native
    PUBLIC
        "${CMAKE_CURRENT_SOURCE_DIR}/include"
        "${GENERATED_SHADER_DIR}"
        "${CXXBRIDGE_INCLUDE_DIR}"
        "${CXXBRIDGE_CRATE_DIR}"
)

target_compile_options(hardsub_native PRIVATE
    -O3
    -fno-rtti
    -Wall
    -Wextra
    -Werror=return-type
    -fvisibility=hidden
)

if(ANDROID)
    target_compile_definitions(hardsub_native PRIVATE
        VK_USE_PLATFORM_ANDROID_KHR=1
        HARDSUB_ANDROID=1
    )
    target_link_options(hardsub_native PUBLIC -Wl,-z,max-page-size=16384)
    target_link_libraries(hardsub_native PUBLIC
        vulkan
        mediandk
        android
        nativewindow
        log
    )
else()
    find_package(Vulkan NO_CMAKE_FIND_ROOT_PATH REQUIRED)
    target_link_libraries(hardsub_native PUBLIC Vulkan::Vulkan)
endif()

install(TARGETS hardsub_native ARCHIVE DESTINATION lib)
