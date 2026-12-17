cmake_minimum_required(VERSION 3.22.1)
project(noa_voxnexus_mt LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# 预编译包目录：feature/player/src/main/cpp/voxnexus/<abi>/
# 其中包含 include/voxnexus-mt.h、lib/libvoxnexus-mt.so 与 libggml-base.so。
# 缺文件时不构建可选 JNI，Kotlin 层会显示“引擎未集成”，不影响其余工程。
set(VOXNEXUS_ROOT "${CMAKE_CURRENT_LIST_DIR}/voxnexus" CACHE PATH
    "Unpacked voxnexus-mt Android package root")
set(VOXNEXUS_ABI_ROOT "${VOXNEXUS_ROOT}/${ANDROID_ABI}")
set(VOXNEXUS_HEADER "${VOXNEXUS_ABI_ROOT}/include/voxnexus-mt.h")
set(VOXNEXUS_LIB "${VOXNEXUS_ABI_ROOT}/lib/libvoxnexus-mt.so")

if (NOT EXISTS "${VOXNEXUS_HEADER}" OR NOT EXISTS "${VOXNEXUS_LIB}")
    message(STATUS "VoxNexus MT prebuilt package missing for ${ANDROID_ABI}; JNI bridge disabled")
    return()
endif()

add_library(voxnexus-mt SHARED IMPORTED)
set_target_properties(voxnexus-mt PROPERTIES IMPORTED_LOCATION "${VOXNEXUS_LIB}")

add_library(ggml-base SHARED IMPORTED)
set_target_properties(ggml-base PROPERTIES
    IMPORTED_LOCATION "${VOXNEXUS_ABI_ROOT}/lib/libggml-base.so")

add_library(ggml SHARED IMPORTED)
set_target_properties(ggml PROPERTIES
    IMPORTED_LOCATION "${VOXNEXUS_ABI_ROOT}/lib/libggml.so")

add_library(voxnexus_mt_jni SHARED voxnexus_mt_jni.cpp)
target_include_directories(voxnexus_mt_jni PRIVATE "${VOXNEXUS_ABI_ROOT}/include")
target_compile_definitions(voxnexus_mt_jni PRIVATE VOXNEXUS_HAS_GGML_HEADERS=1)
target_link_directories(voxnexus_mt_jni PRIVATE "${VOXNEXUS_ABI_ROOT}/lib")
target_link_libraries(voxnexus_mt_jni PRIVATE voxnexus-mt ggml ggml-base log android)

# 16 KB page alignment for Android 15+ devices.
target_link_options(voxnexus_mt_jni PRIVATE "-Wl,-z,max-page-size=16384")
