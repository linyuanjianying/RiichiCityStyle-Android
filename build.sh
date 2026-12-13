#!/usr/bin/env bash
set -euo pipefail
umask 077
sdk=${ANDROID_HOME:-/workspace/android-sdk}
bt=$sdk/build-tools/35.0.0
jarfile=$sdk/platforms/android-35/android.jar
src=app/src/main
java_src=$src/java/dev/riichistyle/manager
mkdir -p build
out=$(mktemp -d build/run-XXXXXX)
mkdir -p "$out"/{classes,dex,gen,tests}
javac -encoding UTF-8 -d "$out/tests" "$java_src/BackupStore.java" tests/BackupTest.java
java -cp "$out/tests" dev.riichistyle.manager.BackupTest "$out/tests"
luaj=libs/luaj-jse-3.0.1.jar
printf '%s  %s\n' 9b1f0a3e8f68427c6d74c2bf00ae0e6dbfce35994d3001fed4cef6ecda50be55 "$luaj" | sha256sum -c -
java -cp "$luaj" lua -e 'local ok,err=pcall(dofile,"tests/offline_test.lua"); if not ok then print(err); os.exit(1) end'
# Package only the Lua core and source compiler. No desktop, scripting or reflection libraries.
python3 - "$luaj" "$out/core.jar" <<'PY'
import zipfile,sys,re
with zipfile.ZipFile(sys.argv[1]) as src,zipfile.ZipFile(sys.argv[2],'x',zipfile.ZIP_DEFLATED) as dst:
 for path in src.namelist():
  if re.fullmatch(r'org/luaj/vm2/(?:compiler/|lib/)?[^/]+\.class',path):dst.writestr(path,src.read(path))
PY
core="$out/core.jar"
javac -encoding UTF-8 -cp "$core" -d "$out/tests" "$java_src/Wardrobe.java" "$java_src/LuaStyle.java" tests/WardrobeTest.java tests/LuaTest.java tests/StudioTest.java
for suite in WardrobeTest LuaTest StudioTest; do
 java -cp "$out/tests:$core" "dev.riichistyle.manager.$suite" "$src/assets/catalog.tsv" "$src/assets/wardrobe.lua"
done
aapt=("$bt/aapt2")
if [[ -x "$bt/aapt2.real" && $(uname -m) == aarch64 ]]; then aapt=(qemu-x86_64 "$bt/aapt2.real"); fi
"${aapt[@]}" compile --dir "$src/res" -o "$out/res.zip"
"${aapt[@]}" link -I "$jarfile" --manifest "$src/AndroidManifest.xml" --java "$out/gen" -o "$out/resources.apk" -A "$src/assets" "$out/res.zip"
javac -encoding UTF-8 --release 8 -classpath "$jarfile:$core" -d "$out/classes" "$java_src"/*.java "$out/gen/dev/riichistyle/manager/R.java"
jar cf "$out/code.jar" -C "$out/classes" .
java -XX:ActiveProcessorCount=2 -Xmx768m -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib "$jarfile" --output "$out/dex" "$out/code.jar" "$core"
python3 - "$out" <<'PY'
import zipfile,sys,pathlib
p=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(p/'resources.apk','a') as z:z.write(p/'dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
PY
align=$bt/zipalign
if command -v zipalign >/dev/null; then align=zipalign; fi
"$align" -p 4 "$out/resources.apk" "$out/aligned.apk"
if [[ ! -f build/local.p12 ]]; then
 keytool -genkeypair -keystore build/local.p12 -storepass android -keypass android -alias local -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=RiichiStyle Android Local Build' -storetype PKCS12
fi
apk="$out/RiichiCityStyle-0.1.3-android.4.apk"
java -jar "$bt/lib/apksigner.jar" sign --ks build/local.p12 --ks-pass pass:android --out "$apk" "$out/aligned.apk"
java -jar "$bt/lib/apksigner.jar" verify --verbose "$apk"
"$align" -c -p 4 "$apk"
"${aapt[@]}" dump badging "$apk"
sha256sum "$apk"

# --------------------------------------------------------- LSP Inject Module
lsp_src=lsp
api_jar=libs/api-82.jar
printf '%s  %s\n' f48c635f1c7469fdec0e00ad2ea0b7a6b2f5b55065784a35b7ca3a84615e8e25 "$api_jar" | sha256sum -c -
java -cp "$luaj" lua "$lsp_src/tests/lua/payload_core_test.lua" "$lsp_src/assets/local_cosmetics.lua"

lsp_out="$out/lsp"
mkdir -p "$lsp_out"/{classes,dex,gen,native,tests}

# Host C++ tests for patch core, ELF symbol resolver, and AArch64 inline hook
if command -v g++ >/dev/null; then
 g++ -std=c++17 -O2 -Wall -Wextra -o "$lsp_out/tests/patch_core_test" \
  "$lsp_src/native/tests/patch_core_test.cpp" "$lsp_src/native/src/patch_core.cpp"
 "$lsp_out/tests/patch_core_test"
 g++ -std=c++17 -O2 -Wall -Wextra -o "$lsp_out/tests/elf_symbol_resolver_test" \
  "$lsp_src/native/tests/elf_symbol_resolver_test.cpp" "$lsp_src/native/src/elf_symbol_resolver.cpp" -ldl
 "$lsp_out/tests/elf_symbol_resolver_test"
 if [[ $(uname -m) == aarch64 ]]; then
  g++ -std=c++17 -O2 -Wall -Wextra -o "$lsp_out/tests/arm64_inline_hook_test" \
   "$lsp_src/native/tests/arm64_inline_hook_test.cpp" "$lsp_src/native/src/arm64_inline_hook.cpp"
  "$lsp_out/tests/arm64_inline_hook_test"
 fi
fi

# Cross-compile libriichiinject.so (arm64-v8a)
ndk=${ANDROID_NDK_HOME:-}
if [[ -z "$ndk" ]]; then
 for candidate in "$sdk/ndk"/* /workspace/ndk/android-ndk-* /workspace/android-ndk-*; do
  if [[ -d "$candidate/toolchains/llvm/prebuilt/linux-x86_64/sysroot" ]]; then
   ndk="$candidate"
   break
  fi
 done
fi
if [[ -z "$ndk" || ! -d "$ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot" ]]; then
 echo "Android NDK sysroot not found; set ANDROID_NDK_HOME" >&2
 exit 1
fi
tc="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
sysroot="$tc/sysroot"
lib_dir="$sysroot/usr/lib/aarch64-linux-android"
api_lib="$lib_dir/26"
rt_dir=$(find "$tc/lib/clang" -maxdepth 3 -type d -name linux | head -n 1)

if [[ $(uname -m) == x86_64 && -x "$tc/bin/clang++" ]]; then
 cxx=("$tc/bin/clang++" --target=aarch64-linux-android26 --sysroot="$sysroot")
 linker=("$tc/bin/ld.lld")
else
 clang_res=$(clang -print-resource-dir)
 cxx=(clang++ --target=aarch64-linux-android26 --sysroot="$sysroot" -resource-dir="$clang_res"
      -nostdinc++ -isystem "$sysroot/usr/include/c++/v1" -isystem "$sysroot/usr/include/aarch64-linux-android")
 linker=(ld.lld)
fi

objs=()
for cpp in "$lsp_src"/native/src/*.cpp; do
 obj="$lsp_out/native/$(basename "$cpp" .cpp).o"
 "${cxx[@]}" -I"$lsp_src/native/src" -std=c++17 -O2 -fPIC -fstack-protector-strong -fno-ident \
  -fvisibility=hidden -fvisibility-inlines-hidden -ffunction-sections -fdata-sections \
  -funwind-tables -Wall -Wextra -c "$cpp" -o "$obj"
 objs+=("$obj")
done

so_file="$lsp_out/native/libriichiinject.so"
"${linker[@]}" -flavor gnu -shared --hash-style=gnu --eh-frame-hdr --build-id=sha1 \
 --gc-sections --exclude-libs=ALL --no-undefined \
 -z relro -z now -z noexecstack -z max-page-size=16384 -z common-page-size=16384 \
 -soname libriichiinject.so -o "$so_file" \
 "$api_lib/crtbegin_so.o" "${objs[@]}" \
 --start-group \
 "$lib_dir/libc++_static.a" "$lib_dir/libc++abi.a" "$rt_dir/aarch64/libunwind.a" \
 "$rt_dir/libclang_rt.builtins-aarch64-android.a" \
 --end-group \
 -L"$api_lib" -llog -ldl -lm -lc "$api_lib/crtend_so.o"

"${aapt[@]}" compile --dir "$lsp_src/res" -o "$lsp_out/res.zip"
"${aapt[@]}" link -I "$jarfile" --manifest "$lsp_src/AndroidManifest.xml" --java "$lsp_out/gen" \
 -o "$lsp_out/resources.apk" -A "$lsp_src/assets" "$lsp_out/res.zip"
javac -encoding UTF-8 --release 8 -classpath "$jarfile:$api_jar" -d "$lsp_out/classes" \
 "$lsp_src"/src/dev/riichistyle/inject/*.java "$lsp_out/gen/dev/riichistyle/inject/R.java"
jar cf "$lsp_out/code.jar" -C "$lsp_out/classes" .
java -XX:ActiveProcessorCount=2 -Xmx768m -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 \
 --release --min-api 26 --lib "$jarfile" --classpath "$api_jar" --output "$lsp_out/dex" "$lsp_out/code.jar"

python3 - "$lsp_out" "$lsp_src" "$so_file" <<'PY'
import zipfile,sys,pathlib
out=pathlib.Path(sys.argv[1])
src=pathlib.Path(sys.argv[2])
so=pathlib.Path(sys.argv[3])
with zipfile.ZipFile(out/'resources.apk','a') as z:
 z.write(out/'dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
 z.write(so,'lib/arm64-v8a/libriichiinject.so',compress_type=zipfile.ZIP_STORED)
 res_dir=src/'resources'
 if res_dir.is_dir():
  for p in sorted(res_dir.rglob('*')):
   if p.is_file():
    rel=p.relative_to(res_dir).as_posix()
    if rel not in z.namelist():
     z.write(p,rel,compress_type=zipfile.ZIP_DEFLATED)
PY

"$align" -p 4 "$lsp_out/resources.apk" "$lsp_out/aligned.apk"
lsp_apk="$out/RiichiCityInject-0.1.3-lsp.1.apk"
java -jar "$bt/lib/apksigner.jar" sign --ks build/local.p12 --ks-pass pass:android --out "$lsp_apk" "$lsp_out/aligned.apk"
java -jar "$bt/lib/apksigner.jar" verify --verbose "$lsp_apk"
"$align" -c -p 4 "$lsp_apk"
"${aapt[@]}" dump badging "$lsp_apk"
sha256sum "$lsp_apk"
