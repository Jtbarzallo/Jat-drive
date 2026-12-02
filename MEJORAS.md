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

## Pendientes / ideas
- [ ] Convertir a app Android (APK) para grabar con pantalla apagada.
- [ ] Mapa sin internet (guardar mapas de Cuenca).
- [ ] Botón para importar un reporte JSON y verlo en el mapa.
- [ ] Exportar ruta como GPX (Google Earth).
