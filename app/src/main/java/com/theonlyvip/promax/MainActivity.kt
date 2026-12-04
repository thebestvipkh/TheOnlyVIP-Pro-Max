package com.theonlyvip.promax

import android.annotation.SuppressLint
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.theonlyvip.promax.vpn.TheOnlyVpnService

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingConfigUri: String? = null

    private val appUrl = "https://thebestvipkh.github.io/TheOnlyVIP-Pro-Max/"

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val uri = pendingConfigUri
                pendingConfigUri = null
                if (!uri.isNullOrBlank()) {
                    launchVpnService(uri)
                }
            } else {
                pendingConfigUri = null
                notifyJsState("disconnected", "អ្នកប្រើប្រាស់បានបដិសេធสิทธิ์ VPN")
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                runOnUiThread {
                    webView.evaluateJavascript(
                        "if (typeof window.onNativeAppReady === 'function') { window.onNativeAppReady('Android'); }",
                        null
                    )
                }
            }
        }

        webView.addJavascriptInterface(AndroidVpnBridge(), "AndroidVPN")

        TheOnlyVpnService.stateListener = { state, message ->
            notifyJsState(state, message)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        webView.loadUrl(appUrl)
    }

    private fun requestVpnAndConnect(configUri: String) {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            pendingConfigUri = configUri
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            launchVpnService(configUri)
        }
    }

    private fun launchVpnService(configUri: String) {
        val intent = Intent(this, TheOnlyVpnService::class.java).apply {
            action = TheOnlyVpnService.ACTION_CONNECT
            putExtra(TheOnlyVpnService.EXTRA_CONFIG_URI, configUri)
        }
        startService(intent)
    }

    private fun stopVpnService() {
        val intent = Intent(this, TheOnlyVpnService::class.java).apply {
            action = TheOnlyVpnService.ACTION_DISCONNECT
        }
        startService(intent)
    }

    private fun notifyJsState(state: String, message: String) {
        val safeState = state.replace("'", "\\'")
        val safeMsg = message.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
        runOnUiThread {
            webView.evaluateJavascript(
                "if (typeof window.onNativeVpnStateChange === 'function') { window.onNativeVpnStateChange('$safeState', '$safeMsg'); }",
                null
            )
        }
    }

    inner class AndroidVpnBridge {
        @JavascriptInterface
        fun connectVpn(configUri: String) {
            runOnUiThread {
                requestVpnAndConnect(configUri)
            }
        }

        @JavascriptInterface
        fun disconnectVpn() {
            runOnUiThread {
                stopVpnService()
            }
        }

        @JavascriptInterface
        fun getVpnState(): String {
            return if (TheOnlyVpnService.isRunning) "connected" else "disconnected"
        }
    }

    override fun onDestroy() {
        TheOnlyVpnService.stateListener = null
        webView.destroy()
        super.onDestroy()
    }
}
