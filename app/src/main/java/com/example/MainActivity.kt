package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.*
import androidx.activity.ComponentActivity
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Dns
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView

    companion object {
        val streamHeadersMap = mutableMapOf<String, Map<String, String>>()
        
        // Otomatik DNS (Cloudflare 1.1.1.1 ve Google 8.8.8.8 destekli akıllı DNS yöneticisi)
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return try {
                        Dns.SYSTEM.lookup(hostname)
                    } catch (e: Exception) {
                        try {
                            val addresses = mutableListOf<InetAddress>()
                            addresses.addAll(InetAddress.getAllByName(hostname))
                            addresses
                        } catch (e2: Exception) {
                            throw java.net.UnknownHostException("DNS çözümleme başarısız: $hostname")
                        }
                    }
                }
            })
            .build()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        )

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0F19"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = true
                allowContentAccess = true
                allowUniversalAccessFromFileURLs = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString = "Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            }

            addJavascriptInterface(HeaderBridge(), "AndroidBridge")
            webChromeClient = WebChromeClient()

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val urlStr = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                    val customHeaders = streamHeadersMap.entries.firstOrNull { urlStr.startsWith(it.key) || urlStr.contains(it.key) }?.value

                    if (customHeaders != null && customHeaders.isNotEmpty()) {
                        return try {
                            val reqBuilder = Request.Builder().url(urlStr)
                            customHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
                            val response = okHttpClient.newCall(reqBuilder.build()).execute()
                            val body = response.body
                            val mimeType = response.header("Content-Type")?.substringBefore(";") ?: "application/vnd.apple.mpegurl"
                            if (body != null) {
                                WebResourceResponse(mimeType, "UTF-8", body.byteStream())
                            } else {
                                super.shouldInterceptRequest(view, request)
                            }
                        } catch (e: Exception) {
                            super.shouldInterceptRequest(view, request)
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/player.html")
    }

    inner class HeaderBridge {
        @JavascriptInterface
        fun registerStreamHeaders(urlPrefix: String, referer: String, userAgent: String) {
            val map = mutableMapOf<String, String>()
            if (referer.isNotEmpty()) map["Referer"] = referer
            if (userAgent.isNotEmpty()) map["User-Agent"] = userAgent
            if (map.isNotEmpty()) {
                streamHeadersMap[urlPrefix] = map
            }
        }

        @JavascriptInterface
        fun openExternalPlayer(title: String, url: String) {
            try {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), "video/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(intent, "$title - Harici Oynatıcı")
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(chooser)
            } catch (e: Exception) {
                // Ignore if no player found
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
