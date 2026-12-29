# Continuar Podcast desde otro equipo

## Escucha fácil · Native 0.1.12 (13) y web v75

En un episodio público HTTPS, abrir Compartir desde el reproductor, la ficha o las opciones. Editar minutos acumulados y segundos, o elegir Inicio. Crear enlace, copiar o enviar por WhatsApp. La página `docs/escuchar/` reproduce solo ese episodio. El progreso se guarda por enlace en el navegador del destinatario. Para desactivar, abrir Compartir en el dispositivo y perfil originales y elegir la hora guardada. La clave de gestión queda en ese perfil, se pierde si se borran sus datos y no se sincroniza. Revocar impide nuevas consultas, sin retirar copias del audio ni parar una página ya cargada.

Supabase rastro-entrenos, tabla independiente podcast_episode_links con RLS y sin acceso directo de anon ni authenticated. El esquema de referencia en backend/episode-share/schema.sql ya está aplicado. Función podcast-episode-share v1 desplegada con verify_jwt=false. GET requiere el UUID aleatorio del enlace, POST crea con una clave aleatoria de gestión y DELETE comprueba su hash. Reutiliza podcast_watch_pair_allowed con huella separada. No registrar enlaces, claves ni audios privados. Limitar a podcasts públicos, ya que el filtrado de credenciales en las URL no identifica todos los feeds privados.

Pruebas con Node 20 en PowerShell mediante `node --experimental-default-type=module --test (Get-ChildItem tests/*.test.mjs).FullName` (44) y Gradle 8.13 con `gradle -p android/native testReleaseUnitTest assembleRelease --offline` (27). APK firmado externamente, v2/v3 verificadas y certificado coincidente con Native 0.1.7. Chrome con ventana de 360 × 740, audio de prueba con rangos y servicio real. Verificados creación a 2:15, salto y reanudación a 2:30, regreso a 2:15, inicio y revocación. En API se comprobó el rechazo de una clave incorrecta. Pendiente probar compartir desde Android físico por WhatsApp, Safari, pantalla bloqueada y audios de editores que no admitan rangos.

## Garmin 0.4.2

Preparada para FR970, pendiente de envío a la beta. PodcastLibraryButton mantiene la acción LIBRARY con el logo en 40 y 64 px. SOURCE sigue a cargo de Garmin. Con SDK 9.3.0, compilar el PRG como en README añadiendo -t y ejecutar monkeydo archivo.prg fr970 /t en Windows. Pasaron 9 pruebas, incluida libraryControl. PRG e IQ compilados. En reloj físico verificar el menú circular, la selección del logo, el acceso a playlists y la respuesta del selector de fuentes.

## Native 0.1.11 (12)

Descargas > Liberar espacio preselecciona archivos propios completos sin coincidencia por clave ni audio en ninguna playlist. Ejecutar `gradle -p android/native testReleaseUnitTest assembleRelease --offline` con Gradle 8.13 y firmar con la clave externa habitual. Pasaron 26 pruebas y se verificó la misma firma que en 0.1.10. Pendiente en móvil revisar la selección, desmarcar un episodio y cancelar sin borrar.

## Web v74

Al reordenar con el tirador, la playlist se desplaza aunque el puntero permanezca quieto junto al borde. La velocidad aumenta gradualmente hasta 180 px/s. Se usa el panel central en escritorio y la página en pantallas estrechas. Pruebas de ambos modos en tests/playlist-swipe.test.mjs.

## Native 0.1.10 (11)

Reordenación con desplazamiento automático al acercar el dedo a los bordes de la playlist. En Lists.kt, dragSpeed limita la velocidad a 180 dp/s. Ejecutar `gradle -p android/native testReleaseUnitTest assembleRelease` y firmar con la clave externa habitual. Revisar Drag.png y DragScroll.png en android/native/build/native-preview. En el móvil comprobar el control de velocidad al subir y bajar en una lista larga y el filtro Solo descargados.

## Native 0.1.9 (10) y web v73

Limpieza de Global al abrir, al completar y al combinar bibliotecas. Se usa la última escucha por clave o URL de audio. El historial compartido no identifica la lista de origen, por lo que las demás copias solo se retiran cuando el cliente conoce esa lista. Pruebas con `node --test tests/*.test.mjs` y `gradle -p android/native testReleaseUnitTest assembleRelease`. Firma externa habitual. Comprobar en dos dispositivos un final desde Descargas, la marca manual y una sincronización con otra copia en Guardados.

## 17 de diciembre · Native 0.1.8 (9) y web v72

Desde la raíz, Gradle 8.13 con JDK 21 y SDK 35. Ejecutar `gradle -p android/native testReleaseUnitTest assembleRelease` y firmar con la clave externa habitual. Pasaron 24 pruebas Android y 38 de Node. En hardware probar la tarjeta actual en pausa, otra fila y su botón de reproducción, la cabecera y el salto del reproductor a la playlist de origen. Probar también el modo mando al fallar la consulta de estado. En Chrome, Cast v2 envía la velocidad en la carga. Al cambiarla se recarga el medio en la posición actual, conservando la pausa. Pendiente comprobar la respuesta del receptor físico.

## 17 de diciembre · Native 0.1.7 (8) y web v71

Android Native incorpora MediaTransferReceiver. Conectar primero un Nest con Cast y pulsar el nuevo icono de varios altavoces. Se solicita el selector del sistema desde Android 13 y el diálogo de grupo dinámico de AndroidX como alternativa. Los destinos disponibles dependen del sistema y del receptor. El botón Cast normal sigue disponible para desconectar.

La web (app v71, player v23, cast v1 y catalog v4) usa el SDK de Google en Chrome sobre HTTPS. El receptor obtiene el audio del editor. Mantener la pestaña abierta para el avance de la cola y la actualización del progreso. Enviar desde el botón Cast del reproductor. En Native, Configuración → Mando Cast → elegir el mismo destino. Se consulta el estado y se evita cargar el audio local en modo mando. La web identifica su contenido con customData.sender igual a total-podcast-web. El mando controla la sesión de Cast en la red local, sin usar claves de la biblioteca. Salir con el icono de enlace roto.

Compilación con JDK 17, SDK 35 y Gradle 8.13. Ejecutar `gradle -p android/native testReleaseUnitTest assembleRelease` y firmar como en 0.1.5. Firma v2/v3 con el certificado de 0.1.6. Pasaron 24 pruebas Android y 37 de Node (`node --experimental-default-type=module --test (Get-ChildItem tests/*.test.mjs).FullName` en PowerShell). Robolectric carece de rutas de sistema de MediaRouter2. Se comprueba el receptor declarado y se desactiva solo en la prueba de los diálogos para usar el proveedor de prueba. En Chrome se cargó el SDK real, se usó audio de prueba con soporte de rangos y un receptor simulado, y se verificaron pausa, avance y desconexión a 153 segundos. Botón comprobado entre 360 y 1280 px.

Pendiente validar con dos Nest físicos en la misma red. Probar alta y baja del segundo altavoz sin grupo previo y comprobar que la reproducción sigue sincronizada. Enviar desde Chrome, unir el mando móvil, pausar, avanzar, comprobar que la web refleja la posición, salir del mando y verificar que continúa el audio.

## 17 de diciembre · Total Podcast Native 0.1.6 (7)

Corregido el cierre al pulsar Cast antes de elegir altavoz. Reproducido en Robolectric con la actividad de 0.1.5. MediaRouterThemeHelper.getControllerColor recibía un fondo transparente y ColorUtils.calculateContrast lanzaba `IllegalArgumentException: background can not be translucent: #0`. El selector toma el tema de MainActivity aunque el botón tenga un tema propio. El manifiesto de Native ahora aplica Theme.AppCompat.Light.NoActionBar a esa actividad. Compose conserva el tema elegido por el usuario.

Misma compilación y firma que en 0.1.5. Ejecutar `gradle -p android/native testReleaseUnitTest assembleRelease`. Pasaron las 22 pruebas. NativeTest.openCastChooserTwice abre y cierra dos veces el selector de AndroidX por cada variante de botón, clara y oscura, sin los servicios reales de Google. Sin móvil conectado por ADB. Pendiente instalar sobre 0.1.5, pulsar Cast, cerrar el selector, volver a abrirlo y probar un Nest y un grupo.

## 17 de diciembre · Total Podcast Native 0.1.5 (6)

Google Cast en la cabecera del reproductor ampliado de Native. Android clásico 0.46.1, web y Garmin sin nueva versión. El selector de Google descubre altavoces individuales y grupos configurados en Google Home. El receptor multimedia predeterminado recibe la URL HTTPS del editor, la portada y los títulos. Incluso con descarga previa, el receptor necesita acceso al original. Los archivos de carpetas locales quedan excluidos.

El manifiesto adicional de Native registra PodcastCastOptions. Speakers.kt enlaza la sesión con PlaybackService.route. El servicio conserva la cola y la posición, evita la precarga durante Cast y vuelve al móvil en pausa al desconectar. El proyecto clásico no depende de Google Cast.

Desde la raíz, usar JDK 17, SDK 35, Gradle 8.13 y ANDROID_HOME. Ejecutar `gradle -p android/native testReleaseUnitTest assembleRelease` y firmar el APK de release con la clave externa habitual. Verificar con `apksigner verify --verbose --print-certs`. Compilación correcta, firmas v2 y v3 verificadas y 21 pruebas superadas. Robolectric simuló la salida remota, la reanudación a 90 segundos, la pausa al cambiar de destino, eventos de una salida anterior y el bloqueo de archivos locales. El SDK de Cast y la reproducción en grupo requieren validación física.

Prueba física pendiente con Google Play Services y dos Nest en la misma red. Crear un grupo en Google Home, iniciar un episodio a mitad, abrir el reproductor ampliado y tocar Cast. Probar primero un Nest y luego el grupo. Verificar audio simultáneo, pausa y reanudación, saltos, cambio automático de episodio, pantalla apagada y desconexión en pausa. Comprobar también un episodio descargado y otro exclusivamente local.

Web app.js v70 y Native 0.1.4. Pruebas de reanudación en tests/player-completion.test.mjs, tests/library-sync.test.mjs y NativeTest. Pendiente probar en dos dispositivos vinculados el cambio en ambos sentidos, con pausa desde auriculares y retroceso manual.

Total Podcast Native 0.1.4 (5) se instala en paralelo con el identificador com.eduardocvk.podcast.nativeapp. Compilar con JDK 21, SDK 35 y Gradle 8.13 desde la raíz con `gradle -p android/native testReleaseUnitTest assembleRelease` y firmar el APK de release con la clave habitual externa. Usa Kotlin, Compose y SQLite, comparte los servicios Java de Android y utiliza Media3. La copia de fuentes comunes se genera durante la compilación. No editar build. La prueba activityAndScreens genera en android/native/build/native-preview las capturas de Novedades con un episodio añadido y descargado a 390 y 320 dp, también con texto al 150 % a 320 dp. Comprobar en el móvil que ambos botones responden por separado.

Total Podcast 0.46.1 (64) se compila con android/build.ps1. El manifiesto usa el identificador de cada APK para el proveedor de descargas. La transferencia temporal se inicia en Native y se confirma en la app anterior. Consultar README.md. Conservar el acceso de importación hasta recibir confirmación del usuario sobre su migración, sin eliminar los datos ni el vínculo del reloj.

Instalar sobre Native 0.1.0 o 0.1.1 sin reimportar. La barra reserva espacio para Biblioteca y los accesos de escucha se adaptan al tamaño del texto. Para vincular con la versión habitual seguir README.md. Probar con tres episodios en Global, iniciar el primero, mover el tercero al segundo puesto y comprobar que aparece en «A continuación» y se reproduce al terminar el actual. Repetir tras reabrir desde la barra y con pantalla apagada.

Para comparar de forma aislada, importar el JSON de la app habitual y dejar la nube sin vincular. Los audios locales requieren descargarse de nuevo. Pasaron 31 pruebas generales y 18 con Robolectric (copia de audio, transferencia de un solo uso, estadísticas, Garmin, portapapeles sensible, primera mezcla de bibliotecas, pantallas a 320 y 390 dp, fin de audio simulado con precarga, cola y gestos), con firma verificada frente a Native 0.1.1 y capturas en android/native/build/native-preview. Pendiente probar la transferencia entre instalaciones y la equivalencia completa en móvil físico, controles Bluetooth, widgets, nube y Garmin.

Web v69 y floating.css v2. Minirreproductor de escritorio con tamaño solicitado de 184 × 48 px y sin pie. Comprobados los controles en Chrome sin interfaz y el contenido a 164 × 42, 184 × 48 y 240 × 100. El tamaño exterior y el marco dependen del navegador. Se publica desde main:/docs.

Web v68, catalog.css v3 y floating.css v1. Publicación desde main:/docs. Pruebas con node --test tests/*.test.mjs y Chrome sin interfaz. Ventana nativa con audio de prueba, cambios de pestaña, pausa, saltos y cierre. Verificado el desplazamiento independiente de la lista y la descripción entre 960 × 580 y 1920 × 1080. Pendiente comprobar tamaño y colocación de la ventana en el escritorio real. El APK sigue en 0.46.0.

Android 0.46.0 (63), app v67, catalog.css v2, player v21, downloads v7 y browser-downloads v2. Implementada la maqueta de Descargas y el diseño de escritorio desde 960 px. Compilar con android/build.ps1 y publicar desde main:/docs. Pruebas con node --test tests/*.test.mjs y Chrome a 320, 390, 412, 760, 960 y 1280 px. Puente de descargas simulado y prueba web con IndexedDB, audio de prueba, saltos y eliminación conservando la playlist. Pendiente comprobar DownloadManager y la reanudación desde cero en Android físico.

Android 0.45.0 (62), app v66, library v26 y catalog.css v1. Implementadas en Android las tres vistas de la [maqueta](mockups/playlist.html). Compilación con android/build.ps1. Verificados firma v2/v3, mismo certificado y permisos que 0.44.1 y coincidencia de recursos del APK con docs. Pasaron node --test tests/*.test.mjs (30) y gradle -p android/lab testReleaseUnitTest (15). Chrome con puente simulado y datos de prueba entre 320 y 720 px, ambos temas, búsqueda, cambios de lista, filtros, selección, gestos y avance del reproductor. Sin móvil ADB. Falta validar en One UI y probar con la biblioteca real.

Android 0.44.1 (61), app v65, CSS v50 y preferences.css v1. Configuración centraliza el tema y agrupa los ajustes. MainActivity sirve la hoja de estilos compartida con la maqueta. Compilado con android/build.ps1. Mismo certificado y permisos que 0.44.0. Pasaron 28 pruebas Node y 15 de gradle -p android/lab testReleaseUnitTest. Chrome con puente simulado para temas, horario, Bluetooth y apertura de apartados en cinco tamaños. Sin móvil ADB. Pendiente comprobar en One UI.

Android 0.44.0 (60), app v64, native-player v22 y CSS v49. Implementada la [maqueta del reproductor](mockups/reproductor.html) en Android. PlaybackService publica una vista previa del siguiente episodio y comprueba su clave antes de saltar. La cola usa WidgetPanelActivity. Compilado con android/build.ps1, mismo certificado y permisos que 0.43.1. Pasaron 28 pruebas Node y 15 de gradle -p android/lab testReleaseUnitTest. Pruebas en Chrome con puente simulado desde 320 × 568 hasta 800 × 390 en horizontal. Sin móvil ADB. Probar en Samsung el cambio de episodio, la cola y la vista flotante.

[Maqueta de Playlist, Novedades y Biblioteca](mockups/playlist.html). Navegar con la barra inferior o abrir #news, #library y #settings. El selector de tema está en Configuración. Un toque despliega la descripción en la playlist. Mantener pulsado selecciona. En Global, deslizar a la derecha mueve a Correr y a la izquierda quita de Global. Menú con Mover y Añadir. Revisadas las tres vistas en Chrome entre 320 y 412 px, con gestos táctiles simulados a 320 y 390 px. Solo ejemplos en memoria. Configuración ya se implementó en 0.44.1. Las otras tres vistas se implementaron en 0.45.0.

Android 0.43.1 (59), app v63. Abrir la app una vez para sincronizar podcast-theme mediante WidgetBridge.setTheme. Los widgets y las filas aplican WidgetLight o WidgetDark. Probar en One UI con el tema opuesto y alternar en Configuración → Visualización. Sin móvil ADB. Pasaron 27 pruebas Node y 15 de gradle -p android/lab testReleaseUnitTest con Robolectric, incluidos ambos temas del sistema. Comunicación del cambio probada con puente simulado en Chrome. APK compilado con android/build.ps1, mismo certificado y permisos que 0.43.0.

Android 0.43.0 (58), app v62 y native-player v21. Implementada la [maqueta del widget de reproducción](mockups/widget-reproduccion.html). PlayerWidget cambia a la vista grande desde 130 dp de altura. WidgetPanelActivity muestra la cola y la velocidad de PlaybackService. Firma v2/v3 verificada con el mismo certificado y permisos de 0.42.0. Compilado con android/build.ps1. Pasaron 27 pruebas de Node y 13 de gradle -p android/lab testReleaseUnitTest. Revisadas capturas de Robolectric API 34 y apertura del reproductor en Chrome con puente simulado. Sin móvil ADB. Falta probar en One UI el redimensionado y los controles durante la escucha.

Android 0.42.0 (57), app v61, library v25 y daily-news v4. Implementada la [maqueta del widget de playlist](mockups/widget-playlist.html) con RemoteViews, tarjeta fija y lista desplazable. La altura la decide el lanzador y el tema sigue a Android. Abrir la app tras actualizar para que WidgetBridge guarde las duraciones locales. El total se oculta si hay tiempos desconocidos. Sin permisos nuevos. Compilar con android/build.ps1. Firma v2/v3 comprobada contra la 0.41.1. Pasaron node --test tests/*.test.mjs (27) y gradle -p android/lab testReleaseUnitTest (7). Robolectric API 34 con gráficos nativos para ambos temas, controles y filas a 220–390 dp. Apertura de playlist y ficha probada en Chrome con puente simulado. Sin móvil ADB. Falta validar en One UI el redimensionado, la reproducción y el desplazamiento del widget ya instalado.

Android 0.41.1 (56). Iconos propios de FloatingPlayer para pausa y saltos de 30 segundos sin cifra. Mantener pulsada la portada alterna los dos tamaños. Pasaron las cuatro pruebas de gradle -p android/lab testReleaseUnitTest con Robolectric, incluida la pulsación larga. Compilado con android/build.ps1 y firma v2/v3 verificada frente a 0.41.0. Iconos revisados en navegador. Pendiente comprobar en móvil físico.

Android 0.41.0 (55), app v60 y CSS v48. FloatingPlayer se monta desde PlaybackService con TYPE_APPLICATION_OVERLAY. Se comprueba Settings.canDrawOverlays al pulsar el botón del reproductor grande y al volver de Ajustes. Único permiso nuevo SYSTEM_ALERT_WINDOW. Compilar la app normal con android/build.ps1 según README. Certificado v2/v3 igual al de 0.40.0. Pruebas mediante node --test tests/*.test.mjs y gradle -p android/lab testReleaseUnitTest con Robolectric API 34. En Chrome se simuló la llamada desde el reproductor. Pendiente comprobar en Samsung la vuelta de Ajustes, el óvalo sobre Maps en vertical y horizontal, el cierre y el control Bluetooth. Sin móvil ADB ni publicación.


Android Lab 0.40.0-lab.1 (1), com.eduardocvk.podcast.lab, app v59. La instalación normal 0.40.0 permanece separada. El servicio comparte EpisodePlayer y PlatformPlayer. Gradle sustituye PlayerFactory por la variante de Lab con ExoPlayer 1.6.1 y mediciones. Desde la raíz con JDK 21, ANDROID_HOME y Gradle 8.10.2 ejecuta gradle -p android/lab testReleaseUnitTest assembleRelease. Firma android/lab/build/outputs/apk/release/TotalPodcastLab-release-unsigned.apk con apksigner sign --ks <almacén> --ks-key-alias <alias> --ks-pass env:PODCAST_SIGNING_PASSWORD --out <apk-lab> <apk-sin-firmar>. Verifica con apksigner verify --verbose y aapt2 dump badging. El build.ps1 habitual sigue sin incluir Media3.

Verificados firma v2/v3, alineación y recursos de Lab (654402 bytes), recompilación estándar temporal, 3 pruebas Robolectric API 34 y 27 pruebas Node. Configuración de Lab comprobada con puente simulado en Chrome a 320/390/412/720 px. Sin publicación ni móvil ADB. Pendiente medir arranque y cortes reales a igual red, posición y velocidad, además de cambios de pista, descargas, saltos y Bluetooth. No vincular Lab a la biblioteca compartida durante la comparativa.

Android 0.40.0 (54), app v58 y CSS v47. Barra inferior flotante para Android hasta 720 px CSS. setupPlayerDock refleja la portada y los controles nativos. Pasaron 27 pruebas con node --test tests/*.test.mjs. En Chrome con puente simulado a 320/390/412/720 px se verificaron pausa y reproducción, apertura por portada, cierre por gesto, último episodio visible, falta de imagen y retirada del óvalo sin episodio. APK firmado v2/v3 con el certificado de 0.33.0. Sin publicación ni móvil ADB. Pendiente comprobar gestos y reproducción real en Android.

Android 0.33.0 (53), app v57 y CSS v46. Carrusel de portada y descripción en el reproductor ampliado. Preferencias locales por feed (podcast-rates-v1) compartidas con PlaybackResume para cambios de episodio y widget. PlaybackService aplica la velocidad después de start y la vuelve a comprobar a los 400 ms. Pasaron 27 pruebas de Node y la navegación táctil en Chrome con puente simulado a 320/390/412/720 px. APK firmado v2/v3 con el certificado de 0.32.1. Sin publicación. Sin dispositivo ADB, queda comprobar la velocidad audible al arrancar en frío, reanudar y cambiar de programa desde el widget y la cola.

Android 0.32.1 (52), app v56, CSS v45 y daily-news v3. Historial y Estadísticas pasan a Configuración → Mi escucha. En Biblioteca, abre un programa seguido y despliega Descarga automática. Se conservan el destino y la fecha de activación. La restricción Wi-Fi se puede cambiar por programa y se hereda de la preferencia anterior. En Chrome con puente simulado a 320/390/412/720 se comprobó la navegación de vuelta, el cambio de reglas y la incorporación de episodios manual y programada. Se corrigió el ancho de las filas de episodios con acciones a 320 px. Pasaron 26 pruebas con node --test tests/*.test.mjs y se verificó la firma v2/v3 con el certificado de 0.32.0. Sin móvil conectado, sin publicación.

Android 0.32.0 (51), app v55, CSS v44 y daily-news v2. Novedades contiene Historial y Estadísticas por periodo. ListeningLog crea listening.db local al usar la función y agrega muestras del servicio por día y clave, sin migrar posiciones antiguas. Descargas inteligentes por programa y destino, Wi-Fi por defecto. DailyNewsJob encola en Android y entrega los resultados al importar las novedades. APK firmado v2/v3 con el certificado de 0.31.15. Pasan node --test tests/*.test.mjs (25), TransportPressTest, MediaByteRangeTest y AudioRedirectsTest. Muestreo probado aisladamente con reloj simulado. Chrome a 320/390/412/720 con puente simulado para fechas, ranking, RSS, actualización diaria, asignación y duplicados. Falta validar en móvil real el registro con pantalla apagada, la ejecución programada y la espera de Wi-Fi. Sin dispositivo ADB.

Garmin 0.4.1 enviada el 16 de diciembre de 2026 a la misma beta privada. Garmin verificó la firma y la compatibilidad con FR970. El formulario de actualización confirmó 0.4.1 como última versión. La ficha de descarga aún mostraba 0.4.0 (interna 14) justo después del envío. Ocho pruebas de simulador en PlaybackTests.mc. En reloj físico, comprobar apertura antes y después de sincronizar Correr, reanudación tras reordenar o retirar el último episodio y reapertura desde los botones. Si se repite el doble error de medios, recoger hora, versión de firmware y registro Connect IQ. La lectura de metadatos no garantiza que Garmin pueda decodificar el audio completo.

Garmin 0.4.0 enviada el 14 de diciembre de 2026 a la [misma beta privada de Total Podcast](https://apps.garmin.com/apps/d3dd7bef-c29a-436b-8f83-a84e23a9d56f), con autorización expresa para aceptar las condiciones de Garmin. Firma y compatibilidad con Forerunner 970 verificadas por Garmin. El formulario de actualización confirma 0.4.0 como última versión. PRG e IQ compilados con SDK 9.3.0 para fr970 y clave pública idéntica a 0.3.10. Nuevo permiso Background. Abrir Playlists del proveedor, revisar Ajustes → Auto al cargar, enviar Correr y conectar el reloj vinculado al cargador dentro de cobertura Wi-Fi. Evento solicitado cada 900 s, intervalo de 3600 s entre inicios automáticos. Probar también el modo manual y revisar Ajustes → Descargas tras cancelar o completar. Siete comprobaciones de decisión con APIs simuladas. El inicio de sincronización desde el servicio, los tiempos y la presentación en hardware quedan pendientes de prueba. Tras el envío, la ficha aún mostraba 0.3.10 (interna 13).

Android 0.31.15 (50), app v54 y estilos v43. Los mandos de transporte saltan ±30 s. TransportPress distingue pulsaciones largas por repetición marcada o duración desde 650 ms, con salto corto de reserva si falta la liberación tras 2,5 s. Se conserva la selección explícita de la cola. En pausa se detiene el temporizador del servicio. Se evitan búsquedas de metadata y actualizaciones de fichas por cada segundo de progreso. Cambios visuales específicos de Android en navegación, biblioteca, listas y reproductor. APK local firmado v2/v3 con el certificado de 0.31.14. Pasaron node --test tests/*.test.mjs (23), TransportPressTest, AudioRedirectsTest y MediaByteRangeTest (compilar las clases homónimas y sus pruebas con javac --release 8 y ejecutar sus main). Chrome con puente simulado a 320, 390, 412 y 720 px, sin desbordamiento horizontal. Sin dispositivos ADB. Para probar en el coche parado, reproducir un capítulo intermedio desde el minuto dos, pulsar siguiente y anterior una vez y luego mantener un segundo. Comprobar también en pausa y con pantalla bloqueada. Sin publicación web ni push.

Android 0.31.14 (49) y estilos v42 amplían las fichas de Playlists. En Chrome, Global y Correr pasaron de 53 a 61 px de alto con 10 px de margen por lado en pantallas de 320, 390 y 720 px. A 1.160 px pasaron de 75 a 86 px y ganaron 12 px de ancho dentro de la columna de contenido. Las medidas se tomaron comparando los estilos anteriores y nuevos. Pendiente comprobarlo en un móvil físico.

Android 0.31.13 (48) e interfaz web v53 abren una vista previa del podcast al tocar un resultado de Biblioteca y animan la flecha mientras se actualiza Novedades. En Android, Configuración → Novedades permite activar y elegir la hora de la recarga diaria. Android puede aplazarla por red o batería. El aviso silencioso cuenta los episodios detectados y abre Novedades; pide permiso de notificaciones al activar la opción. Pasaron 21 pruebas JavaScript y se verificaron la vista previa, la animación, el ajuste de hora y la apertura de Novedades con un aviso simulado en Chrome. APK firmado con el certificado habitual. Falta probar la ejecución programada y la notificación en un móvil físico. La búsqueda usa Apple Podcasts y las altas por RSS. La API de catálogo de Amazon Music requiere acceso aprobado.

Android 0.31.12 (47) corrige las portadas del widget de playlist. Cada fila recibe su portada o el icono de Total Podcast cuando se reutiliza. Al terminar de cargar las portadas se agrupan los avisos al widget y se actualizan las filas. El widget elige la imagen por la identidad del episodio cuando está disponible y evita inferirla de un enlace compartido por episodios con portadas distintas. Pasaron 19 pruebas JavaScript, incluida la regresión del puente del widget. APK compilado y firmado con el mismo certificado que 0.31.11. Falta comprobar el scroll del widget en un móvil físico con episodios de varios programas.

Android 0.31.11 (46) e interfaz web v51 integran la búsqueda y el alta por RSS en la lupa de Biblioteca. Biblioteca aparece antes que Novedades y Configuración usa una rueda dentada. En Playlists, una marca sobre la portada identifica los episodios descargados. En Novedades, la portada abre la ficha del episodio. Atrás de Android vuelve desde la ficha del podcast a Biblioteca. Se verificaron la búsqueda, la suscripción, la indicación de descarga, las portadas y el flujo de vuelta con el puente Android simulado en Chrome a 320 y 1.160 px. También pasaron las 18 pruebas JavaScript y se verificó la firma del APK. Pendiente probar el botón y el gesto Atrás en un móvil físico.

Android 0.31.10 (45) e interfaz web v50 resaltan en Novedades los episodios detectados al actualizar un feed que ya tenía episodios. El resaltado se conserva al navegar y acumula las novedades hasta que se vuelve a cargar la aplicación. La primera consulta de un feed sin episodios sirve de referencia. Se verificaron la actualización con botón y gesto, la navegación y el reinicio de la sesión en Chrome con un RSS simulado, en tema claro a 1.160 px y oscuro a 360 px. Pasaron las 18 pruebas JavaScript. APK firmado con el mismo certificado que 0.31.9. Falta probar en un móvil físico.

Android 0.31.9 (44) comprueba hasta 15 redirecciones HTTPS cuando el gestor de descargas de Android devuelve el error 1005. Si encuentra el destino, vuelve a encolar la descarga una vez. Detecta bucles y muestra el motivo si no puede resolver el enlace. Para reproducir la prueba en un teléfono, abre Descargas e intenta descargar de nuevo el episodio afectado. APK firmado con el mismo certificado que 0.31.8. Pasaron 8 casos de redirecciones, 14 de rangos de audio y 18 pruebas JavaScript. No había ningún dispositivo ADB conectado ni se disponía del enlace del episodio afectado.

Android 0.31.8 (43) precarga en segundo plano el siguiente episodio de la cola si su audio es remoto y no está descargado. Usa esa carga al terminar el actual o al elegir ese mismo episodio a mano. Si el primer arranque en streaming falla de forma recuperable, vuelve a abrir el audio una vez. APK compilado y verificado con el mismo certificado que 0.31.7. Pasan las 18 pruebas JavaScript. Pendiente probar en Android físico el paso automático, el cambio manual al siguiente y el primer arranque con un fallo temporal. No había ningún dispositivo ADB conectado.

Garmin 0.3.10 reintenta una vez el episodio si se corta la conexión, hay un error temporal del servidor o llega un archivo incompleto. Mantiene los episodios que ya descargó y muestra el número de episodio y el código si el fallo persiste. Para comprobarlo en el Forerunner 970, envía Correr y sincroniza por Wi-Fi. Si vuelve a fallar, anota el mensaje y el código del reloj. PRG e IQ firmados y compilados para fr970. Callback comprobado con cinco escenarios y APIs Garmin simuladas. Enviada a la ficha beta existente con autorización expresa para aceptar las condiciones de Garmin. Garmin verificó la firma y el Forerunner 970 y registra 0.3.10 como última versión en el formulario de actualización. La misma ficha beta ya muestra 0.3.10 (interna 13) con Descargar habilitado. Pendiente probar la sincronización de Correr en el reloj.

Garmin 0.3.9 pone Volumen primero en el perfil del reproductor. PRG e IQ compilados para Forerunner 970 con monkeyc y la clave habitual. Enviada a la ficha beta existente el 4 de diciembre de 2026 con autorización expresa para aceptar las condiciones de Garmin. Garmin verificó la firma y la compatibilidad con Forerunner 970, y el formulario de actualización registra 0.3.9 como última versión. La ficha de descarga aún mostraba 0.3.8 después del envío. Pendiente comprobar la instalación y el control de volumen en el reloj físico.

Android 0.31.7 (42) registra la reanudación mediante teclas multimedia, reduce la cola enviada al servicio, conserva el ID en el widget y permite intentar los enlaces HTTP por HTTPS. Descargas distingue las respuestas no reproducibles, los errores del editor y los fallos al guardar. APK firmado. Pendiente medir el arranque en frío y probar los auriculares y los episodios afectados en el móvil físico.

Web, interfaz v49. La sincronización de biblioteca recupera el ID del episodio a partir de la clave en registros antiguos del widget. Esto permite el paso previo al envío de Correr. Se comprobó el caso con node --test tests/*.test.mjs. Pendiente probar el envío de la biblioteca real desde el móvil.

Android 0.31.6 (41) incluye los estilos móviles v38. APK compilado con android/build.ps1 y firmado con el certificado habitual.

Web móvil, estilos v38. Playlists deja más espacio a los títulos y Descargas limita el ancho de las filas y de los menús. Los estilos se aplican hasta 720 px. Pasaron 17 pruebas de Node. Queda la comprobación visual en un teléfono.

Android 0.31.5 (40) incorpora la interfaz v48. APK compilado con android/build.ps1 y firmado con el certificado habitual.

Web, interfaz v48. Global mantiene el gesto cuando pierde captura un elemento dentro de la tarjeta. El reproductor se desplaza verticalmente entre las posiciones reales de la vista pequeña y la ampliada, con opacidad constante. Pasaron 17 pruebas de Node, incluida la regresión de captura del gesto. Queda una comprobación táctil en un teléfono físico.

Android 0.31.4 (39) incluye la interfaz v47. El servicio nativo libera el audio terminado y quita el archivo de Descargas. Compila con android/build.ps1. Queda probar el gesto y el borrado en un teléfono físico.

Web, interfaz v47. En Global, arrastra un episodio hasta el borde opuesto para moverlo a Correr hacia la derecha o quitarlo de Global hacia la izquierda. Al terminar de forma natural, se retira de la lista de origen y se borra su descarga local si estaba disponible. Se conserva el historial. Pruebas: `node --test tests/*.test.mjs`, 16 casos con las comprobaciones del umbral, la ausencia de duplicados y el evento de final natural.

Web, interfaz v46. Configuración → Descargas permite elegir la playlist de las nuevas descargas, con Global por defecto y sin duplicados. Las pestañas abren la vista Playlists, Novedades limita los títulos a tres líneas y Descargas sitúa las acciones a la derecha y muestra el tamaño al terminar. El filtro Mostrar se mantiene dentro de la pantalla. En Explorar, el campo se etiqueta «Buscar». El reproductor ampliado se minimiza con el tirador o deslizando hacia abajo desde arriba. El pequeño se amplía al deslizar hacia arriba. La velocidad se muestra a la derecha de los controles y abre el selector. Se probaron ambos gestos y la velocidad con el puente Android simulado en Chrome. En Chrome se comprobaron las descargas desde Novedades y Biblioteca, el menú de Descargas y seis combinaciones de ancho y longitud de autor entre 280 y 390 px. Pruebas: `node --test tests/*.test.mjs`.

Android 0.31.3 (38) compacta el widget de playlist. La cabecera muestra «Total Podcast» a 13 sp. La fila activa deja los tres mandos a la derecha y una sola línea de progreso debajo, desde el borde de la miniatura hasta el tiempo restante. El ancho mínimo es de 220 dp. Configuración → Widgets permite elegir una playlist. Tocar la cabecera abre esa lista. Las nuevas descargas de Android omiten la notificación del sistema. Queda probar el widget y las notificaciones en un móvil físico. Compila con android/build.ps1. Para comprobarlo en el móvil, abre la playlist elegida desde la cabecera del widget y reproduce un episodio con duración conocida.

Android 0.31.2 (37) publica los saltos −30 y +30 s como botones de la sesión multimedia y de la notificación de Android. Los mandos que envían teclas multimedia de anterior y siguiente siguen actuando sobre la cola. Verifica los tres botones al bloquear un Samsung con la Now bar activa y comprueba el cambio de episodio con un mando Bluetooth. APK compilado con android/build.ps1. Queda la prueba en hardware.

Web, interfaz v43. Correr conserva su nombre y su lista, con «Sincronizar con el reloj» como primer botón destacado. En Biblioteca, abre un podcast para ver los cuatro controles compactos de cada capítulo. Comprobados en Chrome a 320 px la posición del botón de Correr, el espacio de la fila y los controles para marcar y añadir. En Biblioteca, la portada abre los capítulos, el orden está al lado del título, y la ficha tiene una flecha de vuelta y el filtro «Mostrar» junto a los controles. Garmin se gestiona desde Configuración. Estas rutas y el diálogo del código se comprobaron en Chrome. La app abre Biblioteca al iniciar. Explorar muestra el botón «RSS» junto a Buscar, sin subtítulo. Se comprobó el arranque en Biblioteca y la apertura del formulario RSS. Las pruebas se ejecutan con `node --test tests/*.test.mjs`.

Android 0.31.1 (36) incorpora la interfaz v43. En el widget Global solo la fila activa se amplía con los controles −15 s, reproducir o pausar y +30 s. La barra y el tiempo restante quedan en esa misma fila. Compilado con android/build.ps1. Pendiente comprobarlo en un móvil físico.

Web, interfaz v40. Desde Novedades se abre la ficha del episodio y se distinguen los episodios añadidos y descargados. Las descargas compatibles se guardan en el navegador. Al terminar un episodio de forma natural, se retira de la lista de origen y aparece como escuchado en las otras. Los títulos largos se desplazan dentro de una línea. Verificación: `node --test tests/*.test.mjs` y prueba en Chrome a 360 px con un episodio de prueba para la ficha, los estados, la descarga tras recargar y el desplazamiento.

Android 0.31.0 (35) incorpora esos cambios de interfaz, añade al widget de Global una barra de progreso y el tiempo restante del episodio activo, y elimina el cierre automático tras diez minutos de pausa. Para compilar y firmar, usa el comando de compilación del README. Se compiló y se verificó la firma del APK. Pendiente comprobar la pausa prolongada y la actualización del widget en un móvil físico.

Android 0.30.0 retira el episodio de la playlist de origen al terminar de forma natural. Conserva el historial y las otras playlists. Recupera el programa y la portada desde la biblioteca o RSS. El reproductor grande ofrece velocidad arriba de 0,5× a 2× con ajustes de 0,1×. Se retira la opción de ordenar por duración. Pasaron 13 pruebas JavaScript, simulación de fin de episodio y selector móvil, auditoría de la copia de Global (86 nombres de programa y 86 portadas con la lectura de RSS de Android simulada) y verificación de firma. Queda probar en Android físico.

Android 0.29.0 añade mandos multimedia de siguiente y anterior, mantiene los saltos de −15/+30 s, y publica portada y cola activa mediante MediaSession. Configuración de Bluetooth permite autorizar equipos emparejados, marcar los conectados y reanudar la sesión al detectar una salida elegida. También permite ordenar por duración. Pasaron 11 pruebas JavaScript y se verificó la firma del APK. Pendiente comprobar asociación, reconexión con la pantalla bloqueada, controles, portada y cola en hardware real.

Android 0.28.0 fija el widget de playlist en Global y añade al widget del reproductor una barra indicativa y el tiempo restante. El reproductor pequeño muestra rebobinar, reproducir y avanzar en fila. Los detalles tienen una flecha de vuelta y la consulta manual de duraciones aparece solo en Global. Once pruebas JavaScript superadas, interfaz comprobada a 360 px con puente nativo simulado y APK firmado con la clave anterior. Pendiente comprobar los widgets en un móvil físico.

Android 0.27.1 empaqueta la corrección final de duraciones: consulta de RSS y audio, actualizaciones progresivas y recuperación del guardado si se llena la cuota. APK firmado con la clave original y verificado por apksigner. Pasaron 11 pruebas JavaScript. Pendiente comprobarlo en Android físico.

Garmin 0.3.8 solicita al reproductor nativo iconos de playlists, reproducir y pausar, saltar 30 segundos en ambas direcciones, episodio anterior y siguiente, volumen y fuente. El icono de biblioteca abre las listas descargadas, con «Continuar» y «Ajustes» para sincronizar o vincular. Se compiló para fr970 y se verificó la misma clave pública que en 0.3.7. La posición de los iconos depende del firmware y falta comprobar el menú en el reloj físico. Enviada a la ficha beta existente el 2 de diciembre de 2026 con autorización expresa para aceptar el acuerdo y las condiciones de Garmin. Garmin validó la firma y el Forerunner 970, y confirma 0.3.8 como última versión en el formulario de actualización. La ficha permanecía en BETA / Aplicación pendiente y aún mostraba 0.3.7 al recargar.

Web. Al abrir una playlist se consultan hasta cuatro episodios a la vez, primero desde sus RSS y después desde el audio si faltan metadatos. Cada resultado se guarda y actualiza la fila y el total sin esperar al resto de la lista. Si el navegador agota su cuota, descarta las descripciones recuperables de la caché RSS y vuelve a guardar la biblioteca con las playlists intactas. «Consultar duraciones» permite reintentar los datos que sigan pendientes. Verificación: node --test tests/*.test.mjs y abrir Global en la web para observar los primeros resultados mientras sigue la consulta.

Android 0.27.0 y web recuperan duraciones ausentes con «Consultar duraciones» en la playlist y al reproducir un episodio. Android consulta también los archivos locales. El total marca las duraciones que siguen faltando. Para comprobarlo, abre una lista con episodios sin duración, ejecuta la consulta y vuelve a abrirla para confirmar que los datos se conservan. Diez pruebas JavaScript superadas con node --test tests/*.test.mjs y APK compilado y verificado con la clave original. Pendiente comprobar archivos locales en un Android físico.

Garmin 0.3.7 enviada a la ficha existente con autorización del usuario el 2 de diciembre de 2026. Garmin verificó el paquete y la firma para Forerunner 970; la ficha muestra Total Podcast, versión 0.3.7 y estado BETA / App pending. Pendiente probar instalación y aspecto en el reloj físico.

## Identidad Total Podcast — 2 de diciembre de 2026

Android 0.26.0 y Garmin 0.3.7 compilan con nombre e icono Total Podcast; web actualiza cabecera y favicon. Se conservaron identificadores y claves de firma. La ficha de Garmin no se ha enviado: el selector de archivos no respondió. Pendiente cargar el IQ y el icono nuevo y comprobar la versión en el reloj físico. APK firmado y ocho pruebas JavaScript superadas. Materiales gráficos en el directorio de entregables de la sesión; el SVG fuente está en `docs/total-podcast.svg` y `garmin/resources/icon.svg`.


## Entrega Android 0.25.0 — 2 de diciembre de 2026

El minirreproductor queda junto a la navegación. Los widgets solicitan portadas HTTPS; las listas muestran duración por episodio y total, señalando datos faltantes. La función `podcast-library-sync` versión 2 conserva portadas y duraciones incluso con clientes anteriores. Al actualizar los feeds se recuperan metadatos de episodios importados con coincidencia inequívoca; M3U admite duración EXTINF. APK compilado y firmado; pruebas de JavaScript, navegador simulado y servicio real con datos temporales correctas. Pendiente comprobar widgets y diseño en teléfono físico y revisar feeds inaccesibles. Sigue los pasos de compilación de esta guía; nunca subas claves ni datos personales.


Android 0.24.0 añade episodios descargados desde Novedades a Global y permite moverlos a otra playlist. Garmin beta 0.3.6 abre el reproductor nativo al entrar si hay episodios descargados y prepara la portada durante la sincronización. El servicio podcast-watch-sync versión 4 admite una URL de imagen HTTPS; una portada fallida no debe impedir el audio. El cambio está compilado y probado con servicio y navegación simulados, pendiente comprobar descarga de portada, entrada al reproductor y acceso a opciones en el Forerunner 970 físico. Hay que volver a enviar Correr y sincronizar el reloj para recibir las portadas. Beta 0.3.6 enviada a Garmin Developer con aceptación expresa del usuario. Garmin verificó la firma y el formulario de actualización confirma que la última versión es 0.3.6; la ficha pública aún mostraba 0.3.5 inmediatamente después. Pendiente comprobar el 970 físico.

Android 0.23.0 y web muestran controles compactos junto al título, recuento y suma de duraciones disponibles. RSS iTunes y catálogo aportan duración; cuando faltan valores se indica que el total está incompleto. Novedades muestra descargar y añadir a playlist. APK firmado y pruebas JavaScript y navegador simuladas superadas; pendiente comprobar el diseño y los enlaces de descarga en dispositivos físicos.

Android 0.22.0 y web abren directamente la playlist activa, muestran pestañas horizontales y acciones de selección por iconos. Configuración tiene pantalla propia y Novedades oculta avisos tras diez segundos. APK firmado; pruebas JavaScript y navegación simulada correctas. Pendiente comprobar disposición y gestos en móvil físico.

Android 0.21.0 y web incorporan pestañas de playlists, selección múltiple con acciones para mover o quitar episodios y menús separados. APK compilado. Pendiente verificar pulsación larga y gestos en móvil físico.

Android **0.20.0** y la web incorporan tema oscuro, una playlist más compacta con controles de reproducción, acciones por pulsación larga, arrastre visible, detalles de episodio y Novedades sin historial. La descripción se obtiene del feed cuando está disponible. APK firmado y ocho pruebas JavaScript superadas. Pendiente comprobar los gestos en Android físico.

## Punto de partida

Garmin **0.3.5** presenta una pantalla inicial con el último episodio descargado y acceso a reproducir u opciones; las playlists, sincronización y vinculación quedan en el menú. Se conserva el reproductor nativo de Garmin durante la reproducción. El gráfico es genérico: portar la imagen real de cada episodio y mantenerla sin conexión sigue pendiente. IQ firmado y compilado para fr970; falta comprobar navegación, reanudación, reproducción y aspecto en el 970 físico. Beta 0.3.5 enviada a Connect IQ Developer tras aceptación expresa del usuario; Garmin verificó la firma y la ficha muestra versión 0.3.5, canal BETA y estado App pending. Pendiente probar en el reloj físico.

Android **0.19.0** amplía el widget de playlist con lista desplazable, botones por episodio y controles de reproducción/pausa, saltos y cambio de lista. Guarda una copia privada local de los datos necesarios para reproducir cada episodio, consulta las descargas locales y el diario de progreso, y deja el tamaño ajustable. Al actualizar desde 0.18 hay que abrir la app para que actualice los datos de las listas del widget. APK compilado y firmado con la clave anterior; pruebas JavaScript y puente simulado con 60 episodios correctas. Falta verificar desplazamiento, reproducción desde launcher, reanudación, descargas y colores en un móvil físico; el servicio usa RemoteViewsService con BIND_REMOTEVIEWS.

Android **0.18.0** incluye dos widgets nativos de pantalla de inicio: reproductor compacto con retroceso, reproducción/pausa y avance cuando hay una sesión activa; y playlist con hasta tres títulos, botón para cambiar de lista y acceso a la playlist en la app. Sin sesión activa el widget del reproductor abre la app. Las listas se actualizan cuando Android guarda la biblioteca; se guardan localmente solo los identificadores, nombres y tres títulos. El script de compilación genera ahora R.java con aapt2. APK compilado y firmado con la clave anterior; el manifiesto declara los dos proveedores. Pasaron pruebas JavaScript, simulación del puente y navegación, pero falta comprobar la aparición, tamaño, controles y actualización real de ambos widgets en un móvil físico. Para instalarlos, mantén pulsado el fondo de inicio, elige Widgets y busca Podcast.

Android **0.17.1** y la web muestran el icono + para crear una playlist; las acciones de actualizar conservan la flecha circular. En Chromium se comprobaron el icono, la apertura del diálogo y la acción de actualizar. El APK se compiló y verificó con la clave anterior; falta probarlo en móvil físico.

Android **0.17.0** y la web envían al reloj únicamente desde el botón «Sincronizar con el reloj» de la playlist Correr; Garmin muestra vinculación y estado. El servicio podcast-watch-sync versión 3, desplegado en el proyecto autorizado, permite que los clientes de una misma biblioteca privada compartan el reloj sin copiar su clave. Para migrar un reloj ya vinculado, vincula primero esa misma biblioteca en el dispositivo que tenía el reloj y abre Garmin para asociarlo; después vincula la biblioteca en los demás equipos. No generar otro código del reloj si ya está asociado. El envío exige Wi-Fi y sincronización manual en el reloj; máximo 12 episodios compatibles HTTPS y no admite archivos locales. El botón rechaza listas vacías o con archivos locales. APK firmado con la clave anterior; pendiente probar en el móvil y 970 físicos. Pruebas reales temporales: tests/watch-progress.integration.mjs y tests/watch-sharing.integration.mjs con PODCAST_TEST_FUNCTIONS configurado; probados progreso, migración, aislamiento y dos orígenes, con limpieza. Prueba simulada en Chromium del envío desde Correr y ocho pruebas JavaScript: correctas.

Android **0.16.0** y la web ya no crean automáticamente una playlist Garmin al iniciar. Global sigue creándose por defecto, Correr sigue preseleccionada para el reloj cuando existe, y no se borran listas existentes. La navegación lateral de la web de escritorio vuelve a mostrar etiquetas junto a los iconos; el menú móvil conserva iconos. APK compilado y firmado con la clave anterior. En Chromium se comprobaron etiquetas de escritorio, menú móvil, conservación de Garmin con episodios y que no se recree tras borrarla; también pasó el envío simulado a Garmin y las pruebas de sincronización y reproductor. Pendiente comprobar la actualización en móvil físico.

Android **0.15.0** muestra Garmin en la navegación y permite vincular el reloj, seleccionar episodios (Correr por defecto) y enviarlos. La vinculación tiene claves independientes: generar otro código desde el reloj sustituye su canal anterior; habrá que vincular de nuevo la web si se cambia de dispositivo. El envío exige pulsar «Enviar al reloj» y sincronizar el reloj por Wi-Fi. Se conservan el máximo de 12 episodios y el requisito de audio compatible HTTPS; los archivos locales quedan fuera. Web y Android presentan más acciones mediante iconos con nombres accesibles; los menús y confirmaciones mantienen etiquetas. APK compilado y firmado con la misma clave que 0.14.0. Pruebas JavaScript y flujo de vinculación/envío simulados en Chromium: correctos. Pendiente probar vinculación, descarga y reproducción en móvil y 970 físicos.

La maqueta editable detallada está en `mockups/android-detallado.html`: se abre sin servidor y permite mover individualmente botones, textos y portadas, cambiar sus dimensiones, añadir notas y exportar o importar el diseño JSON. Es una propuesta visual, no modifica la app. Verificada con Chrome: edición, arrastre, persistencia, ocultar/mostrar y exportación. La maqueta anterior tiene un formato de exportación distinto.

La web selecciona por defecto los episodios de la playlist **Correr** para el envío al reloj. El usuario debe pulsar «Enviar al reloj» y sincronizar el reloj; el cambio no actualiza automáticamente una selección anterior. Se mantiene el límite de 12 episodios y se excluyen archivos locales. El código compartido de Android también incluye el cambio, pendiente de empaquetar en un APK nuevo. Se ejecutaron node --check y las ocho pruebas de library-sync y native-player; falta comprobar el flujo con la biblioteca real.

Garmin **0.3.4** simplifica el nombre de la pantalla principal y muestra cuántos episodios de cada playlist están descargados. IQ compilado y firmado; enviado a Connect IQ Developer con autorización el 1 de diciembre de 2026. Garmin verificó el paquete y la firma, pero la ficha seguía mostrando 0.3.3 tras el envío. Falta verificar la versión visible y probar en el 970 físico.

Android **0.14.0** añade las playlists Global y Garmin si aún no existen. Global se selecciona al añadir episodios y Garmin se preseleccionaba al preparar el envío al reloj. Las playlists admiten mover episodios entre ellas. Novedades admite actualizar deslizando hacia abajo y muestra hasta 50 episodios recientes.

Android **0.13.0** compacta el reproductor, añade un tirador para ampliarlo y agrupa las acciones de episodios en un menú. Las playlists admiten arrastrar las filas y conservan Subir y Bajar en el menú para accesibilidad. La rueda abre Configuración.

Android **0.12.0** y la web incluyen un reproductor ampliable con portada grande. Ampliar y minimizar conserva la reproducción en curso. Los mismos estilos e iconos se aplican a Biblioteca, playlists, descargas y navegación. Sigue pendiente el selector de tema.

Android **0.11.2** y la web alinean los botones en pantallas estrechas y usan iconos de trazo uniforme. Se mantienen los nombres accesibles y objetivos táctiles de 44 px en las acciones de episodio.

Android **0.11.1** reserva el espacio de las barras del sistema y del recorte de pantalla en el contenedor nativo de la WebView. Así la cabecera y la navegación inferior quedan dentro del área útil. Falta probar en un móvil físico con navegación por botones y por gestos. [Adaptación de la WebView a las barras del sistema](https://developer.android.com/develop/ui/views/layout/webapps/understand-window-insets)

Android **0.11.0** y la web adaptan mejor la interfaz al móvil con navegación inferior, portadas grandes en Biblioteca y en la ficha, acciones de episodio con iconos y portada en el reproductor. El diseño compacto se activa hasta 720 px.

Garmin **0.3.3** agrupa las listas en **Playlists**. El texto «0 s» del menú anterior correspondía al punto de inicio. La beta nueva vuelve a descargar una vez los audios guardados por versiones anteriores, comprueba los bytes cuando Garmin informa del total y usa el objeto de audio de la caché para iniciar la reproducción. La beta 0.3.3 se envió con autorización a Connect IQ Developer. Garmin muestra **BETA 0.3.3** y **App pending**. Queda probar en el 970 los dos episodios afectados.

Web y Android **0.10.0** permiten ordenar Biblioteca por nombre o por la fecha del último episodio. La preferencia se guarda en cada navegador o móvil. Biblioteca consulta los feeds con el intervalo diario existente y deja al final los podcasts cuya fecha se desconoce.

La web muestra portadas del catálogo y los feeds en Explorar, Biblioteca, episodios y playlists. Cada suscripción tiene una acción **Dejar de seguir** que conserva sus episodios en las playlists. Las portadas HTTPS se guardan en la caché local de la biblioteca y pueden recuperarse al consultar los feeds.

Android **0.9.0** y la web importan suscripciones OPML y playlists M3U de Podcast Addict. La beta Garmin **0.3.2** muestra el código en la pantalla final de sincronización y en el menú mientras esté vigente. La beta 0.3.2 se envió a Connect IQ Developer con autorización para aceptar las condiciones. La ficha muestra **BETA 0.3.2** y **App pending**. Queda probarla en el 970 físico. El usuario solicita subir cada nueva beta a esta ficha.

Android **0.8.0** recuerda la carpeta seleccionada para cada playlist en el móvil. **Actualizar carpeta** vuelve a buscar archivos y añade los que falten. **Cambiar carpeta de audio** sustituye la ubicación guardada y conserva las pistas ya añadidas. Android y la web pueden ordenar las playlists por programa y estado de escucha.

Android **0.7.0** añade selección de carpetas y selección múltiple de archivos de audio. Usa `ACTION_OPEN_DOCUMENT_TREE` para leer los audios directos de la carpeta y conservar acceso a través de su permiso. Volver a elegir una carpeta añade los audios nuevos. Android y la web comparten la acción de ordenar playlists por título o fecha.

Android **0.6.0** añade archivos de audio del móvil a las playlists. El selector usa `ACTION_OPEN_DOCUMENT`, `LocalAudio.java` guarda la referencia con acceso persistente y el reproductor Android la abre sin copiar el archivo.

La beta Garmin **0.3.1** envía una solicitud JSON explícita al generar el código y muestra el último fallo al volver al menú. IQ compilado y firmado. Enviada a Connect IQ Developer con autorización para aceptar las condiciones. La ficha muestra **BETA 0.3.1** y **App pending**. Queda probarla en el 970 físico.

Android **0.5.0** añade reproducción en segundo plano y controles del sistema. Android y la [web](https://eduardocvk.github.io/podcast/) comparten listas, suscripciones y progreso. La beta de Garmin **0.3.0** añade intercambio de progreso al pulsar **Sincronizar**. La beta 0.3.0 se envió el 1 de diciembre de 2026 con autorización para aceptar las condiciones de Garmin. Connect IQ Developer muestra **0.3.0**, **BETA** y el estado **App pending**. [Ficha de Garmin](https://apps.garmin.com/apps/d3dd7bef-c29a-436b-8f83-a84e23a9d56f)

```text
git clone https://github.com/eduardocvk/podcast.git
cd podcast
git switch main
git pull --ff-only
```

| Ruta | Contenido |
| --- | --- |
| `docs/` | Interfaz compartida por GitHub Pages y la WebView de Android. |
| `android/` | Aplicación, descargas, servicio de audio, compilación del APK y prueba de rangos. |
| `garmin/` | Proveedor de audio Connect IQ para `fr970`. |
| `backend/watch-sync/` | Función y esquema para vinculación y envío al reloj. |
| `backend/library-sync/` | Función y tabla para sincronizar Android y web. |
| `tests/` | Pruebas que se pueden ejecutar desde un checkout limpio. |

Consulta [el estado de las funciones](FUNCIONES.md) para elegir el próximo bloque. El Excel de preferencias puede tener decisiones del usuario. Mantén ese archivo fuera del repositorio público si contiene matices personales.

## Preparar el equipo

- **Web y pruebas JavaScript**. Instala Node.js 22 o posterior. Sirve `docs/` por HTTP local, por ejemplo `python -m http.server 8080 --directory docs`, y abre `http://localhost:8080/` para probar la interfaz. Para probar la vinculación real usa el origen publicado o despliega una función de pruebas que permita tu origen local. Ejecuta las pruebas de fusión y del puente de audio simulado con `node --test tests/library-sync.test.mjs tests/native-player.test.mjs`.
- **Android**. Instala JDK 17, Android SDK Platform 35 y Build Tools 35.0.0. Usa el mismo almacén de claves de la versión anterior si quieres actualizar la app instalada. Transfiere el almacén por un canal privado y define `PODCAST_SIGNING_PASSWORD` en la sesión. [Android SDK](https://developer.android.com/tools/sdkmanager)
- **Garmin**. Instala Connect IQ SDK y el perfil `fr970`. Usa la misma clave DER que firmó la beta anterior y conserva el ID de `garmin/manifest.xml` al actualizar esa ficha. Transfiere la clave DER por un canal privado. [Connect IQ SDK](https://developer.garmin.com/connect-iq/sdk/)
- **Otra cuenta**. Para leer el repositorio basta la URL pública. Para subir cambios, comprueba los permisos de escritura en GitHub. Para publicar funciones o modificar tablas, necesitas acceso al proyecto Supabase autorizado. Para actualizar la ficha de Garmin, usa la cuenta que tiene acceso a esa ficha en el portal de desarrolladores.

## Compilar y publicar

Android en PowerShell, desde la raíz. Sustituye la ruta del almacén de firma por la de tu equipo. Conserva el alias de la clave usada para las betas.

```powershell
./android/build.ps1 -Platform "$env:ANDROID_SDK_ROOT/platforms/android-35" `
  -BuildTools "$env:ANDROID_SDK_ROOT/build-tools/35.0.0" `
  -SigningKey 'C:/ruta/privada/podcast-android.keystore' `
  -Output "$PWD/Podcast-Android-0.12.0.apk"
```

El script empaqueta el mismo contenido de `docs/`, firma el APK y verifica su firma. Para la siguiente versión aumenta `versionCode` y ajusta `versionName` en `android/src/main/AndroidManifest.xml`.

`PlaybackService.java` mantiene la cola, la sesión multimedia y el reproductor Android. `PlaybackBridge.java` entrega posiciones al cliente y las conserva hasta que este confirma que las guardó. Si la interfaz se cerró, el progreso se sincroniza al reabrirla. En un navegador normal, `docs/player.js` usa el reproductor del navegador.

Web. GitHub Pages publica `main:/docs`. Después de subir el commit, comprueba **Actions → pages build and deployment** y abre la URL pública. Cambia la versión de consulta de los recursos modificados en `docs/index.html` y `docs/app.js` para que el navegador los vuelva a solicitar.

Garmin, desde la raíz con `monkeyc` disponible en el PATH.

```text
monkeyc -e -f garmin/monkey.jungle -y developer_key.der -o PodcastSync-fr970.iq -l 2
```

Verifica el paquete con `tar -tf PodcastSync-fr970.iq`. En el portal, abre **Podcast sync → Upload New Version** y conserva el canal beta. El botón de envío indica que también acepta las condiciones de Garmin. Confirma la autorización para esa acción antes de enviarla y verifica la versión que muestra la ficha. [Portal de Garmin](https://apps.garmin.com/developer/dashboard)

## Servicio compartido

El proyecto Supabase autorizado es `rastro-entrenos` (`odbvjlvjgudvjklnnaym`), con tablas y funciones de Podcast diferenciadas de las de entrenamientos. El código de la web usa estas dos funciones públicas con autenticación propia. Las credenciales de servicio se leen en Edge Functions y quedan fuera del cliente.

- `podcast-watch-sync` sirve la selección y el estado del reloj. La versión 2 intercambia también el progreso de los episodios autorizados en la selección, con la misma revisión de biblioteca que usan Android y web. El cliente web se configura en `docs/watch-sync.js` y el reloj en `garmin/source/PodcastApp.mc`.
- `podcast-library-sync` guarda suscripciones, listas y posiciones. El cliente se configura en `docs/library-sync.js`. El código compartido se envía en `X-Podcast-Library` y el servidor guarda su huella. Las escrituras con una revisión antigua devuelven 409 y el cliente vuelve a combinar los cambios.

Para recuperar el backend en un proyecto nuevo, instala primero `backend/watch-sync/install.sql` y después `backend/library-sync/install.sql`. La segunda función reutiliza el limitador de altas de la primera. Despliega cada `index.ts` con JWT del gateway desactivado porque ambas funciones validan sus propias credenciales. Ajusta las URL cliente y los orígenes permitidos solo si cambia el destino. En el proyecto actual, ambos esquemas y funciones ya están desplegados.

La prueba `node tests/watch-progress.integration.mjs` usa `PODCAST_TEST_FUNCTIONS` como URL base de Edge Functions. Crea una biblioteca y una vinculación temporales, comprueba los dos sentidos del intercambio, la preservación de cambios recientes y la revocación, y elimina sus datos al terminar.

## Qué verificar en la siguiente sesión

- **Migración de Podcast Addict**. Importa un OPML y comprueba que preserva las suscripciones existentes. Importa un M3U por playlist y verifica el orden y las entradas que se omitieron. La copia integral `.backup` requiere una muestra para comprobar el esquema de las listas personalizadas de la versión del usuario.
- **Código de Garmin**. En la beta 0.3.2, pulsa **Vincular con la web**, espera la sincronización Wi-Fi y verifica que la pantalla de resultado muestra **Código:** seguido de diez caracteres. En el menú del proveedor, comprueba que sigue visible mientras esté vigente.

- **Carpeta recordada en Android**. Elige una carpeta, cierra la app, añade otro audio a esa carpeta y pulsa **Actualizar carpeta** tras volver a abrir la playlist. Comprueba que se añade una sola vez. Si actualizas desde la 0.7.0, elige la carpeta una vez para guardarla. Falta validar los permisos persistentes y la reproducción en modo avión en un móvil físico.

- **Carpetas y lotes en Android**. Elige una carpeta con audios y archivos de otros tipos. Comprueba los audios detectados, vuelve a elegirla y verifica que no se duplican. Añade varios audios sueltos de una vez. Reinicia el móvil y abre la lista en modo avión. Pasó el flujo de interfaz con un selector simulado. Falta ejecutar el selector de Android y abrir los archivos en hardware.

- **Archivos locales en Android**. Añade un MP3 a una playlist con episodios, cambia el orden y activa el modo avión. Reproduce el MP3, reinicia la app y comprueba la posición. Vincula la biblioteca y confirma que la playlist conserva el audio en ese móvil mientras la web recibe los episodios. Falta ejecutar el selector y reproducir un archivo en un Android físico.

- **Web y Android sincronizados**. Crea una biblioteca compartida en un equipo, vincula el otro con el código privado y comprueba que llegan las listas y el punto de escucha. Cambia una lista mientras el segundo está sin red y verifica al reconectar que conserva los cambios de ambos. Las pruebas del navegador con dos perfiles y las pruebas de la API publicada cubren este intercambio. Falta repetirlo con un Android físico.
- **Descargas Android**. Descarga un episodio, cierra la app, activa el modo avión y vuelve a abrirla. Reproduce el episodio desde **Descargas**, prueba un salto y quita el archivo. La lista y el progreso deben conservarse. Rango de bytes y flujo de navegador simulado probados. Falta la comprobación en el móvil físico.
- **Segundo plano en Android**. Inicia una playlist en el APK 0.5.0, bloquea el móvil y comprueba el sonido y el cambio al siguiente episodio. Prueba pausa, reanudación, saltos y desconexión de auriculares. Reabre la app y comprueba el minuto de escucha. APK firmado y puente probado con un reproductor simulado. Falta ejecutar el servicio y probar los controles en un Android físico.
- **Garmin**. Instala la beta 0.3.0 y vincula el 970 desde **Garmin** en la web. Conecta una biblioteca compartida a Android y web. Pon un episodio a mitad en Android, sincroniza su biblioteca y vuelve a enviarlo desde la web. En el reloj, pulsa **Sincronizar** y comprueba la reanudación. Escucha sin el móvil y vuelve a sincronizar por Wi-Fi. Comprueba el progreso y el estado de escucha en ambos clientes. El servicio está probado. Falta validar la descarga, la reproducción y los eventos multimedia en el 970 físico.

## Registro de entregas

| Entrega | Alcance |
| --- | --- |
| Android 0.1.0 y web inicial | Búsqueda, suscripciones, listas e importación y exportación JSON. |
| Android 0.2.0 y web | Novedades, reproductor, velocidad, saltos y progreso local. |
| Garmin beta 0.2.0 | Envío de selecciones desde la web y descarga por Wi-Fi prevista en el 970. |
| Android 0.3.0 | Descargas, reproducción local, progreso de descarga y retirada de archivos. |
| Android 0.4.0 y web | Biblioteca compartida y progreso entre dispositivos, combinación de cambios y exportación del historial. |
| Android 0.5.0 | Servicio nativo de audio, controles multimedia y guardado de progreso en segundo plano. |
| Android 0.6.0 | Archivos de audio del móvil en playlists, con selección de documentos y reproducción nativa. |
| Android 0.7.0 y web | Importación de carpetas y selección múltiple en Android. Orden de playlists por título o fecha en ambos clientes. |
| Android 0.8.0 y web | Carpeta recordada por playlist en Android. Orden por programa y estado de escucha en ambos clientes. |
| Android 0.9.0, web y Garmin beta 0.3.2 | Importación OPML y M3U. Código de vinculación visible al terminar la sincronización. |
| Garmin beta 0.3.0 y web | Progreso de escucha en los dos sentidos al sincronizar el reloj y asociar la selección a una biblioteca compartida. |
