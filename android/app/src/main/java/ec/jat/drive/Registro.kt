package ec.jat.drive

import android.app.Application
import android.content.Context
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Se inicia antes que todo: deja listo el registro de errores. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Registro.iniciar(this)
    }
}

/**
 * Registro de lo que pasa al grabar (inicio, bloques, errores, cierres).
 * Respaldo: se copia a Descargas/JATDrive/JAT-Drive_registro.txt.
 */
object Registro {
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    @Volatile private var app: Context? = null

    fun iniciar(c: Context) {
        app = c.applicationContext
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            escribir("CIERRE INESPERADO (${hilo.name}): " + Log.getStackTraceString(e))
            respaldar()
            anterior?.uncaughtException(hilo, e)
        }
    }

    private fun archivo(c: Context) = File(c.filesDir, "registro.txt")

    @Synchronized
    fun escribir(msg: String) {
        val c = app ?: return
        try {
            val f = archivo(c)
            if (f.length() > 300_000) f.writeText(f.readText().takeLast(150_000))
            f.appendText("${fmt.format(Date())}  $msg\n")
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun respaldar() {
        val c = app ?: return
        try {
            val prefs = c.getSharedPreferences("jatdrive", Context.MODE_PRIVATE)
            val uri = Descargas.texto(
                c, "JAT-Drive_registro.txt", archivo(c).readText(),
                prefs.getString("registro_uri", null), "text/plain"
            )
            if (uri != null) prefs.edit().putString("registro_uri", uri).commit()
        } catch (_: Exception) {
        }
    }
}

/** Revisa si un MP4 se cerró bien (tiene su índice "moov"). Sin él, ningún reproductor lo abre. */
object Mp4 {
    fun valido(f: File): Boolean {
        if (!f.isFile || f.length() < 16) return false
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val largo = raf.length()
                var pos = 0L
                while (pos + 8 <= largo) {
                    raf.seek(pos)
                    var tam = raf.readInt().toLong() and 0xffffffffL
                    val t = ByteArray(4); raf.readFully(t)
                    val tipo = String(t, Charsets.US_ASCII)
                    if (tam == 1L) tam = raf.readLong() else if (tam == 0L) tam = largo - pos
                    if (tipo == "moov") return true
                    if (tam < 8 || pos + tam > largo) return false
                    pos += tam
                }
                false
            }
        } catch (e: Exception) {
            false
        }
    }
}
