package ec.jat.drive

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * JAT Drive: la cámara se ve detrás (vista previa nativa) y encima va la página index.html
 * con los botones. La grabación la hace GrabadorService (sigue aunque la pantalla se apague).
 */
class MainActivity : ComponentActivity() {

    lateinit var web: WebView
    lateinit var vista: PreviewView
    private var paginaCargada = false
    private var previaPropia: Preview? = null

    private val permisos = buildList {
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#121721")
        window.navigationBarColor = Color.parseColor("#121721")

        val cargador = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        vista = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            setBackgroundColor(Color.BLACK)
        }

        web = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setGeolocationEnabled(true)
            settings.allowFileAccess = false
            settings.allowContentAccess = false

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    val ruta = r.url.path ?: ""
                    if (r.url.host == "appassets.androidplatform.net" && ruta.startsWith("/clips/")) {
                        return servirClip(ruta.removePrefix("/clips/"), r.requestHeaders)
                    }
                    return cargador.shouldInterceptRequest(r.url)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    runOnUiThread { request.grant(request.resources) }
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String, callback: GeolocationPermissions.Callback
                ) {
                    callback.invoke(origin, true, false)
                }
            }

            addJavascriptInterface(Puente(this@MainActivity), "JATAndroid")
        }

        val raiz = FrameLayout(this)
        raiz.addView(vista, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        raiz.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(raiz)

        GrabadorService.alTerminar = { runOnUiThread { vistaPreviaEnReposo() } }

        val faltan = permisos.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isEmpty()) listo() else requestPermissions(faltan.toTypedArray(), 1)
    }

    @Deprecated("Permisos")
    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, res: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(code, perms, res)
        listo()
    }

    private fun listo() {
        if (!paginaCargada) {
            paginaCargada = true
            web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        }
        conectarVista()
    }

    /** Muestra la cámara en pantalla: la del grabador si está grabando, o una propia si no. */
    private fun conectarVista() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        if (GrabadorService.activo != null) {
            GrabadorService.cambiarVista(vista.surfaceProvider)
        } else {
            vistaPreviaEnReposo()
        }
    }

    fun vistaPreviaEnReposo() {
        if (GrabadorService.activo != null) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val futuro = ProcessCameraProvider.getInstance(this)
        futuro.addListener({
            try {
                if (GrabadorService.activo != null) return@addListener
                val p = futuro.get()
                p.unbindAll()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(vista.surfaceProvider) }
                previaPropia = pv
                p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pv)
            } catch (_: Exception) {
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Antes de grabar se suelta la cámara para que la use el grabador. */
    fun soltarCamara() {
        try { ProcessCameraProvider.getInstance(this).get().unbindAll() } catch (_: Exception) {}
        previaPropia = null
    }

    /** Sirve los vídeos del viaje a la página, con soporte para adelantar (Range). */
    private fun servirClip(rel: String, cabeceras: Map<String, String>): WebResourceResponse {
        val vacio = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", mapOf(), ByteArrayInputStream(ByteArray(0)))
        return try {
            val base = GrabadorService.carpetaClips(this).canonicalFile
            val f = File(base, rel).canonicalFile
            if (!f.path.startsWith(base.path + File.separator) || !f.isFile) return vacio
            val largo = f.length()
            val rango = cabeceras.entries.firstOrNull { it.key.equals("Range", true) }?.value
            var desde = 0L
            var hasta = largo - 1
            if (rango != null && rango.startsWith("bytes=")) {
                val p = rango.removePrefix("bytes=").split("-")
                desde = p.getOrNull(0)?.toLongOrNull() ?: 0L
                p.getOrNull(1)?.toLongOrNull()?.let { hasta = minOf(it, largo - 1) }
            }
            if (desde > hasta) desde = 0L
            val cuantos = hasta - desde + 1
            val raf = RandomAccessFile(f, "r").apply { seek(desde) }
            val flujo = object : InputStream() {
                var quedan = cuantos
                override fun read(): Int {
                    if (quedan <= 0) return -1
                    val b = raf.read(); if (b >= 0) quedan--; return b
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (quedan <= 0) return -1
                    val n = raf.read(b, off, minOf(len.toLong(), quedan).toInt())
                    if (n > 0) quedan -= n
                    return n
                }
                override fun close() { raf.close() }
            }
            val cab = mutableMapOf(
                "Accept-Ranges" to "bytes",
                "Content-Length" to cuantos.toString(),
                "Cache-Control" to "no-cache"
            )
            if (rango != null) {
                cab["Content-Range"] = "bytes $desde-$hasta/$largo"
                WebResourceResponse("video/mp4", null, 206, "Partial Content", cab, flujo)
            } else {
                WebResourceResponse("video/mp4", null, 200, "OK", cab, flujo)
            }
        } catch (e: Exception) {
            vacio
        }
    }

    /** Envía un texto (JSON) a una función de la página. */
    fun avisarPagina(funcion: String, json: String) {
        runOnUiThread {
            web.evaluateJavascript(
                "window.$funcion && window.$funcion(${org.json.JSONObject.quote(json)})", null
            )
        }
    }

    @Deprecated("Botón atrás")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.jatBack && window.jatBack()) ? '1' : '0'") { r ->
            if (r?.contains("1") != true) {
                // Si está grabando, la app pasa a segundo plano y sigue grabando
                moveTaskToBack(true)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (paginaCargada) conectarVista()
    }

    override fun onStop() {
        // La pantalla deja de verse: el grabador sigue, pero sin mostrar la cámara
        if (GrabadorService.activo != null) GrabadorService.cambiarVista(null)
        super.onStop()
    }

    override fun onDestroy() {
        if (GrabadorService.alTerminar != null) GrabadorService.alTerminar = null
        super.onDestroy()
    }
}
