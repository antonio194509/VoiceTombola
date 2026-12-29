
package com.anton.voicetombola

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var bridge: MainBridge
    private var speechRecognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            startListening()
        } else {
            Toast.makeText(this, "Permesso microfono negato", Toast.LENGTH_SHORT).show()
        }
    }

    private var filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        filePathCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)
        val btnInfo = findViewById<Button>(R.id.btnInfo)

        val lampeggio = android.view.animation.AlphaAnimation(1.0f, 0.35f).apply {
            duration = 700
            repeatMode = android.view.animation.Animation.REVERSE
            repeatCount = android.view.animation.Animation.INFINITE
        }
        btnInfo.startAnimation(lampeggio)

// Nasconde automaticamente il pulsante INFO dopo 8 secondi per non disturbare l'estrazione
        btnInfo.postDelayed({
            btnInfo.clearAnimation()
            btnInfo.visibility = android.view.View.GONE
        }, 5000)

        btnInfo.setOnClickListener {
            btnInfo.clearAnimation()
            btnInfo.visibility = android.view.View.GONE
            startActivity(Intent(this, InfoActivity::class.java))
        }

        val prefs = getSharedPreferences("VoiceTombolaPrefs", MODE_PRIVATE)
        val oggi = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(java.util.Date())
        val ultimoGiorno = prefs.getString("ultimo_giorno_info", "")

        if (oggi != ultimoGiorno) {
            prefs.edit().putString("ultimo_giorno_info", oggi).apply()
            startActivity(Intent(this, InfoActivity::class.java))
        }

        webView = findViewById(R.id.webView)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        webView.clearCache(true)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                fileChooserLauncher.launch("image/*")
                return true
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                Log.d("WEBVIEW", "Pagina caricata: $url")
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    view?.loadUrl("file:///android_asset/index.html")
                }
            }
        }


        bridge = MainBridge(this, webView)
        webView.addJavascriptInterface(bridge, "Android")
        webView.loadUrl("https://antonio194509.github.io/VoiceTombola/docs/?t=" + System.currentTimeMillis())

          onBackPressedDispatcher.addCallback(this) {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                finish()
            }
        }
    }

    fun checkAndStartListening() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun startListening() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread

            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { Log.d("SPEECH", "Pronto") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    Log.e("SPEECH", "Errore: $error")
                    restartListening()
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        val text = matches[0]
                        webView.loadUrl("javascript:onSpeechResult('$text')")
                    }
                    restartListening()
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            }
            speechRecognizer?.startListening(intent)
        }
    }

    private fun restartListening() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                startListening()
            }
        }, 300)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        bridge.onDestroy()
        speechRecognizer?.destroy()
        super.onDestroy()
    }
}
