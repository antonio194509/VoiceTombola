package com.anton.voicetombola

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.speech.tts.TextToSpeech
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.annotation.RequiresApi
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.io.File
import java.net.Socket
import java.util.Locale
import kotlin.concurrent.thread

@RequiresApi(Build.VERSION_CODES.DONUT)
class MainBridge(private val context: Context, private val webView: WebView) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech = TextToSpeech(context, this)
    private var mediaPlayer: MediaPlayer? = null
    private val nsdHelper = NsdHelper(context)

    companion object {
        var activeServer: GameServer? = null
    }

    @RequiresApi(Build.VERSION_CODES.DONUT)
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale.ITALIAN
        } else {
            Log.e("MainBridge", "Inizializzazione TTS fallita")
        }
    }

    @JavascriptInterface
    fun updateDrawnNumbers(numbersJson: String) {
        try {
            val arr = org.json.JSONArray(numbersJson)
            val list = mutableListOf<Int>()
            for (i in 0 until arr.length()) {
                list.add(arr.getInt(i))
            }
            activeServer?.setDrawnNumbersDirect(list)
        } catch (e: Exception) {
            Log.e("MainBridge", "Error updating drawn numbers", e)
        }
    }

    @JavascriptInterface
    fun checkLocalCaller(codeOrIp: String) {
        thread {
            var foundIp: String? = null
            try {
                val socket = java.net.DatagramSocket(null)
                socket.reuseAddress = true
                socket.bind(java.net.InetSocketAddress(8888))
                socket.soTimeout = 2500
                val buf = ByteArray(128)
                val packet = java.net.DatagramPacket(buf, buf.size)
                socket.receive(packet)
                val msg = String(packet.data, 0, packet.length)
                if (msg == "VOICETOMBOLA_CALLER_READY") {
                    foundIp = packet.address.hostAddress
                }
                socket.close()
            } catch (ignored: Exception) {
            }

            val success = foundIp != null
            val ipArg = foundIp ?: ""
            webView.post {
                webView.loadUrl("javascript:onLocalCallerChecked($success, '$ipArg')")
            }
        }
    }

    @JavascriptInterface
    fun claimLocalCaller(code: String) {
        try {
            if (activeServer == null) {
                activeServer = GameServer(8889).apply { start() }
            }
            nsdHelper.registerService(code)
            Log.d("MainBridge", "Caller claimed for code: $code")
        } catch (e: Exception) {
            Log.e("MainBridge", "Error claiming local caller", e)
        }
    }

    @JavascriptInterface
    fun releaseLocalCaller() {
        try {
            activeServer?.stop()
            activeServer = null
            nsdHelper.unregisterService()
            Log.d("MainBridge", "Local caller released")
        } catch (e: Exception) {
            Log.e("MainBridge", "Error releasing local caller", e)
        }
    }

    @JavascriptInterface
    fun sendGameRequest(hostIp: String, requestJson: String) {
        thread {
            try {
                val socket = Socket(hostIp, 8889)
                val writer = PrintWriter(socket.getOutputStream(), true)
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

                writer.println(requestJson)
                val response = reader.readLine() ?: "{}"
                socket.close()

                webView.post {
                    val escaped = response.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "")
                    webView.loadUrl("javascript:onGameResponse('$escaped')")
                }
            } catch (e: Exception) {
                Log.e("MainBridge", "Error sending game request to $hostIp", e)
                webView.post {
                    val errJson = JSONObject().put("status", "error").put("message", e.message ?: "Connection error").toString()
                    webView.loadUrl("javascript:onGameResponse('$errJson')")
                }
            }
        }
    }
    @JavascriptInterface
    fun getOnlineSummary(): String {
        return activeServer?.getOnlineSummary() ?: """{"players":0,"cards":0,"details":""}"""
    }

    @RequiresApi(Build.VERSION_CODES.LOLLIPOP)
    @JavascriptInterface
    fun speak(text: String, lang: String) {
        val locale = if (lang == "en-US") Locale.US else Locale.ITALIAN
        tts.language = locale
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    @JavascriptInterface
    fun playAudio(fileName: String) {
        try {
            stopAudio()
            
            // Verifichiamo se esiste una versione personalizzata in internal storage
            val pureName = fileName.substringAfterLast("/")
            val customFile = File(File(context.filesDir, "audio"), pureName)
            
            mediaPlayer = MediaPlayer()
            if (customFile.exists()) {
                mediaPlayer?.setDataSource(customFile.absolutePath)
            } else {
                val descriptor = context.assets.openFd(fileName)
                mediaPlayer?.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
                descriptor.close()
            }
            
            mediaPlayer?.prepare()
            mediaPlayer?.start()
        } catch (e: Exception) {
            Log.e("MainBridge", "Error releasing local caller", e)
        }
    }

    @JavascriptInterface
    fun getCustomTitle(n: Int): String? {
        val prefs = context.getSharedPreferences("CustomSmorfia", Context.MODE_PRIVATE)
        return prefs.getString("title_$n", null)
    }

    @JavascriptInterface
    fun stopAudio() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        } catch (e: Exception) {
            Log.e("MainBridge", "Errore stopAudio", e)
        }
    }

    @JavascriptInterface
    fun checkAndStartListening() {
        (context as? Activity)?.let { activity ->
            if (activity is MainActivity) activity.checkAndStartListening()
            else if (activity is FamilyActivity) activity.checkAndStartListening()
        }
    }

    @JavascriptInterface
    fun startListening() {
        checkAndStartListening()
    }

    @JavascriptInterface
    fun openFamily() {
        val intent = Intent(context, FamilyActivity::class.java)
        context.startActivity(intent)
    }

    @JavascriptInterface
    fun openModSmorgia() {
        val intent = Intent(context, ModSmorfiaActivity::class.java)
        context.startActivity(intent)
    }

    @JavascriptInterface
    fun openModSmorfia() {
        val intent = Intent(context, ModSmorfiaActivity::class.java)
        context.startActivity(intent)
    }

    @JavascriptInterface
    fun isSmorfiaCustomized(): Boolean {
        val prefs = context.getSharedPreferences("CustomSmorfia", Context.MODE_PRIVATE)
        return prefs.all.isNotEmpty()
    }

    @RequiresApi(Build.VERSION_CODES.GINGERBREAD)
    @JavascriptInterface
    fun restoreSmorfiaFromBackup() {
        try {
            // 1. Ripristina file audio da backup (asset audio -> internal storage audio)
            val audioDir = File(context.filesDir, "audio")
            if (!audioDir.exists()) audioDir.mkdirs()

            val assetManager = context.assets
            val originalFiles = assetManager.list("audio") ?: arrayOf()

            for (fileName in originalFiles) {
                if (fileName.endsWith(".mp3")) {
                    assetManager.open("audio/$fileName").use { input ->
                        File(audioDir, fileName).outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }

            // 2. Cancella i titoli personalizzati (SharedPreferences)
            val prefs = context.getSharedPreferences("CustomSmorfia", Context.MODE_PRIVATE)
            prefs.edit().clear().apply()

            // 3. Feedback
            (context as? Activity)?.runOnUiThread {
                Toast.makeText(context, "Smorfia Ripristinata!", Toast.LENGTH_SHORT).show()
                webView.reload()
            }
        } catch (e: Exception) {
            Log.e("MainBridge", "Errore nel ripristino: ${e.message}")
        }
    }

    @JavascriptInterface
    fun showAdAndReload() {
        (context as? Activity)?.runOnUiThread {
            webView.reload()
        }
    }
    
    fun onDestroy() {
        tts.stop()
        tts.shutdown()
        stopAudio()
    }
}
