# Podcast para Android y Garmin

El objetivo es preparar varias listas de podcasts en Android o la web, elegir cuáles llevar a Garmin y retomar un episodio después de una salida sin el móvil.

## Prototipo para Forerunner 970

`garmin/` contiene un proveedor de audio de Connect IQ para el Forerunner 970. El prototipo descarga dos audios de prueba por Wi‑Fi con el reproductor nativo de Garmin, guarda el punto de escucha en el reloj e incluye una opción de inicio a 60 segundos para probar cómo responde el reproductor a una posición externa. Los audios de prueba provienen de [SoundHelix](https://www.soundhelix.com/) y de un [ejemplo de audio de W3Schools](https://www.w3schools.com/html/html5_audio.asp).

### Instalar y probar en el reloj

1. Conecta el Forerunner 970 con un cable USB de datos. Copia `PodcastPrueba-fr970.prg` a `GARMIN/APPS` y desconecta el reloj. En Windows, el reloj puede aparecer en el Explorador como dispositivo portátil.
2. En el reloj, abre **Música → Proveedores de música → Podcast Prueba**. Con el Wi‑Fi configurado, elige **Sincronizar**. Los dos audios deben pasar a **Listo**.
3. Apaga el móvil y sal del alcance del Wi‑Fi. Inicia una actividad y reproduce **Audio largo** con los auriculares o con el altavoz del reloj.
4. Elige **Probar inicio a 60 s**, escucha otros 20 segundos y pausa. Sal del reproductor y vuelve a abrir el proveedor. Compara los segundos mostrados junto a **Audio largo** con la posición que indicaba el reproductor. Abre el audio otra vez y comprueba dónde empieza.
5. Deja terminar **Audio corto** y comprueba si aparece **Escuchado**. Reinicia el reloj y comprueba que el archivo y el estado siguen disponibles.
6. Si una descarga falla, anota el texto y el código que muestra Garmin. Vuelve a pulsar **Sincronizar** para comprobar que puede completarse sin volver a descargar el audio que ya está listo.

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
