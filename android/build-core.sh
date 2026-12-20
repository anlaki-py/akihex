#!/usr/bin/env bash
# Build one ABI per CI runner, or all four when invoked by Gradle.
# Only ARM64 has a second, faster variant selected at runtime by HexCore.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/env.sh"

command -v cargo-ndk >/dev/null || { echo "cargo-ndk is missing: cargo install cargo-ndk" >&2; exit 1; }
[ -f "$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" ] || { echo "No NDK at $ANDROID_NDK_HOME" >&2; exit 1; }

jobs="${CARGO_BUILD_JOBS:-$(( $(nproc) / 2 > 0 ? $(nproc) / 2 : 1 ))}"
export CARGO_BUILD_JOBS="$jobs" CMAKE_BUILD_PARALLEL_LEVEL="${CMAKE_BUILD_PARALLEL_LEVEL:-$jobs}"
export CMAKE_GENERATOR="${CMAKE_GENERATOR:-Ninja}"
cd "$here/core"

# The pinned engine ships bindgen layout checks for 64-bit pointers.
# Run its generator against the NDK for 32-bit targets, retaining the checks.
# Each ABI has a private Cargo checkout so these writes cannot affect other builds.
generate_bindings() {
    local manifest sysroot
    manifest=$(cargo metadata --locked --format-version 1 | jq -er '.packages[] | select(.name == "transcribe-cpp-sys") | .manifest_path')
    if [[ "$abi" == armeabi-v7a ]]; then
        # Upstream forces this kernel on after reading -D flags, but its
        # half-precision loads are unavailable on baseline ARMv7.
        sed -i 's/^set(GGML_LLAMAFILE ON CACHE BOOL "" FORCE)$/set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)/'             "${manifest%/*}/CMakeLists.txt"
    fi
    sysroot="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
    BINDGEN_EXTRA_CLANG_ARGS="--target=$1 --sysroot=$sysroot" \
        cargo run --locked --manifest-path "$manifest" -p xtask -- bindgen
}

build_variant() {
    local abi=$1 triple=$2 name=$3 flags=${4:-}
    local out="$here/app/src/main/jniLibs/$abi" target="target/$abi/$name"
    mkdir -p "$out"
    if [[ "$abi" == armeabi-v7a || "$abi" == x86 ]]; then
        local -x CARGO_HOME="$PWD/target/$abi/cargo-home"
        if [[ "$abi" == x86 ]]; then
            generate_bindings i686-linux-android30
        else
            generate_bindings armv7a-linux-androideabi30
        fi
    fi
    export "CMAKE_TOOLCHAIN_FILE_${triple//-/_}=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    export TRANSCRIBE_CMAKE_ARGS="-DANDROID_ABI=$abi -DANDROID_PLATFORM=android-30 -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF $flags"
    cargo ndk -t "$abi" -P 30 build --release --locked --lib --target-dir "$target"
    cp "$target/$triple/release/libhexcore.so" "$out/libhexcore_$name.so"
}

# Avoid generating instructions specific to the CI host.
x86_flags="-DTRANSCRIBE_X86_CONSERVATIVE=ON"
if (( $# == 0 )); then set -- arm64-v8a armeabi-v7a x86 x86_64; fi
for abi in "$@"; do
    case "$abi" in
        arm64-v8a)
            build_variant "$abi" aarch64-linux-android base -DGGML_CPU_ARM_ARCH=armv8-a
            build_variant "$abi" aarch64-linux-android dotprod -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16 ;;
        armeabi-v7a) build_variant "$abi" armv7-linux-androideabi base ;;
        x86) build_variant "$abi" i686-linux-android base "$x86_flags" ;;
        x86_64) build_variant "$abi" x86_64-linux-android base "$x86_flags" ;;
        *) echo "Unsupported Android ABI: $abi" >&2; exit 1 ;;
    esac
done
