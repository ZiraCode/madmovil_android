<div align="center">

<img src="docs/logo.png" width="112" alt="Icono de MadMovil">

# MadMovil para Android

**El transporte público de Madrid en tiempo real, en una app Android gratuita y privada.**<br>
Autobuses de la EMT, interurbanos y urbanos, Metro, Metro Ligero y Cercanías.<br>
Sin anuncios. Sin rastreo. Sin cuentas.

[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)](#requisitos)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](#tecnología)
[![Sin anuncios](https://img.shields.io/badge/anuncios-ninguno-8A4A2B)](#lo-que-no-hace)
[![Sin cuentas](https://img.shields.io/badge/cuentas-ninguna-8A4A2B)](#privacidad)
[![Idiomas](https://img.shields.io/badge/idiomas-2-8A4A2B)](#idiomas)
[![Licencia: MIT](https://img.shields.io/badge/licencia-MIT-8A4A2B)](LICENSE)
[![Código 100 % escrito por IA](https://img.shields.io/badge/c%C3%B3digo-100%25%20escrito%20por%20IA-8A5CF6)](#desarrollo)

[English](README.md) · **Español**

</div>

---

## Por qué MadMovil

Madrid tiene cinco redes de transporte y otras tantas apps y webs para
seguirlas. MadMovil las junta en un solo sitio, y es la compañera Android de
[madmovil.es](https://www.madmovil.es):

- 🚌 **Todas las redes** — autobuses urbanos de la EMT, interurbanos y urbanos del Consorcio (CRTM), Metro, Metro Ligero y Cercanías de Renfe.
- ⏱️ **Tiempo real** — llegadas que se refrescan cada 30 segundos, con los tiempos teóricos bien marcados.
- 🔔 **Pensada para el móvil** — aviso de llegada que suena con la pantalla apagada, widget para la pantalla de inicio y accesos directos a tus paradas.
- 🔒 **Privada** — sin anuncios, sin analítica, sin cuentas y sin Google Play Services.
- 🌍 **Código abierto** — licencia MIT, como el [API](https://github.com/ZiraCode/madmovil_server) y la [web](https://github.com/ZiraCode/madmovil_web).

## Qué hace

- **Ficha de parada**: llegadas en tiempo real, horario del día (CRTM), todas
  las líneas de la parada con su próximo paso, transbordos cercanos, filtro
  por línea, grado de accesibilidad y precio del sencillo. "Compartir" envía
  el enlace de la web.
- **Favoritos** en el inicio con sus próximas llegadas, agrupadas por línea y
  destino; ponles nombre, elige sus líneas y ordénalos arrastrando.
- **Cerca de ti**: las paradas más próximas de todas las redes; la ubicación
  solo se pide al pulsar el botón.
- **Búsqueda** de líneas y paradas de todas las redes.
- **Ficha de línea**: sentidos, diagrama de paradas, horario, frecuencias
  (Metro) y avisos del servicio.
- **Mapa** (MapLibre, con teselas propias de MadMovil): el recorrido de una
  línea, las paradas de una zona y los vehículos que van hacia una parada.
- **Aviso de llegada**: toca una llegada, elige cuántos minutos antes y el
  móvil suena y vibra cuando tu autobús o tren está cerca, también con la
  pantalla apagada. En Android 16 la cuenta atrás pide mostrarse como
  Live Update.
- **Widget** "Parada favorita" con sus tres próximas llegadas, y **accesos
  directos** a las paradas que más abres (o ancla cualquier parada al
  escritorio).
- **Precios**: billetes y tarifas del Consorcio, Metro y Cercanías.
- **Sincroniza tus favoritos** con la web y tus otros móviles, con cifrado de
  extremo a extremo, o pásalos con el mismo archivo de copia que la web.
- **Sin conexión**: el último tablón sigue a la vista si se va la red.
- **Tablets**: en una tablet apaisada, las fichas de parada y de línea llevan
  el mapa al lado.
- Tema claro y oscuro, TalkBack, letra hasta el 200 % y objetivos táctiles de
  48 dp.

## Lo que NO hace

- ❌ Sin anuncios, compras dentro de la app ni avisos de "valora la app"
- ❌ Sin analítica, telemetría ni informes de errores
- ❌ Sin cuentas de usuario, sin Google Play Services, sin Firebase
- ❌ Sin ubicación en segundo plano: solo cuando pides las paradas cercanas o
  abres un mapa
- ❌ Sin copia de tus datos en la nube (la transferencia de móvil a móvil de
  Android sí puede pasar tus favoritos a un móvil nuevo)

## Privacidad

Tus favoritos y ajustes se quedan en tu móvil. La app solo habla con los
servidores de MadMovil (`api.madmovil.es` y sus teselas de mapa) por HTTPS y,
solo al crear un código de sincronización, con Cloudflare Turnstile, la
comprobación anti-bots.

- **Ubicación**: se envía como coordenadas solo cuando buscas paradas
  cercanas; nunca se guarda.
- **Sincronización** (opcional): tus favoritos se cifran en el móvil con una
  clave derivada de tu código de 24 caracteres; el servidor solo guarda un
  bloque que no puede leer.
- **Identificador**: las peticiones llevan un identificador anónimo que cambia
  cada día, solo para repartir con justicia la cuota del API.

Lee la [política de privacidad](https://ziracode.github.io/madmovil/privacidad.html) completa.

## Requisitos

Android **7.0 (API 24)** o posterior. El mapa necesita OpenGL ES 3.0; en los
móviles que no lo tienen se ocultan los botones del mapa y todo lo demás
funciona.

## Idiomas

La app sigue el idioma del móvil: **English** (por defecto) y **Español**. En
Android 13 o posterior puedes elegir el idioma solo para esta app en los
ajustes del sistema. Los nombres de paradas, los avisos y los nombres de los
billetes llegan de los operadores, en español.

## Descarga

Muy pronto en Google Play. Mientras tanto puedes compilarla desde el código.

## Compilar

Necesitas **JDK 17** y el **SDK de Android (plataforma 36)**; Android Studio
trae los dos.

```bash
git clone https://github.com/ZiraCode/madmovil_android.git
cd madmovil_android

./gradlew assembleDebug        # macOS / Linux
gradlew.bat assembleDebug      # Windows
```

El APK de depuración queda en `app/build/outputs/apk/debug/app-debug.apk`.
Instálalo en un móvil conectado con:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Tests

```bash
./gradlew testDebugUnitTest          # tests unitarios en la JVM
./gradlew lintDebug                  # lint de Android
./gradlew connectedDebugAndroidTest  # tests de humo (Espresso) en un emulador
```

Los tests unitarios cubren las reglas del dominio (aviso de llegada, mezcla
de favoritos, cifrado con un vector generado por la web, precios, colores de
las líneas y su contraste) y el contrato del API, con fixtures capturados del
API real (`tools/capture-fixtures.ps1`). Los tests de humo hablan con el API
real y solo comprueban que cada pantalla se abre; lánzalos con las
animaciones del emulador desactivadas.

<details>
<summary>Compilación firmada de release</summary>

`./gradlew bundleRelease` genera el bundle de Play con R8 y reducción de
recursos. Los datos de firma se leen de variables de entorno
(`MADMOVIL_STORE_FILE`, `MADMOVIL_STORE_PASSWORD`, `MADMOVIL_KEY_ALIAS`,
`MADMOVIL_KEY_PASSWORD`) o, si faltan, de un fichero `keystore.properties` en
la raíz del proyecto (ignorado por git). Sin ellos, el release se compila sin
firmar.

</details>

## Tecnología

| | |
|---|---|
| Lenguaje | Kotlin 2.2, corrutinas |
| Interfaz | Android Views + ViewBinding, Material 3 (DayNight), paleta propia a partir de `#8A4A2B` |
| Red | [OkHttp](https://square.github.io/okhttp/) 5 + kotlinx.serialization |
| Mapas | [MapLibre Native](https://maplibre.org/) 13 (OpenGL ES), PMTiles de `tiles.madmovil.es` |
| Ubicación | `LocationManager` de Android (sin Play Services) |
| Objetivo | minSdk 24 · targetSdk 36 · Java 17 |

Sin Jetpack Compose, sin Retrofit, sin Room y sin framework de inyección de
dependencias: el kit clásico de Views y una lista corta y cerrada de
bibliotecas mantienen la app ligera en móviles antiguos.

## Proyectos relacionados

| | |
|---|---|
| [madmovil_server](https://github.com/ZiraCode/madmovil_server) | El API abierto de MadMovil (Cloudflare Workers) |
| [madmovil_web](https://github.com/ZiraCode/madmovil_web) | La web, [madmovil.es](https://www.madmovil.es) |

## Desarrollo

MadMovil para Android lo ha hecho un pequeño equipo de personas e IA:

| Papel | Quién |
|---|---|
| Dirección del proyecto | [ZiraCode](https://ziracode.github.io) |
| Desarrollo | **Claude** (Anthropic) |

ZiraCode marcó los objetivos y las decisiones de diseño y probó la app en
móviles reales, y **el 100 % del código lo ha escrito Claude**. El API y la
web que usa se hicieron aparte (ver sus repositorios).

## Licencia

Publicada con la [licencia MIT](LICENSE). Los datos de transporte (EMT, CRTM,
Renfe) son de sus titulares y llegan a la app a través del
[API de MadMovil](https://github.com/ZiraCode/madmovil_server). Datos del
mapa © colaboradores de OpenStreetMap, mapa base de Protomaps. Dependencias
principales: OkHttp, MapLibre Native y AndroidX (Apache-2.0 o BSD-2-Clause);
iconos de Material Symbols (Apache-2.0).

---

<div align="center">
<sub>Hecho por <a href="https://ziracode.github.io">ZiraCode</a></sub>
</div>
