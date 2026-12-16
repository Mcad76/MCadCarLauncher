# MCadCarLauncher

**Launcher Android de coche** creado por **MCad** para radios Android (estilo Car Launcher), con **6 interfaces**, escritorio libre de widgets, velocímetro, música, navegación, diagnóstico OBD2/CANBUS, climatología y **asistente de voz offline**.

- **Paquete:** `com.mcad.carlauncher`
- **Versión:** 1.0.2
- **Android mínimo:** 8.0 (API 26) · **Target:** Android 15 (API 35)
- **Idioma:** Español
- **Autor:** MCad

---

## ✨ Funciones principales

### 6 interfaces (temas) originales
Cada tema pinta su propio fondo artístico con Canvas (arte original, sin personajes ni logotipos con derechos de terceros) y define su paleta, esquinas y tipografía visual:

| Tema | Estilo |
|---|---|
| **Simpsons** | Estética *cartoon* amarilla original (sin personajes protegidos) |
| **Montaña** | Amanecer alpino |
| **Ciudad** | Noche urbana con neón |
| **Piezas de coche** | Taller, acero y aceite |
| **Femenino** | Rosa suave, flores y corazones |
| **Personalizable** | Tu fotografía propia + color de acento a elegir |

Además, puedes asignar **una fotografía propia a cualquier tema** (se recorta centrada y se le aplica un degradado para que los widgets sigan siendo legibles).

### 3 escritorios con widgets libres
Escritorios **Principal**, **Multimedia** y **Vehículo**, con posición y tamaño libres (coordenadas normalizadas):

- **Velocímetro** analógico + digital (escala configurable 120–320 km/h; usa GPS o velocidad OBD2).
- **Reloj y fecha**.
- **Música**: título, artista y controles (biblioteca local o sesiones multimedia externas).
- **Tiempo / temperatura** (Open-Meteo; por GPS o ciudad).
- **Navegación**: brújula, rumbo, coordenadas y botones Maps / Waze / mapa offline.
- **Apps favoritas**: hasta 8 aplicaciones con su icono real.
- **Vehículo OBD2**: RPM, refrigerante, velocidad OBD, combustible, batería y estado CANBUS.
- **Satélites GPS**: en uso/visibles, fix, precisión y coordenadas.
- **Brújula** (rumbo GPS).
- **Batería** del equipo.
- **Accesos rápidos**: navegar, música, voz, apps, coche, ajustes.
- **Asistente de voz**: botón grande para hablar o escucha continua.
- **Mantenimiento**: próxima revisión y kilometraje.

**Personalización total del escritorio:**
- Mantén pulsado un widget para: configurar, mover/redimensionar, aumentar/reducir tamaño, más ancho/estrecho, más alto/bajo o quitarlo.
- Pulsa **✎** (o di «editar escritorio») para entrar en modo edición: **arrastra** widgets con el dedo y **pellizca** para escalarlos; guarda la disposición automáticamente.
- Desliza horizontalmente para cambiar de escritorio.
- Añade o quita widgets desde **＋ Widgets**.
- Ajustes: temas, foto de fondo, color de acento, opacidad de paneles, escala del velocímetro, clima, apps favoritas y restablecer escritorios.

### Música y multimedia
- Biblioteca local (MediaStore) y archivos de audio de USB/almacenamiento (`ACTION_OPEN_DOCUMENT`).
- Reproductor propio con anterior / play-pausa / siguiente.
- Control de **apps externas** que publiquen una `MediaSession` Android (Spotify, radios compatibles…) mediante permiso de acceso a notificaciones.

### Navegación
- **Mapa offline** raster `.mbtiles` importado por el usuario (visor propio con teselas PNG/JPEG/WebP, zoom y marcador GPS).
- Apertura de **Google Maps** y **Waze** si están instalados.
- **Avisos de carretera** locales: importación de GeoJSON (`Point`) y aviso por voz al acercarse a menos de 500 m.

### Vehículo: OBD2 y CANBUS
- **OBD2 externo ELM327 por Bluetooth** con lectura de PIDs estándar: RPM, refrigerante, velocidad, combustible y tensión. Perfiles configurables (marca, modelo, año, motor, protocolo y cabecera/filtro CAN opcionales), importación/exportación JSON.
- **CANBUS integrado de la radio**: detección pasiva de plataforma/decodificador (XY-AUTO/8227L, FYT, Hiworld/TEYES…) y escucha pasiva de broadcasts. Monitor de tramas XY-AUTO opcional.
- **Mantenimiento**: registro de revisiones con avisos por fecha o kilometraje.
- No se inventan datos: si no hay adaptador o señal, los campos aparecen vacíos.

### Burbuja flotante de voz
- Burbuja circular sobre cualquier aplicación (mapa, música, etc.) para abrir el asistente con un toque.
- Se **activa automáticamente al iniciar el launcher** y también **al reiniciar el equipo**.
- Se puede arrastrar a cualquier borde; la posición se guarda.
- Un toque abre la voz; una pulsación larga abre MCadCarLauncher.
- Requiere el permiso de Android **«Mostrar sobre otras aplicaciones»** (`SYSTEM_ALERT_WINDOW`), que el sistema no permite conceder automáticamente. Se solicita la primera vez y puede cambiarse desde Ajustes.

### Voz offline y manos libres
- **Reconocimiento offline con Vosk** (modelo español `vosk-model-small-es-0.42` incluido; se descomprime y copia al almacenamiento privado en el primer inicio).
- Botón de voz: usa el reconocedor de Android si está disponible (con permiso de micrófono).
- **Escucha continua** con frase de activación configurable (por defecto «Hola, coche») mediante servicio en primer plano y notificación persistente. La activación se detecta en los resultados parciales de Vosk para responder antes, sin esperar al silencio.
- **TTS** en español para respuestas, con selección de voz/personalidad si el motor del dispositivo las ofrece. Si el motor aún se está iniciando, la respuesta queda en cola y se pronuncia en cuanto está listo.
- Comandos personalizados (`frase = acción`).

### Comandos de voz incluidos
| Categoría | Ejemplos |
|---|---|
| Navegación | «Abre navegación», «Abre Waze», «Mapa offline», «Satélites» |
| Música | «Abre música», «Pausa», «Reanuda», «Siguiente», «Anterior» |
| Volumen y pantalla | «Sube el volumen», «Baja el volumen», «Silencio», «Más brillo», «Menos brillo» |
| Temas | «Tema Simpsons», «Tema montaña», «Tema ciudad», «Tema piezas», «Tema femenino», «Tema personalizable», «Cambia tema», «Cambiar fondo» |
| Escritorios | «Escritorio uno/dos/tres», «Siguiente escritorio», «Anterior escritorio», «Editar escritorio» |
| Vehículo | «Diagnóstico», «Mantenimiento», «Configurar CANBUS», «Velocímetro», «Clima» |
| Sistema | «Abre <nombre de app>», «Aplicaciones», «Batería», «Hora», «Ajustes», «Teléfono», «Escucha continua», «Detener escucha», «Ayuda» |

---

## 📲 Instalación

1. Descarga el APK desde la sección **[Releases](../../releases)** (o desde los artefactos de GitHub Actions).
2. Activa «Instalar apps desconocidas» para tu explorador/gestor de archivos.
3. Instala el APK. Al abrirlo por primera vez, concede **ubicación** para GPS, satélites y clima, y **micrófono** para la voz.
4. Para usarlo como escritorio del coche: Ajustes Android → Aplicaciones predeterminadas → Inicio → **MCadCarLauncher**. También puedes lanzarlo como una app normal.

> La app no está publicada en Google Play; el APK es de depuración (debug) firmado con la clave de depuración de Android.

### Permisos utilizados
- **Ubicación**: velocidad, rumbo, satélites GNSS, mapa y clima.
- **Micrófono**: reconocimiento de voz y escucha continua.
- **Bluetooth**: conexión con adaptador OBD2 ELM327.
- **Internet**: consulta del tiempo (Open-Meteo).
- **Notificaciones / sesiones multimedia**: control de reproductores externos.
- **Mostrar sobre otras aplicaciones**: burbuja flotante de voz.
- **Inicio del sistema**: reactivar la burbuja tras reiniciar el equipo.
- **Lectura de audio**: biblioteca local de música.

---

## 🛠️ Compilación

El proyecto se compila automáticamente en **GitHub Actions** (`.github/workflows/build.yml`) con JDK 17:

```bash
./gradlew assembleDebug
```

El APK resultante queda en `app/build/outputs/apk/debug/` y en Actions como artefacto `MCadCarLauncher-apk-debug`.

**Stack:** Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.9 · Views Android clásicas · `vosk-android 0.3.75` · `jna 5.18.1`.

### Estructura
```
app/src/main/java/com/mcad/carlauncher/
  MainActivity.kt          # UI, páginas, diálogos, voz, música, OBD2 y comandos
  HomeCanvasView.kt        # Escritorio libre + 13 widgets
  Theme.kt / ThemeArtView.kt # 6 temas y fondos artísticos originales
  SpeedGaugeView.kt / CompassView.kt
  Telemetry.kt             # GPS, GNSS y satélites
  WeatherRepository.kt     # Open-Meteo con caché local
  AppsRepository.kt        # Apps instaladas y favoritas
  VoskWakeService.kt       # Escucha continua offline
  Obd2Client.kt / CanBusProfile.kt
  RadioCanBusDetector.kt / RadioCanBusMonitor.kt / HiworldCanBusMonitor.kt
  OfflineMapView.kt / RoadAlertStore.kt
  MaintenanceStore.kt / ExternalMediaController.kt
app/src/main/assets/vosk-model-small-es-0.42/  # Modelo Vosk español (archivos grandes en .gz)
```

---

## ⚠️ Limitaciones honestas y notas
- **No se ha probado en una radio Android física concreta.** El código está pensado para pantallas de radio (p. ej. 1024×600) y se adapta a móvil/tablet, pero el comportamiento real del CANBUS, del micrófono y del Bluetooth depende del firmware y hardware de cada radio.
- **Clima:** requiere conexión a internet la primera vez; después se muestra el último dato guardado. Open-Meteo es un servicio gratuito de terceros y puede no estar disponible.
- **Voz offline:** el modelo Vosk incluido es pequeño y en español; la precisión depende del micrófono y del ruido del coche. La escucha continua gasta batería y muestra una notificación fija. El reconocedor online y las voces TTS dependen de los servicios instalados en Android.
- **OBD2:** solo funciona con adaptadores ELM327 compatibles emparejados por Bluetooth clásico; la radio debe exponer Bluetooth. Los PIDs estándar no cubren módulos propietarios.
- **CANBUS de la radio:** la lectura es **pasiva** (broadcasts visibles) y la detección de plataforma es orientativa; no se garantiza compatibilidad con un decodificador concreto.
- **Control multimedia externo:** solo funciona con apps que expongan una `MediaSession` y tras conceder el acceso a notificaciones; no controla radios FM del sistema que no publiquen sesión.
- **Mapa offline:** es un visor de teselas MBTiles raster que tú debes descargar e importar; no incluye mapas precargados ni cálculo de rutas sin conexión.
- **Arte de los temas:** los fondos (incluido el estilo *cartoon* amarillo «Simpsons») son ilustraciones originales generadas por código; no incluyen personajes, logos ni imágenes con derechos de terceros.
- **Burbuja flotante:** Android exige que el usuario conceda manualmente el permiso de superposición; la app no puede activarla sin ese permiso. Algunos fabricantes restringen el inicio automático tras reiniciar, por lo que puede ser necesario permitir «Autoarranque» en los ajustes del sistema.
- **APK de depuración:** no está firmado con clave de release ni distribuido en tiendas.

---

## 📄 Licencia

MIT © 2026 **MCad**. Consulta [LICENSE](LICENSE).
