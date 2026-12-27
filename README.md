## Estado de validación — 18 de noviembre de 2026

Las siguientes verificaciones fueron **confirmadas por el desarrollador en su dispositivo Android** (no equivalen a pruebas independientes ni automatizadas):

| Requisito | Estado |
| --- | --- |
| APK instalada y ejecutable | Confirmado por el desarrollador |
| Interfaz futurista y controles | Confirmado por el desarrollador |
| Abrir aplicaciones (al menos YouTube) | Confirmado por el desarrollador |
| Crear alarma desde JARVIS, con etiqueta «JARVIS NEXUS» y confirmación de Android | Confirmado por el desarrollador |
| Qwen responde sin Wi-Fi ni datos móviles | Confirmado por el desarrollador |
| Pruebas de estabilidad en el teléfono | Realizadas satisfactoriamente por el desarrollador; alcance no documentado |
| Instrucciones de compilación | Preparadas y probadas por el desarrollador |
| Licencia del código fuente propio | Pendiente: añadir LICENSE |
| Licencias y atribuciones de llama.cpp, Qwen y otras dependencias | Pendiente de auditoría |
| Revisión de secretos e historial Git antes de publicar | Pendiente |
| Pruebas automatizadas / compilación reproducible en otro equipo | Pendiente |

**Preparación para publicación:** candidato a beta de código abierto, condicionado a completar la licencia, las atribuciones y la revisión de secretos. El repositorio permanece privado hasta autorización explícita para cambiar su visibilidad.

# JARVIS NEXUS

## JARVIS NEXUS 4.0 — Centro de mando nativo en C

La [PR #14](https://github.com/guestpremiun-tech/Jarvis-nexus/pull/14) cambia el lanzador Android a `NativeHubActivity.java`. El reactor se rasteriza en `android/native/jarvis_visual.c` a través de JNI, **sin HTML en la pantalla principal**. Los menús utilizan controles nativos de Android, no WebView.

**Módulos:** ocho accesos orbitales a voz, aplicaciones, alarmas, herramientas, sistema, IA, ajustes y notas. El explorador busca y abre apps instaladas. Las herramientas incluyen linterna, volumen, cámara, calculadora, teléfono, calendario, archivos, Bluetooth y Wi-Fi. Las notas se almacenan de forma privada. La disponibilidad de servicios depende de las apps y permisos instalados.

**Límite actual:** el chat Qwen abre temporalmente la actividad anterior (`MainActivity`, todavía con WebView). La UI de inicio y sus módulos nuevos son nativos, pero todavía no se migró el chat completo.

### Compilar la edición ARM64 con reactor C desde Termux

```bash
cd ~/JARVIS || exit 1
git fetch origin feature/native-c-reactor-hub
git switch --detach FETCH_HEAD
pkg install clang
bash scripts/build-native-c64.sh
cp build/JARVIS-NEXUS-NATIVE.apk ~/storage/downloads/
termux-open ~/storage/downloads/JARVIS-NEXUS-NATIVE.apk
```

El script compila `libjarvis_visual.so` con clang ARM64 y el encabezado JNI de OpenJDK. Requiere conservar el motor Qwen JNI y sus bibliotecas precompiladas en `build/android-libs/arm64-v8a/`, así como el keystore anterior. **No borres `build/`**. La firma debe coincidir con la de tu APK instalada.

La edición universal ligera utiliza la interfaz nativa con dibujo Java de respaldo cuando no incorpora la biblioteca visual C. Las pruebas CI pueden validar esa variante; todavía hacen falta pruebas en dispositivos reales para la edición ARM64.



## JARVIS NEXUS 3.0 — Reactor Core (13 de diciembre de 2026)

La propuesta [PR #13](https://github.com/guestpremiun-tech/Jarvis-nexus/pull/13) incorpora una pantalla inicial **con núcleo circular grande y ocho controles a su alrededor**. Los módulos de chat, apps, alarmas, herramientas, sistema, Qwen, ajustes y comandos permanecen ocultos hasta seleccionarlos; el botón Atrás vuelve al núcleo.

**Nuevas funciones en la APK Android:** consulta de aplicaciones lanzables instaladas con buscador, apertura de las apps seleccionadas, linterna con permiso CAMERA, volumen multimedia, cámara, calculadora, selector de archivos, marcador telefónico, notas locales con guardar/copiar/compartir/borrar, alarmas y temporizadores, telemetría de Android y diagnóstico TTS/JNI.

La lista usa la consulta `ACTION_MAIN + CATEGORY_LAUNCHER` (Android 11+: `<queries>`). No solicita `QUERY_ALL_PACKAGES`, por lo que algunas apps pueden no aparecer según el sistema. Las herramientas requieren apps compatibles y permisos Android. El menú de IA no significa que todas las APK incluyan Qwen: el motor C++ y GGUF son opcionales y la APK universal ligera carece de ambos.

**Instalación ARM64 en Termux (requiere motor nativo y firma ya configurados):**

```bash
cd ~/JARVIS || exit
git fetch origin feature/nexus-reactor-radial-modules
git switch --detach FETCH_HEAD
bash build-jarvis.sh
```

Los scripts no generan binarios JNI automáticamente. No desinstales la APK anterior si necesitás conservar datos y notas; una actualización requiere firmar con la misma clave. Antes de distribuir, probá las funciones en dispositivos reales.



## Revisión de calidad — 5 de diciembre de 2026

La rama `fix/auditoria-android-universal-20261205` parte de la versión Android más reciente, con voz nativa. Corrige riesgos de importación GGUF, límites JNI, scripts de firma y mensajes de diagnóstico; añade pruebas automatizadas de Python, JavaScript, Java y APK ligera. Consultá [el informe de auditoría](docs/AUDITORIA-2026-12-05.md).

**Hay dos métodos de empaquetado distintos:** `build-jarvis.sh` genera el APK ARM64 con motor JNI previamente compilado; `scripts/build-android-universal.sh` genera por defecto una APK ligera instalable en ARM32 y ARM64, **sin Qwen JNI**. El modo nativo universal requiere bibliotecas para ambas arquitecturas. Las mejoras de la auditoría no se han fusionado todavía en `main`; deben probarse primero.



Asistente Android experimental con interfaz HTML/CSS/JavaScript, integración Java (WebView y funciones del teléfono) y motor de IA local C++/llama.cpp mediante JNI. El modelo GGUF puede empaquetarse en la compilación **ARM64 original** si existe `models/jarvis-qwen-0.5b-q4.gguf`. La compilación **universal ligera** omite el modelo y las bibliotecas JNI por defecto; importar un GGUF solo resulta útil cuando el motor nativo está instalado.

> **Estado: en desarrollo.** Se han implementado chat Qwen nativo, importación automática opcional del GGUF y acciones Android mediante intents. La compilación y cada acción requieren validación en dispositivos reales antes de un lanzamiento público.

## Empieza aquí

**[Guía completa para principiantes: aprender, compilar en Termux o PC y personalizar JARVIS](docs/GUIA-DE-COMPILACION.md)**

### Tecnologías

| Tecnología | Para qué sirve |
| --- | --- |
| HTML | Estructura de la interfaz |
| CSS | Diseño futurista |
| JavaScript | Botones, chat y comunicación con Android |
| Java | Aplicación Android, WebView, selector de archivos, voz |
| C++ / JNI | Conecta Java con llama.cpp |
| llama.cpp | Ejecuta modelos GGUF localmente |
| Python | Servidor opcional para el modo Termux/web |

### Compilación rápida (Termux, con entorno ya preparado)

```bash
cd ~/JARVIS
git checkout feature/android-open-apps
bash build-jarvis.sh
```

El script **no descarga ni compila automáticamente** llama.cpp: requiere bibliotecas ARM64 ya preparadas en `build/android-libs/arm64-v8a/`, SDK, herramientas Android y un keystore local. Consulta la guía para preparar todo.

### Funciones Android

La APK puede abrir YouTube, WhatsApp, Chrome y Spotify (si están instaladas), consultar batería y solicitar alarmas, temporizadores, calendario, ajustes y música mediante las aplicaciones del sistema. La ejecución de estas acciones depende de los servicios instalados y puede requerir confirmación. La voz depende de un reconocedor Android disponible; la preferencia por reconocimiento offline no garantiza que funcione sin Internet.

### Comprobaciones antes de publicar

La interfaz Android incluye **DIAGNÓSTICO LOCAL** (comprueba presencia del puente, biblioteca JNI, archivo GGUF y batería) y **LIMPIAR CHAT** (borra el historial de la sesión). El diagnóstico no garantiza que el modelo genere correctamente: se debe probar una respuesta con Wi-Fi y datos móviles desactivados.

Lista de pruebas manuales recomendadas:

1. Instalar la APK actualizada en un dispositivo de prueba; abrir y cerrar la aplicación sin bloqueos.
2. Con el dispositivo sin Internet, enviar varias preguntas a Qwen y comprobar respuestas reales.
3. Probar el temporizador y la alarma, y verificar que Android solicita o aplica la configuración correcta.
4. Probar apertura de aplicaciones instaladas y ausentes.
5. Conceder y denegar permiso de micrófono; comprobar el comportamiento de voz y escucha en segundo plano.
6. Importar un archivo no GGUF y verificar que la aplicación lo rechaza sin reemplazar el modelo funcional.
7. Probar **DIAGNÓSTICO LOCAL** y **LIMPIAR CHAT**; comprobar uso de memoria y consumo de batería.
8. Revisar las licencias de Qwen, llama.cpp y demás dependencias, y agregar un archivo `LICENSE` apropiado para el código propio antes de declararlo open source.

**Advertencia:** los archivos `.so` precompilados del directorio `build/` no se regeneran al ejecutar el script. Los cambios en `android/native/jarvis_llama.cpp` requieren compilar nuevamente la biblioteca JNI. No subir `.env`, claves ni archivos de firma.

### Personalización

Edita `android/assets/index.html` para la interfaz, `android/src/com/jarvis/nexus/` para Android y `android/native/jarvis_llama.cpp` para la integración de IA.

### Seguridad y licencias

No publiques `.env`, tokens, contraseñas, claves privadas, keystores ni modelos sin verificar sus licencias. **Este repositorio todavía no incluye una licencia de código abierto explícita**: antes de anunciarlo como open source hay que elegir y agregar un archivo `LICENSE` y revisar las licencias de las dependencias.

Contribuciones y mejoras son bienvenidas cuando el proyecto esté listo para colaboración.

## AION 4.1 — núcleo Android nativo

La rama aion/native-core-voice parte del núcleo nativo C/Android (no de la pantalla WebView antigua) y conserva el identificador de paquete com.jarvis.nexus para permitir actualizaciones de la instalación existente.

- **Núcleo:** NativeHubActivity + renderizador C/JNI libjarvis_visual.so, con marca AION y centro luminoso/anillos orbitales.
- **Voz local:** sherpa-onnx 2.0.4 + Moonshine Base español cuantizado. AionSpeechEngine captura PCM a 16 kHz y procesa audio localmente; no llama a Android SpeechRecognizer.
- **Síntesis local:** `AionVoiceOutput` genera audio sin conexión mediante VITS y reproduce el WAV localmente. La APK no invoca `android.speech.tts.TextToSpeech`; usa el runtime sherpa-onnx y una voz Piper española `es_AR-daniela-high`. La integración y el adaptador se mantienen en este repositorio, pero el runtime y el modelo de voz son componentes externos con sus propias licencias: no se presentan como tecnología entrenada desde cero por el proyecto.
- **Activación:** transcribe frases y solo acepta «AION»/«AYON» como primer término antes de la orden. Es un detector por transcripción ASR y coincidencia exacta, no un modelo KWS dedicado entrenado para la palabra. La fiabilidad real requiere pruebas en el teléfono.
- **Chat:** Qwen JNI primero; si falla, AionCloudClient consulta el servidor Termux en 127.0.0.1:8000, que intenta Gemini y luego OpenAI usando las claves locales de .env. El servidor debe estar iniciado.
- **Aplicaciones:** accesos directos para Gmail, Drive, Calendar, Maps y Fotos; el listado nativo también muestra las aplicaciones instaladas. Son lanzadores Android, no autorización OAuth ni acceso directo al contenido de las cuentas.
- **Arquitectura:** build-jarvis.sh genera build/AION-ARM64.apk e incluye exclusivamente bibliotecas arm64-v8a, el modelo de voz y las dependencias nativas.

### Preparación y compilación

```bash
cd ~/JARVIS
bash scripts/build-native-c64.sh
```

El flujo prepara sherpa-onnx, Moonshine ASR y el modelo de síntesis AION VOICE si faltan. La compilación también requiere las bibliotecas ARM64 JNI existentes de llama.cpp, Qwen GGUF, SDK Android, R8 y keystore local. Después de compilar:

```bash
mkdir -p ~/storage/downloads
cp build/AION-ARM64.apk ~/storage/downloads/
```

**Validación pendiente:** el código y el flujo de empaquetado están preparados, pero esta rama aún no se ha compilado ni ejecutado en el teléfono. No se declara APK terminada hasta comprobar compilación, instalación/actualización, micrófono, activación AION, síntesis local AION VOICE, RAM/batería, Qwen offline, respaldo Gemini/OpenAI y acciones Android.