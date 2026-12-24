# Bitácora — JAT Drive

> 📌 **Regla fija de Jorge (24 dic 2026), para todas las aplicaciones:** estar siempre a la vanguardia.
> En cada cambio: hacer lluvia de ideas, buscar mejoras en cualquier aspecto (no solo las que pide Jorge), avisarle y proponerle innovaciones. Lo propuesto se anota en la lista de mejoras y lo hecho, aquí.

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

## 2026-12-01 · v1.0.3 — grabación continua
- Jorge pidió que grabe sin detenerse durante todo el viaje.
- La grabación pasó a un servicio de Android (`GrabadorService`) con notificación fija: sigue con la pantalla apagada.
- La página queda encima de la vista previa de la cámara; la revisión carga los MP4 del viaje.
- Respaldo: clips de incidente y reporte del viaje se copian a `Descargas/JATDrive`; el reporte se reescribe en cada incidente y al terminar. Antes de empezar un viaje nuevo, los incidentes sin respaldo se copian solos.
- Compiló bien en GitHub (v1.0.3). Falta probar en el celular real.

## 2026-12-01 · OneDrive
- Jorge pidió subir los vídeos a OneDrive cuando haya internet. Eligió: todo el viaje, solo por WiFi, cuenta personal.
- Microsoft ya no deja registrar apps con cuenta personal sin un directorio de Azure, así que la subida la hace la app OneDrive (copia de seguridad de cámara, carpeta JATDrive, solo WiFi).
- JAT Drive copia cada bloque terminado a Películas/JATDrive (respaldo fuera de la app) y limpia los de más de N días (por defecto 7).

## 2026-12-02 · v1.0.5
- Primera prueba real de Jorge: grabó 4 bloques de 5 min, ruta y distancia bien, clip guardado en Descargas/JATDrive. El vídeo no se reproducía dentro de la app.
- Arreglo: servidor interno de clips (solo 127.0.0.1, con clave aleatoria) con soporte para adelantar; botón para abrir el clip en el reproductor del celular; mensaje si un clip no se puede ver.

## 2026-12-02 · v1.0.6
- Jorge reportó: el vídeo se traba, como TV con mal internet, en cámara lenta cuadro por cuadro. Celular en soporte horizontal. Clip de 5 min pesaba 503 MB.
- Causa probable: el sello dibujado en cada cuadro (OverlayEffect) + bitrate muy alto. Se quitó el sello del vídeo, se fijó 30 fps y 6 Mbps.
- Respaldo: el .srt con fecha/velocidad/GPS se guarda junto a cada clip en Descargas/JATDrive.

## 2026-12-02 · v1.0.7
- Jorge mandó B1 (20:21, v1.0.6) y B5 (18:52) + reportes. Ambos MP4 sin "moov" (no cerrados). B1: grabación cortada a 2:16 sin cerrar, viaje sin fin. B5: el GPS dejó de registrar a los 9 s.
- Se agregó registro de errores con respaldo en Descargas/JATDrive y control de validez de cada MP4 antes de copiarlo.
- Cambios para que no se corte: cambio inmediato de la vista previa al apagar pantalla; el lector vacío se cierra solo cuando la cámara lo suelta; vista previa vuelve a modo compatible.

## 2026-12-02 · Corrección del diagnóstico
- Reporte final del viaje 20:21: terminó bien (20:34), 3 bloques cerrados y copiados a Películas/JATDrive. La grabación NO se cortó.
- El B1 dañado que mandó Jorge era una copia hecha mientras el bloque todavía se grababa (la v1.0.6 lo permitía). La v1.0.7 ya no copia bloques sin cerrar.
- Los huecos de GPS de ese viaje son por estar bajo techo (8 m recorridos).

## 2026-12-02 · v1.0.8 — pantalla de manejo
- Jorge eligió la idea A (número gigante en pantalla negra) y preguntó cómo indicar el fin del viaje. Aceptó: mantener ⏹ 2 s + notificación + fin automático al quitar el cargador 2 min.
- El fin automático solo se activa si el celular estuvo cargando durante el viaje (si graba sin cargador, no se detiene solo).
- Queda anotado en el registro (Descargas/JATDrive/JAT-Drive_registro.txt) cuándo se desconecta/conecta el cargador.

## 2026-12-03 · v1.0.9
- Viaje 06:34–07:14 (14,2 km, máx 83 km/h): contador 9 bloques pero solo B1 de 50 s. Los bloques 2–9 se cerraron sin archivo (sin datos de cámara).
- Causa más probable: al apagar la pantalla, la vista previa cambiaba al "lector vacío" y la cámara dejaba de entregar imagen.
- Arreglo: grabar solo vídeo durante el viaje + vigilante que reinicia la cámara si no hay datos en 12 s. Jorge evaluaba desechar la app si no tenía solución.

## 2026-12-03 · v1.0.10 — un solo vídeo por viaje
- Jorge vio que la app "Driver" graba bien en su Redmi y en un solo bloque; pidió investigarla, grabar en un solo bloque y decirle con honestidad si JAT Drive puede ser mejor.
- Se agregó el modo "Todo el viaje (un solo vídeo)": partes internas de 5 min + unión al final (MediaExtractor/MediaMuxer, sin recomprimir). Si se corta, solo se pierde la última parte.
- Respaldo: el vídeo unido queda en Películas/JATDrive (OneDrive), incidentes y reporte en Descargas/JATDrive.

## 2026-12-03 · v1.0.11
- Jorge pidió que el vídeo se vea dentro de la aplicación, no en apps de terceros.
- Nuevo ReproductorActivity con Media3 ExoPlayer; la velocidad y la hora salen encima según el GPS del viaje. Sirve para cada parte y para el vídeo completo unido.

## 20 dic 2026 — 🔴 Ícono nuevo: sello de cera
- Ícono cambiado al sello de cera de JAT (dibujado por código, liviano): cera gruesa con relieve, brillo y burbujas; símbolo de la app en metal cromado. Colores por tipo: rojo = música, verde oscuro = estudio, azul = trabajo, negro = herramientas.
- Archivos: res/drawable/jat_sello_bg.xml, jat_sello_fg.xml, mipmap-anydpi-v26/jat_sello.xml y PNG por densidad (si es Android); .ico / favicon / sello.png según el programa. Los íconos viejos quedan sin usar.
