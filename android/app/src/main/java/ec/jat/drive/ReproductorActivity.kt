package ec.jat.drive

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Reproductor propio de JAT Drive (los vídeos se ven dentro de la app).
 * Muestra encima la velocidad, la hora y la parte, sincronizadas con el GPS del viaje.
 */
class ReproductorActivity : Activity() {

    companion object {
        const val EXTRA_DIR = "dir"
        const val EXTRA_BLOQUE = "bloque" // 0 = viaje completo
    }

    private var jugador: ExoPlayer? = null
    private val h = Handler(Looper.getMainLooper())
    private lateinit var txtVel: TextView
    private lateinit var txtInfo: TextView

    /** Punto del GPS con su hora absoluta (ms) */
    private class P(val t: Long, val speed: Int, val lat: Double, val lng: Double, val parte: Int)

    private val puntos = ArrayList<P>()
    private var inicioVideo = 0L   // hora absoluta del primer cuadro
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val local = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        val dir = File(intent.getStringExtra(EXTRA_DIR) ?: run { finish(); return })
        val idBloque = intent.getIntExtra(EXTRA_BLOQUE, 0)
        val v = Viaje.cargar(dir) ?: run { finish(); return }

        // Qué se reproduce
        val bloques = v.bloques.sortedBy { it.id }
        val uri: Uri
        val elegidos: List<Bloque>
        if (idBloque == 0 && v.videoUnico != null) {
            uri = Uri.parse(v.videoUnico)
            elegidos = bloques
        } else {
            val b = bloques.firstOrNull { it.id == idBloque } ?: bloques.firstOrNull() ?: run { finish(); return }
            uri = Uri.fromFile(b.archivo)
            elegidos = listOf(b)
        }
        val primero = elegidos.firstOrNull()
        inicioVideo = try { iso.parse(primero?.inicioIso ?: "")?.time ?: 0L } catch (e: Exception) { 0L }
        for (b in elegidos) {
            val ini = try { iso.parse(b.inicioIso)?.time ?: 0L } catch (e: Exception) { 0L }
            b.telemetria.forEach { p -> puntos.add(P(ini + p.t, p.speed, p.lat, p.lng, b.id)) }
        }
        puntos.sortBy { it.t }

        // Pantalla
        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val vista = PlayerView(this).apply {
            useController = true
        }
        raiz.addView(vista, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(24, 12, 24, 12)
        }
        txtVel = TextView(this).apply {
            setTextColor(Color.rgb(0, 229, 255)); textSize = 34f; typeface = Typeface.DEFAULT_BOLD
        }
        txtInfo = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
        }
        caja.addView(txtVel); caja.addView(txtInfo)
        raiz.addView(caja, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            setMargins(24, 24, 24, 24)
        })

        val cerrar = TextView(this).apply {
            text = "✕  Cerrar"; setTextColor(Color.WHITE); textSize = 17f; typeface = Typeface.DEFAULT_BOLD
            setBackgroundColor(Color.argb(170, 0, 0, 0)); setPadding(28, 18, 28, 18)
            setOnClickListener { finish() }
        }
        raiz.addView(cerrar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            setMargins(24, 24, 24, 24)
        })
        setContentView(raiz)

        val j = ExoPlayer.Builder(this).build()
        jugador = j
        vista.player = j
        j.setMediaItem(MediaItem.fromUri(uri))
        j.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                txtInfo.text = "No se pudo reproducir este vídeo (${error.errorCodeName})"
                Registro.escribir("Reproductor: error ${error.errorCodeName} en $uri")
            }
        })
        j.prepare()
        j.playWhenReady = true
        h.post(refrescar)
    }

    private val refrescar = object : Runnable {
        override fun run() {
            val j = jugador ?: return
            val ahora = inicioVideo + j.currentPosition
            var p: P? = null
            for (x in puntos) { if (x.t <= ahora) p = x else break }
            txtVel.text = "${p?.speed ?: 0} km/h"
            val pos = if (p != null) " · %.5f, %.5f".format(Locale.US, p.lat, p.lng) else ""
            txtInfo.text = (if (inicioVideo > 0) local.format(Date(ahora)) else "") +
                (if (p != null) " · Parte ${p.parte}" else "") + pos
            h.postDelayed(this, 250)
        }
    }

    override fun onPause() {
        super.onPause()
        jugador?.pause()
    }

    override fun onDestroy() {
        h.removeCallbacks(refrescar)
        jugador?.release()
        jugador = null
        super.onDestroy()
    }
}
