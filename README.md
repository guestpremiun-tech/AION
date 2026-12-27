## Estado de validación — 18 de noviembre de 2026

Las siguientes verificaciones fueron **confirmadas por el desarrollador en su dispositivo Android** (no equivalen a pruebas independientes ni automatizadas):

| Requisito | Estado |
| --- | --- |
| APK instalada y ejecutable | Confirmado por el desarrollador |
| Interfaz futurista y controles | Confirmado por el desarrollador |
| Abrir aplicaciones (al menos YouTube) | Confirmado por el desarrollador |
| Crear alarma desde JARVIS, con etiqueta «AION» y confirmación de Android | Confirmado por el desarrollador |
| Qwen responde sin Wi-Fi ni datos móviles | Confirmado por el desarrollador |
| Pruebas de estabilidad en el teléfono | Realizadas satisfactoriamente por el desarrollador; alcance no documentado |
| Instrucciones de compilación | Preparadas y probadas por el desarrollador |
| Licencia del código fuente propio | Pendiente: añadir LICENSE |
| Licencias y atribuciones de llama.cpp, Qwen y otras dependencias | Pendiente de auditoría |
| Revisión de secretos e historial Git antes de publicar | Pendiente |
| Pruebas automatizadas / compilación reproducible en otro equipo | Pendiente |

**Preparación para publicación:** candidato a beta de código abierto, condicionado a completar la licencia, las atribuciones y la revisión de secretos. El repositorio permanece privado hasta autorización explícita para cambiar su visibilidad.

# AION

Asistente Android experimental con interfaz HTML/CSS/JavaScript, integración Java (WebView y funciones del teléfono) y motor de IA local C++/llama.cpp mediante JNI. El modelo GGUF puede empaquetarse automáticamente en la APK si existe `models/jarvis-qwen-0.5b-q4.gguf` al compilar; de lo contrario, se admite importación manual.

> **Estado: en desarrollo.** Se han implementado chat Qwen nativo, importación automática opcional del GGUF y acciones Android mediante intents. La compilación y cada acción requieren validación en dispositivos reales antes de un lanzamiento público.

## Empieza aquí

**[Guía completa para principiantes: aprender, compilar en Termux o PC y personalizar AION](docs/GUIA-DE-COMPILACION.md)**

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


## AION Android — voz local y conexiones

La rama `rebirth/aion-voice-engine` incorpora una ruta de reconocimiento de voz local basada en **sherpa-onnx 2.0.4** y el modelo **Moonshine español cuantizado**. El audio se captura con `AudioRecord` y se procesa en el dispositivo; el código Android ya no invoca `SpeechRecognizer` ni depende del servicio de voz de Google para dictado o activación.

- Reconocimiento de frases en español con procesamiento local.
- Activación por transcripción que comienza con «AION» o «AYON», seguida de la orden; si solo se dice la palabra de activación, AION solicita la orden siguiente.
- Segmentación local por nivel de audio y silencio. No es un modelo KWS dedicado entrenado para «AION»: la detección depende de que Moonshine transcriba correctamente esa palabra. Debe probarse con diferentes voces, ruido y acentos antes de considerarla fiable.
- El modelo ASR y las bibliotecas nativas se descargan en Termux con `bash scripts/prepare-aion-voice.sh`; no se guardan binarios grandes en Git.
- La compilación ARM64 empaqueta únicamente `arm64-v8a`, sherpa-onnx, el modelo español, llama.cpp y Qwen. El APK resultante será considerablemente más grande por incluir los dos modelos locales.

### Gemini y OpenAI desde la APK

El chat intenta Qwen local primero. Si el motor o el modelo local fallan, la APK puede llamar al servidor Termux en `127.0.0.1:8000`; ese servidor conserva las claves en `.env` y prueba Gemini y después OpenAI. Para usar el respaldo, el servidor Termux debe estar encendido y las claves deben ser válidas. Las claves no se incluyen en el APK.

### Aplicaciones Google y Android

AION incorpora accesos para abrir Gmail, Drive, Calendar, Maps y Fotos, además de YouTube, WhatsApp, Chrome y Spotify. Son accesos a las aplicaciones instaladas mediante intents de Android; **no equivalen a una conexión OAuth ni conceden acceso al contenido de una cuenta**. Para leer o modificar correo, archivos o eventos mediante las APIs de Google aún hace falta configurar un cliente OAuth, solicitar consentimiento y definir permisos concretos.

### Estado de validación de esta rama

La integración de código y el empaquetado están en desarrollo. No se debe considerar esta rama como APK verificada hasta completar una compilación ARM64 real y probar micrófono, detección «AION», consumo de RAM/batería, Qwen offline, respaldo cloud y apertura de aplicaciones en un dispositivo físico.
