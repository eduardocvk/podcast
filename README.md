# Podcast para Android y Garmin

El objetivo es preparar varias listas de podcasts en Android o la web, elegir cuáles llevar a Garmin y retomar un episodio después de una salida sin el móvil.

Para retomar el desarrollo desde otro equipo o cuenta, consulta la [guía de continuidad](CONTINUIDAD.md) y el [estado de las funciones](FUNCIONES.md).

## Total Podcast Native 0.1.11

En Descargas, «Liberar espacio» marca primero los archivos propios descargados que ya no están en ninguna playlist. Revisa las casillas, pulsa «Eliminar» y confirma para borrar solo los archivos seleccionados.

Para reordenar una playlist en la web o en Native, arrastra el tirador izquierdo de un episodio. Mantén el dedo o el puntero cerca del borde superior o inferior de la lista para desplazarla. Cuanto más cerca del borde, más avanza. Vuelve al centro para detener el desplazamiento y suelta en el hueco elegido.

En la web y Native, Global reúne los episodios pendientes. Al terminar un capítulo o marcarlo como escuchado sale de Global y de la lista desde la que lo escuchaste o marcaste. Las copias en otras listas conservan la marca de escuchado. Para repetirlo en Global, márcalo como pendiente antes de añadirlo.

En el widget de playlist, toca la portada o el título del episodio actual para abrir el reproductor completo sin cambiar la pausa. Tocar otra fila inicia ese capítulo y abre el reproductor. El botón de reproducción de la fila controla el audio sin abrir la aplicación. La cabecera abre la playlist configurada. En el reproductor completo, el icono de lista abre la pantalla Playlists en la lista de origen.

Para continuar en otro dispositivo vinculado, pausa primero y abre la web o Native con conexión. El reproductor en pausa puede recibir un avance o un retroceso del mismo episodio. La reproducción activa no se interrumpe. Si cambias de dispositivo antes de que termine el envío, usa Sincronizar ahora en el de destino.

Variante para probar en paralelo con Total Podcast y Lab. Se identifica por el icono azul y el paquete `com.eduardocvk.podcast.nativeapp`. Las pantallas están en Kotlin y Jetpack Compose, los datos se guardan en SQLite y el audio usa Media3 ExoPlayer. Reutiliza el servicio, los widgets y las integraciones Android. No carga la interfaz de `docs/`.

Si ya tienes Native 0.1.0 o 0.1.1, instala la actualización encima y conserva los datos. No repitas la importación. Para una primera instalación, sigue estos pasos.

1. En la app habitual, abre Configuración → Importar y exportar → Importar o exportar JSON → Exportar biblioteca. Conserva la copia en un lugar privado.
2. Instala Native sin desinstalar la anterior. En su primera pantalla pulsa **Importar biblioteca JSON** y elige esa copia. Importar sustituye solo la biblioteca de Native.
3. Deja Native sin vincular durante la comparación. Revisa las suscripciones, listas y posiciones. Los archivos originales, ajustes y permisos pertenecen a cada app. Las dos versiones actualizadas muestran también las descargas terminadas de la otra. Pausa la otra aplicación al probar auriculares.
4. Enviar Correr modifica la selección del reloj. Las descargas de Android vuelven a empezar al reanudarlas.

### Transferencia directa en el mismo móvil

1. Actualiza Total Podcast a 0.46.1 y Native a 0.1.10 sin desinstalar ninguna. Pausa la reproducción, abre Total Podcast y espera a que terminen las descargas. Guarda una copia JSON de ambas bibliotecas. Si hay sincronización, pulsa Sincronizar ahora en la anterior.
2. En Native abre Configuración → Importar de Total Podcast → Importar desde la otra app. Confirma Exportar en la anterior. La autorización se consume una vez y caduca a los 90 segundos. Los códigos de biblioteca y Garmin viajan internamente entre las dos apps firmadas, sin incluirse en el JSON de biblioteca. Se combinan los datos de escucha y las listas, se importan ajustes y se comprueba la vinculación. Si los vínculos son incompatibles se detiene el proceso.
3. Mantén Native abierta. Las versiones actualizadas pueden leer los audios terminados de la otra mientras están instaladas. Solo la propietaria borra su copia. La migración además guarda copias independientes en Native y necesita espacio libre. También puedes copiar solo audios desde Descargas. Las copias existentes se conservan. Si se interrumpe el proceso, repítelo y revisa el recuento final.
4. Comprueba Configuración → Garmin → Actualizar estado, prueba la reproducción sin conexión y revisa las listas y el historial antes de retirar la anterior. No pulses Desvincular Garmin. Los documentos locales añadidos a mano, los permisos de Android, los widgets del escritorio y las asociaciones Bluetooth del sistema requieren revisión en el móvil. Evita programar avisos duplicados en ambas apps.

### Vinculación manual sin migrar

Guarda antes una copia JSON de cada app. La primera vinculación combina suscripciones, listas e historial y puede recuperar episodios que queden en una copia antigua. Las ediciones posteriores se comparten. Los audios descargados y las preferencias permanecen en cada app.

1. En Total Podcast abre Configuración → Sincronización. Si ya está vinculada con la web, pulsa Sincronizar ahora. Si nunca la has vinculado y no existe otra biblioteca compartida, pulsa Crear biblioteca compartida.
2. En la misma sección pulsa Ver código privado → Copiar código. Mantén el código en privado. No es el código de Garmin.
3. En Native abre Configuración → Sincronización → Vincular biblioteca existente. Pega el código, acepta y confirma. Si Native ya está vinculada a otra biblioteca, exporta su JSON y usa Desvincular este dispositivo solo si quieres cambiar de biblioteca. La copia local se conserva.
4. Pulsa Sincronizar ahora en la app habitual. Para comprobar la posición, pausa un episodio y sincroniza primero la app de origen y después la otra. En Native el código está en Mostrar código privado → Copiar código.

Para compilar, usa JDK 21, SDK 35, Gradle 8.13 y ANDROID_HOME. Ejecuta `gradle -p android/native testReleaseUnitTest assembleRelease` desde la raíz y firma el APK de `android/native/build/outputs/apk/release/` con apksigner y el almacén privado habitual. Nunca subas a Git el archivo de firma ni las copias JSON.

## Total Podcast Lab 0.40.0-lab.1

Variante experimental de Android con icono morado y datos independientes. Para probar con las mismas listas sin modificar la biblioteca compartida, exporta la biblioteca desde Configuración → Importar y exportar → Importar o exportar JSON de la app habitual e importa el archivo únicamente en Lab, sin vincularla a la nube. El JSON contiene datos de escucha. Los audios descargados se guardan por separado.

En Configuración → Total Podcast Lab elige Media3 ExoPlayer (inicial) o Android MediaPlayer (referencia). La selección se aplica al abrir otro episodio. Repite la misma serie con ambos motores y compara las medianas de cada categoría, fallos y reintentos. El reloj comienza al preparar el episodio y termina al primer avance de posición observado cada 25 ms. La medición excluye el inicio de la aplicación y la latencia de salida. Se conservan en local hasta 60 resultados sin nombres ni enlaces.

## Android 0.46.1 y Garmin 0.4.2 (en pruebas)

En el menú circular del reproductor del Forerunner 970, el logo de Total Podcast abre las playlists y da acceso a los ajustes de la aplicación. La nota musical corresponde al selector de fuente de Garmin.

- En el ordenador, empieza a reproducir y pulsa el icono de ventana junto a la X si el navegador admite Document Picture-in-Picture. La portada permite volver a la pestaña. El navegador controla el tamaño mínimo y la barra superior. Arrastra la ventana por esa barra y deja abierta la pestaña original. Cerrar la ventana flotante conserva el audio.
- La columna central tiene desplazamiento propio. En el reproductor lateral pulsa Leer más para desplazar una descripción larga y Leer menos para recogerla.

- Descargas permite filtrar, ordenar y liberar espacio sin quitar los episodios de las playlists. En Android, una descarga pausada vuelve a empezar al reanudarla. En la web, mantén la pestaña abierta durante la pausa. El total de tiempo aparece cuando se conocen todas las duraciones.
- Desde 960 px, la web muestra la navegación a la izquierda y el reproductor a la derecha, con posición, saltos de 30 segundos, velocidad y descripción. Si hay una escucha pendiente, pulsa Retomar para continuar.

- En Biblioteca, pulsa la portada para ver capítulos. La cifra junto a la fecha indica cuántos quedan por escuchar entre los episodios cargados. Usa la lupa para filtrar tu biblioteca o buscar nuevos podcasts. En la ficha, Auto abre la descarga automática y la velocidad del programa.
- Novedades agrupa por día los 50 episodios recientes por escuchar. Filtra por nuevos de la sesión o descargados. Pulsa una portada para leer la ficha.
- En una playlist, toca la tarjeta para desplegar la descripción o mantén pulsado para seleccionar varias. En Global, desliza a fondo hacia la derecha para mover a Correr y hacia la izquierda para quitar de Global. Los tres puntos permiten mover o añadir sin quitar del origen. El botón + reúne las acciones de la lista y los archivos locales. El filtro de descargados ajusta el recuento y la duración visible.

- Pulsa la portada de la barra inferior para abrir el reproductor. Desliza la imagen a la izquierda para leer la descripción. Pulsa la velocidad para ajustarla, el botón de cola para elegir episodio o **A continuación** para saltar al siguiente. El botón superior derecho abre el minirreproductor flotante.

- En Configuración, abre Novedades para programar la hora de actualización. En Preferencias puedes elegir por separado la lista del widget y la de las descargas. Despliega Sincronización o Importar y exportar para gestionar la biblioteca.
- Mantén pulsado el widget de reproducción y arrastra el borde inferior. En una fila muestra la portada, el episodio, los saltos de 30 segundos, la pausa y el progreso con tiempo restante. Al ampliarlo a dos filas añade el tiempo transcurrido, la velocidad de la sesión y la cola. Pulsa la portada para abrir el reproductor completo. El cambio depende de la altura que comunique el lanzador.

- Abre la app una vez tras actualizar para pasar las duraciones al widget de playlist. En **Configuración → Widgets** elige la lista. El título abre esa lista. La tarjeta superior mantiene el episodio actual a la vista incluso al desplazar la lista. Toca la portada para ver su ficha. Los botones saltan 30 segundos, pausan o reanudan. La flecha dentro de un círculo indica una descarga disponible. La duración total aparece cuando se conocen todos los tiempos.
- Abre Total Podcast una vez después de actualizar. Los dos widgets siguen el tema claro u oscuro de **Configuración → Tema** aunque Android use otro. Para el widget de playlist se recomienda 4 × 4. Ajusta la altura desde la pantalla de inicio para ver más o menos episodios.

- Abre un episodio, amplía el reproductor y toca el icono de ventana de arriba a la derecha. Solo para esta función se necesita **Mostrar sobre otras aplicaciones**. Si Android abre el listado de aplicaciones, selecciona Total Podcast, activa el acceso y vuelve a la app. Sin ese acceso siguen disponibles la notificación multimedia y los widgets.
- Arrastra el óvalo a una zona libre de la pantalla. Los botones saltan 30 segundos, pausan o reanudan. Toca la portada para volver a la app y retirar la barra o mantenla pulsada para alternar entre el óvalo completo y la portada con reproducción. La × del óvalo completo cierra solo la barra. La posición y el tamaño se recuerdan. La barra se activa manualmente en el teléfono y no necesita acceso a la ubicación ni a Maps.


- En Android con barra inferior, toca la portada circular o desliza el óvalo hacia arriba para ampliar el reproductor. El botón contiguo pausa o reanuda el episodio. Si no hay episodio cargado, se muestran únicamente las secciones.

- En el reproductor ampliado, desliza la portada hacia la izquierda para leer la descripción del episodio y hacia la derecha para volver. También puedes tocar los dos puntos.
- En **Biblioteca → programa → Velocidad por defecto** elige de 0,5× a 2× en pasos de 0,1× o deja **General**. La preferencia se guarda en el dispositivo para los próximos episodios. Con velocidad propia, los cambios desde el reproductor solo afectan a la escucha actual. Con General, cambian la velocidad compartida.

- Abre **Configuración → Mi escucha → Historial** para consultar una fecha o reproducir de nuevo un capítulo con audio disponible. **Estadísticas** muestra hoy, 7 días, 30 días o todo el periodo medido. Las escuchas se agrupan por fecha local y episodio. Los tiempos se registran en el móvil desde la versión 0.32.0, sin reconstruir el pasado a partir de posiciones sincronizadas.
- En **Biblioteca**, abre un podcast y despliega **Descarga automática** para elegir su playlist. Elige «No descargar» para desactivarlo. Cada programa permite ajustar «Solo por Wi-Fi» y hereda la preferencia anterior hasta que la cambies. Se consideran episodios fechados desde la activación cuando el programa ya tiene una referencia de episodios. Las descargas manuales mantienen su configuración.
- Activa **Configuración → Novedades → Actualizar a diario** para iniciar descargas con la aplicación cerrada. Los resultados se incorporan a las playlists cuando la aplicación importa la actualización. Para enviarlos al reloj sigue usando **Correr → Sincronizar con el reloj**.
- En el Forerunner 970, abre una vez las playlists de Total Podcast para registrar la comprobación periódica. **Ajustes → Auto al cargar** está activada inicialmente. Con el reloj vinculado y cargando, se solicita una comprobación cada 15 minutos y se intenta sincronizar por Wi-Fi si ha pasado una hora desde el último inicio. Garmin gestiona la ejecución. El botón manual permite sincronizar en cualquier momento.
- **Ajustes → Descargas** muestra el último intento, el recuento y el resultado por episodio. Si hay una interrupción, consulta el último porcentaje registrado o los MB recibidos. Durante la transferencia el reloj usa la barra global del sistema.

## Biblioteca y playlists

En Android 0.9.0 y en la web, abre **Biblioteca local → Importar de Podcast Addict**. El OPML añade suscripciones a las que ya sigues. Exporta cada playlist como M3U desde su menú en Podcast Addict e impórtala para conservar el orden de los episodios con URL de audio. Para archivos locales, usa el selector de audio de Android. La copia integral `.backup` contiene más datos y requiere un importador propio. [Exportación M3U](https://github.com/AntennaPod/MigrationScripts) · [Copia integral de Podcast Addict](https://podcastaddict.com/faq/20)

En Android 0.8.0, abre una playlist y pulsa **Añadir carpeta de audio** para cargar y recordar la carpeta. Usa **Actualizar carpeta** cuando añadas más audios directamente dentro de ella. La actualización incorpora archivos nuevos y deja las entradas anteriores en la playlist. **Cambiar carpeta de audio** permite elegir otra ubicación. El archivo, la carpeta y el progreso de escucha quedan en ese móvil. Elige archivos almacenados en el móvil para escuchar en modo avión.

En Android y en la web, **Ordenar** guarda un nuevo orden de reproducción por título, fecha, programa o estado de escucha. Puedes ajustar posiciones después con **Subir** y **Bajar**. En **Global**, un gesto completo a la derecha mueve el episodio a **Correr** y uno a la izquierda lo quita de Global.

La [web](https://eduardocvk.github.io/podcast/) se publica desde `main:/docs` en GitHub Pages. El proyecto de Android en `android/` incluye esa misma interfaz dentro del APK, con acceso directo a feeds RSS públicos por HTTPS desde el móvil.

Desde la versión 0.2.0 de Android y de la web, **Novedades** reúne los episodios recientes de los podcasts que sigues. Al entrar, revisa los feeds que llevan más de 24 horas sin consultar. También puedes pulsar **Actualizar**. En cada episodio puedes pulsar **Escuchar**, ajustar la velocidad o marcarlo como escuchado. La app guarda el punto de reproducción en ese dispositivo. Al escuchar desde una playlist, pasa al siguiente episodio de la lista. Desde Android 0.30.0, al terminar un episodio se retira de esa playlist y se conserva en el historial. En el reproductor ampliado, pulsa la velocidad junto a los controles de reproducción para ajustarla de 0,5× a 2×.

En Android 0.3.0, pulsa **Descargar** en un episodio y espera a que **Descargas** lo muestre como disponible sin conexión. Puedes reproducirlo desde allí, desde una playlist o desde la ficha del podcast. El episodio se añade a Global al iniciar la descarga. Puedes elegir otra lista en **Configuración → Descargas**. Al terminar de escuchar un episodio se borra su descarga y se conserva la marca de escuchado. También puedes usar **Quitar descarga** para liberar espacio. La aplicación conserva el episodio, las playlists y el punto de escucha. Los archivos los guarda Android en el móvil o la web en el navegador que hizo la descarga. La descarga web requiere que el editor permita acceder a su archivo desde el navegador.

Desde Android 0.4.0 y en la web, abre **Biblioteca local → Crear biblioteca compartida**. Luego, en **Biblioteca compartida → Ver código privado**, copia el código y pégalo en el otro dispositivo mediante **Biblioteca local → Usar un código**. Las suscripciones, listas y posiciones se sincronizan mientras la app está abierta y hay conexión. El menú incluye **Sincronizar ahora** para forzar una consulta. Guarda el código en privado: quien lo tenga puede leer y editar la biblioteca compartida.

Desde Android 0.5.0, al iniciar un episodio puedes salir de la app o bloquear el móvil y usar los controles del sistema para pausar, reanudar o saltar. El servicio de audio reproduce los archivos descargados sin conexión y conserva la posición hasta que vuelvas a abrir la app. La sesión permanece disponible al pausar y puedes cerrarla desde el reproductor. Puedes seguir desde **Novedades → Continuar escuchando**. [Reproducción en segundo plano en Android](https://developer.android.com/media/media3/session/background-playback)

Las dos bibliotecas se combinan la primera vez. Si ambos dispositivos cambian una misma playlist, se conservan las adiciones de ambos. Si ambos modifican el orden a la vez, se usa el orden que llegó primero al servicio para los episodios comunes. Los archivos descargados siguen en cada móvil. Puedes desvincular un dispositivo sin borrar sus datos locales. El código de la API está en `backend/library-sync/`.

La app abre **Biblioteca** al iniciar. Toca la **lupa** de la cabecera para buscar por nombre o pulsa **RSS** en el buscador para añadir un feed. Después puedes seguir el podcast, elegir episodios, añadirlos a varias playlists y cambiar su orden. **Importar o exportar JSON** permite guardar una copia con suscripciones, playlists e historial. Los archivos JSON anteriores también se pueden importar.

Toca una ficha de resultados para ver el programa y sus episodios antes de seguirlo. La búsqueda usa el catálogo de Apple Podcasts. Si un programa de Amazon Music tiene un RSS público, puedes añadirlo desde **RSS**.

En Android, abre **Configuración → Novedades**, activa **Actualizar a diario**, elige una hora y guarda. Concede el permiso de notificaciones para recibir el recuento en un aviso silencioso que abre **Novedades**. La hora se interpreta en la zona del teléfono. Android puede retrasar la consulta por batería o falta de conexión.

En web, la lectura directa de un RSS depende de que el editor permita peticiones desde otros orígenes. En la búsqueda por nombre, el sitio puede consultar los episodios disponibles en el catálogo como alternativa. Android puede leer feeds públicos HTTPS directamente.

Para compilar el APK en Windows hacen falta JDK 17, Android SDK Platform 35, Build Tools 35.0.0 y un almacén de claves. Define `PODCAST_SIGNING_PASSWORD` en la sesión y usa `android/build.ps1 -Platform <carpeta-android-35> -BuildTools <carpeta-build-tools> -SigningKey <archivo-keystore> -Output <archivo-apk>`. Conserva el mismo almacén para actualizar el APK de prueba instalado.

## Widget de playlist (Android)

En **Configuración → Widgets**, elige qué playlist quieres ver. Toca **Total Podcast** en el widget para abrirla en la app.

## Mandos y reproducción por Bluetooth (Android)

En Android 0.31.2, los controles de reproducción del sistema incluyen los saltos de 30 segundos en ambas direcciones. En Samsung Galaxy, la Now bar de la pantalla de bloqueo decide cómo muestra los controles multimedia ofrecidos por la app.

Desde Android 0.31.15, una pulsación de siguiente o anterior en el coche, el altavoz o los auriculares avanza o retrocede 30 segundos. Mantén pulsado alrededor de un segundo para cambiar de episodio si el mando comunica la duración o envía una pulsación larga. Si envía órdenes simples, cada orden salta 30 segundos. La selección directa de la cola sigue abriendo el episodio elegido. Android comparte la portada y la cola con equipos compatibles.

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
6. Desde la beta 0.3.10, el reloj reintenta una vez la descarga del episodio ante un fallo temporal o un archivo incompleto. Desde 0.4.1, si Garmin indica que no puede procesar el archivo, la descarga se detiene sin repetirla. Si vuelve a fallar, anota el texto y el código de Garmin. Al volver a pulsar **Sincronizar**, el reloj reutiliza los audios que ya descargó.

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
