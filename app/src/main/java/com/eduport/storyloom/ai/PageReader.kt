package com.eduport.storyloom.ai

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import kotlin.coroutines.resume

/**
 * Reads the text of a web page the way a browser shows it. Share pages from Grok, ChatGPT and
 * Gemini only fill in their text with JavaScript, so a plain download gets almost nothing; this
 * loads the page in a hidden WebView, waits for it to finish, and copies out the visible text.
 */
object PageReader {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun readRendered(context: Context, url: String): Pair<String, String> = withContext(Dispatchers.Main) {
        withTimeout(45_000) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val web = WebView(context.applicationContext)
                var done = false
                fun finish(result: Pair<String, String>) {
                    if (done) return
                    done = true
                    handler.removeCallbacksAndMessages(null)
                    runCatching { web.stopLoading(); web.destroy() }
                    if (cont.isActive) cont.resume(result)
                }
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
                var attempts = 0
                fun grab() {
                    web.evaluateJavascript("(function(){return [document.title, document.body ? document.body.innerText : ''];})()") { raw ->
                        val arr = runCatching { JSONArray(raw) }.getOrNull()
                        val title = arr?.optString(0).orEmpty()
                        val text = arr?.optString(1).orEmpty()
                        attempts++
                        // Chat pages keep loading after "finished"; wait until real text shows up.
                        if (text.length < 400 && attempts < 8) handler.postDelayed({ grab() }, 2500)
                        else finish(title to text)
                    }
                }
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, u: String?) {
                        handler.postDelayed({ grab() }, 3000)
                    }
                }
                cont.invokeOnCancellation { handler.post { runCatching { web.destroy() } } }
                web.loadUrl(url)
            }
        }
    }
}
