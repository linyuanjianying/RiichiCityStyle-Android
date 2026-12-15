#!/usr/bin/env bash
set -euo pipefail
umask 077
sdk=${ANDROID_HOME:-/workspace/android-sdk}
bt=$sdk/build-tools/35.0.0
jarfile=$sdk/platforms/android-35/android.jar
# Only the standalone module is built. Keep LSP_ONLY=1 compatible.
if [[ ${MANAGER_ONLY:-0} == 1 ]]; then
 echo 'The Android manager target has been retired.' >&2
 exit 2
fi
lsp_src=lsp
mkdir -p build
out=$(mktemp -d build/run-XXXXXX)
aapt=("$bt/aapt2")
if [[ -x "$bt/aapt2.real" && $(uname -m) == aarch64 ]]; then aapt=(qemu-x86_64 "$bt/aapt2.real"); fi
align=$bt/zipalign
if command -v zipalign >/dev/null; then align=zipalign; fi
luaj=libs/luaj-jse-3.0.1.jar
json=libs/android-json-test.jar
printf '%s  %s\n' 9b1f0a3e8f68427c6d74c2bf00ae0e6dbfce35994d3001fed4cef6ecda50be55 "$luaj" \
 dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79 "$json" \
 4f858939577d0fadd23ca484224ba77e6e1890c898c7b74b350915924d90a895 "$lsp_src/assets/akagi/akagi3p.safetensors" \
 33c20aaba3f349ef689df73b726224804dc4aaff99922093d8f30cc38d709a1d "$lsp_src/assets/akagi/akagi4p.safetensors" | sha256sum -c -

lsp_out="$out/lsp"
lsp_base=${LSP_BASELINE_APK:-build/run-WHVjWY/RiichiCityInject-0.1.3-lsp.1.apk}
api_jar=libs/api-82.jar
printf '%s  %s\n' f48c635f1c7469fdec0e00ad2ea0b7a6b2f5b55065784a35b7ca3a84615e8e25 "$api_jar" | sha256sum -c -
lspatch_jar=libs/lspatch-1.2.jar
printf '%s  %s\n' a8d8ab24250d9260c5017aa090d140df125746dbe8f4e0d085541a0be980f9e5 "$lspatch_jar" | sha256sum -c -
mkdir -p "$lsp_out"/{classes,dex,gen,native,tests}
ort=libs/onnxruntime-android-1.30.0.aar
printf '%s  %s\n' e7fb945e402205f6db858d65bb78d2bdb0812317b383976c9e3bceb4862c73f1 "$ort" | sha256sum -c -
python3 - "$ort" "$lsp_out/ort.jar" <<'ORTJAR'
import zipfile,sys
with zipfile.ZipFile(sys.argv[1]) as src,open(sys.argv[2],'xb') as dst:dst.write(src.read('classes.jar'))
ORTJAR

# Host JVM: use the real org.json implementation, never the android.jar stubs.
lsp_java=$lsp_src/src/dev/riichistyle
lsp_tests=$lsp_src/tests/java/dev/riichistyle
shared_java=("$lsp_java"/manager/{Hand,Akagi,Replay,CityRecord,ResponseOptions,WaitScore}.java)
test_cp="$lsp_out/tests:$json"
javac --release 8 -encoding UTF-8 -cp "$json" -d "$lsp_out/tests" \
 "${shared_java[@]}" "$lsp_java"/manager/{TablePolicy,HandTrial,RecordView,RackDocument}.java "$lsp_java"/inject/{TurnGate,TableVision,RackReader,FaceFeatures,VisibleRack,ModuleInfo,RunLog,ExitSummary,LiveSocket,LiveTable,Unattended}.java \
 "$lsp_tests"/inject/{TurnGateTest,TableVisionTest,RackReaderTest,VisibleRackTest,PracticeTest,RunLogTest,ExitSummaryTest,HandTrialTest,LiveTableTest,UnattendedTest}.java "$lsp_tests"/manager/*.java
for suite in ReplayTest CityRecordTest AkagiParityTest; do
 java -cp "$test_cp" "dev.riichistyle.manager.$suite"
done
failed=0
for suite in ExitSummaryTest TurnGateTest TableVisionTest VisibleRackTest PracticeTest RunLogTest LiveTableTest UnattendedTest; do
 if java -cp "$test_cp" "dev.riichistyle.inject.$suite"; then
  echo "$suite PASS"
 else
  echo "$suite FAIL" >&2
  failed=1
 fi
done
test "$failed" -eq 0
java -cp "$luaj" lua -e 'arg={[1]="lsp/assets/local_cosmetics.lua"}; local ok,err=pcall(dofile,"lsp/tests/lua/payload_core_test.lua"); if not ok then print(err); os.exit(1) end'
java -cp "$luaj" lua -e 'arg={[1]="lsp/assets/local_cosmetics.lua"}; local ok,err=pcall(dofile,"lsp/tests/lua/auto_test.lua"); if not ok then print(err); os.exit(1) end'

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

# Experimental Mortal engine (Rust) reused from the offline review library.
review_out="$lsp_out/native-review"
if ! command -v cargo >/dev/null; then
 echo 'Rust cargo is required for the Mortal engine in the LSP module' >&2
 exit 1
fi
ANDROID_HOME="$sdk" ANDROID_NDK_HOME="$ndk" bash offline-engine/build-native.sh "$review_out" arm64-v8a
review_so="$review_out/arm64-v8a/libcityreview.so"
test -s "$review_so"

# Only the standalone status activity should load the JNI self-test in this diagnostic build.
# Assemble an explicit asset directory without native_init.
mkdir -p "$lsp_out/diagnostic-assets"
cp -R "$lsp_src/assets/META-INF" "$lsp_src/assets/xposed_init" "$lsp_src/assets/local_cosmetics.lua" "$lsp_out/diagnostic-assets/"
"${aapt[@]}" compile --dir "$lsp_src/res" -o "$lsp_out/res.zip"
"${aapt[@]}" link -I "$jarfile" --manifest "$lsp_src/AndroidManifest.xml" --java "$lsp_out/gen" \
 -o "$lsp_out/resources.apk" -A "$lsp_out/diagnostic-assets" "$lsp_out/res.zip"
# Launcher must compile with only Android and shared model sources, without Xposed.
javac -encoding UTF-8 --release 8 -classpath "$jarfile:$lspatch_jar:$lsp_out/ort.jar" -d "$lsp_out/standalone" \
 "${shared_java[@]}" "$lsp_java"/manager/{TablePolicy,HandTrial,RecordView,RackDocument,ModelStore,PolicyStore,ImportTrace,MortalReview,MortalOnnx}.java "$lsp_java"/inject/{ModuleInfo,StatusActivity,ModuleEmbedder}.java
echo 'Standalone launcher without Xposed PASS'
javac -encoding UTF-8 --release 8 -classpath "$jarfile:$api_jar:$lsp_out/ort.jar:$lspatch_jar" -d "$lsp_out/classes" \
 "$lsp_java"/{manager,inject}/*.java "$lsp_src/src/org/lsposed/patch/KeystoreSpec.java" "$lsp_out/gen/dev/riichistyle/inject/R.java"
# Use the compiled Android lifecycle callback with host-only session fixtures.
# Keep the fixture output separate from classes, which is the only input to D8.
window_test=$lsp_src/tests/window
window_host=$lsp_out/window-host
mkdir -p "$window_host"
javac --release 8 -encoding UTF-8 -d "$window_host" "$window_test"/{Activity,GameMainActivity,Log,Session}.java
window_cp="$window_host:$lsp_out/classes:$jarfile:$api_jar"
javac --release 8 -encoding UTF-8 -cp "$window_cp" -d "$window_host" "$window_test/WindowTest.java"
java -cp "$window_cp" dev.riichistyle.inject.WindowTest
jar cf "$lsp_out/code.jar" -C "$lsp_out/classes" .
java -XX:ActiveProcessorCount=2 -Xmx1536m -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 \
 --release --min-api 26 --lib "$jarfile" --classpath "$api_jar" --output "$lsp_out/dex" "$lsp_out/code.jar" "$lsp_out/ort.jar" "$lspatch_jar"

python3 - "$lsp_out" "$lsp_src" "$so_file" "$review_so" <<'PY'
import zipfile,sys,pathlib
out=pathlib.Path(sys.argv[1])
src=pathlib.Path(sys.argv[2])
so=pathlib.Path(sys.argv[3])
review=pathlib.Path(sys.argv[4])
with zipfile.ZipFile(out/'resources.apk','a') as z:
 for name in ('akagi3p.safetensors','akagi4p.safetensors','LICENSE.txt','NOTICE'):
  z.write(src/'assets/akagi'/name,'assets/akagi/'+name,compress_type=zipfile.ZIP_DEFLATED)
 for dex in sorted((out/'dex').glob('classes*.dex')):
  z.write(dex,dex.name,compress_type=zipfile.ZIP_DEFLATED)
 z.write(so,'lib/arm64-v8a/libriichiinject.so',compress_type=zipfile.ZIP_STORED)
 z.write(review,'lib/arm64-v8a/libcityreview.so',compress_type=zipfile.ZIP_STORED)
 with zipfile.ZipFile('libs/onnxruntime-android-1.30.0.aar') as aar:
  for lib in ('libonnxruntime.so','libonnxruntime4j_jni.so'):
   z.writestr('lib/arm64-v8a/'+lib,aar.read('jni/arm64-v8a/'+lib),compress_type=zipfile.ZIP_STORED)
 lspatch_assets=pathlib.Path('libs/lspatch-assets')
 for asset in sorted(lspatch_assets.rglob('*')):
  if asset.is_file():
   rel=asset.relative_to(lspatch_assets).as_posix()
   if 'assets/'+rel not in z.namelist():
    z.write(asset,'assets/'+rel,compress_type=zipfile.ZIP_DEFLATED)
 res_dir=src/'resources'
 if res_dir.is_dir():
  for p in sorted(res_dir.rglob('*')):
   if p.is_file():
    rel=p.relative_to(res_dir).as_posix()
    if rel not in z.namelist():
     z.write(p,rel,compress_type=zipfile.ZIP_DEFLATED)
PY

"$align" -p 4 "$lsp_out/resources.apk" "$lsp_out/aligned.apk"
lsp_apk="$out/RiichiCityInject-0.1.3-lsp.36.apk"
lsp_store=${LSP_SIGNING_STORE:-build/local.p12}
if [[ ! -f "$lsp_store" ]]; then
 if [[ -n ${LSP_SIGNING_STORE:-} ]]; then exit 1; fi
 if [[ -f "$lsp_base" ]]; then echo 'Missing signing store for existing baseline' >&2; exit 1; fi
 keytool -genkeypair -keystore build/local.p12 -storepass android -keypass android -alias local -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=RiichiStyle Android Local Build' -storetype PKCS12
fi
java -jar "$bt/lib/apksigner.jar" sign --ks "$lsp_store" --ks-pass pass:android --out "$lsp_apk" "$lsp_out/aligned.apk"
java -jar "$bt/lib/apksigner.jar" verify --verbose "$lsp_apk"
"$align" -c -p 4 "$lsp_apk"
"${aapt[@]}" dump badging "$lsp_apk" | tee "$lsp_out/badging.txt"
python3 tools/verify_lsp.py "$lsp_apk" "$lsp_out/badging.txt" "$bt/lib/apksigner.jar" "$lsp_base"
java -cp "$test_cp" dev.riichistyle.inject.RackReaderTest "$lsp_apk"
java -cp "$test_cp" dev.riichistyle.manager.RackDocumentTest
java -cp "$test_cp" dev.riichistyle.manager.RecordViewTest "$lsp_apk"
java -cp "$test_cp" dev.riichistyle.manager.TablePolicyTest "$lsp_apk"
java -cp "$test_cp" dev.riichistyle.inject.HandTrialTest "$lsp_apk"
sha256sum "$lsp_apk"
