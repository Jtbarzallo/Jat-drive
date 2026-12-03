package ec.jat.drive

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.UUID

/**
 * Lo que la página (index.html) puede pedirle al celular:
 *  - Iniciar / detener el grabador y marcar incidentes.
 *  - Ver el viaje grabado y guardar archivos en Descargas/JATDrive.
 *  - Ver la versión y buscar/instalar actualizaciones desde GitHub.
 */
class Puente(private val act: MainActivity) {

    private class Abierto(val uri: Uri, val salida: OutputStream)

    private val abiertos = HashMap<String, Abierto>()

    // ---------- GRABADOR ----------

    @JavascriptInterface
    fun startTrip(ajustes: String) {
        act.runOnUiThread {
            pedirSinRestriccionDeBateria()
            act.soltarCamara()
            val i = Intent(act, GrabadorService::class.java)
                .setAction(GrabadorService.ACCION_INICIAR)
                .putExtra(GrabadorService.EXTRA_AJUSTES, ajustes)
            act.startForegroundService(i)
            // La vista previa se conecta cuando el grabador abre la cámara
            act.window.decorView.postDelayed({ GrabadorService.cambiarVista(act.vista.surfaceProvider) }, 800)
        }
    }

    @JavascriptInterface
    fun stopTrip() {
        GrabadorService.activo?.detener()
    }

    @JavascriptInterface
    fun cancelAutoStop() {
        GrabadorService.activo?.let { s -> act.runOnUiThread { s.cancelarFinAutomatico() } }
    }

    @JavascriptInterface
    fun markIncident() {
        GrabadorService.activo?.marcarIncidente("Marcado manualmente", false)
    }

    @JavascriptInterface
    fun status(): String {
        val s = GrabadorService.activo ?: return JSONObject().put("recording", false).toString()
        return s.estado().toString()
    }

    private fun viajeActual(): Viaje? {
        GrabadorService.activo?.let { s -> try { return s.viaje } catch (_: Exception) {} }
        val id = act.getSharedPreferences("jatdrive", Context.MODE_PRIVATE).getString("ultimo_viaje", null) ?: return null
        return Viaje.cargar(File(GrabadorService.carpetaClips(act), id))
    }

    @JavascriptInterface
    fun hasTrip(): Boolean = viajeActual()?.bloques?.any { it.archivo.isFile } == true

    /** El viaje con las direcciones de sus vídeos para la pantalla de revisión. */
    @JavascriptInterface
    fun getTrip(): String {
        val v = viajeActual() ?: return "null"
        val j = v.json()
        val lista = j.getJSONArray("bloques")
        val salida = JSONArray()
        for (i in 0 until lista.length()) {
            val b = lista.getJSONObject(i)
            if (!File(v.dir, b.getString("archivo")).isFile) continue
            val blo = v.bloques.firstOrNull { it.id == b.getInt("id") }
            val grabandoEste = GrabadorService.activo != null && blo != null && !blo.terminado
            b.put("valido", grabandoEste || (blo?.let { it.terminado && it.esValido() } ?: false))
            b.put("grabando", grabandoEste)
            b.put("url", act.servidor.prefijo + "${v.id}/${b.getString("archivo")}")
            salida.put(b)
        }
        j.put("bloques", salida)
        return j.toString()
    }

    /** Abre el clip en el reproductor de vídeo del celular. */
    @JavascriptInterface
    fun openClipExternal(id: Int): Boolean {
        val v = viajeActual() ?: return false
        val b = v.bloques.firstOrNull { it.id == id } ?: return false
        if (!b.archivo.isFile) return false
        return try {
            val uri = androidx.core.content.FileProvider.getUriForFile(act, act.packageName + ".archivos", b.archivo)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            i.clipData = android.content.ClipData.newRawUri("clip", uri)
            act.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun exportClip(id: Int): Boolean {
        val v = viajeActual() ?: return false
        val b = v.bloques.firstOrNull { it.id == id } ?: return false
        val ok = Descargas.copiarClip(act, b)
        if (ok) { b.exportado = true; if (GrabadorService.activo == null) v.guardar() }
        return ok
    }

    @JavascriptInterface
    fun exportIncidents(): Int {
        val v = viajeActual() ?: return 0
        var n = 0
        v.bloques.filter { it.protegido && it.archivo.isFile }.forEach { b ->
            if (Descargas.copiarClip(act, b)) { b.exportado = true; n++ }
        }
        if (GrabadorService.activo == null) v.guardar()
        return n
    }

    @JavascriptInterface
    fun exportReport(): Boolean {
        Registro.respaldar()
        val v = viajeActual() ?: return false
        val uri = Descargas.texto(act, "JAT-Drive_reporte_${v.id}.json", v.json().toString(2), v.reporteUri)
        if (uri != null) { v.reporteUri = uri; if (GrabadorService.activo == null) v.guardar() }
        return uri != null
    }

    @SuppressLint("BatteryLife")
    private fun pedirSinRestriccionDeBateria() {
        try {
            val pm = act.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(act.packageName)) {
                act.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + act.packageName))
                )
            }
        } catch (_: Exception) {
        }
    }

    // ---------- ARCHIVOS (los usa la versión web dentro de la app) ----------

    @JavascriptInterface
    fun fileOpen(nombre: String, mime: String): String {
        val (uri, salida) = Descargas.abrir(act, nombre, mime) ?: return ""
        val id = UUID.randomUUID().toString()
        synchronized(abiertos) { abiertos[id] = Abierto(uri, salida) }
        return id
    }

    @JavascriptInterface
    fun fileAppend(id: String, base64: String): Boolean {
        val a = synchronized(abiertos) { abiertos[id] } ?: return false
        return try {
            a.salida.write(Base64.decode(base64, Base64.DEFAULT)); true
        } catch (e: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun fileClose(id: String): Boolean {
        val a = synchronized(abiertos) { abiertos.remove(id) } ?: return false
        Descargas.cerrar(act, a.uri, a.salida)
        return true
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
}
