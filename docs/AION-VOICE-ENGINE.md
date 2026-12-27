# AION Voice Engine — fase 1

## Cambios realizados

Esta rama endurece el servicio de activación heredado antes de reemplazarlo por el motor local de palabras clave de AION.

- Prefiere `SpeechRecognizer.createOnDeviceSpeechRecognizer()` en Android 12 o posterior cuando el dispositivo declara soporte.
- Conserva un fallback del servicio de reconocimiento del sistema en dispositivos sin reconocimiento local.
- Usa `EXTRA_PREFER_OFFLINE` y ventanas de silencio más cortas para reducir sesiones colgadas.
- Añade retroceso exponencial (2,5 s hasta 30 s) ante errores del proveedor, en vez de reinicios rápidos.
- Destruye y libera cada instancia del reconocedor antes de crear otra.
- Evita activaciones repetidas mediante un intervalo de enfriamiento.
- Reconoce la palabra exacta AION (también AYON/AYÓN y JARVIS como alias de transición), evitando coincidencias dentro de otras palabras.
- Espera la finalización real de TextToSpeech y añade un margen acústico antes de volver a escuchar; incluye un límite de seguridad si TTS no devuelve callback.

## Limitación importante

Android `SpeechRecognizer` sigue siendo un servicio proporcionado por el dispositivo. La implementación puede enviar audio a un servicio remoto y la documentación de Android advierte que no está diseñada para reconocimiento continuo de bajo consumo. La opción on-device solo se usa si Android informa que está disponible; no se debe afirmar que todos los dispositivos tienen reconocimiento offline.

## Siguiente fase: motor local real de palabra clave

La arquitectura objetivo separa dos tareas:

1. **Wake-word local:** captura de audio mediante `AudioRecord` y detector de palabra clave pequeño que funciona en el dispositivo, sin abrir el reconocedor de Google continuamente.
2. **Dictado bajo demanda:** activar el reconocedor solo después de detectar AION, con timeout, cancelación y estado de UI explícitos.

El detector local debe ser un módulo nativo independiente con modelo de palabra clave versionado, permisos explícitos, control de batería y botón visible para detener la escucha. La integración del modelo y las bibliotecas nativas todavía no está incluida en esta fase.

## Pruebas pendientes en dispositivo

- Confirmar si el teléfono ofrece reconocimiento on-device.
- Medir consumo de batería y memoria en Android Go.
- Verificar que el audio de TTS no reactive el detector.
- Probar ruido ambiente, silencios, interrupciones y cambio de idioma.
- Probar inicio/detención del servicio y revocación del permiso de micrófono.

No marcar el motor como terminado hasta completar estas pruebas en un teléfono real.
