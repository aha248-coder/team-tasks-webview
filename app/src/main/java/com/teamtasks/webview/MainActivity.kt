package com.teamtasks.webview

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: View
    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorView: LinearLayout
    private lateinit var previewToolbar: LinearLayout

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermissionRequest: PermissionRequest? = null
    private var lastLoadedMainError = false

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null
        val uris = if (result.resultCode == Activity.RESULT_OK) {
            extractUris(result.data)
        } else {
            null
        }
        callback.onReceiveValue(uris)
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val req = pendingPermissionRequest ?: return@registerForActivityResult
        pendingPermissionRequest = null
        if (granted) {
            req.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
        } else {
            req.deny()
            Toast.makeText(this, R.string.mic_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.rootContainer)
        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        errorView = findViewById(R.id.errorView)
        previewToolbar = findViewById(R.id.previewToolbar)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        findViewById<Button>(R.id.btnRetry).setOnClickListener {
            errorView.visibility = View.GONE
            lastLoadedMainError = false
            webView.loadUrl(AllowedOrigins.START_URL)
        }

        findViewById<Button>(R.id.btnPreviewBack).setOnClickListener {
            navigateBackFromPreview()
        }

        findViewById<Button>(R.id.btnPreviewPrint).setOnClickListener {
            printCurrentPage()
        }

        setupServiceWorkerFilter()
        configureWebView()
        setupBackNavigation()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(AllowedOrigins.START_URL)
        }
    }

    private fun setupServiceWorkerFilter() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                ServiceWorkerController.getInstance().setServiceWorkerClient(
                    object : ServiceWorkerClient() {
                        override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                            return if (AllowedOrigins.isAllowedSubresource(request.url)) {
                                null
                            } else {
                                blockedResponse()
                            }
                        }
                    }
                )
            } catch (_: Exception) {
                // Ignore if device WebView does not expose ServiceWorkerController
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, false)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        webView.addJavascriptInterface(
            AndroidBridge(this) { printCurrentPage() },
            AndroidBridge.JS_OBJECT_NAME
        )

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return handleNavigation(request.url)
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return if (AllowedOrigins.isAllowedSubresource(request.url)) {
                    null
                } else {
                    blockedResponse()
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                lastLoadedMainError = false
                updatePreviewToolbar(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                updatePreviewToolbar(url)
                if (!lastLoadedMainError) {
                    errorView.visibility = View.GONE
                }
                view.evaluateJavascript(AndroidBridge.HELPER_JS, null)
                CookieManager.getInstance().flush()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame && AllowedOrigins.isAppPageUri(request.url)) {
                    lastLoadedMainError = true
                    errorView.visibility = View.VISIBLE
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // Never bypass TLS errors blindly; user CA certs (Etrog/Rimon/Netspark)
                // are trusted cleanly via network_security_config.xml.
                handler.cancel()
                if (AllowedOrigins.isAppPageUri(Uri.parse(error.url))) {
                    lastLoadedMainError = true
                    errorView.visibility = View.VISIBLE
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                // Never allow arbitrary popups / external browser tabs (including wa.me).
                // Allow blob:/data: HTML print previews via the JS fallback (location.href).
                val tempWebView = WebView(view.context).apply {
                    settings.javaScriptEnabled = false
                    webViewClient = object : WebViewClient() {
                        private var handled = false

                        private fun handlePopupUri(popupView: WebView, uri: Uri?) {
                            if (handled || uri == null) return
                            handled = true
                            when {
                                AllowedOrigins.isLocalVirtualUri(uri) -> view.loadUrl(uri.toString())
                                AllowedOrigins.isAppPageUri(uri) -> view.loadUrl(uri.toString())
                                AllowedOrigins.isTelUri(uri) -> openDialer(uri)
                                else -> showBlockedToast()
                            }
                            popupView.stopLoading()
                            popupView.destroy()
                        }

                        override fun shouldOverrideUrlLoading(
                            popupView: WebView,
                            request: WebResourceRequest
                        ): Boolean {
                            handlePopupUri(popupView, request.url)
                            return true
                        }

                        override fun onPageStarted(
                            popupView: WebView,
                            url: String?,
                            favicon: Bitmap?
                        ) {
                            handlePopupUri(popupView, url?.let { Uri.parse(it) })
                        }

                        override fun shouldInterceptRequest(
                            popupView: WebView,
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            return if (AllowedOrigins.isAllowedSubresource(request.url)) {
                                null
                            } else {
                                blockedResponse()
                            }
                        }
                    }
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport
                if (transport != null) {
                    transport.webView = tempWebView
                    resultMsg.sendToTarget()
                    return true
                }
                tempWebView.destroy()
                return false
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val origin = request.origin
                // An origin has no path, so compare scheme and host only.
                if (origin.scheme != "https" || origin.host != AllowedOrigins.APP_HOST) {
                    request.deny()
                    return
                }
                val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                if (!wantsAudio) {
                    request.deny()
                    return
                }
                val granted = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                } else {
                    pendingPermissionRequest?.deny()
                    pendingPermissionRequest = request
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                val acceptTypes = params.acceptTypes.filter { it.isNotBlank() }
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (acceptTypes.size == 1 && acceptTypes[0].contains("/")) {
                        acceptTypes[0]
                    } else {
                        "*/*"
                    }
                    if (acceptTypes.size > 1) {
                        val mimeList = acceptTypes.filter { it.contains("/") }.toTypedArray()
                        if (mimeList.isNotEmpty()) {
                            putExtra(Intent.EXTRA_MIME_TYPES, mimeList)
                        }
                    }
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
                return try {
                    fileChooserLauncher.launch(Intent.createChooser(intent, null))
                    true
                } catch (_: ActivityNotFoundException) {
                    filePathCallback = null
                    Toast.makeText(this@MainActivity, R.string.no_file_picker, Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            val uri = Uri.parse(url)
            if (AllowedOrigins.isLocalVirtualUri(uri)) {
                // Handled by AndroidBridge JS interceptor for blob:/data: links
                return@setDownloadListener
            }
            if (!AllowedOrigins.isAllowedSubresource(uri)) {
                showBlockedToast()
                return@setDownloadListener
            }
            try {
                val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val dmReq = DownloadManager.Request(uri).apply {
                    setMimeType(mimeType)
                    setTitle(filename)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                }
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(dmReq)
                Toast.makeText(this, getString(R.string.download_saved, filename), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, R.string.download_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleNavigation(uri: Uri?): Boolean {
        if (uri == null) return true
        if (AllowedOrigins.isAllowedTopLevelNavigation(uri)) {
            return false
        }
        if (AllowedOrigins.isTelUri(uri)) {
            openDialer(uri)
            return true
        }
        showBlockedToast()
        return true
    }

    private fun openDialer(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.dialer_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBlockedToast() {
        Toast.makeText(this, R.string.blocked_external, Toast.LENGTH_SHORT).show()
    }

    private fun blockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            403,
            "Blocked",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    private fun updatePreviewToolbar(url: String?) {
        val uri = url?.let { Uri.parse(it) }
        val isPreview = uri != null && (uri.scheme == "blob" || uri.scheme == "data")
        previewToolbar.visibility = if (isPreview) View.VISIBLE else View.GONE
    }

    private fun navigateBackFromPreview() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            webView.loadUrl(AllowedOrigins.START_URL)
        }
    }

    private fun printCurrentPage() {
        val printManager = getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val jobName = getString(R.string.app_name)
        val adapter = webView.createPrintDocumentAdapter(jobName)
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )
    }

    private fun extractUris(data: Intent?): Array<Uri>? {
        if (data == null) return null
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            return Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
        }
        val single = data.data ?: return null
        return arrayOf(single)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        pendingPermissionRequest?.deny()
        filePathCallback?.onReceiveValue(null)
        webView.destroy()
        super.onDestroy()
    }
}
