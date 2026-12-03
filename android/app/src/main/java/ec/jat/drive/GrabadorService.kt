package ec.jat.drive

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ImageReader
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.Vibrator
import android.view.OrientationEventListener
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.effects.OverlayEffect
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Grabador de JAT Drive. Corre como servicio con notificación fija, así sigue
 * grabando todo el viaje aunque la pantalla se apague o se use otra app.
 */
class GrabadorService : LifecycleService(), SensorEventListener, LocationListener {

    companion object {
        const val CANAL = "jatdrive_grabando"
        const val NOTI = 77
        const val ACCION_INICIAR = "ec.jat.drive.INICIAR"
        const val ACCION_INCIDENTE = "ec.jat.drive.INCIDENTE"
        const val ACCION_DETENER = "ec.jat.drive.DETENER"
        const val EXTRA_AJUSTES = "ajustes"

        private const val ENFRIAMIENTO_MS = 8000L
        private const val PROTEGER_ANTES_MS = 30000L
        private const val PROTEGER_DESPUES_MS = 20000L

        @Volatile var activo: GrabadorService? = null
        /** Vista previa de la pantalla (null = pantalla no visible). */
        @Volatile var vistaPantalla: Preview.SurfaceProvider? = null
        /** Se llama cuando el viaje terminó de guardarse. */
        @Volatile var alTerminar: (() -> Unit)? = null

        fun carpetaClips(c: Context) = File(c.filesDir, "clips").apply { mkdirs() }

        fun cambiarVista(p: Preview.SurfaceProvider?) {
            vistaPantalla = p
            activo?.aplicarVista()
        }
    }

    // ---------- Ajustes ----------
    private var bloqueMs = 120000L
    private var maxNormales = 5
    /** Un solo vídeo por viaje (se graba en bloques internos de 5 min y se unen al final) */
    private var unico = true
    @Volatile var uniendo = false
    @Volatile var unirPct = 0
    private var umbralG = 22.0
    private var conSello = true
    private var autoGuardar = true
    private var conAudio = true
    private var subirNube = true
    private var diasGaleria = 7
    private var finAlDesconectar = true

    // ---------- Fin automático al quitar el cargador (carro apagado) ----------
    private val ESPERA_SIN_CARGA_MS = 120000L
    @Volatile private var cargoEnElViaje = false
    @Volatile private var finProgramadoEn = 0L
    private val finPorCargador = Runnable {
        if (grabando && !deteniendo && finProgramadoEn > 0) {
            Registro.escribir("Sin cargador 2 min: el viaje termina solo")
            detener()
        }
    }
    private val receptorCarga = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    cargoEnElViaje = true
                    if (finProgramadoEn > 0) Registro.escribir("Cargador conectado otra vez: sigue grabando")
                    cancelarFinAutomatico()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    if (finAlDesconectar && cargoEnElViaje && grabando && !deteniendo) {
                        Registro.escribir("Cargador desconectado: termina en 2 min si no vuelve")
                        finProgramadoEn = SystemClock.elapsedRealtime() + ESPERA_SIN_CARGA_MS
                        h.removeCallbacks(finPorCargador)
                        h.postDelayed(finPorCargador, ESPERA_SIN_CARGA_MS)
                        actualizarNotificacion()
                    }
                }
            }
        }
    }

    fun cancelarFinAutomatico() {
        h.removeCallbacks(finPorCargador)
        if (finProgramadoEn > 0) {
            finProgramadoEn = 0
            actualizarNotificacion()
        }
    }

    private fun estaCargando(): Boolean {
        val bm = getSystemService(BATTERY_SERVICE) as android.os.BatteryManager
        return bm.isCharging
    }

    // ---------- Estado ----------
    lateinit var viaje: Viaje
    private var bloqueActual: Bloque? = null
    private var inicioBloque = 0L
    private var inicioViaje = 0L
    private var grabacion: Recording? = null
    private var grabandoBloque: Bloque? = null
    private var siguientePendiente = false
    @Volatile var deteniendo = false
    @Volatile var grabando = false
    private var protegerSiguiente = false
    private var ultimoIncidente = 0L
    @Volatile private var avisoHasta = 0L

    // ---------- Cámara ----------
    private var proveedor: ProcessCameraProvider? = null
    private var camara: Camera? = null
    private var preview: Preview? = null
    private var video: VideoCapture<Recorder>? = null
    private var efecto: OverlayEffect? = null
    private var hiloSello: HandlerThread? = null
    private var lectorVacio: ImageReader? = null
    @Volatile private var rotacion = Surface.ROTATION_0
    @Volatile private var rotacionSensor = 90
    private var orientacion: OrientationEventListener? = null

    // ---------- GPS ----------
    @Volatile private var ultimo: Location? = null
    @Volatile var velocidad = 0
    @Volatile var precision = -1
    private var anterior: Location? = null

    private val h = Handler(Looper.getMainLooper())
    private var bloqueo: PowerManager.WakeLock? = null
    private var tono: ToneGenerator? = null

    private val rotar = Runnable { rotarBloque() }

    // ---------- Vigilante: si la cámara deja de entregar vídeo, se reinicia ----------
    @Volatile private var ultimoAvance = 0L
    @Volatile private var ultimosBytes = 0L
    private val vigilante = object : Runnable {
        override fun run() {
            if (!grabando || deteniendo) return
            if (grabacion != null && SystemClock.elapsedRealtime() - ultimoAvance > 12000) {
                reiniciarCamara("la cámara no entregó vídeo en 12 s")
            }
            h.postDelayed(this, 5000)
        }
    }

    private fun reiniciarCamara(motivo: String) {
        Registro.escribir("REINICIO DE CÁMARA: $motivo")
        h.removeCallbacks(rotar)
        grabandoBloque = null
        try { grabacion?.stop() } catch (_: Exception) {}
        grabacion = null
        try { proveedor?.unbindAll() } catch (_: Exception) {}
        ultimoAvance = SystemClock.elapsedRealtime() + 5000
        h.postDelayed({ if (grabando && !deteniendo) iniciarCamara() }, 1500)
    }
    private val refrescarNoti = object : Runnable {
        override fun run() {
            if (grabando) {
                actualizarNotificacion()
                h.postDelayed(this, 15000)
            }
        }
    }

    // =====================================================================
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACCION_INCIDENTE -> marcarIncidente("Marcado desde la notificación", false)
            ACCION_DETENER -> detener()
            else -> if (!grabando && !deteniendo) iniciar(intent?.getStringExtra(EXTRA_AJUSTES))
        }
        return START_NOT_STICKY
    }

    private fun tienePermiso(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun leerAjustes(txt: String?) {
        try {
            val j = JSONObject(txt ?: "{}")
            val ms = j.optLong("blockDurationMs", 0L)
            unico = ms == 0L
            bloqueMs = if (unico) 300000L else ms.coerceIn(30000L, 600000L)
            maxNormales = j.optInt("maxNormalBlocks", 5).coerceIn(1, 50)
            umbralG = j.optDouble("gForceThreshold", 22.0)
            conSello = j.optBoolean("burnHud", true)
            autoGuardar = j.optBoolean("autoSaveIncidents", true)
            conAudio = j.optBoolean("recordAudio", true)
            subirNube = j.optBoolean("cloudUpload", true)
            diasGaleria = j.optInt("cloudKeepDays", 7)
            finAlDesconectar = j.optBoolean("autoStopCharger", true)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun iniciar(ajustes: String?) {
        leerAjustes(ajustes)
        Registro.escribir("=== INICIO DE VIAJE v${Actualizador.versionActual(this).first} · bloque ${bloqueMs / 1000}s · audio=$conAudio · nube=$subirNube")
        activo = this
        grabando = true
        deteniendo = false

        crearCanal()
        var tipos = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (conAudio && tienePermiso(Manifest.permission.RECORD_AUDIO)) tipos = tipos or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (tienePermiso(Manifest.permission.ACCESS_FINE_LOCATION)) tipos = tipos or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                startForeground(NOTI, notificacion(), tipos)
            } catch (e: Exception) {
                startForeground(NOTI, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            }
        } else {
            startForeground(NOTI, notificacion())
        }

        bloqueo = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JATDrive:grabando").apply { acquire() }

        limpiarViajesAnteriores()
        Thread { Descargas.limpiarGaleria(this, diasGaleria) }.start()
        inicioViaje = SystemClock.elapsedRealtime()
        val ahora = System.currentTimeMillis()
        val id = sello(ahora)
        val dir = File(carpetaClips(this), id).apply { mkdirs() }
        viaje = Viaje(id, dir, isoAhora(ahora))
        viaje.modoUnico = unico
        getSharedPreferences("jatdrive", MODE_PRIVATE).edit().putString("ultimo_viaje", id).apply()
        viaje.guardar()

        iniciarSensores()
        cargoEnElViaje = estaCargando()
        finProgramadoEn = 0
        ContextCompat.registerReceiver(this, receptorCarga, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        iniciarCamara()
        h.postDelayed(refrescarNoti, 15000)
        ultimoAvance = SystemClock.elapsedRealtime() + 10000
        h.postDelayed(vigilante, 15000)
    }

    /** Antes de borrar viajes viejos, guarda en Descargas los incidentes que falten (regla de respaldo). */
    private fun limpiarViajesAnteriores() {
        carpetaClips(this).listFiles()?.filter { it.isDirectory }?.forEach { d ->
            val viejo = Viaje.cargar(d)
            viejo?.bloques?.filter { it.protegido && !it.exportado }?.forEach { b ->
                Descargas.copiarClip(this, b)
            }
            if (viejo != null && viejo.modoUnico && !viejo.unido) Unir.unirViaje(this, viejo)
            d.deleteRecursively()
        }
    }

    // ---------- Cámara ----------
    private fun iniciarCamara() {
        val futuro = ProcessCameraProvider.getInstance(this)
        futuro.addListener({
            try {
                val p = futuro.get()
                proveedor = p
                p.unbindAll()

                // HD a 30 cuadros fijos y 6 Mbps: video fluido y ~45 MB por minuto
                val rec = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                    )
                    .setTargetVideoEncodingBitRate(6_000_000)
                    .build()
                val vc = VideoCapture.Builder(rec)
                    .setTargetFrameRate(android.util.Range(30, 30))
                    .build()
                video = vc

                // El sello ya no se dibuja en cada cuadro (trababa el video):
                // la fecha, hora, velocidad y GPS van en un archivo de subtítulos .srt
                // Durante el viaje NO se usa vista previa: la pantalla va negra y así
                // apagar/encender la pantalla no toca la cámara (antes la cortaba)
                preview = null
                val grupo = UseCaseGroup.Builder().addUseCase(vc)
                camara = p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, grupo.build())
                aplicarVista()
                nuevoBloque()
            } catch (e: Exception) {
                Registro.escribir("ERROR cámara: ${android.util.Log.getStackTraceString(e)}")
                avisarError("No se pudo abrir la cámara: ${e.message}")
                detener()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Pone la vista previa en la pantalla, o en un "lector vacío" si la pantalla no está visible. */
    fun aplicarVista() {
        // Se hace al instante si ya estamos en el hilo principal (antes de que la pantalla suelte su superficie)
        if (Looper.myLooper() == Looper.getMainLooper()) cambiarSuperficie() else h.post { cambiarSuperficie() }
    }

    private fun cambiarSuperficie() {
        run {
            val pv = preview ?: return
            val pantalla = vistaPantalla
            if (pantalla != null) {
                pv.setSurfaceProvider(ContextCompat.getMainExecutor(this), pantalla)
            } else {
                pv.setSurfaceProvider(ContextCompat.getMainExecutor(this)) { pedido ->
                    val r = ImageReader.newInstance(
                        pedido.resolution.width, pedido.resolution.height, ImageFormat.PRIVATE, 2
                    )
                    r.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, h)
                    lectorVacio = r
                    // Se cierra solo cuando la cámara ya no lo usa (cerrarlo antes cortaba la grabación)
                    pedido.provideSurface(r.surface, ContextCompat.getMainExecutor(this)) { r.close() }
                }
            }
        }
    }

    // ---------- Bloques ----------
    @SuppressLint("MissingPermission")
    private fun nuevoBloque() {
        val vc = video ?: return
        siguientePendiente = false
        viaje.contador += 1
        val b = Bloque(viaje.contador, isoAhora(), File(viaje.dir, "B${viaje.contador}.mp4"))
        if (protegerSiguiente) { b.protegido = true; protegerSiguiente = false }
        ultimo?.let { synchronized(b.telemetria) { b.telemetria.add(punto(it, 0)) } }
        synchronized(viaje.bloques) { viaje.bloques.add(b) }
        bloqueActual = b
        inicioBloque = SystemClock.elapsedRealtime()

        vc.targetRotation = rotacion
        camara?.let { rotacionSensor = it.cameraInfo.getSensorRotationDegrees(rotacion) }

        var pendiente = vc.output.prepareRecording(this, FileOutputOptions.Builder(b.archivo).build())
        if (conAudio && tienePermiso(Manifest.permission.RECORD_AUDIO)) pendiente = pendiente.withAudioEnabled()
        try {
            Registro.escribir("Bloque B${b.id} empieza")
            ultimoAvance = SystemClock.elapsedRealtime()
            ultimosBytes = 0
            grabacion = pendiente.start(ContextCompat.getMainExecutor(this)) { ev ->
                if (ev is VideoRecordEvent.Status && grabandoBloque === b) {
                    val bytes = ev.recordingStats.numBytesRecorded
                    if (bytes > ultimosBytes) { ultimosBytes = bytes; ultimoAvance = SystemClock.elapsedRealtime() }
                }
                if (ev is VideoRecordEvent.Finalize) bloqueTerminado(b, ev)
            }
            grabandoBloque = b
        } catch (e: IllegalStateException) {
            Registro.escribir("B${b.id}: espera a que se cierre el bloque anterior")
            // La grabación anterior aún se está cerrando: se arranca al terminar
            synchronized(viaje.bloques) { viaje.bloques.remove(b) }
            viaje.contador -= 1
            siguientePendiente = true
            return
        }
        h.removeCallbacks(rotar)
        h.postDelayed(rotar, bloqueMs)
        actualizarNotificacion()
        viaje.guardar()
    }

    private fun rotarBloque() {
        if (!grabando || deteniendo) return
        grabandoBloque = null
        grabacion?.stop()
        grabacion = null
        nuevoBloque() // sin pausa: el siguiente bloque empieza enseguida
    }

    private fun bloqueTerminado(b: Bloque, ev: VideoRecordEvent.Finalize) {
        b.terminado = true
        val inesperado = (grabandoBloque === b) && grabando && !deteniendo
        b.valido = Mp4.valido(b.archivo)
        Registro.escribir(
            "Bloque B${b.id} cerrado · ${b.archivo.length() / 1048576} MB · válido=${b.valido}" +
                (if (ev.hasError()) " · ERROR ${ev.error} ${ev.cause?.message ?: ""}" else "") +
                (if (inesperado) " · CORTE INESPERADO, se retoma" else "")
        )
        Thread { Registro.respaldar() }.start()
        if (!b.archivo.exists() || b.archivo.length() == 0L) {
            synchronized(viaje.bloques) { viaje.bloques.remove(b) }
        }
        if (b.protegido && autoGuardar) exportar(b)
        // En "un solo vídeo" los bloques no van a la galería: al final se entrega el vídeo unido
        if (subirNube && !unico) aGaleria(b)

        if (inesperado) {
            // Algo cortó la grabación (Android, cámara ocupada…): se retoma solo
            grabandoBloque = null
            grabacion = null
            h.removeCallbacks(rotar)
            h.postDelayed({ if (grabando && !deteniendo) nuevoBloque() }, 300)
        } else if (siguientePendiente && grabando && !deteniendo) {
            nuevoBloque()
        }

        aplicarBucle()
        viaje.guardar()
        if (deteniendo && grabacion == null) terminar()
    }

    /** Borra los bloques normales más viejos (los protegidos nunca se borran). */
    private fun aplicarBucle() {
        // Un solo vídeo: no se borra nada, salvo que el celular se quede sin espacio (menos de 1,5 GB)
        if (unico && filesDir.usableSpace > 1_500_000_000L) return
        if (unico) Registro.escribir("Poco espacio libre: se borran los bloques más viejos sin incidente")
        val normales = synchronized(viaje.bloques) {
            viaje.bloques.filter { !it.protegido && it.terminado && it !== bloqueActual && (!subirNube || it.enGaleria) }
        }
        var sobran = normales.size - maxNormales
        for (b in normales) {
            if (sobran <= 0) break
            b.archivo.delete()
            synchronized(viaje.bloques) { viaje.bloques.remove(b) }
            sobran--
        }
    }

    private fun exportar(b: Bloque) {
        if (b.exportado || !b.terminado) return
        Thread {
            if (Descargas.copiarClip(this, b)) {
                b.exportado = true
                viaje.guardar()
            }
        }.start()
    }

    /** Copia el bloque a Películas/JATDrive para que OneDrive lo suba por WiFi. */
    private fun aGaleria(b: Bloque) {
        if (b.enGaleria || !b.archivo.isFile || b.valido == false) return
        val f = b.archivo
        val nombre = b.nombreDescarga()
        Thread {
            if (Descargas.copiarAGaleria(this, f, nombre)) {
                b.enGaleria = true
                viaje.guardar()
            }
        }.start()
    }

    fun exportarBloque(b: Bloque): Boolean {
        val ok = Descargas.copiarClip(this, b)
        if (ok) b.exportado = true
        return ok
    }

    fun guardarReporte() {
        val uri = Descargas.texto(this, "JAT-Drive_reporte_${viaje.id}.json", viaje.json().toString(2), viaje.reporteUri)
        if (uri != null) viaje.reporteUri = uri
        viaje.guardar()
    }

    // ---------- Incidentes ----------
    fun marcarIncidente(motivo: String, automatico: Boolean) {
        h.post {
            val b = bloqueActual ?: return@post
            if (!grabando || deteniendo) return@post
            val ahora = SystemClock.elapsedRealtime()
            if (automatico && ahora - ultimoIncidente < ENFRIAMIENTO_MS) return@post
            ultimoIncidente = ahora
            val transcurrido = ahora - inicioBloque
            val u = ultimo
            b.protegido = true
            synchronized(b.incidentes) {
                b.incidentes.add(
                    Incidente(transcurrido, isoAhora(), motivo, automatico, u?.latitude, u?.longitude, if (u != null) velocidad else null)
                )
            }
            if (transcurrido < PROTEGER_ANTES_MS) {
                val lista = synchronized(viaje.bloques) { viaje.bloques.toList() }
                val i = lista.indexOf(b)
                if (i > 0) {
                    val prev = lista[i - 1]
                    prev.protegido = true
                    if (autoGuardar) exportar(prev)
                }
            }
            if (bloqueMs - transcurrido < PROTEGER_DESPUES_MS) protegerSiguiente = true

            avisoHasta = System.currentTimeMillis() + 2500
            try {
                @Suppress("DEPRECATION")
                (getSystemService(VIBRATOR_SERVICE) as Vibrator).vibrate(longArrayOf(0, 200, 100, 200), -1)
            } catch (_: Exception) {}
            try {
                if (tono == null) tono = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
                tono?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
            } catch (_: Exception) {}
            viaje.guardar()
            Thread { guardarReporte() }.start()
            actualizarNotificacion()
        }
    }

    // ---------- Detener ----------
    fun detener() {
        h.post {
            if (deteniendo) return@post
            Registro.escribir("Detener pedido")
            if (!grabando) { stopSelf(); return@post }
            deteniendo = true
            h.removeCallbacks(vigilante)
            h.removeCallbacks(finPorCargador)
            finProgramadoEn = 0
            h.removeCallbacks(rotar)
            h.removeCallbacks(refrescarNoti)
            val g = grabacion
            grabandoBloque = null
            if (g != null) {
                g.stop()
                grabacion = null
                // terminar() se llama cuando el último bloque termine de guardarse
                h.postDelayed({ if (grabando) terminar() }, 8000) // por si acaso
            } else {
                terminar()
            }
        }
    }

    private fun terminar() {
        if (!grabando) return
        uniendo = unico // antes de marcar que ya no graba, para que la pantalla espere la unión
        Registro.escribir("=== FIN DE VIAJE · ${viaje.contador} bloques · ${"%.1f".format(viaje.distanciaKm)} km")
        grabando = false
        viaje.finIso = isoAhora()
        detenerSensores()
        try { unregisterReceiver(receptorCarga) } catch (_: Exception) {}
        try { proveedor?.unbindAll() } catch (_: Exception) {}
        efecto?.close(); efecto = null
        hiloSello?.quitSafely(); hiloSello = null
        lectorVacio?.close(); lectorVacio = null
        viaje.guardar()
        Thread {
            if (unico) {
                actualizarNotificacionUnion(0)
                Unir.unirViaje(this, viaje) { p ->
                    unirPct = p
                    actualizarNotificacionUnion(p)
                }
                uniendo = false
            }
            guardarReporte()
            h.post {
                try { bloqueo?.release() } catch (_: Exception) {}
                deteniendo = false
                activo = null
                alTerminar?.invoke()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Registro.escribir("La app se quitó de recientes (el grabador sigue)")
        super.onTaskRemoved(rootIntent)
    }

    override fun onTrimMemory(level: Int) {
        if (level >= 60) Registro.escribir("Android pide memoria (nivel $level)")
        super.onTrimMemory(level)
    }

    override fun onDestroy() {
        Registro.escribir("Grabador cerrado por Android · grabando=$grabando")
        try { unregisterReceiver(receptorCarga) } catch (_: Exception) {}
        Registro.respaldar()
        if (grabando) {
            try { grabacion?.stop() } catch (_: Exception) {}
            viaje.finIso = isoAhora()
            viaje.guardar()
            detenerSensores()
            try { bloqueo?.release() } catch (_: Exception) {}
        }
        tono?.release()
        if (activo === this) activo = null
        super.onDestroy()
    }

    // ---------- Sensores ----------
    @SuppressLint("MissingPermission")
    private fun iniciarSensores() {
        if (tienePermiso(Manifest.permission.ACCESS_FINE_LOCATION)) {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            } catch (_: Exception) {}
        }
        if (umbralG > 0) {
            val sm = getSystemService(SENSOR_SERVICE) as SensorManager
            sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }
        orientacion = object : OrientationEventListener(this) {
            override fun onOrientationChanged(grados: Int) {
                if (grados == ORIENTATION_UNKNOWN) return
                rotacion = when (grados) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }.also { if (it.canDetectOrientation()) it.enable() }
    }

    private fun detenerSensores() {
        try { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(this) } catch (_: Exception) {}
        try { (getSystemService(SENSOR_SERVICE) as SensorManager).unregisterListener(this) } catch (_: Exception) {}
        orientacion?.disable()
    }

    private fun punto(l: Location, t: Long) = Punto(
        t, l.latitude, l.longitude, velocidad, l.accuracy.roundToInt(),
        if (l.hasBearing()) l.bearing else 0f, isoAhora(l.time)
    )

    override fun onLocationChanged(l: Location) {
        val prev = anterior
        var kmh = if (l.hasSpeed()) l.speed * 3.6 else -1.0
        var dist = 0.0
        if (prev != null) {
            dist = prev.distanceTo(l) / 1000.0
            if (kmh < 0) {
                val horas = (l.time - prev.time) / 3600000.0
                kmh = if (horas > 0) dist / horas else 0.0
                if (kmh > 250) kmh = 0.0
            }
        }
        velocidad = kmh.coerceAtLeast(0.0).roundToInt()
        precision = l.accuracy.roundToInt()
        anterior = l
        ultimo = l
        if (!grabando || deteniendo) return
        if (l.accuracy <= 50 && dist > 0.003 && dist < 1) viaje.distanciaKm += dist
        if (velocidad > viaje.velMax) viaje.velMax = velocidad
        bloqueActual?.let { b ->
            synchronized(b.telemetria) { b.telemetria.add(punto(l, SystemClock.elapsedRealtime() - inicioBloque)) }
        }
        synchronized(viaje.ruta) {
            viaje.ruta.add(doubleArrayOf(Math.round(l.latitude * 1e6) / 1e6, Math.round(l.longitude * 1e6) / 1e6))
        }
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Requerido en Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (!grabando || umbralG <= 0) return
        val a = sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble())
        if (a > umbralG) marcarIncidente("Impacto / frenazo detectado (${"%.1f".format(a / 9.81)} g)", true)
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}

    // ---------- Sello en el vídeo ----------
    private val pinturaTexto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD
    }
    private val pinturaFondo = Paint().apply { color = Color.argb(140, 0, 0, 0) }
    private val pinturaAviso = Paint().apply { color = Color.argb(215, 255, 59, 48) }
    private val formatoFecha = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private fun dibujarSello(frame: androidx.camera.effects.Frame) {
        val c = frame.overlayCanvas
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val w = frame.size.width.toFloat()
        val hh = frame.size.height.toFloat()

        // Cuánto está girado el buffer respecto al sensor, y cuánto falta para quedar derecho
        val v = FloatArray(9)
        frame.sensorToBufferTransform.getValues(v)
        val girado = ((Math.toDegrees(atan2(v[Matrix.MSKEW_Y].toDouble(), v[Matrix.MSCALE_X].toDouble())) / 90.0)
            .roundToInt() * 90 + 360) % 360
        val falta = ((rotacionSensor - girado) % 360 + 360) % 360

        val m = Matrix()
        val (uw, uh) = when (falta) {
            90 -> { m.setValues(floatArrayOf(0f, 1f, 0f, -1f, 0f, hh, 0f, 0f, 1f)); Pair(hh, w) }
            180 -> { m.setValues(floatArrayOf(-1f, 0f, w, 0f, -1f, hh, 0f, 0f, 1f)); Pair(w, hh) }
            270 -> { m.setValues(floatArrayOf(0f, -1f, w, 1f, 0f, 0f, 0f, 0f, 1f)); Pair(hh, w) }
            else -> Pair(w, hh)
        }
        c.save()
        c.concat(m)

        val fs = minOf(uw, uh) * 0.045f
        val barra = fs * 1.9f
        pinturaTexto.textSize = fs
        c.drawRect(0f, uh - barra, uw, uh, pinturaFondo)
        val y = uh - barra / 2 - (pinturaTexto.descent() + pinturaTexto.ascent()) / 2

        pinturaTexto.color = Color.WHITE
        pinturaTexto.textAlign = Paint.Align.LEFT
        c.drawText(formatoFecha.format(Date()), fs * 0.6f, y, pinturaTexto)

        pinturaTexto.color = Color.rgb(0, 229, 255)
        pinturaTexto.textAlign = Paint.Align.CENTER
        c.drawText("$velocidad km/h", uw / 2, y, pinturaTexto)

        pinturaTexto.color = Color.WHITE
        pinturaTexto.textAlign = Paint.Align.RIGHT
        val u = ultimo
        val gps = if (u != null) "%.5f, %.5f".format(Locale.US, u.latitude, u.longitude) else "GPS --"
        c.drawText("$gps · JAT Drive B${bloqueActual?.id ?: ""}", uw - fs * 0.6f, y, pinturaTexto)

        if (System.currentTimeMillis() < avisoHasta) {
            c.drawRect(0f, 0f, uw, barra, pinturaAviso)
            pinturaTexto.textAlign = Paint.Align.CENTER
            c.drawText("⚠ INCIDENTE MARCADO", uw / 2, barra / 2 - (pinturaTexto.descent() + pinturaTexto.ascent()) / 2, pinturaTexto)
        }
        c.restore()
    }

    // ---------- Estado para la pantalla ----------
    fun estado(): JSONObject = if (!this::viaje.isInitialized) JSONObject().put("recording", true).put("block", 0) else JSONObject()
        .put("recording", grabando || uniendo)
        .put("joining", uniendo)
        .put("joinPct", unirPct)
        .put("single", unico)
        .put("stopping", deteniendo)
        .put("elapsedMs", if (grabando) SystemClock.elapsedRealtime() - inicioViaje else 0)
        .put("block", bloqueActual?.id ?: 0)
        .put("speed", velocidad)
        .put("accuracy", precision)
        .put("distance", viaje.distanciaKm)
        .put("maxSpeed", viaje.velMax)
        .put("incidents", viaje.totalIncidentes())
        .put("flash", System.currentTimeMillis() < avisoHasta)
        .put("autoStopIn", if (finProgramadoEn > 0) ((finProgramadoEn - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0) else 0)

    // ---------- Notificación ----------
    private fun crearCanal() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Grabando viaje", NotificationManager.IMPORTANCE_LOW).apply {
                description = "JAT Drive está grabando"
            }
        )
    }

    private fun pi(accion: String, codigo: Int): PendingIntent = PendingIntent.getService(
        this, codigo, Intent(this, GrabadorService::class.java).setAction(accion),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun notificacion(): Notification {
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val texto = if (this::viaje.isInitialized) {
            val min = (SystemClock.elapsedRealtime() - inicioViaje) / 60000
            (if (finProgramadoEn > 0) "🔌 Sin cargador: termina en 2 min · " else "") +
                "Bloque ${bloqueActual?.id ?: 1} · $min min · ${"%.1f".format(viaje.distanciaKm)} km · ⚠️ ${viaje.totalIncidentes()}"
        } else "Iniciando cámara…"
        val nb = Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_noti)
            .setContentTitle("🔴 JAT Drive grabando")
            .setContentText(texto)
            .setOngoing(true)
            .setContentIntent(abrir)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            nb.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return nb
            .addAction(Notification.Action.Builder(null, "⚠️ INCIDENTE", pi(ACCION_INCIDENTE, 1)).build())
            .addAction(Notification.Action.Builder(null, "⏹ DETENER", pi(ACCION_DETENER, 2)).build())
            .build()
    }

    private fun actualizarNotificacionUnion(p: Int) {
        try {
            val n = Notification.Builder(this, CANAL)
                .setSmallIcon(R.drawable.ic_noti)
                .setContentTitle("JAT Drive: uniendo el vídeo del viaje")
                .setContentText("$p % · no cierres la app")
                .setProgress(100, p, false)
                .setOngoing(true)
                .build()
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTI, n)
        } catch (_: Exception) {}
    }

    private fun actualizarNotificacion() {
        if (!grabando) return
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTI, notificacion())
        } catch (_: Exception) {}
    }

    private fun avisarError(msg: String) {
        h.post { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show() }
    }
}
