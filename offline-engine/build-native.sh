#!/usr/bin/env bash
set -euo pipefail

fail() { printf 'build-native: %s\n' "$*" >&2; exit 1; }
[[ $# == 2 && -n $1 && -n $2 ]] || fail "usage: bash $0 OUTPUT_DIR ABI[,ABI...]"
out=$1
[[ $2 != ,* && $2 != *, && $2 != *,,* && $2 != *$'\n'* ]] || fail 'invalid ABI list'
IFS=, read -r -a abis <<< "$2"
for abi in "${abis[@]}"; do
  case $abi in
    arm64-v8a|armeabi-v7a|x86|x86_64) ;;
    *) fail "unsupported ABI: $abi" ;;
  esac
done

engine=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
rust_dir=${engine%/*}/build/rust
if [[ -z ${CARGO_HOME:-} && -d $rust_dir/cargo ]]; then export CARGO_HOME=$rust_dir/cargo; fi
if [[ -z ${RUSTUP_HOME:-} && -d $rust_dir/rustup ]]; then export RUSTUP_HOME=$rust_dir/rustup; fi
if [[ -n ${CARGO_HOME:-} && -d $CARGO_HOME/bin ]]; then
  export PATH="$CARGO_HOME/bin:$PATH"
  if [[ ! -x $CARGO_HOME/bin/cargo && -x $CARGO_HOME/bin/rustup ]]; then
    cargo_bin=$(rustup which cargo)
    export PATH="${cargo_bin%/*}:$PATH"
  fi
fi
export CARGO_TARGET_DIR=${CARGO_TARGET_DIR:-$rust_dir/android}
export CARGO_BUILD_JOBS=3

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/workspace/android-sdk}}
ndk=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}
if [[ -z $ndk ]]; then
  for candidate in "$sdk"/ndk/* /workspace/ndk/android-ndk-r27c /workspace/ndk/android-ndk-* /workspace/android-ndk-*; do
    if [[ -d $candidate/toolchains/llvm/prebuilt/linux-x86_64/sysroot ]]; then
      ndk=$candidate
      break
    fi
  done
fi
tc=$ndk/toolchains/llvm/prebuilt/linux-x86_64
sysroot=$tc/sysroot
[[ -d $sysroot ]] || fail 'NDK sysroot missing, set ANDROID_NDK_HOME'
rt_dirs=("$tc"/lib/clang/*/lib/linux)
rt=${rt_dirs[0]}
[[ -d $rt ]] || fail "compiler-rt missing under $tc/lib/clang"

# On a phone only the NDK headers, startup objects and target libraries are usable.
if [[ $(uname -m) == x86_64 && -x $tc/bin/clang && -x $tc/bin/ld.lld ]]; then
  cc=$tc/bin/clang
  ld=$tc/bin/ld.lld
  ar=$tc/bin/llvm-ar
else
  cc=clang
  ld=ld.lld
  ar=ar
fi

build_abi() (
  local abi=$1 target triple arch builtins
  case $abi in
    arm64-v8a)
      target=aarch64-linux-android; triple=$target; arch=aarch64
      # gemm-f16 requires FP16. Java must gate library loading on CPU support.
      if [[ -n ${CARGO_ENCODED_RUSTFLAGS:-} ]]; then
        export CARGO_ENCODED_RUSTFLAGS+=$'\x1f-Ctarget-feature=+fp16'
      else
        export RUSTFLAGS="${RUSTFLAGS:-} -Ctarget-feature=+fp16"
      fi ;;
    armeabi-v7a) target=armv7-linux-androideabi; triple=arm-linux-androideabi; arch=arm ;;
    x86) target=i686-linux-android; triple=$target; arch=i386 ;;
    x86_64) target=x86_64-linux-android; triple=$target; arch=x86_64 ;;
  esac
  builtins=${triple%%-*}
  local api=26 key=${target//-/_}
  local lib=$sysroot/usr/lib/$triple/$api work=$CARGO_TARGET_DIR/$target/release
  local runtime=$rt/libclang_rt.builtins-$builtins-android.a
  [[ -f $lib/crtbegin_so.o && -f $runtime && -f $rt/$arch/libunwind.a ]] || fail "missing NDK libraries for $abi"
  printf 'Building libcityreview.so for %s (%s)\n' "$abi" "$target"
  mkdir -p -- "$work"
  "$cc" --target="$target$api" --sysroot="$sysroot" -isystem "$sysroot/usr/include/$triple" \
    -O2 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections -fstack-protector-strong \
    -c "$engine/bridge.c" -o "$work/bridge.o"
  export "AR_$key=$ar" "CC_$key=$cc" "CFLAGS_$key=--target=$target$api --sysroot=\"$sysroot\""
  cargo build --locked --release --lib --target "$target" --manifest-path "$engine/Akagi/native_bot/Cargo.toml"
  [[ -f $work/libnative_bot.a ]] || fail "missing $work/libnative_bot.a (check staticlib crate type)"

  mkdir -p -- "$out/$abi"
  "$ld" -flavor gnu -shared --threads=3 -soname libcityreview.so --build-id=sha1 --eh-frame-hdr \
    --no-undefined --gc-sections --exclude-libs=ALL --strip-all --as-needed \
    -z relro -z now -z noexecstack -z max-page-size=16384 -z common-page-size=16384 \
    -o "$out/$abi/libcityreview.so" "$lib/crtbegin_so.o" "$work/bridge.o" \
    --start-group "$work/libnative_bot.a" "$rt/$arch/libunwind.a" "$runtime" --end-group \
    -L"$lib" -llog -ldl -lm -lc "$lib/crtend_so.o"
)

for abi in "${abis[@]}"; do
  build_abi "$abi"
done
