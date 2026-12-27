package com.jarvis.nexus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.media.AudioManager;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraAccessException;
import java.text.SimpleDateFormat;
import java.util.Date;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.Locale;

public class WakeService extends Service implements RecognitionListener {
    public static final String STOP = "com.jarvis.nexus.STOP_WAKE";
    private static final String CHANNEL = "jarvis_wake";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean running;
    private boolean speaking;
    private boolean awaitingCommand;
    private String flashlightCameraId;
    private boolean flashlightOn;
    private Runnable speechFailsafe;
    private int retryDelayMs = 2500;
    private long lastWakeAt;
    private static final long WAKE_DEBOUNCE_MS = 2200;
    private final Runnable commandTimeout = new Runnable() {
        @Override public void run() { awaitingCommand = false; }
    };
    private final Runnable retry = new Runnable() {
        @Override public void run() { listen(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL, "AION: escucha local", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .createNotificationChannel(channel);
        }
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    int language = tts.setLanguage(new Locale("es", "PY"));
                    if (language < TextToSpeech.LANG_AVAILABLE) tts.setLanguage(new Locale("es"));
                    tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String id) {}
                        @Override public void onDone(String id) {
                            handler.post(new Runnable() {
                                @Override public void run() { finishSpeech(); }
                            });
                        }
                        @Override public void onError(String id) {
                            handler.post(new Runnable() {
                                @Override public void run() { finishSpeech(); }
                            });
                        }
                    });
                }
            }
        });
    }

    private Notification notification() {
        Intent stop = new Intent(this, WakeService.class).setAction(STOP);
        PendingIntent pending = PendingIntent.getService(this, 1, stop,
            PendingIntent.FLAG_UPDATE_CURRENT |
            (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("AION")
            .setContentText("Escucha en dispositivo activa. Toca Detener para apagar.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Detener", pending)
            .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            running = true;
            startForeground(42, notification());
            listen();
        }
        return START_NOT_STICKY;
    }

    private void listen() {
        if (!running || speaking) return;
        handler.removeCallbacks(retry);
        if (Build.VERSION.SDK_INT < 31) {
            scheduleRetry(30000);
            return;
        }
        try {
            releaseRecognizer();
            // No usar el reconocedor genérico: exige la API on-device de Android.
            java.lang.reflect.Method availableMethod =
                SpeechRecognizer.class.getMethod(
                    "isOnDeviceRecognitionAvailable",
                    android.content.Context.class);
            Object available = availableMethod.invoke(null, this);
            if (!Boolean.TRUE.equals(available)) {
                scheduleRetry(30000);
                return;
            }
            java.lang.reflect.Method createMethod =
                SpeechRecognizer.class.getMethod(
                    "createOnDeviceSpeechRecognizer",
                    android.content.Context.class);
            recognizer = (SpeechRecognizer) createMethod.invoke(null, this);
            recognizer.setRecognitionListener(this);
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-PY");
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L);
            recognizer.startListening(i);
        } catch (Exception e) {
            releaseRecognizer();
            scheduleRetry(nextRetryDelay());
        }
    }

    private void rearm() { rearmAfter(1800); }

    private int nextRetryDelay() {
        int delay = retryDelayMs;
        retryDelayMs = Math.min(30000, retryDelayMs * 2);
        return delay;
    }

    private void scheduleRetry(long delayMs) {
        if (!running || speaking) return;
        handler.removeCallbacks(retry);
        handler.postDelayed(retry, Math.max(1200L, delayMs));
    }

    private void rearmAfter(long delayMs) {
        if (running && !speaking) scheduleRetry(delayMs);
    }

    private void releaseRecognizer() {
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    private String setFlashlight(boolean enabled) {
        if (Build.VERSION.SDK_INT < 23) return "La linterna no está disponible en esta versión de Android.";
        CameraManager cameras = (CameraManager) getSystemService(CAMERA_SERVICE);
        if (cameras == null) return "No pude acceder a la linterna.";
        try {
            if (flashlightCameraId == null) {
                for (String id : cameras.getCameraIdList()) {
                    Boolean hasFlash = cameras.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (Boolean.TRUE.equals(hasFlash)) {
                        flashlightCameraId = id;
                        break;
                    }
                }
            }
            if (flashlightCameraId == null) return "Este dispositivo no tiene una linterna compatible.";
            cameras.setTorchMode(flashlightCameraId, enabled);
            flashlightOn = enabled;
            return enabled ? "Linterna encendida." : "Linterna apagada.";
        } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
            return "No pude cambiar la linterna. Puede estar ocupada por otra aplicación.";
        }
    }

    private String openKnownApp(String normalized) {
        String app = null;
        String packageName = null;
        if (normalized.contains("youtube")) {
            app = "YouTube"; packageName = "com.google.android.youtube";
        } else if (normalized.contains("whatsapp")) {
            app = "WhatsApp"; packageName = "com.whatsapp";
        } else if (normalized.contains("chrome")) {
            app = "Chrome"; packageName = "com.android.chrome";
        } else if (normalized.contains("spotify")) {
            app = "Spotify"; packageName = "com.spotify.music";
        } else if (normalized.contains("gmail") || normalized.contains("correo")) {
            app = "Gmail"; packageName = "com.google.android.gm";
        } else if (normalized.contains("drive")) {
            app = "Google Drive"; packageName = "com.google.android.apps.docs";
        } else if (normalized.contains("calendar") || normalized.contains("calendario")) {
            app = "Google Calendar"; packageName = "com.google.android.calendar";
        } else if (normalized.contains("maps") || normalized.contains("mapas")) {
            app = "Google Maps"; packageName = "com.google.android.apps.maps";
        } else if (normalized.contains("fotos") || normalized.contains("photos")) {
            app = "Google Fotos"; packageName = "com.google.android.apps.photos";
        } else if (normalized.contains("ajustes") || normalized.contains("configuracion")) {
            try {
                Intent settings = new Intent(android.provider.Settings.ACTION_SETTINGS);
                settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(settings);
                return "Abriendo ajustes.";
            } catch (Exception e) {
                return "No pude abrir los ajustes.";
            }
        }
        if (packageName == null) return "No reconozco esa aplicación todavía.";
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch == null) return "No encuentro " + app + " instalada.";
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            return "Abriendo " + app + ".";
        } catch (Exception e) {
            return "Android no permitió abrir " + app + " desde segundo plano.";
        }
    }

    private String handleCommand(String phrase) {
        String normalized = java.text.Normalizer.normalize(
            phrase.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replaceAll("[\\p{M}]", "");
        if (normalized.startsWith("abre ") || normalized.startsWith("abrir ") ||
            normalized.startsWith("abri ") || normalized.startsWith("inicia ") ||
            normalized.startsWith("ejecuta ")) {
            return openKnownApp(normalized);
        }
        if (normalized.contains("linterna") || normalized.contains("flash")) {
            if (normalized.contains("enciende") || normalized.contains("prende") ||
                normalized.contains("activa")) return setFlashlight(true);
            if (normalized.contains("apaga") || normalized.contains("desactiva")) return setFlashlight(false);
            return "Di enciende la linterna o apaga la linterna.";
        }
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (normalized.contains("volumen") || normalized.contains("silencia") ||
            normalized.contains("sin sonido") || normalized.contains("mute")) {
            if (audio == null) return "No pude acceder al volumen.";
            int stream = AudioManager.STREAM_MUSIC;
            int current = audio.getStreamVolume(stream);
            int max = audio.getStreamMaxVolume(stream);
            if (normalized.contains("silencia") || normalized.contains("sin sonido") ||
                normalized.contains("mute")) {
                audio.setStreamVolume(stream, 0, 0);
                return "He silenciado el volumen multimedia.";
            }
            if (normalized.contains("sube") || normalized.contains("aumenta") ||
                normalized.contains("mas volumen")) {
                audio.setStreamVolume(stream, Math.min(max, current + Math.max(1, max / 10)), 0);
                return "He subido el volumen multimedia.";
            }
            if (normalized.contains("baja") || normalized.contains("reduce") ||
                normalized.contains("menos volumen")) {
                audio.setStreamVolume(stream, Math.max(0, current - Math.max(1, max / 10)), 0);
                return "He bajado el volumen multimedia.";
            }
            return "El volumen multimedia está en el nivel " + current + " de " + max + ".";
        }
        if (normalized.contains("bateria") || normalized.contains("cuanta carga")) {
            Intent battery = registerReceiver(
                null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) return "No pude consultar la batería.";
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0) return "No pude consultar la batería.";
            return "Tu batería está al " + Math.round(level * 100f / scale) + " por ciento.";
        }
        if (normalized.contains("hora")) {
            String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
            return "Son las " + time;
        }
        return "Todavía no tengo esa orden disponible.";
    }

    private void finishSpeech() {
        if (speechFailsafe != null) handler.removeCallbacks(speechFailsafe);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!running) return;
                speaking = false;
                rearmAfter(1400);
            }
        }, 1200L);
    }

    private void sayThenListen(String answer) {
        speaking = true;
        handler.removeCallbacks(retry);
        if (speechFailsafe != null) handler.removeCallbacks(speechFailsafe);
        speechFailsafe = new Runnable() {
            @Override public void run() {
                if (running && speaking) finishSpeech();
            }
        };
        handler.postDelayed(speechFailsafe, 12000L);
        if (tts == null || tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null,
            "aion_reply_" + android.os.SystemClock.elapsedRealtime()) == TextToSpeech.ERROR) {
            finishSpeech();
        }
    }

    @Override public void onResults(Bundle results) {
        ArrayList<String> phrases = results.getStringArrayList(
            SpeechRecognizer.RESULTS_RECOGNITION);
        if (awaitingCommand) {
            awaitingCommand = false;
            handler.removeCallbacks(commandTimeout);
            if (phrases != null && !phrases.isEmpty()) {
                sayThenListen(handleCommand(phrases.get(0)));
            } else rearm();
            return;
        }
        boolean detected = false;
        String inlineCommand = "";
        if (phrases != null) for (String phrase : phrases) {
            String lower = phrase.toLowerCase(Locale.ROOT);
            String[] wakeWords = {"aion", "ayon", "ayón"};
            for (String wakeWord : wakeWords) {
                int pos = lower.indexOf(wakeWord);
                if (pos < 0) continue;
                int end = pos + wakeWord.length();
                boolean leftBoundary = pos == 0 || !Character.isLetterOrDigit(lower.charAt(pos - 1));
                boolean rightBoundary = end == lower.length() || !Character.isLetterOrDigit(lower.charAt(end));
                if (leftBoundary && rightBoundary) {
                    detected = true;
                    inlineCommand = phrase.substring(end).trim();
                    break;
                }
            }
            if (detected) break;
        }
        if (detected) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastWakeAt < WAKE_DEBOUNCE_MS) { rearmAfter(1200); return; }
            lastWakeAt = now;
            retryDelayMs = 2500;
            if (!inlineCommand.isEmpty()) {
                sayThenListen(handleCommand(inlineCommand));
            } else {
                awaitingCommand = true;
                handler.removeCallbacks(commandTimeout);
                handler.postDelayed(commandTimeout, 12000);
                sayThenListen("Te escucho");
            }
        } else rearm();
    }

    @Override public void onError(int error) {
        releaseRecognizer();
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            rearmAfter(5000);
        } else {
            rearmAfter(nextRetryDelay());
        }
    }
    @Override public void onEndOfSpeech() {}
    @Override public void onReadyForSpeech(Bundle params) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rmsdB) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onPartialResults(Bundle partialResults) {}
    @Override public void onEvent(int eventType, Bundle params) {}

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        releaseRecognizer();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
