# Bitácora — JAT Drive

## 2026-12-01 · v1.0
- Se completó el código de "DashCam Vial" (llegó cortado en `startNewBlock`) y se renombró a **JAT Drive**.
- Mejoras: ver MEJORAS.md (v1.0).
- Regla de respaldo aplicada: los clips de incidente y el reporte del viaje se guardan como archivos en el celular (sobreviven si se borra la app o los datos del navegador).
- Probado en Chrome sin pantalla con cámara simulada: grabación por bloques, bucle, incidente, protección de bloque siguiente, descargas y restauración tras recargar — sin errores.
- Publicado en GitHub Pages.

## 2026-12-01 · App Android
- Jorge pidió que sea una app con opciones de actualización.
- Se creó la app Android (carpeta `android/`): usa la misma página `index.html` dentro de la app, firmada con la llave `jat.keystore` de sus otras apps.
- GitHub Actions compila `JATDrive.apk` en cada cambio y lo publica en Releases (versión v1.0.N).
- Actualizador: consulta el último Release de GitHub, muestra las novedades, descarga y abre el instalador.
- Respaldo: en la app los clips de incidente y el reporte se guardan en `Descargas/JATDrive`.
