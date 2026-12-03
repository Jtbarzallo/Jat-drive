package ec.jat.drive

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.nio.ByteBuffer

/**
 * Une los bloques de un viaje en UN SOLO vídeo, sin volver a comprimir (rápido y sin perder calidad).
 * Se graba en bloques por seguridad (si el celular se apaga solo se pierde el último pedazo)
 * y al final se entrega un único archivo en Películas/JATDrive.
 */
object Unir {

    fun unir(c: Context, archivos: List<File>, nombre: String, progreso: (Int) -> Unit): String? {
        val validos = archivos.filter { Mp4.valido(it) }
        if (validos.isEmpty()) return null

        // Formato de las pistas (vídeo y audio) del primer bloque
        var fVideo: MediaFormat? = null
        var fAudio: MediaFormat? = null
        MediaExtractor().apply {
            setDataSource(validos[0].path)
            for (i in 0 until trackCount) {
                val f = getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && fVideo == null) fVideo = f
                if (mime.startsWith("audio/") && fAudio == null) fAudio = f
            }
            release()
        }
        val vf = fVideo ?: return null

        val r = c.contentResolver
        val valores = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, nombre)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + Descargas.CARPETA_GALERIA)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, valores) ?: return null
        var ok = false
        try {
            r.openFileDescriptor(uri, "rw")?.use { pfd ->
                val mux = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                if (vf.containsKey(MediaFormat.KEY_ROTATION)) mux.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION))
                val tVideo = mux.addTrack(vf)
                val tAudio = fAudio?.let { mux.addTrack(it) } ?: -1
                mux.start()

                val total = validos.sumOf { it.length() }.coerceAtLeast(1)
                var hecho = 0L
                val buf = ByteBuffer.allocate(8 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                var desfase = 0L

                for (f in validos) {
                    val ex = MediaExtractor()
                    ex.setDataSource(f.path)
                    val destino = HashMap<Int, Int>()
                    for (i in 0 until ex.trackCount) {
                        val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                        val t = when {
                            mime.startsWith("video/") -> tVideo
                            mime.startsWith("audio/") && tAudio >= 0 -> tAudio
                            else -> -1
                        }
                        if (t >= 0 && !destino.containsValue(t)) { ex.selectTrack(i); destino[i] = t }
                    }
                    var primero = -1L
                    var ultimo = 0L
                    while (true) {
                        val pista = ex.sampleTrackIndex
                        if (pista < 0) break
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) break
                        val tiempo = ex.sampleTime
                        if (primero < 0) primero = tiempo
                        val rel = (tiempo - primero).coerceAtLeast(0)
                        info.set(0, n, desfase + rel,
                            if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        destino[pista]?.let { mux.writeSampleData(it, buf, info) }
                        if (rel > ultimo) ultimo = rel
                        ex.advance()
                    }
                    ex.release()
                    desfase += ultimo + 33_333 // un cuadro (30 fps) entre bloques
                    hecho += f.length()
                    progreso(((hecho * 100) / total).toInt())
                }
                mux.stop()
                mux.release()
                ok = true
            }
        } catch (e: Exception) {
            Registro.escribir("ERROR al unir el vídeo: ${android.util.Log.getStackTraceString(e)}")
            ok = false
        }
        if (ok) {
            r.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } else {
            try { r.delete(uri, null, null) } catch (_: Exception) {}
        }
        return if (ok) uri.toString() else null
    }

    /** Une un viaje guardado (por ejemplo, si el celular se apagó antes de terminar). */
    fun unirViaje(c: Context, v: Viaje, progreso: (Int) -> Unit = {}): Boolean {
        val archivos = synchronized(v.bloques) { v.bloques.sortedBy { it.id }.map { it.archivo } }
        val uri = unir(c, archivos, "JAT-Drive_VIAJE_${v.id}.mp4", progreso)
        val ok = uri != null
        if (ok) { v.unido = true; v.videoUnico = uri; v.guardar() }
        Registro.escribir("Unir viaje ${v.id}: ${if (ok) "listo, un solo vídeo en Películas/JATDrive" else "no se pudo"}")
        return ok
    }
}
