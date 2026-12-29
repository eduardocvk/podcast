# Funciones de Podcast

Native 0.1.11 preselecciona en «Liberar espacio» las descargas completas sin coincidencia por clave ni URL de audio en ninguna lista. Excluye los archivos compartidos y permite ajustar la selección antes de confirmar.

La web (v74) y Native 0.1.10 desplazan la playlist en ambos sentidos durante la reordenación con el tirador. La tarjeta permanece visible, se indica la posición de destino y el orden se guarda al soltar.

Native 0.1.9 y web v73. Global retira los capítulos completados incluso cuando se escuchan fuera de una playlist. Se conserva el historial y se corrigen las entradas antiguas que todavía tengan la marca de escuchado.

Native 0.1.8 abre el reproductor completo desde el episodio del widget y la pantalla Playlists desde el reproductor. Si falla la consulta de Cast, se activa solo el mando. La web v72 envía la velocidad al cargar el episodio en Cast.

Garmin 0.4.2 (compilada, pendiente de beta). El acceso a las playlists del menú circular usa el logo de Total Podcast y conserva Volumen como primer control.

Garmin 0.4.1 (enviada a la beta, pendiente de probar en el reloj). Al reabrir el reproductor tras sincronizar, localiza el capítulo por identificador aunque cambie de posición. Comprueba los metadatos del audio antes de reutilizarlo y conserva la copia anterior hasta validar y guardar el reemplazo.

Web y Native 0.1.4. La sesión pausada sigue la posición más reciente del mismo episodio al sincronizar. Native recoge el avance del servicio también con la pantalla de la app en segundo plano.

Android Native 0.1.4 es una versión de prueba independiente. En Novedades y en los capítulos de Biblioteca, los indicadores de añadido y descargado tienen círculos independientes de 30 dp con zonas táctiles de 48 dp. Incluye biblioteca y búsqueda, novedades, listas con gestos, descargas, historial, reproductor, ajustes, widgets, ventana flotante y sincronización. En el primer inicio se puede importar una biblioteca JSON. Total Podcast 0.46.1 y Native 0.1.2 permiten escuchar las descargas de la otra edición en el mismo móvil. El asistente temporal de Native combina la biblioteca, importa ajustes y estadísticas y guarda sus propias copias de los audios. Comprueba los vínculos de sincronización y Garmin. El JSON normal sigue sin incluir credenciales. El minirreproductor separa la portada, la pausa y Biblioteca. Historial y Estadísticas pasan a filas separadas si falta espacio. Sincronización permite copiar el código privado sin espacios al crear una biblioteca o al volver a mostrarlo. Al reordenar una playlist, las tarjetas dejan hueco y la cabecera anticipa la posición. Se actualiza la cola de reproducción y al retomar desde la barra se prefiere la última lista utilizada que contenga el episodio, seguida de Global.

Web v69. El minirreproductor muestra solo portada, retroceso, reproducción o pausa y avance. El navegador decide el marco y el tamaño mínimo.

Web v68. Minirreproductor flotante en navegadores compatibles, con carátula, saltos de 30 segundos, pausa y tiempo restante. Descripción plegable y desplazamiento independiente del contenido central en escritorio.

Android 0.46.0 y web. Descargas con filtros, orden, progreso, pausa, reintento y limpieza selectiva. Android reinicia desde cero al reanudar. Navegación compartida con Biblioteca, Novedades, Playlists y Configuración. El reproductor lateral web permite retomar la última escucha pendiente.

Android 0.45.0. Biblioteca en cuadrícula con pendientes y fecha. Novedades por día con filtros de sesión y descargas. Playlists con progreso en directo, selección múltiple, descripción en línea y acciones diferenciadas de añadir y mover. El tema se elige en Configuración.

Android 0.44.1. El selector Claro/Oscuro está únicamente en Configuración. Historial y Estadísticas tienen accesos directos. Preferencias, Dispositivos y Biblioteca agrupan los ajustes.

Android 0.44.0. Reproductor a pantalla completa con portada y descripción, barra de posición con tiempos transcurrido y restante, velocidad, saltos de 30 segundos, cola y acceso directo al siguiente episodio. Vista horizontal a dos columnas.

Android 0.43.1. Los widgets de playlist y reproducción, sus filas y los paneles de velocidad y cola siguen el tema elegido en la app.

Android 0.43.0. El widget de reproducción cambia entre compacto y ampliado al redimensionarlo. Ambos tienen portada pulsable, controles de reproducción, saltos de 30 segundos, progreso y tiempo restante. El ampliado añade tiempo transcurrido y paneles para elegir episodio de la cola y ajustar la velocidad de la sesión entre 0,5× y 2× en pasos de 0,1×.

Android 0.42.0. Widget de playlist con episodio fijo durante la escucha y la pausa, saltos de 30 segundos, progreso parcial sin recargar la lista, título y portada pulsables, duraciones, descargas y temas claro y oscuro. Cuando no hay episodio activo se aprovecha todo el espacio para la lista.

Android 0.41.1. Minirreproductor opcional sobre otras aplicaciones del teléfono. Óvalo móvil de 212 × 48 dp o 88 × 48 dp, con portada, reproducción, pausa, flechas sin cifra para saltos de 30 segundos y cierre independiente en modo completo. Pendiente comprobar sobre Maps en el teléfono.

Android Lab 0.40.0-lab.1. Comparador local Media3 ExoPlayer / MediaPlayer en Configuración. Tiempos de arranque separados por origen, precarga, reintentos y fallos. Pendiente comparar la experiencia real y la estabilidad con pantalla apagada y Bluetooth antes de adoptar otro motor.

Android 0.40.0. Barra flotante con portada circular y reproducción o pausa a la izquierda de las cinco secciones en pantallas de hasta 720 px CSS. Los saltos y la velocidad siguen disponibles en el reproductor ampliado.

Android 0.33.0. Portada y descripción navegables con gestos o puntos. Velocidad por programa en Biblioteca. El reproductor aplica la velocidad al iniciar el audio y la comprueba de nuevo tras el arranque. Pendiente escuchar en un móvil real.

Web y Android. Global permite mover un episodio a Correr con un gesto completo a la derecha y quitarlo de Global con un gesto completo a la izquierda. Terminar de escuchar un episodio retira su descarga del dispositivo.

Web y Android. Las descargas añaden el episodio a la playlist elegida en Configuración → Descargas. Las pestañas están en la parte superior de Playlists, Novedades muestra hasta tres líneas por título y las descargas terminadas indican el tamaño. Desliza desde el minirreproductor para ampliarlo. Desde la parte superior del reproductor ampliado desliza hacia abajo para minimizarlo. La velocidad queda a la derecha de los mandos.

Android 0.31.3. Configuración → Widgets permite elegir la playlist del widget. Tocar «Total Podcast» abre esa playlist. Las nuevas descargas de Android se gestionan desde la app sin notificación de descarga del sistema. Los tres mandos están a la derecha del episodio activo y su barra de progreso ocupa el ancho de la ficha, con el tiempo restante al final.

Android 0.31.15 unifica los saltos de 30 segundos en pantalla y en los mandos multimedia. Pulsación larga para cambiar de capítulo si el equipo la comunica. La interfaz Android incorpora progreso en el minirreproductor y actualiza la presentación de los temas claro y oscuro. Falta prueba física.

Web. Correr queda protegida y tiene primero el botón destacado «Sincronizar con el reloj». En Biblioteca, cada capítulo muestra a la derecha los accesos directos para escuchar, marcar, descargar y añadir a una playlist. Toca la portada para abrir el podcast. El selector de orden está junto al título de Biblioteca, y la vinculación del reloj está en Configuración → Garmin. Biblioteca se abre al iniciar. En Explorar, el botón «RSS» abre el formulario para añadir un feed.

Android 0.31.1. El widget Global sitúa los controles multimedia en la ficha ampliada del episodio activo.

Web. Novedades permite abrir la ficha y distingue «Añadido» de «Descargado». Los episodios terminados se distinguen en otras playlists. Los nombres largos de programa y episodio se desplazan en una sola línea, con soporte de reducción de movimiento.

Android 0.31.0 incluye esos cambios. El widget de Global muestra el progreso y el tiempo restante del episodio activo. Tras pausar, la app deja la sesión disponible hasta que se cierre o el sistema la detenga.

Android 0.30.0 quita el episodio de la playlist de origen al terminar, recupera programa y portada y ofrece un selector de velocidad accesible de 0,5× a 2×. La ordenación por duración queda aplazada. La barra integrada de Google Maps depende de las aplicaciones que Maps ofrece.

Android 0.29.0 implementa anterior y siguiente mediante mandos multimedia, portada y cola que Android expone a equipos compatibles, y reproducción automática para equipos Bluetooth autorizados. Añade ordenación por duración. Pendiente verificar el flujo en hardware real. Siguen pendientes la edición de la cola temporal, el temporizador y Android Auto.

Android 0.28.0. El widget de playlist muestra Global. El widget de reproducción indica el progreso y el tiempo restante. El reproductor pequeño usa iconos de salto y los detalles incluyen una flecha de vuelta. Pendiente comprobar los widgets en un móvil físico.

Garmin 0.3.8 añade controles nativos de reproducción y saltos de 30 segundos, cambio de episodio y acceso a las playlists descargadas. El paquete está preparado para el Forerunner 970. Pendiente comprobar los iconos y su funcionamiento en el reloj físico.

Garmin 0.3.7 enviada con autorización: ficha Total Podcast, paquete y firma verificados, BETA / App pending. Pendiente prueba en Forerunner 970 físico.

## Identidad Total Podcast

- [x] Nuevo nombre y símbolo en web, Android y recursos Garmin.
- [x] APK Android 0.26.0 e IQ 0.3.7 compilados con claves anteriores.
- [ ] Enviar la versión y actualizar la ficha de Garmin; comprobar en dispositivos físicos.


## Actualización 0.25.0

- [x] Duraciones individuales y suma con aviso si faltan datos.
- [x] Sincronización de portadas y duraciones, y recuperación de metadatos de episodios importados cuando la coincidencia es inequívoca.
- [x] Portadas HTTPS de episodio o programa en ambos widgets.
- [ ] Verificar widgets y diseño en Android físico y revisar feeds que no respondan.


Android 0.24.0 añade episodios descargados desde Novedades a Global y permite moverlos a otra playlist. Garmin beta 0.3.6 abre el reproductor nativo al entrar si hay episodios descargados y prepara la portada durante la sincronización. El servicio podcast-watch-sync versión 4 admite una URL de imagen HTTPS; una portada fallida no debe impedir el audio. El cambio está compilado y probado con servicio y navegación simulados, pendiente comprobar descarga de portada, entrada al reproductor y acceso a opciones en el Forerunner 970 físico. Hay que volver a enviar Correr y sincronizar el reloj para recibir las portadas. Publicación de la beta pendiente.

Android 0.23.0 y web muestran controles compactos junto al título, recuento y suma de duraciones disponibles. RSS iTunes y catálogo aportan duración; cuando faltan valores se indica que el total está incompleto. Novedades muestra descargar y añadir a playlist. APK firmado y pruebas JavaScript y navegador simuladas superadas; pendiente comprobar el diseño y los enlaces de descarga en dispositivos físicos.

Android 0.22.0 y web abren directamente la playlist activa, muestran pestañas horizontales y acciones de selección por iconos. Configuración tiene pantalla propia y Novedades oculta avisos tras diez segundos. APK firmado; pruebas JavaScript y navegación simulada correctas. Pendiente comprobar disposición y gestos en móvil físico.

Android 0.21.0 y web incorporan pestañas de playlists, selección múltiple con acciones para mover o quitar episodios y menús separados. APK compilado. Pendiente verificar pulsación larga y gestos en móvil físico.

Android 0.20.0 y web incorporan tema oscuro, acciones de episodio, arrastre visual y detalles con descripción RSS. Pendiente validar gestos en un móvil físico.

La biblioteca web muestra portadas y permite dejar de seguir cada podcast desde su fila.

Estado de desarrollo de la entrega Android 0.5.0, web y Garmin beta 0.3.0. Las prioridades son orientativas. Usa el checklist personal para tus decisiones y matices.

**Verificado en web** indica una prueba de navegador o servicio. **Parcial** indica que queda alguna parte del alcance. Los estados de Android y Garmin pendientes requieren un dispositivo físico.

## Listas y cola

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Playlist sincronizada | Primera versión | Parcial | Android y web comparten playlists y orden. Garmin recibe una selección y comparte el progreso al sincronizar. API probada, falta el 970 físico. |
| Varias playlists | Primera versión | Verificado en web | Crear, renombrar y eliminar. Android usa la misma interfaz. |
| Añadir archivos de audio del móvil a una playlist | Primera versión | Por probar en Android | APK 0.7.0 con selección múltiple, orden y progreso local. Falta probar en móvil físico. |
| Añadir una carpeta de audio a una playlist | Primera versión | Por probar en Android | Android 0.8.0 recuerda la carpeta de cada lista y permite actualizar sus audios sin volver al selector. |
| Reordenar a mano | Primera versión | Verificado en web | Botones Subir y Bajar. El servidor conserva el orden al enviar a Garmin. |
| Episodio en varias listas | Primera versión | Verificado en web | Se puede añadir a varias listas. El servidor deduplica el envío a Garmin. |
| Añadir a una lista desde un episodio | Primera versión | Verificado en web | Puedes escoger una playlist existente o crear una en el momento. |
| Cola «A continuación» | Después | Parcial | Se reproduce la playlist en orden. Falta una cola temporal editable. |
| Reproducir después o al final | Después | Pendiente | Insertar al principio o al final de la cola con un toque. |
| Acciones en bloque | Después | Pendiente | Seleccionar episodios para mover, descargar o marcar como escuchados. |
| Orden automático | Después | Parcial | Orden por título, fecha, programa y estado de escucha. La ordenación por duración queda aplazada. |
| Listas inteligentes | Después | Pendiente | Ejemplo: episodios sin escuchar de hasta 40 minutos de tres programas. |
| Añadir novedades automáticamente | Después | Pendiente | Por programa, elige la lista de destino y cuántos episodios conservar. |
| Quitar escuchados de una lista | Después | Pendiente | Mantenerlos, ocultarlos o quitarlos según la lista. |
| Aleatorio y repetición | Prescindible | Pendiente | Decide si alguno de estos modos te resulta útil para episodios. |

## Suscripciones

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Seguir y dejar de seguir podcasts | Primera versión | Verificado en web | Las suscripciones se comparten al vincular la biblioteca. |
| Ordenar la biblioteca de suscripciones | Primera versión | Verificado en web | Por nombre o fecha del último episodio, con la preferencia guardada. Incluido en Android 0.10.0. |
| Añadir un podcast por RSS | Primera versión | Verificado en web | RSS público por HTTPS. En web depende de que el editor permita la consulta. |
| Buscar podcasts por nombre | Primera versión | Verificado en web | Búsqueda en el catálogo, con comprobación en GitHub Pages. |
| Novedades diarias | Primera versión | Por probar en Android | Actualización al abrir o a mano. Android 0.31.13 añade una hora programable y un aviso silencioso que abre Novedades. |
| Ficha de programa y episodios | Primera versión | Parcial | Portada grande y acciones compactas. Android 0.11.1 reserva el espacio de las barras del sistema. |
| Vista ampliada del reproductor | Primera versión | Verificado en web | Portada, progreso y controles existentes, con opción de minimizar sin pausar. Incluida en Android 0.12.0. |
| Filtros de episodios | Primera versión | Por probar en Android | Filtros de escucha probados en web. Android 0.3.0 incluye el filtro Descargados. |
| Buscar dentro de tus podcasts | Después | Pendiente | Buscar títulos y descripciones de episodios en tu biblioteca. |
| Avisos de episodios nuevos | Después | Pendiente | Resumen diario o avisos por programa. ¿Qué podcasts merecen un aviso? |
| Importar y exportar OPML | Después | Parcial | Importa suscripciones OPML y playlists M3U con URL en Android y web. Quedan la exportación OPML y la copia integral de Podcast Addict. |
| Etiquetas y carpetas | Después | Pendiente | Organizar podcasts por temas. ¿Prefieres una etiqueta o varias por programa? |
| RSS privados o de pago | Después | Pendiente | Añadir feeds privados; decidir si sus episodios podrán pasar al reloj. |
| Descubrimiento y recomendaciones | Prescindible | Pendiente | Explorar por país, idioma, género o popularidad. |

## Android

Biblioteca incluye la búsqueda y el alta por RSS en la lupa de la cabecera. En Android 0.31.11, el botón o gesto Atrás vuelve a Biblioteca desde la ficha de un podcast. La playlist identifica los episodios descargados y la portada de Novedades abre la ficha del episodio.

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Reproducir en streaming | Primera versión | Por probar en Android | El APK 0.31.8 reintenta una vez el arranque en streaming ante un fallo recuperable. |
| Reproducir en segundo plano | Primera versión | Por probar en Android | APK 0.5.0. El servicio mantiene la cola y guarda la posición. Falta prueba con pantalla apagada. |
| Controles del sistema y auriculares | Primera versión | Por probar en Android | APK 0.31.15. Pausa, reanudación, pulsación corta ±30 s y larga para cambiar de episodio en equipos compatibles. Falta probar en hardware con pantalla bloqueada. |
| Saltar segundos | Primera versión | Verificado en web | Web −15 s y +30 s. Android 0.31.15 ±30 s, probado con puente simulado. |
| Velocidad variable | Primera versión | Verificado en web | De 0,5× a 2× en pasos de 0,1×, con preferencia local. Incluida en el APK. |
| Seguir con el siguiente episodio | Primera versión | Por probar en Android | El APK 0.31.8 prepara el siguiente episodio de la cola si no está descargado y aprovecha la precarga al llegar a él de forma automática o manual. |
| Temporizador de apagado | Después | Pendiente | Parar tras N minutos o al terminar el episodio. |
| Saltar silencios | Después | Pendiente | Activarlo globalmente o solo en determinados podcasts. |
| Ajustar volumen de voces | Después | Pendiente | Nivelar el volumen o realzar la voz, según lo que necesites. |
| Saltar introducción y cierre | Después | Pendiente | Guardar segundos que se saltan al inicio y al final de cada programa. |
| Capítulos | Después | Pendiente | Ver y saltar capítulos cuando el episodio los publique. |
| Marcadores y notas | Después | Pendiente | Guardar un minuto exacto con una nota o un título. |
| Transcripciones | Después | Pendiente | Mostrar y buscar en las transcripciones que publique el podcast. |
| Android Auto | Después | Pendiente | Control sencillo desde el coche con tus listas y podcasts recientes. |
| Google Cast y grupos Nest | Solicitado | Por probar con altavoces reales | Native 0.1.7 añade el selector de grupos dinámicos tras conectar el primer altavoz. Depende de la compatibilidad de Android y de los receptores. |
| Enviar desde Chrome | Solicitado | Receptor simulado | Web v71 permite enviar audio HTTPS desde el reproductor, controlar la cola y volver al ordenador en pausa. |
| Mando Cast del móvil | Solicitado | Por probar en la misma red | Native 0.1.7 permite elegir en Configuración el destino de la web y controlar pausa, reproducción y saltos de 30 segundos. |
| Widgets de reproductor y playlist | Solicitado | Por probar en móvil | Android 0.31.12 actualiza la portada de cada fila al reutilizarla. Pendiente comprobar el desplazamiento del widget con episodios de varios programas. |

## Escucha y sincronización

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Retomar Android → Garmin | Probar en Garmin | Pendiente | Empezar en el móvil y arrancar el reloj en el último punto recibido. |
| Retomar Garmin → Android | Probar en Garmin | Pendiente | Guardar el minuto del reloj durante una salida y recibirlo en el móvil tras sincronizar. |
| Estado de episodio escuchado | Primera versión | Por probar en reloj | La beta 0.3.0 intercambia posición y estado al sincronizar. API probada, falta el 970 físico. |
| Marcar o desmarcar manualmente | Primera versión | Verificado en web | Puedes marcar un episodio como escuchado o pendiente y sincronizar el cambio. |
| Indicador de sincronización | Primera versión | Parcial | La biblioteca muestra última sincronización y la web confirma el envío al reloj e indica el vínculo de progreso. |
| Historial y «Continuar escuchando» | Solicitado | Por probar en Android | 0.32.1. Vista por fecha en Configuración → Mi escucha y últimas posiciones anteriores. |
| Retroceso al retomar | Después | Pendiente | Volver unos segundos si ha pasado tiempo desde la última pausa. |
| Más de un reloj o móvil | Después | Parcial | La biblioteca admite varios navegadores y móviles con el mismo código. La selección de Garmin sigue vinculada a un reloj. |
| Estadísticas de escucha | Solicitado | Por probar en Android | 0.32.1. Configuración → Mi escucha. Tiempo reproducido, finales, ahorro por velocidad y programas por periodo en este móvil. |

## Descargas en Android

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Descarga manual de episodios | Primera versión | Por probar en Android | El APK 0.31.9 reintenta la descarga desde la dirección final si Android agota su límite de redirecciones. Falta comprobar el episodio afectado en el móvil. |
| Vista de descargas | Primera versión | Por probar en Android | APK 0.3.0. Muestra progreso y permite abrir, reintentar, cancelar y quitar archivos. Probada con puente simulado. |
| Descarga automática por podcast | Solicitado | Por probar en Android | 0.32.1. Destino en la ficha de cada programa de Biblioteca al actualizar de forma manual o diaria. |
| Descargar una lista completa | Después | Pendiente | Descargar todos los episodios actuales con una sola acción. |
| Solo Wi-Fi o también datos | Solicitado | Parcial | 0.32.1. Selector por programa para descargas automáticas. |
| Límite de almacenamiento | Después | Pendiente | Fijar un máximo en GB o en número de episodios y elegir qué conservar. |
| Borrado tras escuchar | Después | Pendiente | Borrar la copia del móvil al terminar o tras unos días. |
| Proteger descargas | Después | Pendiente | Conservar episodios concretos aunque se aplique la limpieza automática. |
| Guardar audio en tarjeta SD | Prescindible | Pendiente | Elegir almacenamiento externo cuando el móvil lo admita. |

## Garmin

La versión 0.3.5 incorpora una pantalla inicial de reanudación y un menú de opciones. Pendiente mostrar la portada real del episodio sin conexión y verificar todo en el 970 físico.

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Vincular el reloj a tu cuenta | Probar en Garmin | Por probar en reloj | La beta 0.3.2 muestra los diez caracteres en la pantalla final de sincronización. Falta validar en el 970 físico. |
| Elegir qué listas van al reloj | Primera versión | Verificado en web | Selección de hasta tres podcasts o playlists y doce episodios. Verificados web y servicio. |
| Descargar al reloj por Wi‑Fi | Probar en Garmin | Por probar en reloj | Incluido en el IQ 0.3.0. Falta descargar en el 970 físico. |
| Escuchar offline sin el móvil | Probar en Garmin | Por probar en reloj | Reproductor nativo preparado. Falta prueba en el 970 físico. |
| Ver listas y episodios en el reloj | Primera versión | Por probar en reloj | Beta 0.3.3. Apartado Playlists y estados de descarga y reanudación. Falta probar en el 970 físico. |
| Actualizar las listas manualmente | Beta 0.3.10 disponible | Por probar en reloj | Botón Sincronizar en el reloj. Reintenta una vez el audio si hay un fallo temporal o la descarga queda incompleta y reaprovecha los episodios ya descargados. |
| Aviso de episodios pendientes | Probar en Garmin | Parcial | La web indica si hay una selección pendiente. Falta un aviso automático en Garmin. |
| Descarga automática en Garmin | Solicitado | Por probar en reloj | 0.4.0 enviada a la beta. Temporizador al cargar, opción de desactivación y detalle del último intento en Ajustes. |
| Enviar un solo episodio al reloj | Después | Verificado en web | La selección de la web permite enviar un solo episodio. |
| Elegir episodios en el reloj | Después | Parcial | Se puede elegir qué episodio descargado reproducir. La selección de descarga se hace en la web. |
| Liberar espacio en el reloj | Primera versión | Por probar en reloj | Tras una descarga completa, se retiran los audios que salen de la selección. Falta probar en el 970. |
| Controles y saltos durante la actividad | Probar en Garmin | Por probar en reloj | Usa el reproductor nativo. Falta verificar los controles durante una actividad. |
| Velocidad o capítulos en el reloj | Probar en Garmin | Pendiente | Comprobar qué controles ofrece Garmin en el modelo elegido. |

## Web y cuenta

| Función | Prioridad | Estado | Detalle |
| --- | --- | --- | --- |
| Entrar desde el ordenador | Primera versión | Verificado en web | Desde la web se puede vincular la biblioteca de Android con un código privado. |
| Añadir podcasts desde la web | Primera versión | Verificado en web | Búsqueda por nombre y alta por RSS desde el navegador. |
| Gestionar playlists desde la web | Primera versión | Verificado en web | Crear, editar, ordenar y quitar episodios desde el ordenador. |
| Enviar Correr al reloj desde web y Android | Primera versión | Parcial | El botón de Correr envía la lista al reloj; una biblioteca compartida permite usar el mismo reloj desde varios dispositivos. Pruebas de servicio y navegador correctas; falta comprobar móvil y 970 físicos. |
| Novedades también en la web | Después | Verificado en web | Bandeja de publicaciones recientes, actualización manual y al abrir si vence el plazo. |
| Escuchar desde el navegador | Después | Verificado en web | Streaming HTTPS, saltos, velocidad y reanudación desde el punto de escucha compartido. |
| Compartir un episodio desde un minuto concreto | Solicitado | Probado en Chrome y pendiente en móvil | Native 0.1.12 y web v75. Enlace individual, WhatsApp, copiar, elegir minuto y segundo, revocar desde el dispositivo de origen. |
| Escucha fácil | Solicitado | Probado en Chrome | Página sin registro con portada, botón grande, saltos de 15 segundos, progreso propio y regreso al punto recomendado. |
| Listas compartidas por enlace | Prescindible | Pendiente | Compartir la selección de episodios con otra persona. |
| Exportar datos de escucha | Después | Parcial | El JSON incluye suscripciones, playlists, historial y posición. Falta probar la restauración del historial de extremo a extremo. |
| Desvincular un reloj | Primera versión | Verificado en web | La web revoca el enlace. El servicio comprueba que la clave del reloj deja de funcionar. |
