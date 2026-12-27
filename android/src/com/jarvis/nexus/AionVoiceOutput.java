package com.jarvis.nexus;

import android.content.Context;
import android.content.res.AssetManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AION VOICE output: offline VITS synthesis and local audio playback.
 * No Android TextToSpeech service or cloud endpoint is used.
 *
 * The application-owned adapter is ours; the inference runtime and voice
 * checkpoint remain third-party open-source components with their licenses.
 */
public final class AionVoiceOutput {
    public interface Listener {
        void onStarted();
        void onFinished();
        void onError(String detail);
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private OfflineTts engine;
    private MediaPlayer player;
    private volatile boolean closed;

    public AionVoiceOutput(Context context) {
        this.context = context.getApplicationContext();
    }

    private synchronized OfflineTts getEngine() throws Exception {
        if (engine != null) return engine;
        File root = new File(context.getFilesDir(), "aion-tts");
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IllegalStateException("No se pudo crear el directorio AION VOICE.");
        }
        copyAssets("aion-tts", root);
        File modelFile = new File(root, "es_AR-daniela-high.onnx");
        File tokensFile = new File(root, "tokens.txt");
        File phonemeData = new File(root, "espeak-ng-data");
        if (!modelFile.isFile() || !tokensFile.isFile() || !phonemeData.isDirectory()) {
            throw new IllegalStateException("Faltan archivos del modelo AION VOICE.");
        }

        OfflineTtsVitsModelConfig vits = OfflineTtsVitsModelConfig.builder()
            .setModel(modelFile.getAbsolutePath())
            .setTokens(tokensFile.getAbsolutePath())
            .setDataDir(phonemeData.getAbsolutePath())
            .build();

        OfflineTtsModelConfig model = OfflineTtsModelConfig.builder()
            .setVits(vits)
            .setNumThreads(1)
            .setDebug(false)
            .setProvider("cpu")
            .build();

        OfflineTtsConfig config = OfflineTtsConfig.builder()
            .setModel(model)
            .setMaxNumSentences(1)
            .build();
        engine = new OfflineTts(config);
        return engine;
    }

    private void copyAssets(String assetPath, File destination) throws Exception {
        AssetManager assets = context.getAssets();
        String[] children = assets.list(assetPath);
        if (children != null && children.length > 0) {
            if (!destination.isDirectory() && !destination.mkdirs()) {
                throw new IllegalStateException("No se pudo crear " + destination);
            }
            for (String child : children) {
                copyAssets(assetPath + "/" + child, new File(destination, child));
            }
            return;
        }
        if (destination.isFile() && destination.length() > 0) return;
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IllegalStateException("No se pudo crear " + parent);
        }
        File temp = new File(destination.getAbsolutePath() + ".tmp");
        try (InputStream in = assets.open(assetPath);
             FileOutputStream out = new FileOutputStream(temp)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            out.getFD().sync();
        }
        if (!temp.renameTo(destination)) {
            temp.delete();
            throw new IllegalStateException("No se pudo copiar " + assetPath);
        }
    }

    public void speak(String text, Listener listener) {
        if (text == null || text.trim().isEmpty() || closed) return;
        worker.execute(() -> {
            File wav = new File(context.getCacheDir(),
                "aion-voice-" + System.nanoTime() + ".wav");
            try {
                OfflineTts tts = getEngine();
                GenerationConfig generation = new GenerationConfig();
                generation.setSid(0);
                generation.setSpeed(1.0f);
                generation.setSilenceScale(0.2f);
                com.k2fsa.sherpa.onnx.GeneratedAudio audio =
                    tts.generateWithConfigAndCallback(
                        text.trim(), generation, samples -> 1);
                if (!audio.save(wav.getAbsolutePath())) {
                    throw new IllegalStateException("Sherpa-ONNX no pudo guardar el audio WAV.");
                }
                if (!wav.isFile() || wav.length() < 44) {
                    throw new IllegalStateException("No se pudo generar el audio WAV.");
                }
                main.post(() -> play(wav, listener));
            } catch (Throwable error) {
                wav.delete();
                notifyError(listener, error.getClass().getSimpleName() + ": " +
                    String.valueOf(error.getMessage()));
            }
        });
    }

    private void play(File wav, Listener listener) {
        if (closed) { wav.delete(); return; }
        stopPlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(wav.getAbsolutePath());
            player.setOnPreparedListener(mp -> {
                if (closed) { stopPlayer(); wav.delete(); return; }
                mp.start();
                if (listener != null) listener.onStarted();
            });
            player.setOnCompletionListener(mp -> {
                stopPlayer();
                wav.delete();
                if (listener != null) listener.onFinished();
            });
            player.setOnErrorListener((mp, what, extra) -> {
                stopPlayer();
                wav.delete();
                notifyError(listener, "Error de reproducción local (" + what + "/" + extra + ").");
                return true;
            });
            player.prepareAsync();
        } catch (Exception error) {
            stopPlayer();
            wav.delete();
            notifyError(listener, error.getClass().getSimpleName() + ": " +
                String.valueOf(error.getMessage()));
        }
    }

    private void notifyError(Listener listener, String detail) {
        if (listener != null) main.post(() -> listener.onError(detail));
    }

    private void stopPlayer() {
        MediaPlayer current = player;
        player = null;
        if (current != null) {
            try { current.stop(); } catch (Exception ignored) {}
            try { current.reset(); } catch (Exception ignored) {}
            current.release();
        }
    }

    public void stop() {
        main.post(this::stopPlayer);
    }

    public void release() {
        if (closed) return;
        closed = true;
        main.post(this::stopPlayer);
        worker.execute(() -> {
            synchronized (AionVoiceOutput.this) {
                if (engine != null) {
                    engine.release();
                    engine = null;
                }
            }
        });
        worker.shutdown();
    }
}
