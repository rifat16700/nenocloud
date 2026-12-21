package com.reiux.lumen.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar
import com.drdisagree.teledrive.presentation.components.glass.GlassModalCard

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GooglePhotosWebSessionDialog(
    accountEmail: String,
    onDismiss: () -> Unit,
    onCookiesCaptured: (Map<String, String>) -> Unit
) {
    var isLoading by remember { mutableStateOf(true) }
    var captured by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val currentOnCaptured by rememberUpdatedState(onCookiesCaptured)

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
                (webViewRef?.parent as? ViewGroup)?.removeView(webViewRef)
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassModalCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .fillMaxHeight(0.92f),
                cornerRadius = 28.dp,
                showSheen = true
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExpressiveIconButton(
                            onClick = onDismiss,
                            colors = IconButtonDefaults.iconButtonColors()
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connect Google Photos",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = accountEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isLoading) {
                        LiquidGlassProgressBar(modifier = Modifier.fillMaxWidth())
                    }

                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx ->
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            WebView(ctx).apply {
                                webViewRef = this
                                cm.setAcceptThirdPartyCookies(this, true)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        isLoading = false
                                        val current = url ?: return
                                        if (!captured && current.startsWith("https://photos.google.com")) {
                                            view?.evaluateJavascript(
                                                "(function(){return !!(window.WIZ_global_data && window.WIZ_global_data.SNlM0e);})();"
                                            ) { ready ->
                                                if (!captured && ready == "true") {
                                                    captured = true
                                                    val map = buildMap {
                                                        cm.getCookie("https://photos.google.com/")?.let {
                                                            put("https://photos.google.com/", it)
                                                        }
                                                        cm.getCookie("https://accounts.google.com/")?.let {
                                                            put("https://accounts.google.com/", it)
                                                        }
                                                        cm.getCookie("https://lh3.googleusercontent.com/")?.let {
                                                            put("https://lh3.googleusercontent.com/", it)
                                                        }
                                                    }
                                                    if (map.isNotEmpty()) {
                                                        currentOnCaptured(map)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val uri = request?.url ?: return false
                                        val host = uri.host?.lowercase() ?: return false
                                        val allowed = host.endsWith("google.com") || host.endsWith("googleusercontent.com")
                                        return !allowed
                                    }
                                }
                                val loginUrl =
                                    "https://accounts.google.com/AccountChooser?Email=${Uri.encode(accountEmail)}&continue=${Uri.encode("https://photos.google.com/")}"
                                loadUrl(loginUrl)
                            }
                        }
                    )
                }
            }
        }
    }
}
