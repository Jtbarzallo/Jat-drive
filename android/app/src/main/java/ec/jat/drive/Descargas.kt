package ec.jat.drive

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/** Respaldo: escribe archivos en Descargas/JATDrive (sobreviven si se desinstala la app). */
object Descargas {

    fun abrir(c: Context, nombre: String, mime: String): Pair<Uri, OutputStream>? = try {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, nombre)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/JATDrive")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
        val out = uri?.let { c.contentResolver.openOutputStream(it) }
        if (uri != null && out != null) Pair(uri, out) else null
    } catch (e: Exception) {
        null
    }

    fun cerrar(c: Context, uri: Uri, out: OutputStream) {
        try { out.flush(); out.close() } catch (_: Exception) {}
        try {
            c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (_: Exception) {}
    }

    fun copiar(c: Context, f: File, nombre: String, mime: String): Boolean {
        if (!f.isFile || f.length() == 0L) return false
        val (uri, out) = abrir(c, nombre, mime) ?: return false
        return try {
            f.inputStream().use { it.copyTo(out, 256 * 1024) }
            cerrar(c, uri, out)
            true
        } catch (e: Exception) {
            cerrar(c, uri, out)
            false
        }
    }

    /** Escribe (o sobrescribe, si ya existe [uriPrevio]) un archivo de texto. Devuelve su Uri. */
    fun texto(c: Context, nombre: String, contenido: String, uriPrevio: String?): String? {
        if (uriPrevio != null) {
            try {
                c.contentResolver.openOutputStream(Uri.parse(uriPrevio), "wt")?.use {
                    it.write(contenido.toByteArray())
                }
                return uriPrevio
            } catch (_: Exception) {
            }
        }
        val (uri, out) = abrir(c, nombre, "application/json") ?: return null
        return try {
            out.write(contenido.toByteArray())
            cerrar(c, uri, out)
            uri.toString()
        } catch (e: Exception) {
            cerrar(c, uri, out)
            null
        }
    }
}
