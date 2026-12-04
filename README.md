# Podcast para Android y Garmin

El objetivo es preparar varias listas de podcasts en Android o la web, elegir cuáles llevar a Garmin y retomar un episodio después de una salida sin el móvil.

Para retomar el desarrollo desde otro equipo o cuenta, consulta la [guía de continuidad](CONTINUIDAD.md) y el [estado de las funciones](FUNCIONES.md).

## Biblioteca y playlists

En Android 0.9.0 y en la web, abre **Biblioteca local → Importar de Podcast Addict**. El OPML añade suscripciones a las que ya sigues. Exporta cada playlist como M3U desde su menú en Podcast Addict e impórtala para conservar el orden de los episodios con URL de audio. Para archivos locales, usa el selector de audio de Android. La copia integral `.backup` contiene más datos y requiere un importador propio. [Exportación M3U](https://github.com/AntennaPod/MigrationScripts) · [Copia integral de Podcast Addict](https://podcastaddict.com/faq/20)

En Android 0.8.0, abre una playlist y pulsa **Añadir carpeta de audio** para cargar y recordar la carpeta. Usa **Actualizar carpeta** cuando añadas más audios directamente dentro de ella. La actualización incorpora archivos nuevos y deja las entradas anteriores en la playlist. **Cambiar carpeta de audio** permite elegir otra ubicación. El archivo, la carpeta y el progreso de escucha quedan en ese móvil. Elige archivos almacenados en el móvil para escuchar en modo avión.

En Android y en la web, **Ordenar** guarda un nuevo orden de reproducción por título, fecha, programa o estado de escucha. Puedes ajustar posiciones después con **Subir** y **Bajar**. En **Global**, un gesto completo a la derecha mueve el episodio a **Correr** y uno a la izquierda lo quita de Global.

La [web](https://eduardocvk.github.io/podcast/) se publica desde `main:/docs` en GitHub Pages. El proyecto de Android en `android/` incluye esa misma interfaz dentro del APK, con acceso directo a feeds RSS públicos por HTTPS desde el móvil.

Desde la versión 0.2.0 de Android y de la web, **Novedades** reúne los episodios recientes de los podcasts que sigues. Al entrar, revisa los feeds que llevan más de 24 horas sin consultar. También puedes pulsar **Actualizar**. En cada episodio puedes pulsar **Escuchar**, ajustar la velocidad o marcarlo como escuchado. La app guarda el punto de reproducción en ese dispositivo. Al escuchar desde una playlist, pasa al siguiente episodio de la lista. Desde Android 0.30.0, al terminar un episodio se retira de esa playlist y se conserva en el historial. En el reproductor ampliado, pulsa la velocidad en la parte superior para ajustarla de 0,5× a 2×.

En Android 0.3.0, pulsa **Descargar** en un episodio y espera a que **Descargas** lo muestre como disponible sin conexión. Puedes reproducirlo desde allí, desde una playlist o desde la ficha del podcast. El episodio se añade a Global al iniciar la descarga. Puedes elegir otra lista en **Configuración → Descargas**. Al terminar de escuchar un episodio se borra su descarga y se conserva la marca de escuchado. También puedes usar **Quitar descarga** para liberar espacio. La aplicación conserva el episodio, las playlists y el punto de escucha. Los archivos los guarda Android en el móvil o la web en el navegador que hizo la descarga. La descarga web requiere que el editor permita acceder a su archivo desde el navegador.

Desde Android 0.4.0 y en la web, abre **Biblioteca local → Crear biblioteca compartida**. Luego, en **Biblioteca compartida → Ver código privado**, copia el código y pégalo en el otro dispositivo mediante **Biblioteca local → Usar un código**. Las suscripciones, listas y posiciones se sincronizan mientras la app está abierta y hay conexión. El menú incluye **Sincronizar ahora** para forzar una consulta. Guarda el código en privado: quien lo tenga puede leer y editar la biblioteca compartida.

Desde Android 0.5.0, al iniciar un episodio puedes salir de la app o bloquear el móvil y usar los controles del sistema para pausar, reanudar o saltar. El servicio de audio reproduce los archivos descargados sin conexión y conserva la posición hasta que vuelvas a abrir la app. La sesión permanece disponible al pausar y puedes cerrarla desde el reproductor. Puedes seguir desde **Novedades → Continuar escuchando**. [Reproducción en segundo plano en Android](https://developer.android.com/media/media3/session/background-playback)

Las dos bibliotecas se combinan la primera vez. Si ambos dispositivos cambian una misma playlist, se conservan las adiciones de ambos. Si ambos modifican el orden a la vez, se usa el orden que llegó primero al servicio para los episodios comunes. Los archivos descargados siguen en cada móvil. Puedes desvincular un dispositivo sin borrar sus datos locales. El código de la API está en `backend/library-sync/`.

La app abre **Biblioteca** al iniciar. Usa **Explorar** para buscar por nombre o pulsa **RSS** para añadir un feed. Después puedes seguir el podcast, elegir episodios, añadirlos a varias playlists y cambiar su orden. **Importar o exportar JSON** permite guardar una copia con suscripciones, playlists e historial. Los archivos JSON anteriores también se pueden importar.

En web, la lectura directa de un RSS depende de que el editor permita peticiones desde otros orígenes. En la búsqueda por nombre, el sitio puede consultar los episodios disponibles en el catálogo como alternativa. Android puede leer feeds públicos HTTPS directamente.

Para compilar el APK en Windows hacen falta JDK 17, Android SDK Platform 35, Build Tools 35.0.0 y un almacén de claves. Define `PODCAST_SIGNING_PASSWORD` en la sesión y usa `android/build.ps1 -Platform <carpeta-android-35> -BuildTools <carpeta-build-tools> -SigningKey <archivo-keystore> -Output <archivo-apk>`. Conserva el mismo almacén para actualizar el APK de prueba instalado.

## Widget de playlist (Android)

En **Configuración → Widgets**, elige qué playlist quieres ver. Toca **Total Podcast** en el widget para abrirla en la app.

## Mandos y reproducción por Bluetooth (Android)

En Android 0.31.2, los controles de reproducción del sistema incluyen los saltos de 30 segundos en ambas direcciones. En Samsung Galaxy, la Now bar de la pantalla de bloqueo decide cómo muestra los controles multimedia ofrecidos por la app.

Los botones de episodio siguiente y anterior de la radio, el altavoz o los auriculares cambian de episodio. Si el mando ofrece controles específicos de avance y rebobinado, saltan 30 y 15 segundos respectivamente. Android pone la portada y la cola actual a disposición de los equipos que puedan mostrarlas.

Abre **Configuración → Bluetooth → Elige los dispositivos de reproducción automática**. Concede el permiso para dispositivos cercanos y activa solo los equipos que quieras usar. Android puede pedir que confirmes cada asociación. Al volver a conectar una salida elegida, Total Podcast intenta recuperar la cola y la posición anterior. Si todavía no hay una cola guardada, puede iniciar Global. El inicio está sujeto al permiso de Android y a que la aplicación obtenga el control del audio.

## Enviar episodios al Forerunner 970

Vincula la misma biblioteca compartida en Configuración de la web y de cada móvil u ordenador. Si el reloj ya está vinculado a un equipo, abre **Configuración → Garmin → Gestionar el reloj** en ese equipo después de conectar la biblioteca: el reloj se asociará a ella y estará disponible en los otros equipos. Si no está vinculado, genera un código en el reloj y úsalo una vez en ese apartado desde un equipo que ya tenga la biblioteca conectada.

Abre la playlist **Correr** y pulsa **Sincronizar con el reloj**. El envío sustituye la selección anterior y admite hasta 12 episodios con audio compatible HTTPS. Los archivos locales del móvil no pueden enviarse. En el reloj, pulsa **Sincronizar** por Wi-Fi para descargar y actualizar el progreso. La pantalla Garmin permite consultar el estado y gestionar la vinculación.

El progreso se intercambia a través de la biblioteca compartida. Si una descarga falla, el reloj conserva la selección anterior y puede reaprovechar archivos al reintentar. El código de backend/watch-sync protege los canales mediante la huella de la clave del reloj y la huella del código de biblioteca; el audio se descarga desde el editor del podcast.

## Prototipo 0.1.0 para Forerunner 970

`garmin/` contiene un proveedor de audio de Connect IQ para el Forerunner 970. El prototipo descarga dos audios de prueba por Wi‑Fi con el reproductor nativo de Garmin, guarda el punto de escucha en el reloj e incluye una opción de inicio a 60 segundos para probar cómo responde el reproductor a una posición externa. Los audios de prueba provienen de [SoundHelix](https://www.soundhelix.com/) y de un [ejemplo de audio de W3Schools](https://www.w3schools.com/html/html5_audio.asp).

### Instalar y probar en el reloj

1. Conecta el Forerunner 970 con un cable USB de datos. Copia `PodcastPrueba-fr970.prg` a `GARMIN/APPS` y desconecta el reloj. En Windows, el reloj puede aparecer en el Explorador como dispositivo portátil.
2. En el reloj, abre **Música → Proveedores de música → Podcast Prueba**. Con el Wi‑Fi configurado, elige **Sincronizar**. Los dos audios deben pasar a **Listo**.
3. Apaga el móvil y sal del alcance del Wi‑Fi. Inicia una actividad y reproduce **Audio largo** con los auriculares o con el altavoz del reloj.
4. Elige **Probar inicio a 60 s**, escucha otros 20 segundos y pausa. Sal del reproductor y vuelve a abrir el proveedor. Compara los segundos mostrados junto a **Audio largo** con la posición que indicaba el reproductor. Abre el audio otra vez y comprueba dónde empieza.
5. Deja terminar **Audio corto** y comprueba si aparece **Escuchado**. Reinicia el reloj y comprueba que el archivo y el estado siguen disponibles.
6. Desde la beta 0.3.10, el reloj reintenta una vez la descarga del episodio ante un fallo temporal o un archivo incompleto. Si vuelve a fallar, anota el texto y el código de Garmin. Al volver a pulsar **Sincronizar**, el reloj reutiliza los audios que ya descargó.

La red, el reproductor nativo y los eventos de pausa y final deben verificarse en el reloj. El inicio a 60 segundos aproxima una posición futura importada desde Android. El intercambio de estado con Android y la web se construirá después de medir ese comportamiento.

### Compilar

Con el SDK de [Connect IQ](https://developer.garmin.com/connect-iq/sdk/), el perfil `fr970` y una clave de desarrollo propia, ejecuta desde la raíz:

```text
monkeyc -f garmin/monkey.jungle -d fr970 -y developer_key.der -o PodcastPrueba-fr970.prg -l 2
```

El binario de prueba se compila con una clave local de desarrollo. Conserva las claves fuera del repositorio.

## Implementación prevista

- **Android**. Suscripciones RSS, novedades diarias, varias playlists, reproducción y descargas locales.
- **Sincronización**. Una cuenta para compartir el orden de las listas y el estado de cada episodio. Cada equipo descarga sus propios archivos.
- **Garmin**. Elegir listas desde el móvil o la web, descargarlas en el reloj y compartir el progreso tras sincronizar.
- **Web**. Añadir suscripciones, editar playlists y elegir qué descargar en Garmin.
