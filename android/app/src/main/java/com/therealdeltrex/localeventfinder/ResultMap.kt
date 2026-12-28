package com.therealdeltrex.localeventfinder

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.therealdeltrex.localeventfinder.data.Event
import com.therealdeltrex.localeventfinder.data.Tagging
import org.json.JSONArray
import org.json.JSONObject

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun ResultMap(state: UiState, events: List<Event>, search: (Double, Double) -> Unit) {
    val tr = LocalLanguage.current
    val handler = LocalUriHandler.current
    var loaded by remember { mutableStateOf<WebView?>(null) }
    val payload = remember(tr.de, events, state.origin, state.rangeKm, state.savedOnly) {
        val data = JSONObject().put("km", state.rangeKm).put("de", tr.de)
        if (!state.savedOnly) state.origin?.let { data.put("center", JSONArray(listOf(it.lat, it.lon))) }
        val points = JSONArray()
        for (ev in events) {
            val color = "#%06X".format(Tagging.typeInfo(ev.type).color and 0xffffffL)
            points.put(JSONObject().put("lat", ev.lat).put("lon", ev.lon).put("title", ev.title)
                .put("start", ev.start).put("color", color))
        }
        data.put("points", points).toString()
    }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(340.dp),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.userAgentString += " LocalEventsFinder/" + BuildConfig.VERSION_NAME
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) { loaded = view }
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (request.url.scheme == "https") runCatching { handler.openUri(request.url.toString()) }
                        return true
                    }
                }
                setOnTouchListener { view, event ->
                    view.parent.requestDisallowInterceptTouchEvent(event.action != MotionEvent.ACTION_UP &&
                        event.action != MotionEvent.ACTION_CANCEL)
                    false
                }
                loadUrl("file:///android_asset/frame.html")
            }
        },
        onReset = null,
        onRelease = { it.destroy() },
    )
    LaunchedEffect(loaded, payload) { loaded?.evaluateJavascript("updateMap($payload)", null) }
    OutlinedButton(enabled = loaded != null && !state.loading, onClick = {
        loaded?.evaluateJavascript("mapCenter()") { json ->
            runCatching { JSONArray(json) }.getOrNull()?.let { search(it.getDouble(0), it.getDouble(1)) }
        }
    }) { Text(tr("Search around map center")) }
}