cmake_minimum_required(VERSION 3.22.1)
project("tinyasr_jni" LANGUAGES CXX)

# Place compiled libtinyasr.a (or libtinyasr.so) built via `cargo ndk --features c-api` into:
#   native/tinyasr_android/prebuilt/${ANDROID_ABI}/libtinyasr.a
add_library(tinyasr_core STATIC IMPORTED)
set_target_properties(tinyasr_core PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}/libtinyasr.a"
)

add_library(tinyasr_jni SHARED
    tinyasr_jni.cpp
)

target_include_directories(tinyasr_jni PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
)

target_compile_features(tinyasr_jni PRIVATE cxx_std_17)

find_library(log-lib log)

target_link_libraries(tinyasr_jni
    tinyasr_core
    ${log-lib}
    m
    dl
)
