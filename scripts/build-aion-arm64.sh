#!/usr/bin/env bash
# AION — APK nativa ARM64 exclusiva. Requiere llama.cpp JNI y modelo GGUF.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
BUILD="$ROOT/build"
SDK="${JARVIS_ANDROID_JAR:-$HOME/android-sdk/android.jar}"
JAVA_API="${JARVIS_JAVA_API:-$PREFIX/share/java/android.jar}"
R8_JAR="${JARVIS_R8_JAR:-$ROOT/tools/r8.jar}"
KEY="${JARVIS_KEYSTORE:-$BUILD/jarvis-debug.keystore}"
LIB_ROOT="${JARVIS_NATIVE_LIB_ROOT:-$BUILD/android-libs}"
MODEL="${AION_MODEL:-$ROOT/models/jarvis-qwen-0.5b-q4.gguf}"
SHERPA_DIR="$BUILD/sherpa-onnx"
VOICE_DIR="$ROOT/models/aion-voice"
OUT="$BUILD/AION-ARM64.apk"
ABI="arm64-v8a"

for cmd in aapt2 javac java jar zip zipalign apksigner unzip mktemp bash; do
  command -v "$cmd" >/dev/null 2>&1 || { echo "Falta herramienta: $cmd" >&2; exit 1; }
done
for f in "$SDK" "$JAVA_API" "$R8_JAR" "$KEY" "$MODEL" android/AndroidManifest.xml android/assets/index.html; do
  test -s "$f" || { echo "Falta archivo necesario: $f" >&2; exit 1; }
done
test "$(head -c 4 "$MODEL")" = "GGUF" || { echo "Modelo GGUF inválido." >&2; exit 1; }
if [ ! -s "$SHERPA_DIR/classes.jar" ] || [ ! -s "$VOICE_DIR/encoder_model.ort" ] ||
   [ ! -s "$VOICE_DIR/decoder_model_merged.ort" ] || [ ! -s "$VOICE_DIR/tokens.txt" ]; then
  echo "Preparando reconocimiento local español (sherpa-onnx)..."
  bash scripts/prepare-aion-voice.sh
fi
test -s "$SHERPA_DIR/classes.jar" || { echo "Falta sherpa-onnx classes.jar." >&2; exit 1; }
for lib in libonnxruntime.so libsherpa-onnx-c-api.so libsherpa-onnx-cxx-api.so libsherpa-onnx-jni.so; do
  test -s "$SHERPA_DIR/$ABI/$lib" || { echo "Falta sherpa ARM64: $lib" >&2; exit 1; }
done
for f in encoder_model.ort decoder_model_merged.ort tokens.txt; do
  test -s "$VOICE_DIR/$f" || { echo "Falta modelo ASR español: $f" >&2; exit 1; }
done
for lib in libjarvis_llama.so libllama.so libggml.so libggml-base.so libggml-cpu.so libc++_shared.so; do
  test -s "$LIB_ROOT/$ABI/$lib" || { echo "Falta $ABI/$lib. No se generará una APK falsa o sin motor local." >&2; exit 1; }
done

mkdir -p "$BUILD"
STAGE="$(mktemp -d "$BUILD/aion-arm64-stage.XXXXXXXX")"
trap 'echo "Archivos intermedios: $STAGE"' EXIT
mkdir -p "$STAGE/classes" "$STAGE/dex" "$STAGE/assets" "$STAGE/lib/$ABI"
echo "[1/7] Compilando código Android..."
find android/src -name '*.java' -print > "$STAGE/sources.txt"
test -s "$STAGE/sources.txt"
javac -g:none -source 8 -target 8 -bootclasspath "$JAVA_API" -classpath "$SHERPA_DIR/classes.jar" -d "$STAGE/classes" @"$STAGE/sources.txt"
(cd "$STAGE/classes" && jar cf "$STAGE/classes.jar" .)

echo "[2/7] Generando DEX..."
java -Xmx768m -cp "$R8_JAR" com.android.tools.r8.D8 --lib "$SDK" --min-api 26 --output "$STAGE/dex" "$STAGE/classes.jar" "$SHERPA_DIR/classes.jar"
test -s "$STAGE/dex/classes.dex"

echo "[3/7] Empaquetando interfaz AION y modelo local..."
cp -R android/assets/. "$STAGE/assets/"
cp "$MODEL" "$STAGE/assets/jarvis-qwen.gguf"
mkdir -p "$STAGE/assets/aion-voice"
cp "$VOICE_DIR/encoder_model.ort" "$VOICE_DIR/decoder_model_merged.ort" "$VOICE_DIR/tokens.txt" "$STAGE/assets/aion-voice/"
if [ -s "$VOICE_DIR/LICENSE" ]; then cp "$VOICE_DIR/LICENSE" "$STAGE/assets/aion-voice/"; fi

echo "[4/7] Incluyendo únicamente bibliotecas ARM64..."
cp "$LIB_ROOT/$ABI/"*.so "$STAGE/lib/$ABI/"
cp -n "$SHERPA_DIR/$ABI/"*.so "$STAGE/lib/$ABI/"
if command -v llvm-strip >/dev/null 2>&1; then
  for f in "$STAGE/lib/$ABI/"*.so; do llvm-strip --strip-debug "$f"; done
fi

echo "[5/7] Construyendo paquete..."
aapt2 link -o "$STAGE/resources.apk" --manifest android/AndroidManifest.xml -I "$SDK" -A "$STAGE/assets"
cp "$STAGE/resources.apk" "$STAGE/unsigned.apk"
(cd "$STAGE/dex" && zip -q -9 -u "$STAGE/unsigned.apk" classes.dex)
(cd "$STAGE" && zip -q -0 -u "$STAGE/unsigned.apk" lib/"$ABI"/*.so)

echo "[6/7] Alineando y firmando..."
zipalign -f -p 4 "$STAGE/unsigned.apk" "$STAGE/aligned.apk"
apksigner sign --ks "$KEY" --ks-key-alias jarvis --out "$OUT" "$STAGE/aligned.apk"

echo "[7/7] Verificando firma, ABI y modelo..."
apksigner verify --verbose "$OUT"
unzip -Z1 "$OUT" | grep -Fqx AndroidManifest.xml
unzip -Z1 "$OUT" | grep -Fqx classes.dex
unzip -Z1 "$OUT" | grep -Fqx assets/index.html
unzip -Z1 "$OUT" | grep -Fqx assets/jarvis-qwen.gguf
unzip -Z1 "$OUT" | grep -Fqx assets/aion-voice/encoder_model.ort
unzip -Z1 "$OUT" | grep -Fqx assets/aion-voice/decoder_model_merged.ort
unzip -Z1 "$OUT" | grep -Fqx assets/aion-voice/tokens.txt
unzip -Z1 "$OUT" | grep -Fqx "lib/$ABI/libsherpa-onnx-jni.so"
unzip -Z1 "$OUT" | grep -Fqx "lib/$ABI/libonnxruntime.so"
unzip -Z1 "$OUT" | grep -Fqx "lib/$ABI/libjarvis_llama.so"
if unzip -Z1 "$OUT" | grep -Eq '^lib/armeabi-v7a/'; then
  echo "Error: el APK contiene bibliotecas ARM32." >&2; exit 1
fi
echo "APK AION ARM64 generada: $OUT"
echo "ABI incluida: $ABI (sin ARM32)"
echo "Motor llama.cpp JNI y modelo GGUF incluidos."
echo "Motor sherpa-onnx y modelo ASR español incluidos."
