package ec.jat.drive

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Datos de un viaje: bloques de vídeo, telemetría GPS e incidentes. */

fun isoAhora(ms: Long = System.currentTimeMillis()): String {
    val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    f.timeZone = TimeZone.getTimeZone("UTC")
    return f.format(Date(ms))
}

fun sello(ms: Long = System.currentTimeMillis()): String =
    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(ms))

class Punto(
    val t: Long, val lat: Double, val lng: Double,
    val speed: Int, val accuracy: Int, val heading: Float, val iso: String
) {
    fun json(): JSONObject = JSONObject()
        .put("timestamp_ms", t).put("lat", lat).put("lng", lng)
        .put("speed", speed).put("accuracy", accuracy)
        .put("heading", heading.toDouble()).put("isoTime", iso)

    companion object {
        fun de(j: JSONObject) = Punto(
            j.optLong("timestamp_ms"), j.optDouble("lat"), j.optDouble("lng"),
            j.optInt("speed"), j.optInt("accuracy"), j.optDouble("heading").toFloat(), j.optString("isoTime")
        )
    }
}

class Incidente(
    val t: Long, val iso: String, val motivo: String, val auto: Boolean,
    val lat: Double?, val lng: Double?, val speed: Int?
) {
    fun json(): JSONObject = JSONObject()
        .put("timestamp_ms", t).put("isoTime", iso).put("reason", motivo).put("automatic", auto)
        .put("lat", lat ?: JSONObject.NULL).put("lng", lng ?: JSONObject.NULL)
        .put("speed", speed ?: JSONObject.NULL)

    companion object {
        fun de(j: JSONObject) = Incidente(
            j.optLong("timestamp_ms"), j.optString("isoTime"), j.optString("reason"),
            j.optBoolean("automatic"),
            if (j.isNull("lat")) null else j.optDouble("lat"),
            if (j.isNull("lng")) null else j.optDouble("lng"),
            if (j.isNull("speed")) null else j.optInt("speed")
        )
    }
}

class Bloque(val id: Int, val inicioIso: String, val archivo: File) {
    val telemetria = ArrayList<Punto>()
    val incidentes = ArrayList<Incidente>()
    @Volatile var protegido = false
    @Volatile var terminado = false
    @Volatile var exportado = false
    @Volatile var enGaleria = false
    /** null = aún no revisado */
    @Volatile var valido: Boolean? = null

    fun esValido(): Boolean = valido ?: Mp4.valido(archivo).also { if (terminado) valido = it }

    fun nombreDescarga(): String {
        val ms = try {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(inicioIso)?.time
        } catch (e: Exception) { null } ?: System.currentTimeMillis()
        return "JAT-Drive_${if (protegido) "INCIDENTE_" else ""}${sello(ms)}_B$id.mp4"
    }

    /** Subtítulos: fecha/hora, velocidad y GPS segundo a segundo (los muestran VLC, MX Player…). */
    fun srt(): String {
        val puntos = synchronized(telemetria) { telemetria.toList() }
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val local = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        fun tc(ms: Long): String {
            val h = ms / 3600000; val m = (ms / 60000) % 60; val s = (ms / 1000) % 60; val r = ms % 1000
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, r)
        }
        val sb = StringBuilder()
        puntos.forEachIndexed { i, p ->
            val fin = puntos.getOrNull(i + 1)?.t ?: (p.t + 1000)
            if (fin <= p.t) return@forEachIndexed
            val hora = try { local.format(iso.parse(p.iso.take(19))!!) } catch (e: Exception) { p.iso }
            sb.append(i + 1).append('\n')
                .append(tc(p.t)).append(" --> ").append(tc(fin)).append('\n')
                .append("$hora · ${p.speed} km/h · ")
                .append(String.format(Locale.US, "%.5f, %.5f", p.lat, p.lng)).append(" · JAT Drive B$id")
                .append("\n\n")
        }
        return sb.toString()
    }

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("inicio", inicioIso).put("protegido", protegido)
        .put("terminado", terminado).put("exportado", exportado).put("enGaleria", enGaleria)
        .put("archivo", archivo.name)
        .put("archivo_video", nombreDescarga())
        .put("incidentes", JSONArray().apply { synchronized(incidentes) { incidentes.forEach { put(it.json()) } } })
        .put("telemetria", JSONArray().apply { synchronized(telemetria) { telemetria.forEach { put(it.json()) } } })

    companion object {
        fun de(j: JSONObject, dir: File): Bloque {
            val b = Bloque(j.optInt("id"), j.optString("inicio"), File(dir, j.optString("archivo")))
            b.protegido = j.optBoolean("protegido")
            b.terminado = true
            b.exportado = j.optBoolean("exportado")
            b.enGaleria = j.optBoolean("enGaleria")
            j.optJSONArray("incidentes")?.let { a -> for (i in 0 until a.length()) b.incidentes.add(Incidente.de(a.getJSONObject(i))) }
            j.optJSONArray("telemetria")?.let { a -> for (i in 0 until a.length()) b.telemetria.add(Punto.de(a.getJSONObject(i))) }
            return b
        }
    }
}

class Viaje(val id: String, val dir: File, val inicioIso: String) {
    val bloques = ArrayList<Bloque>()
    val ruta = ArrayList<DoubleArray>()
    @Volatile var distanciaKm = 0.0
    @Volatile var velMax = 0
    @Volatile var finIso: String? = null
    @Volatile var reporteUri: String? = null
    @Volatile var contador = 0
    /** true = el viaje se entrega como un solo vídeo */
    @Volatile var modoUnico = false
    @Volatile var unido = false
    @Volatile var videoUnico: String? = null

    fun totalIncidentes(): Int = synchronized(bloques) { bloques.sumOf { it.incidentes.size } }

    fun json(): JSONObject {
        val lista = synchronized(bloques) { bloques.toList() }
        val r = synchronized(ruta) { ruta.toList() }
        return JSONObject()
            .put("app", "JAT Drive").put("autor", "JAT – Jorge Andrés Toledo · JanOceans")
            .put("tripId", id).put("inicio", inicioIso).put("fin", finIso ?: JSONObject.NULL)
            .put("distancia_km", Math.round(distanciaKm * 1000) / 1000.0)
            .put("velocidad_max_kmh", velMax)
            .put("total_incidentes", totalIncidentes())
            .put("reporteUri", reporteUri ?: JSONObject.NULL)
            .put("contador", contador)
            .put("modoUnico", modoUnico).put("unido", unido)
            .put("videoUnico", videoUnico ?: JSONObject.NULL)
            .put("ruta_completa", JSONArray().apply { r.forEach { put(JSONArray().put(it[0]).put(it[1])) } })
            .put("bloques", JSONArray().apply { lista.forEach { put(it.json()) } })
    }

    fun guardar() {
        try {
            val tmp = File(dir, "viaje.json.tmp")
            tmp.writeText(json().toString())
            tmp.renameTo(File(dir, "viaje.json"))
        } catch (_: Exception) {
        }
    }

    companion object {
        fun cargar(dir: File): Viaje? = try {
            val j = JSONObject(File(dir, "viaje.json").readText())
            val v = Viaje(j.optString("tripId"), dir, j.optString("inicio"))
            v.finIso = if (j.isNull("fin")) null else j.optString("fin")
            v.distanciaKm = j.optDouble("distancia_km", 0.0)
            v.velMax = j.optInt("velocidad_max_kmh")
            v.reporteUri = if (j.isNull("reporteUri")) null else j.optString("reporteUri")
            v.contador = j.optInt("contador")
            v.modoUnico = j.optBoolean("modoUnico")
            v.unido = j.optBoolean("unido")
            v.videoUnico = if (j.isNull("videoUnico")) null else j.optString("videoUnico")
            j.optJSONArray("ruta_completa")?.let { a ->
                for (i in 0 until a.length()) {
                    val p = a.getJSONArray(i); v.ruta.add(doubleArrayOf(p.getDouble(0), p.getDouble(1)))
                }
            }
            j.optJSONArray("bloques")?.let { a ->
                for (i in 0 until a.length()) v.bloques.add(Bloque.de(a.getJSONObject(i), dir))
            }
            v
        } catch (e: Exception) {
            null
        }
    }
}
