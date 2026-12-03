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

    // ---------- Galería (Películas/JATDrive): de aquí OneDrive sube los vídeos por WiFi ----------

    const val CARPETA_GALERIA = "JATDrive"

    fun copiarAGaleria(c: Context, f: File, nombre: String): Boolean {
        if (!f.isFile || f.length() == 0L) return false
        return try {
            val v = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, nombre)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + CARPETA_GALERIA)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val r = c.contentResolver
            val uri = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            r.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out, 256 * 1024) } }
            r.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Borra de Películas/JATDrive los vídeos más viejos que [dias] (ya debieron subir a OneDrive). */
    fun limpiarGaleria(c: Context, dias: Int): Int {
        if (dias <= 0) return 0
        val limite = System.currentTimeMillis() / 1000 - dias * 86400L
        return try {
            c.contentResolver.delete(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Video.Media.DATE_ADDED} < ?",
                arrayOf(Environment.DIRECTORY_MOVIES + "/" + CARPETA_GALERIA + "%", limite.toString())
            )
        } catch (e: Exception) {
            0
        }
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

    /** Copia el clip y, al lado, sus subtítulos .srt con fecha, hora, velocidad y GPS. */
    fun copiarClip(c: Context, b: Bloque): Boolean {
        // Nunca copiar un clip sin cerrar: quedaría dañado
        if (!b.terminado || !b.esValido()) return false
        val ok = copiar(c, b.archivo, b.nombreDescarga(), "video/mp4")
        if (ok) texto(c, b.nombreDescarga().removeSuffix(".mp4") + ".srt", b.srt(), null, "application/x-subrip")
        return ok
    }

    /** Escribe (o sobrescribe, si ya existe [uriPrevio]) un archivo de texto. Devuelve su Uri. */
    fun texto(c: Context, nombre: String, contenido: String, uriPrevio: String?, mime: String = "application/json"): String? {
        if (uriPrevio != null) {
            try {
                c.contentResolver.openOutputStream(Uri.parse(uriPrevio), "wt")?.use {
                    it.write(contenido.toByteArray())
                }
                return uriPrevio
            } catch (_: Exception) {
            }
        }
        val (uri, out) = abrir(c, nombre, mime) ?: return null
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
