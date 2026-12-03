# Lista de mejoras — JAT Drive

## Hechas (v1.0 — 2026-12-01)
- [x] Completar el código que llegó cortado (bucle, incidentes, detener viaje, revisión, mapa, descargas).
- [x] Corregir numeración de bloques (antes se repetían números al borrar bloques viejos).
- [x] Rotación de bloques dentro del reloj (sin intervalos duplicados).
- [x] Pausa de 8 s entre impactos automáticos (un bache no marca 20 incidentes).
- [x] Proteger bloque anterior (incidente en los primeros 30 s) y siguiente (últimos 20 s).
- [x] Sello de fecha/hora/velocidad/GPS grabado dentro del vídeo.
- [x] Velocidad calculada por distancia si el GPS no la entrega; se ignoran puntos GPS imprecisos (>50 m).
- [x] Respaldo en archivo: clips de incidente y reporte JSON se descargan solos.
- [x] Viaje guardado en IndexedDB; botón "📂 VIAJE" para reabrirlo tras cerrar la página.
- [x] Aviso antes de empezar un viaje nuevo si hay incidentes sin guardar.
- [x] Ajustes: duración de bloque, cantidad en bucle, sensibilidad, sello, auto-guardado, audio.
- [x] Vibración y pitido al marcar incidente; permiso de acelerómetro en iPhone.
- [x] Mapa: ruta completa en gris, clip actual resaltado, pines numerados de incidentes.
- [x] Lista de incidentes del clip (tocar = saltar 5 s antes del incidente).
- [x] Texto más grande; firma JanOceans en Ajustes.

## Hechas (v1.0.x app — 2026-12-01)
- [x] App Android (APK) que se compila sola en GitHub y se publica en Releases.
- [x] Actualizaciones: busca versión nueva al abrir (se puede apagar), botón "Buscar actualización ahora", ventana con novedades y barra de descarga; instala con un toque.
- [x] Archivos de respaldo en Descargas/JATDrive.
- [x] Pantalla siempre encendida mientras la app está abierta; botón atrás cierra ventanas / vuelve a la cámara.

## Hechas (v1.0.3 — 2026-12-01)
- [x] Graba todo el viaje sin detenerse: grabador propio de Android (CameraX) con notificación fija.
- [x] Sigue con la pantalla apagada o usando otra app; botón atrás deja la app grabando en segundo plano.
- [x] Notificación con botones ⚠️ INCIDENTE y ⏹ DETENER.
- [x] Si Android o la cámara cortan la grabación, se retoma sola en un bloque nuevo.
- [x] El bloque siguiente empieza enseguida (sin esperar a que se guarde el anterior).
- [x] Sello de fecha/hora/velocidad/GPS dibujado por Android dentro del vídeo (MP4).
- [x] Pide quitar la restricción de batería para que Xiaomi no cierre la grabación.
- [x] Revisión de clips MP4 con adelantar/retroceder.

## Hechas (v1.0.4 — 2026-12-01)
- [x] Todo el viaje se guarda en Películas/JATDrive; la app OneDrive lo sube sola por WiFi (copia de seguridad de cámara → carpetas del dispositivo).
- [x] Ajuste: borrar del celular los vídeos de Películas/JATDrive después de 3/7/15/30 días o nunca.
- [x] El bucle no borra un bloque hasta que esté copiado a Películas/JATDrive.

## Hechas (v1.0.5 — 2026-12-02)
- [x] Arreglo: los clips no se reproducían en la revisión (ahora se sirven con un servidor interno 127.0.0.1 con clave).
- [x] Botón "▶ Abrir en reproductor" para ver el clip en el reproductor del celular.
- [x] En revisión, la etiqueta de arriba muestra cuántos clips hay.

## Hechas (v1.0.6 — 2026-12-02)
- [x] Arreglo: el vídeo se trababa / se veía en cámara lenta. Se quitó el sello dibujado en cada cuadro.
- [x] Vídeo HD a 30 cuadros fijos y 6 Mbps (~45 MB por minuto; antes ~100 MB por minuto).
- [x] Fecha, hora, velocidad y GPS en subtítulos .srt al lado de cada clip guardado en Descargas/JATDrive.
- [x] "Abrir en reproductor" sin selector (el reproductor de Xiaomi daba error).
- [x] Vista previa más liviana (modo rendimiento).

## Hechas (v1.0.7 — 2026-12-02)
- [x] Diagnóstico de los clips que no abrían: el MP4 no tenía su índice final ("moov") porque la grabación se cortó sin cerrarse.
- [x] Nunca se copia a Descargas ni a Películas un clip sin cerrar o dañado.
- [x] La revisión marca los clips dañados con ❌ y lo explica (el recorrido en el mapa sí queda).
- [x] Registro de errores (inicio, cada bloque con tamaño y si es válido, errores de cámara, cierres de Android) en Descargas/JATDrive/JAT-Drive_registro.txt.
- [x] Arreglo de dos causas probables del corte: la vista previa ahora se cambia al instante al apagar la pantalla y el "lector vacío" ya no se cierra mientras la cámara lo usa.

## Hechas (v1.0.8 — 2026-12-02)
- [x] Pantalla de manejo negra (opción A): velocímetro gigante, REC + tiempo + bloque, hora, GPS, km e incidentes.
- [x] Botones grandes: ⚠️ INCIDENTE, 👁 CÁMARA (muestra la cámara 10 s) y ⏹ MANTENER 2 s para terminar (un toque corto no detiene).
- [x] Fin automático al apagar el carro: si el celular deja de cargar 2 min, el viaje termina solo; aviso con cuenta regresiva y botón "Seguir grabando". Ajuste para apagarlo.
- [x] Resumen al terminar: tiempo, km e incidentes, y luego clips y mapa.

## Hechas (v1.0.9 — 2026-12-03)
- [x] Arreglo grave: en el viaje de 06:34 (39 min) solo quedó 50 s de vídeo. Al apagar la pantalla se cambiaba la vista previa y la cámara dejaba de entregar imagen; los 8 bloques siguientes salieron vacíos.
- [x] Durante el viaje se graba SOLO vídeo (sin vista previa): apagar/encender la pantalla ya no toca la cámara.
- [x] Vigilante: si la cámara no entrega vídeo en 12 s, se reinicia sola y sigue grabando (queda en el registro).
- [x] En la app se quitó el botón 👁 CÁMARA de la pantalla de manejo.

## Hechas (v1.0.10 — 2026-12-03)
- [x] Un solo vídeo por viaje (nuevo modo por defecto): por seguridad se graba en partes internas de 5 min y al terminar se unen sin recomprimir en Películas/JATDrive/JAT-Drive_VIAJE_<fecha>.mp4.
- [x] Si el celular se apaga a mitad del viaje, no se pierde todo: al empezar el siguiente viaje se une lo que quedó.
- [x] En modo un solo vídeo no se borra nada durante el viaje, salvo que quede menos de 1,5 GB libre.
- [x] Notificación y pantalla muestran "Uniendo el vídeo… %" al terminar.

## Hechas (v1.0.11 — 2026-12-03)
- [x] Reproductor propio dentro de JAT Drive (Media3/ExoPlayer) en pantalla completa, con velocidad, fecha/hora, parte y GPS encima, sincronizados.
- [x] Pestaña "🎬 VIAJE COMPLETO" en la revisión para ver el vídeo unido del viaje.
- [x] Se quitó "Abrir en reproductor" (abría apps de terceros); ahora es "⛶ Ver en grande" dentro de la app.

## Pendientes / ideas
- [ ] Comparar con la app Driver (Driver Technologies) en un viaje real: estabilidad con pantalla apagada.
- [ ] Brillo bajo automático de noche en la pantalla de manejo.
- [ ] Aviso de límite de velocidad (idea B).
- [ ] Reparar clips dañados (reconstruir el índice MP4 usando un clip bueno del mismo celular).
- [ ] Volver a poner el sello dentro del vídeo sin trabarlo (probar con OverlayEffect con cola o a 1 cuadro por segundo).
- [ ] Subida directa a OneDrive desde JAT Drive (necesita registrar la app en Microsoft/Azure).
- [ ] Confirmar en el Redmi que el sello sale derecho en vertical y horizontal.
- [ ] Mapa sin internet (guardar mapas de Cuenca).
- [ ] Botón para importar un reporte JSON y verlo en el mapa.
- [ ] Exportar ruta como GPX (Google Earth).
