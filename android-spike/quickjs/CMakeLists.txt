cmake_minimum_required(VERSION 3.22)
project(quickjs_android_spike C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

# QuickJS-NG v0.18.0 amalgamation, vendored under vendor/.
add_library(quickjs SHARED
    vendor/quickjs-amalgam.c
    src/lh_eval.c
)

target_include_directories(quickjs PRIVATE vendor)
target_link_libraries(quickjs PRIVATE m)

# Android 15+ requires 16 KB page-aligned LOAD segments. NDK 27 still
# defaults to 4 KB, so ask the linker for 16 KB explicitly.
target_link_options(quickjs PRIVATE -Wl,-z,max-page-size=16384)

# Keep the spike honest about warnings without failing on upstream ones.
target_compile_options(quickjs PRIVATE -Wall -Wextra)
