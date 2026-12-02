package ec.jat.drive

import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Pequeño servidor solo dentro del celular (127.0.0.1) para que la pantalla
 * de revisión reproduzca los vídeos del viaje y pueda adelantarlos.
 * Solo responde a direcciones con una clave secreta que cambia cada vez que se abre la app.
 */
class ServidorClips(private val base: File) {

    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val clave = UUID.randomUUID().toString().replace("-", "")

    val prefijo: String get() = "http://127.0.0.1:${socket.localPort}/$clave/"

    init {
        thread(isDaemon = true, name = "servidor-clips") {
            while (!socket.isClosed) {
                val s = try { socket.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { atender(s) }
            }
        }
    }

    fun cerrar() {
        try { socket.close() } catch (_: Exception) {}
    }

    private fun atender(s: Socket) {
        try {
            s.use { sock ->
                sock.soTimeout = 15000
                val entrada = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val primera = entrada.readLine() ?: return
                var rango: String? = null
                while (true) {
                    val l = entrada.readLine() ?: break
                    if (l.isEmpty()) break
                    if (l.startsWith("Range:", ignoreCase = true)) rango = l.substringAfter(":").trim()
                }
                val partes = primera.split(" ")
                val metodo = partes.getOrNull(0) ?: ""
                val ruta = URLDecoder.decode(partes.getOrNull(1)?.substringBefore("?") ?: "", "UTF-8")
                val salida = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)

                val pref = "/$clave/"
                val f = if (ruta.startsWith(pref)) {
                    val raiz = base.canonicalFile
                    val c = File(raiz, ruta.removePrefix(pref)).canonicalFile
                    if (c.path.startsWith(raiz.path + File.separator) && c.isFile) c else null
                } else null

                if (f == null || (metodo != "GET" && metodo != "HEAD")) {
                    salida.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    salida.flush()
                    return
                }

                val largo = f.length()
                var desde = 0L
                var hasta = largo - 1
                if (rango != null && rango.startsWith("bytes=")) {
                    val p = rango.removePrefix("bytes=").split("-")
                    desde = p.getOrNull(0)?.toLongOrNull() ?: 0L
                    p.getOrNull(1)?.toLongOrNull()?.let { hasta = minOf(it, largo - 1) }
                    if (desde >= largo) {
                        salida.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$largo\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        salida.flush()
                        return
                    }
                }
                val cuantos = hasta - desde + 1
                val cab = StringBuilder()
                cab.append(if (rango != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                cab.append("Content-Type: video/mp4\r\n")
                cab.append("Accept-Ranges: bytes\r\n")
                cab.append("Content-Length: $cuantos\r\n")
                if (rango != null) cab.append("Content-Range: bytes $desde-$hasta/$largo\r\n")
                cab.append("Access-Control-Allow-Origin: *\r\n")
                cab.append("Cache-Control: no-cache\r\n")
                cab.append("Connection: close\r\n\r\n")
                salida.write(cab.toString().toByteArray())

                if (metodo == "GET") {
                    RandomAccessFile(f, "r").use { raf ->
                        raf.seek(desde)
                        val buf = ByteArray(64 * 1024)
                        var quedan = cuantos
                        while (quedan > 0) {
                            val n = raf.read(buf, 0, minOf(buf.size.toLong(), quedan).toInt())
                            if (n <= 0) break
                            salida.write(buf, 0, n)
                            quedan -= n
                        }
                    }
                }
                salida.flush()
            }
        } catch (_: Exception) {
            // El reproductor cortó la conexión (normal al adelantar)
        }
    }
}
