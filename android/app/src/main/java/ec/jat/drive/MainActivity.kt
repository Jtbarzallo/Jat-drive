package ec.jat.drive

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

/**
 * JAT Drive: la dashcam (index.html) dentro de una app Android.
 * La página se sirve como https://appassets.androidplatform.net/assets/index.html
 * para que la cámara y el GPS funcionen (necesitan HTTPS).
 */
class MainActivity : Activity() {

    lateinit var web: WebView
    private var paginaCargada = false

    private val permisos = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // La pantalla no se apaga mientras la app está abierta (la grabación se detendría)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#121721")
        window.navigationBarColor = Color.parseColor("#121721")

        val cargador = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#090c10"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setGeolocationEnabled(true)
            settings.allowFileAccess = false
            settings.allowContentAccess = false

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                    cargador.shouldInterceptRequest(r.url)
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
        setContentView(web)

        val faltan = permisos.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isEmpty()) cargarPagina() else requestPermissions(faltan.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        cargarPagina()
    }

    private fun cargarPagina() {
        if (paginaCargada) return
        paginaCargada = true
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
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
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onPause() {
        // No se pausa el WebView: así la grabación sigue si sale una notificación encima
        super.onPause()
    }
}
