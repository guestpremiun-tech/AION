#!/data/data/com.termux/files/usr/bin/bash
# JARVIS NEXUS - APK Android ARM64 con motor local precompilado
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
OUT="$ROOT/build"
SDK="${JARVIS_ANDROID_JAR:-$HOME/android-sdk/android.jar}"
JAVA_API="${JARVIS_JAVA_API:-$HOME/android-sdk/android.jar}"
LIBS="$OUT/android-libs/arm64-v8a"
KEY="${JARVIS_KEYSTORE:-$OUT/jarvis-debug.keystore}"
APK="$OUT/AION-ARM64.apk"
MODEL="$ROOT/models/jarvis-qwen-0.5b-q4.gguf"
ASSET_STAGE="$OUT/bundled-assets"
SHERPA_DIR="$OUT/sherpa-onnx"
VOICE_DIR="$ROOT/models/aion-voice"

for tool in aapt2 javac java jar zip zipalign apksigner unzip; do
  command -v "$tool" >/dev/null || { echo "Falta herramienta: $tool"; exit 1; }
done
for f in "$SDK" "$JAVA_API" android/AndroidManifest.xml android/assets/index.html; do
  test -f "$f" || { echo "Falta archivo: $f"; exit 1; }
done
test -f "$KEY" || { echo "Falta keystore: $KEY"; exit 1; }
test -f "$ROOT/tools/r8.jar" || { echo "Falta tools/r8.jar (D8 8.6.17)"; exit 1; }
for lib in libjarvis_llama.so libllama.so libggml.so libggml-base.so libggml-cpu.so libc++_shared.so; do
  test -s "$LIBS/$lib" || { echo "Falta biblioteca JNI ARM64: $lib"; exit 1; }
done
if [ ! -s "$SHERPA_DIR/classes.jar" ] || [ ! -s "$VOICE_DIR/encoder_model.ort" ] ||
   [ ! -s "$VOICE_DIR/decoder_model_merged.ort" ] || [ ! -s "$VOICE_DIR/tokens.txt" ] ||
   [ ! -s "$ROOT/models/aion-tts/es_AR-daniela-high.onnx" ] ||
   [ ! -s "$ROOT/models/aion-tts/tokens.txt" ] || [ ! -d "$ROOT/models/aion-tts/espeak-ng-data" ]; then
  echo "Preparando sherpa-onnx y reconocimiento español..."
  bash scripts/prepare-aion-voice.sh
fi
for lib in libonnxruntime.so libsherpa-onnx-jni.so; do
  test -s "$SHERPA_DIR/arm64-v8a/$lib" || { echo "Falta sherpa ARM64: $lib"; exit 1; }
done
test -s "$SHERPA_DIR/classes.jar" || { echo "Falta sherpa-onnx classes.jar"; exit 1; }
for f in encoder_model.ort decoder_model_merged.ort tokens.txt; do
  test -s "$VOICE_DIR/$f" || { echo "Falta modelo ASR español: $f"; exit 1; }
done
test -s android/assets/index.html || { echo "Falta la interfaz Android"; exit 1; }
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk-stage/lib/arm64-v8a"
rm -rf "$OUT/classes" "$OUT/dex" "$OUT/apk-stage"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk-stage/lib/arm64-v8a"

echo "[1/7] Compilando Java y API sherpa-onnx..."
find android/src -name '*.java' -print > "$OUT/java-sources.txt"
test -s "$OUT/java-sources.txt" || { echo "No hay fuentes Java"; exit 1; }
javac -g:none --release 8 -classpath "$JAVA_API:$SHERPA_DIR/classes.jar" -d "$OUT/classes" @"$OUT/java-sources.txt"

echo "[2/7] Generando DEX..."
(cd "$OUT/classes" && jar cf "$OUT/jarvis-classes.jar" .)
# Usar D8 8.6.17: la version D8 3.3.20-dev de Termux falla con MainActivity$1.class.
java -Xmx512m -cp "$ROOT/tools/r8.jar" com.android.tools.r8.D8 \
  --lib "$SDK" --min-api 26 --output "$OUT/dex" "$OUT/jarvis-classes.jar" "$SHERPA_DIR/classes.jar"
test -s "$OUT/dex/classes.dex"

echo "[3/7] Empaquetando interfaz, Qwen y Moonshine español..."
rm -rf "$ASSET_STAGE"
mkdir -p "$ASSET_STAGE"
cp -R android/assets/. "$ASSET_STAGE/"
if [ -f "$MODEL" ]; then
  # Evita integrar por error un archivo pequeño que no sea un GGUF.
  MAGIC="$(head -c 4 "$MODEL")"
  [ "$MAGIC" = "GGUF" ] || { echo "El archivo no tiene cabecera GGUF: $MODEL"; exit 1; }
  MODEL_SIZE="$(wc -c < "$MODEL")"
  [ "$MODEL_SIZE" -ge 50000000 ] || { echo "Modelo sospechosamente pequeño: $MODEL_SIZE bytes"; exit 1; }
  cp "$MODEL" "$ASSET_STAGE/jarvis-qwen.gguf"
  echo "Incluyendo modelo GGUF ($MODEL_SIZE bytes) en la APK."
else
  echo "Modelo Qwen no encontrado: se mantiene importación manual."
fi
mkdir -p "$ASSET_STAGE/aion-voice"
cp "$VOICE_DIR/encoder_model.ort" "$VOICE_DIR/decoder_model_merged.ort" "$VOICE_DIR/tokens.txt" "$ASSET_STAGE/aion-voice/"
if [ ! -s "$ROOT/models/aion-tts/es_AR-daniela-high.onnx" ] || [ ! -s "$ROOT/models/aion-tts/tokens.txt" ] || [ ! -d "$ROOT/models/aion-tts/espeak-ng-data" ]; then
  echo "Falta el modelo de síntesis AION VOICE. Ejecuta scripts/prepare-aion-voice.sh." >&2; exit 1
fi
mkdir -p "$ASSET_STAGE/aion-tts"
cp -R "$ROOT/models/aion-tts/." "$ASSET_STAGE/aion-tts/"
if [ -s "$VOICE_DIR/LICENSE" ]; then cp "$VOICE_DIR/LICENSE" "$ASSET_STAGE/aion-voice/"; fi
aapt2 link -o "$OUT/jarvis-base-fresh.apk" --manifest android/AndroidManifest.xml -I "$SDK" -A "$ASSET_STAGE"
cp "$OUT/jarvis-base-fresh.apk" "$OUT/jarvis-unsealed.apk"
(cd "$OUT/dex" && zip -q -0 -u "$OUT/jarvis-unsealed.apk" classes.dex)

echo "[4/7] Agregando bibliotecas llama.cpp, reactor C y sherpa ARM64..."
cp "$LIBS"/*.so "$OUT/apk-stage/lib/arm64-v8a/"
cp -n "$SHERPA_DIR/arm64-v8a/"*.so "$OUT/apk-stage/lib/arm64-v8a/"
(cd "$OUT/apk-stage" && zip -q -0 -u "$OUT/jarvis-unsealed.apk" lib/arm64-v8a/*.so)

echo "[5/7] Construyendo y alineando paquete..."
zipalign -f -p 4 "$OUT/jarvis-unsealed.apk" "$OUT/jarvis-aligned.apk"
# Solicita la contrasena sin escribirla en el script, logs ni argumentos.
SIGNED="$OUT/JARVIS-NEXUS-NATIVE.candidate.apk"
apksigner sign --ks "$KEY" --ks-key-alias jarvis --out "$SIGNED" "$OUT/jarvis-aligned.apk"
apksigner verify --verbose "$SIGNED"
zipalign -c -p 4 "$SIGNED"
echo "[6/7] Verificando firma, contenido y ABI..."
unzip -Z1 "$SIGNED" > "$OUT/jarvis-entries.txt"
grep -Fqx 'assets/index.html' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin interfaz"; exit 1; }
grep -Fqx 'classes.dex' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin DEX"; exit 1; }
grep -Fqx 'lib/arm64-v8a/libjarvis_llama.so' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin JNI"; exit 1; }
grep -Fqx 'lib/arm64-v8a/libjarvis_visual.so' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin núcleo C"; exit 1; }
grep -Fqx 'lib/arm64-v8a/libsherpa-onnx-jni.so' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin sherpa"; exit 1; }
grep -Fqx 'lib/arm64-v8a/libonnxruntime.so' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin ONNX Runtime"; exit 1; }
grep -Fqx 'assets/aion-voice/encoder_model.ort' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin encoder español"; exit 1; }
grep -Fqx 'assets/aion-voice/decoder_model_merged.ort' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin decoder español"; exit 1; }
grep -Fqx 'assets/aion-voice/tokens.txt' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin tokens ASR"; exit 1; }
grep -Fqx 'assets/aion-tts/es_AR-daniela-high.onnx' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin modelo AION VOICE"; exit 1; }
grep -Fqx 'assets/aion-tts/tokens.txt' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin tokens TTS"; exit 1; }
if grep -Eq '^lib/armeabi-v7a/' "$OUT/jarvis-entries.txt"; then
  echo "Error: se detectaron bibliotecas ARM32 en el APK." >&2; exit 1
fi
if [ -f "$MODEL" ]; then
  grep -Fqx 'assets/jarvis-qwen.gguf' "$OUT/jarvis-entries.txt" || { echo "Error: APK sin Qwen integrado"; exit 1; }
fi
mv -f "$SIGNED" "$APK"

echo "[7/7] APK terminada:"
ls -lh "$APK"
echo "Para copiarla a Descargas:"
echo 'cp build/AION-ARM64.apk ~/storage/downloads/'
echo "Motor de voz local sherpa-onnx/Moonshine español incluido; ABI ARM64 exclusiva."
echo "Nota: firma y contenido verificados; falta prueba real de voz, Qwen y cloud en Android."
