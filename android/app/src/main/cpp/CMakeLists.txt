cmake_minimum_required(VERSION 3.22)
project(learnharness_quickjs C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

# The QuickJS-NG v0.18.0 amalgamation is shared with the compile spike instead
# of being copied into the app tree: one vendored source, one license, one
# place to bump the engine. From android/app/src/main/cpp the repository root
# is five levels up.
set(LH_QUICKJS_SPIKE_DIR
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../android-spike/quickjs")
set(LH_QUICKJS_AMALGAM
    "${LH_QUICKJS_SPIKE_DIR}/vendor/quickjs-amalgam.c")

if(NOT EXISTS "${LH_QUICKJS_AMALGAM}")
    message(FATAL_ERROR
        "QuickJS-NG amalgamation not found at ${LH_QUICKJS_AMALGAM}. "
        "The app builds the engine from android-spike/quickjs/vendor; "
        "restore that directory or update LH_QUICKJS_SPIKE_DIR.")
endif()

# QuickJsEngine.kt loads this as System.loadLibrary("quickjs"), so the target
# name (and therefore libquickjs.so) is part of the Kotlin contract.
add_library(quickjs SHARED
    lh_jni.c
    ${LH_QUICKJS_AMALGAM}
)

target_include_directories(quickjs PRIVATE "${LH_QUICKJS_SPIKE_DIR}/vendor")
target_link_libraries(quickjs PRIVATE m)

# Android 15+ requires 16 KB page-aligned LOAD segments and NDK 27 still
# defaults arm64 to 4 KB. app/build.gradle.kts passes the same flag through
# CMAKE_SHARED_LINKER_FLAGS; repeating it here keeps the requirement true for
# any direct CMake invocation of this file.
target_link_options(quickjs PRIVATE -Wl,-z,max-page-size=16384)
