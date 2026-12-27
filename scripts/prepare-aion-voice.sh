#!/usr/bin/env bash
# Descarga sherpa-onnx ARM64 y el modelo Moonshine español para reconocimiento local.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
BUILD="$ROOT/build"
SHERPA="$BUILD/sherpa-onnx"
VOICE="$ROOT/models/aion-voice"
TMP="$BUILD/aion-voice-prepare"
VERSION="v2.0.4"
JVM_JAR_URL="https://jitpack.io/com/github/k2-fsa/sherpa-onnx/sherpa-onnx-jvm/$VERSION/sherpa-onnx-jvm-$VERSION.jar"
ANDROID_LIBS_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/$VERSION/sherpa-onnx-$VERSION-android.tar.bz2"
MODEL_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-base-es-quantized-2026-02-27.tar.bz2"
TTS_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_AR-daniela-high.tar.bz2"
TTS="$ROOT/models/aion-tts"

for cmd in curl tar find dirname; do
  command -v "$cmd" >/dev/null 2>&1 || { echo "Falta herramienta: $cmd" >&2; exit 1; }
done
mkdir -p "$BUILD" "$VOICE"
rm -rf "$TMP"
mkdir -p "$TMP/native" "$TMP/model"

if [ ! -s "$SHERPA/classes.jar" ] || [ ! -s "$SHERPA/arm64-v8a/libsherpa-onnx-jni.so" ]; then
  echo "[VOZ 1/3] Descargando API Java y bibliotecas Android ARM64 sherpa-onnx $VERSION..."
  curl -fL --retry 3 "$JVM_JAR_URL" -o "$TMP/sherpa-onnx-jvm.jar"
  curl -fL --retry 3 "$ANDROID_LIBS_URL" -o "$TMP/sherpa-onnx-android.tar.bz2"
  tar -xjf "$TMP/sherpa-onnx-android.tar.bz2" -C "$TMP/native"
  test -s "$TMP/sherpa-onnx-jvm.jar"
  JNI_LIBRARY="$(find "$TMP/native" -type f -path "*/arm64-v8a/libsherpa-onnx-jni.so" -print -quit)"
  test -n "$JNI_LIBRARY" || { echo "El paquete Android no contiene libsherpa-onnx-jni.so para arm64-v8a." >&2; exit 1; }
  NATIVE_LIB_DIR="$(dirname "$JNI_LIBRARY")"
  test -s "$NATIVE_LIB_DIR/libonnxruntime.so" || { echo "Falta libonnxruntime.so junto al JNI." >&2; exit 1; }
  rm -rf "$SHERPA"
  mkdir -p "$SHERPA/arm64-v8a"
  cp "$TMP/sherpa-onnx-jvm.jar" "$SHERPA/classes.jar"
  cp "$NATIVE_LIB_DIR/"*.so "$SHERPA/arm64-v8a/"
fi

if [ ! -s "$VOICE/encoder_model.ort" ] || [ ! -s "$VOICE/decoder_model_merged.ort" ] || [ ! -s "$VOICE/tokens.txt" ]; then
  echo "[VOZ 2/3] Descargando modelo español Moonshine (aprox. 63 MB)..."
  curl -fL --retry 3 "$MODEL_URL" -o "$TMP/moonshine-es.tar.bz2"
  tar -xjf "$TMP/moonshine-es.tar.bz2" -C "$TMP/model"
  MODEL_DIR="$TMP/model/sherpa-onnx-moonshine-base-es-quantized-2026-02-27"
  test -s "$MODEL_DIR/encoder_model.ort"
  test -s "$MODEL_DIR/decoder_model_merged.ort"
  test -s "$MODEL_DIR/tokens.txt"
  cp "$MODEL_DIR/encoder_model.ort" "$VOICE/"
  cp "$MODEL_DIR/decoder_model_merged.ort" "$VOICE/"
  cp "$MODEL_DIR/tokens.txt" "$VOICE/"
  cp "$MODEL_DIR/LICENSE" "$VOICE/" 2>/dev/null || true
fi

if [ ! -s "$TTS/es_AR-daniela-high.onnx" ] || [ ! -s "$TTS/tokens.txt" ] || [ ! -d "$TTS/espeak-ng-data" ]; then
  echo "[VOZ TTS] Descargando modelo español rioplatense Piper VITS..."
  mkdir -p "$TMP/tts"
  curl -fL --retry 3 "$TTS_URL" -o "$TMP/tts/piper-es-ar.tar.bz2"
  tar -xjf "$TMP/tts/piper-es-ar.tar.bz2" -C "$TMP/tts"
  TTS_SOURCE="$TMP/tts/vits-piper-es_AR-daniela-high"
  test -s "$TTS_SOURCE/es_AR-daniela-high.onnx"
  test -s "$TTS_SOURCE/tokens.txt"
  test -d "$TTS_SOURCE/espeak-ng-data"
  rm -rf "$TTS"
  mkdir -p "$TTS"
  cp -R "$TTS_SOURCE/." "$TTS/"
fi

echo "[VOZ 3/3] Verificando arquitectura y modelo..."
for lib in libonnxruntime.so libsherpa-onnx-jni.so; do
  test -s "$SHERPA/arm64-v8a/$lib" || { echo "Falta biblioteca ARM64: $lib" >&2; exit 1; }
done
for f in encoder_model.ort decoder_model_merged.ort tokens.txt; do
  test -s "$VOICE/$f" || { echo "Falta modelo de voz: $f" >&2; exit 1; }
done
rm -rf "$TMP"
echo "Motor sherpa-onnx preparado para ARM64."
echo "Reconocimiento español preparado en models/aion-voice/."\necho "Síntesis local AION VOICE preparada en models/aion-tts/."
