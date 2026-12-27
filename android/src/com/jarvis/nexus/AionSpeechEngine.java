package com.jarvis.nexus;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local Spanish speech recognition. Audio is captured and decoded on-device;
 * no Android SpeechRecognizer / Google speech service is used.
 */
public final class AionSpeechEngine {
    public interface Listener {
        void onReady();
        void onResult(String text);
        void onWake();
        void onCommand(String text);
        void onError(String message);
        default boolean isBusy() { return false; }
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_SAMPLES = 320; // 20 ms
    private final Context context;
    private volatile boolean running;
    private volatile AudioRecord recorder;
    private volatile Thread worker;
    private OfflineRecognizer recognizer;

    public AionSpeechEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    private synchronized OfflineRecognizer getRecognizer() throws Exception {
        if (recognizer != null) return recognizer;
        File directory = new File(context.getFilesDir(), "aion-voice");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IllegalStateException("No se pudo crear el directorio del modelo de voz.");
        }
        copyAssetIfMissing("aion-voice/encoder_model.ort", new File(directory, "encoder_model.ort"));
        copyAssetIfMissing("aion-voice/decoder_model_merged.ort", new File(directory, "decoder_model_merged.ort"));
        copyAssetIfMissing("aion-voice/tokens.txt", new File(directory, "tokens.txt"));

        OfflineMoonshineModelConfig moonshine = OfflineMoonshineModelConfig.builder()
            .setEncoder(new File(directory, "encoder_model.ort").getAbsolutePath())
            .setMergedDecoder(new File(directory, "decoder_model_merged.ort").getAbsolutePath())
            .build();
        OfflineModelConfig model = OfflineModelConfig.builder()
            .setMoonshine(moonshine)
            .setTokens(new File(directory, "tokens.txt").getAbsolutePath())
            .setNumThreads(2)
            .setProvider("cpu")
            .setDebug(false)
            .build();
        OfflineRecognizerConfig config = OfflineRecognizerConfig.builder()
            .setFeatureConfig(FeatureConfig.builder().setSampleRate(SAMPLE_RATE).setFeatureDim(80).build())
            .setOfflineModelConfig(model)
            .setDecodingMethod("greedy_search")
            .build();
        recognizer = new OfflineRecognizer(config);
        return recognizer;
    }

    private void copyAssetIfMissing(String asset, File destination) throws Exception {
        if (destination.isFile() && destination.length() > 1024) return;
        File temporary = new File(destination.getAbsolutePath() + ".tmp");
        try (InputStream in = context.getAssets().open(asset);
             FileOutputStream out = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            out.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) throw new IllegalStateException("No se pudo reemplazar " + asset);
        if (!temporary.renameTo(destination)) throw new IllegalStateException("No se pudo instalar " + asset);
    }

    public void listenOnce(final Listener listener) {
        if (!stopAndJoin()) {
            listener.onError("El motor de voz anterior todavía está finalizando.");
            return;
        }
        running = true;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    getRecognizer();
                    listener.onReady();
                    String text = transcribeUtterance();
                    if (running && text != null && !text.trim().isEmpty()) listener.onResult(text.trim());
                    else if (running) listener.onError("No se detectó una frase. Inténtalo de nuevo.");
                } catch (Exception error) {
                    if (running) listener.onError("Reconocimiento local: " + error.getClass().getSimpleName());
                } finally {
                    running = false;
                    recorder = null;
                }
            }
        }, "AION-Local-ASR");
        worker.start();
    }

    public void startWakeLoop(final Listener listener) {
        if (!stopAndJoin()) {
            listener.onError("El motor de voz anterior todavía está finalizando.");
            return;
        }
        running = true;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                boolean awaitingCommand = false;
                try {
                    getRecognizer();
                    listener.onReady();
                    while (running) {
                        if (listener.isBusy()) { Thread.sleep(250L); continue; }
                        String text = transcribeUtterance();
                        if (!running || text == null || text.trim().isEmpty()) continue;
                        String normalized = normalize(text);
                        Matcher wake = Pattern.compile("^(aion|ayon)(?:\\s+|$)").matcher(normalized);
                        if (wake.find()) {
                            String command = normalized.substring(wake.end()).trim();
                            if (command.isEmpty()) {
                                awaitingCommand = true;
                                listener.onWake();
                                Thread.sleep(1300L);
                            } else {
                                awaitingCommand = false;
                                listener.onCommand(command);
                            }
                        } else if (awaitingCommand) {
                            awaitingCommand = false;
                            listener.onCommand(normalized);
                        }
                    }
                } catch (Exception error) {
                    if (running) listener.onError("Motor local de voz: " + error.getClass().getSimpleName());
                } finally {
                    stopRecorder();
                    running = false;
                }
            }
        }, "AION-Wake-ASR");
        worker.start();
    }

    private String transcribeUtterance() throws Exception {
        OfflineRecognizer engine = getRecognizer();
        int minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBytes <= 0) throw new IllegalStateException("AudioRecord no está disponible.");
        AudioRecord audio = new AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            Math.max(minBytes * 2, FRAME_SAMPLES * 4));
        if (audio.getState() != AudioRecord.STATE_INITIALIZED) {
            audio.release();
            throw new IllegalStateException("No se pudo abrir el micrófono.");
        }
        recorder = audio;
        short[] frame = new short[FRAME_SAMPLES];
        float[] collected = new float[SAMPLE_RATE * 8];
        int used = 0;
        long speechStarted = 0;
        long lastVoiceAt = 0;
        long startedAt = android.os.SystemClock.elapsedRealtime();
        try {
            audio.startRecording();
            while (running && android.os.SystemClock.elapsedRealtime() - startedAt < 8000L) {
                int count = audio.read(frame, 0, frame.length);
                if (count <= 0) continue;
                long energy = 0;
                for (int i = 0; i < count; i++) energy += Math.abs((int) frame[i]);
                long average = energy / count;
                long now = android.os.SystemClock.elapsedRealtime();
                if (average > 520) {
                    if (speechStarted == 0) speechStarted = now;
                    lastVoiceAt = now;
                }
                if (speechStarted != 0) {
                    int copy = Math.min(count, collected.length - used);
                    for (int i = 0; i < copy; i++) collected[used + i] = frame[i] / 32768.0f;
                    used += copy;
                    if (used >= collected.length || (now - lastVoiceAt > 1050L && now - speechStarted > 450L)) break;
                } else if (now - startedAt > 2200L) {
                    break;
                }
            }
        } finally {
            try { audio.stop(); } catch (Exception ignored) {}
            audio.release();
            recorder = null;
        }
        if (!running || used < SAMPLE_RATE / 4) return "";
        float[] samples = new float[used];
        System.arraycopy(collected, 0, samples, 0, used);
        OfflineStream stream = engine.createStream();
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE);
            engine.decode(stream);
            return engine.getResult(stream).getText();
        } finally {
            stream.release();
        }
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value.toLowerCase(java.util.Locale.ROOT), Normalizer.Form.NFD)
            .replaceAll("[\\p{M}]", "")
            .replaceAll("[^a-z0-9\\s]", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private void stopRecorder() {
        AudioRecord audio = recorder;
        recorder = null;
        if (audio != null) {
            try { audio.stop(); } catch (Exception ignored) {}
            try { audio.release(); } catch (Exception ignored) {}
        }
    }

    public void stop() {
        running = false;
        stopRecorder();
        Thread current = worker;
        worker = null;
        if (current != null && current != Thread.currentThread()) current.interrupt();
    }

    private boolean stopAndJoin() {
        Thread current = worker;
        stop();
        if (current != null && current != Thread.currentThread()) {
            try { current.join(5000L); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
            return !current.isAlive();
        }
        return true;
    }

    private synchronized void releaseRecognizer() {
        if (recognizer != null) {
            recognizer.release();
            recognizer = null;
        }
    }

    public void release() {
        Thread current = worker;
        if (stopAndJoin()) {
            releaseRecognizer();
        } else if (current != null) {
            new Thread(new Runnable() {
                @Override public void run() {
                    try { current.join(); }
                    catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                    releaseRecognizer();
                }
            }, "AION-ASR-release").start();
        }
    }
}
