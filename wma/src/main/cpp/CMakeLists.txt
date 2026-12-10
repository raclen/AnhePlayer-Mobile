cmake_minimum_required(VERSION 3.31.6)

project(anhe_wma_jni C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

# 本文件在 wma/src/main/cpp，向上四级才是仓库根目录的共用 WMA C 组件
# （主代理维护，本模块只消费产物）。
set(ANHE_WMA_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../native/wma")
set(ANHE_WMA_LIB "${ANHE_WMA_ROOT}/.build/android-${ANDROID_ABI}/lib/libanhe_wma.a")

if(NOT EXISTS "${ANHE_WMA_LIB}")
    message(FATAL_ERROR
        "缺少共用 WMA 静态库：${ANHE_WMA_LIB}\n"
        "请先在仓库根目录执行：bash native/wma/build.sh android-${ANDROID_ABI}")
endif()

add_library(anhe_wma STATIC IMPORTED)
set_target_properties(anhe_wma PROPERTIES IMPORTED_LOCATION "${ANHE_WMA_LIB}")

add_library(anhe_wma_jni SHARED anhe_wma_jni.c)
target_include_directories(anhe_wma_jni PRIVATE "${ANHE_WMA_ROOT}/include")
target_link_libraries(anhe_wma_jni anhe_wma android log m)

set(CMAKE_SHARED_LINKER_FLAGS
    "${CMAKE_SHARED_LINKER_FLAGS} -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,--build-id=none -Wl,-z,max-page-size=16384")
