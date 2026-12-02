package ec.jat.drive

import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import java.io.OutputStream
import java.util.UUID

/**
 * Lo que la página (index.html) puede pedirle al celular:
 *  - Guardar archivos en Descargas/JATDrive (respaldo de clips y reportes).
 *  - Ver la versión y buscar/instalar actualizaciones desde GitHub.
 */
class Puente(private val act: MainActivity) {

    private class Abierto(val uri: Uri, val salida: OutputStream)

    private val abiertos = HashMap<String, Abierto>()

    // ---------- ARCHIVOS ----------

    @JavascriptInterface
    fun fileOpen(nombre: String, mime: String): String {
        return try {
            val valores = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, nombre)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/JATDrive")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = act.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valores) ?: return ""
            val salida = r.openOutputStream(uri) ?: return ""
            val id = UUID.randomUUID().toString()
            synchronized(abiertos) { abiertos[id] = Abierto(uri, salida) }
            id
        } catch (e: Exception) {
            ""
        }
    }

    @JavascriptInterface
    fun fileAppend(id: String, base64: String): Boolean {
        val a = synchronized(abiertos) { abiertos[id] } ?: return false
        return try {
            a.salida.write(Base64.decode(base64, Base64.DEFAULT))
            true
        } catch (e: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun fileClose(id: String): Boolean {
        val a = synchronized(abiertos) { abiertos.remove(id) } ?: return false
        return try {
            a.salida.flush()
            a.salida.close()
            val listo = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            act.contentResolver.update(a.uri, listo, null, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---------- ACTUALIZACIONES ----------

    @JavascriptInterface
    fun appVersion(): String = Actualizador.versionActual(act).first

    @JavascriptInterface
    fun checkUpdate() {
        Actualizador.buscar(act) { json -> act.avisarPagina("onUpdateResult", json) }
    }

    @JavascriptInterface
    fun installUpdate(url: String) {
        Actualizador.descargarEInstalar(act, url) { json -> act.avisarPagina("onUpdateProgress", json) }
    }

    @JavascriptInterface
    fun vibrate(ms: Int) {
        try {
            @Suppress("DEPRECATION")
            (act.getSystemService(android.content.Context.VIBRATOR_SERVICE) as android.os.Vibrator)
                .vibrate(ms.toLong())
        } catch (_: Exception) {
        }
    }
}
