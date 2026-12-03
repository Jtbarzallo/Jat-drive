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
    lateinit var servidor: ServidorClips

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

        servidor = ServidorClips(GrabadorService.carpetaClips(this))

        val cargador = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        vista = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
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
        servidor.cerrar()
        if (GrabadorService.alTerminar != null) GrabadorService.alTerminar = null
        super.onDestroy()
    }
}
