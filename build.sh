#!/usr/bin/env bash
# Orange NES+SNES — una APK, dos núcleos libretro libres:
#   NES  = FCEUmm (GPL-2.0)        https://github.com/libretro/libretro-fceumm
#   SNES = bsnes-mercury (GPL-3.0) https://github.com/libretro/bsnes-mercury
# Requiere JDK 17, Android SDK 35/build-tools 35 y NDK r26.
set -euo pipefail
cd "$(dirname "$0")"; ROOT="$PWD"; WORK="${WORK:-$ROOT/.build}"; mkdir -p "$WORK"
export PATH="$JAVA_HOME/bin:$PATH"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64 x86}"

# 1) Núcleos (fuente pública, licencias en docs/LICENCIAS.md y assets)
[ -d "$WORK/fceumm/.git" ] || git clone --depth 1 https://github.com/libretro/libretro-fceumm.git "$WORK/fceumm"
[ -d "$WORK/bsnes/.git" ] || git clone --depth 1 https://github.com/libretro/bsnes-mercury.git "$WORK/bsnes"
echo "FCEUmm $(git -C "$WORK/fceumm" rev-parse HEAD)"
echo "bsnes-mercury $(git -C "$WORK/bsnes" rev-parse HEAD)"
cp "$WORK/bsnes/LICENSE" app/src/main/assets/LICENSE-bsnes-mercury.txt || true
cp "$WORK/fceumm/Copying" app/src/main/assets/LICENSE-FCEUmm.txt

# REUSE_LIBS=1: reutiliza libfceumm/libbsnes/liborange ya compiladas en
# .build/apk/lib (pulido solo Java; recompilar núcleos satura la máquina).
if [ "${REUSE_LIBS:-}" = "1" ]; then
  for ABI in $ABIS; do
    for lib in libfceumm.so libbsnes.so liborange.so; do
      [ -f "$WORK/apk/lib/$ABI/$lib" ] || {
        echo "REUSE_LIBS=1 pero falta $lib de $ABI en $WORK/apk/lib"; exit 1; }
    done
  done
  echo "Reutilizando núcleos existentes (sin recompilar FCEUmm/bsnes)"
else
rm -rf "$WORK/apk"; mkdir -p "$WORK/apk/lib"
for ABI in $ABIS; do
  echo "=== NES FCEUmm $ABI ==="
  (cd "$WORK/fceumm/jni" && "$ANDROID_NDK_HOME/ndk-build" -j"$(nproc)" HAVE_HDPACK=1 \
     APP_ABI="$ABI" APP_PLATFORM=android-24 APP_OPTIM=release NDK_PROJECT_PATH=. \
     APP_BUILD_SCRIPT=./Android.mk NDK_APPLICATION_MK=./Application.mk)
  mkdir -p "$WORK/apk/lib/$ABI"
  cp "$(find "$WORK/fceumm/jni/libs/$ABI" -name '*.so' | head -1)" "$WORK/apk/lib/$ABI/libfceumm.so"

  # Parche Orange: bsnes-mercury libretro cortaba id>11 y el multitap
  # (jugadores 3/4, ids 12..47) nunca recibía botones.
  sed -i 's/if(id > 11) return 0;/if(id > 47) return 0;/' "$WORK/bsnes/target-libretro/libretro.cpp"
  echo "=== SNES bsnes-mercury $ABI ==="
  (cd "$WORK/bsnes/target-libretro/jni" && "$ANDROID_NDK_HOME/ndk-build" -j"$(nproc)" \
     APP_ABI="$ABI" APP_PLATFORM=android-24 APP_OPTIM=release NDK_PROJECT_PATH=. \
     APP_BUILD_SCRIPT=./Android.mk NDK_APPLICATION_MK=./Application.mk)
  cp "$(find "$WORK/bsnes/target-libretro/jni/libs/$ABI" -name '*.so' | head -1)" "$WORK/apk/lib/$ABI/libbsnes.so"

  echo "=== Puente Orange $ABI ==="
  case "$ABI" in
    arm64-v8a) TRIPLE=aarch64-linux-android24;;
    armeabi-v7a) TRIPLE=armv7a-linux-androideabi24;;
    x86_64) TRIPLE=x86_64-linux-android24;;
    x86) TRIPLE=i686-linux-android24;;
  esac
  "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" \
    --target="$TRIPLE" -O3 -DNDEBUG -fPIC -shared -Wl,-z,max-page-size=16384 \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    app/src/main/cpp/orange_bridge.c -o "$WORK/apk/lib/$ABI/liborange.so" -ldl -llog
  for so in "$WORK/apk/lib/$ABI"/*.so; do
    "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "$so" || true
  done
done
fi

# 2) Recursos + Java -> dex
BT="$ANDROID_HOME/build-tools/35.0.0"; PLATFORM="$ANDROID_HOME/platforms/android-35/android.jar"
rm -rf "$WORK/classes" "$WORK/gen"; mkdir -p "$WORK/classes"
"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets "$WORK/res.zip" \
  --java "$WORK/gen" --min-sdk-version 24 --target-sdk-version 35
find app/src/main/java "$WORK/gen" -name '*.java' > "$WORK/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$PLATFORM" -d "$WORK/classes" @"$WORK/sources.txt"
"$BT/d8" --lib "$PLATFORM" --min-api 24 --output "$WORK" $(find "$WORK/classes" -name '*.class')

# 3) Empaquetar (resources.arsc y .so sin comprimir), alinear y firmar
cp "$WORK/unsigned.apk" "$WORK/orange.apk"
(cd "$WORK" && zip -q orange.apk classes.dex && zip -q -r orange.apk apk/lib)
python3 - "$WORK" <<'PY'
import zipfile, shutil, sys, os
os.chdir(sys.argv[1])
src=zipfile.ZipFile('orange.apk'); out=zipfile.ZipFile('orange2.apk','w',zipfile.ZIP_DEFLATED)
for item in src.infolist():
    name=item.filename[4:] if item.filename.startswith('apk/') else item.filename
    comp=zipfile.ZIP_STORED if name.endswith('.so') or name=='resources.arsc' else zipfile.ZIP_DEFLATED
    out.writestr(zipfile.ZipInfo(name),src.read(item.filename),compress_type=comp)
out.close(); src.close(); shutil.move('orange2.apk','orange.apk')
PY
"$BT/zipalign" -f -p 4 "$WORK/orange.apk" "$WORK/orange-aligned.apk"
KEYSTORE="${ORANGE_KEYSTORE:-$HOME/workspace/orange-nes-snes-signing/orange-nes-snes.p12}"
if [ -n "${ORANGE_KEYSTORE_PASSWORD:-}" ]; then PASS="$ORANGE_KEYSTORE_PASSWORD";
else PASS="$(cat "$HOME/workspace/orange-nes-snes-signing/password.txt")"; fi
VERSION="$(grep -o 'android:versionName="[^"]*"' app/src/main/AndroidManifest.xml | cut -d'"' -f2)"
OUT="$ROOT/Orange-NES-SNES-v$VERSION.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-type PKCS12 --ks-pass "pass:$PASS" \
  --key-pass "pass:$PASS" --out "$OUT" "$WORK/orange-aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT" | grep -E "DN:|SHA-256"
"$BT/zipalign" -c -p 4 "$OUT"
python3 - "$OUT" $ABIS <<'PY'
import sys,zipfile
z=zipfile.ZipFile(sys.argv[1]); names=z.namelist()
for abi in sys.argv[2:]:
    for lib in ("libfceumm.so","libbsnes.so","liborange.so"):
        assert f"lib/{abi}/{lib}" in names, f"Falta lib/{abi}/{lib}"
bad=[i.filename for i in z.infolist() if (i.filename=="resources.arsc" or i.filename.endswith(".so"))
     and i.compress_type!=zipfile.ZIP_STORED]
assert not bad,bad
print("APK universal OK:",", ".join(sys.argv[2:]))
PY
cp "$OUT" "$ROOT/orange.apk"
ls -lh "$OUT"; echo "APK listo: $OUT"
