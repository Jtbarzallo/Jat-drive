# **JAT Drive** — DashCam de Seguridad Vial

Convierte el celular en una cámara de auto (dashcam) que funciona en el navegador.

**App Android:** sección *Releases* → `JATDrive.apk` (se compila sola con GitHub Actions en cada cambio).
La app avisa sola cuando hay una versión nueva y se actualiza con un toque (⚙️ → Actualizaciones).

**Versión web (sin instalar):** https://jtbarzallo.github.io/Jat-drive/

## Qué hace
- Graba en bloques (1 a 5 min) en bucle: los bloques viejos sin incidente se borran solos.
- Botón **MARCAR INCIDENTE** y detección automática de impacto/frenazo con el acelerómetro.
- Protege también el bloque anterior o el siguiente si el incidente cae en el borde.
- Sello dentro del vídeo: fecha, hora, velocidad y coordenadas GPS.
- Revisión con mapa (Leaflet/OpenStreetMap), ruta del viaje y pines de incidentes (tocar = saltar al momento).
- Respaldo: cada clip de incidente y el reporte del viaje (.json) se guardan como archivos en `Descargas/JATDrive` (en la app) o en Descargas (web).
- El viaje queda guardado en el navegador y se puede volver a abrir con **📂 VIAJE**.

## Requisitos
App: Android 10 o más nuevo. Web: Chrome por HTTPS. Permitir cámara, micrófono y ubicación.

---
JanOceans · JAT – Jorge Andrés Toledo · Cuenca, Ecuador · diciembre 2026
