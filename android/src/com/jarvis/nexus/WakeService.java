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
import android.speech.tts.TextToSpeech;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.Locale;

public class WakeService extends Service {
    public static final String STOP = "com.jarvis.nexus.STOP_WAKE";
    private static final String CHANNEL = "jarvis_wake";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AionSpeechEngine voiceEngine;
    private TextToSpeech tts;
    private boolean running;
    private boolean speaking;
    private String flashlightCameraId;
    private boolean flashlightOn;
    private Runnable speechFailsafe;
    private final Runnable commandTimeout = new Runnable() {
        @Override public void run() { awaitingCommand = false; }
    };
    @Override public void onCreate() {
        super.onCreate();
        voiceEngine = new AionSpeechEngine(this);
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
        if (!running || voiceEngine == null) return;
        voiceEngine.startWakeLoop(new AionSpeechEngine.Listener() {
            @Override public void onReady() {}
            @Override public void onResult(String text) {}
            @Override public void onWake() { sayThenListen("Te escucho"); }
            @Override public void onCommand(String text) { sayThenListen(handleCommand(text)); }
            @Override public void onError(String detail) {
                if (!running) return;
                handler.postDelayed(new Runnable() {
                    @Override public void run() { listen(); }
                }, 5000L);
            }
            @Override public boolean isBusy() { return speaking; }
        });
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
        speaking = false;
    }

    private void sayThenListen(String answer) {
        speaking = true;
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

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (voiceEngine != null) {
            voiceEngine.release();
            voiceEngine = null;
        }
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
