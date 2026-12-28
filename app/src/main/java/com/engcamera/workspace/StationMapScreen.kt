package com.engcamera.workspace

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.engcamera.backend.BaseStation
import java.util.Locale

/** 天地图 JS API 密钥（复用后台已有配置） */
private const val TIANDITU_TK = "262f28deed8c5b3f9db695e98e803903"

/** App 内嵌天地图：定位到指定基站并打点标注（天地图为 CGCS2000，直接使用原始坐标） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationMapScreen(st: BaseStation, onBack: () -> Unit) {
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val html = remember(st.id) { buildTiandituHtml(st) }

    LaunchedEffect(loaded) {
        if (!loaded) {
            kotlinx.coroutines.delay(12_000)
            if (!loaded) failed = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("天地图定位", style = MaterialTheme.typography.titleMedium)
                        Text(
                            st.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        @SuppressLint("SetJavaScriptEnabled")
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loaded = true
                                failed = false
                            }
                        }
                        loadDataWithBaseURL("https://www.tianditu.gov.cn/", html, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { it.destroy() },
            )
            if (!loaded && !failed) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Text("正在加载天地图…", style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            if (failed) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("天地图加载失败，请检查网络后返回重试", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private fun buildTiandituHtml(st: BaseStation): String {
    val lng = String.format(Locale.US, "%.6f", st.longitude.trim().toDoubleOrNull() ?: 0.0)
    val lat = String.format(Locale.US, "%.6f", st.latitude.trim().toDoubleOrNull() ?: 0.0)
    val name = st.name
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\r", " ")
        .replace("\n", " ")
    return """
<!DOCTYPE html>
<html><head><meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"/>
<script src="https://api.tianditu.gov.cn/api?v=4.0&tk=$TIANDITU_TK"></script>
<style>
html,body,#mapDiv{width:100%;height:100%;margin:0;padding:0;overflow:hidden}
.bm-switch{position:fixed;right:8px;top:8px;z-index:2147483000;display:flex;gap:5px;background:#fff;padding:5px;border-radius:6px;box-shadow:0 1px 5px rgba(0,0,0,.2)}
.bm-card{position:relative;width:84px;height:68px;border:2px solid transparent;border-radius:4px;overflow:hidden;background:#e9e9e9}
.bm-card.active{border-color:#111}
.bm-switch.collapsed .bm-card{display:none}
.bm-switch.collapsed .bm-card.active{display:block}
.bm-card .bm-thumb{width:100%;height:100%;background-size:cover;background-position:center}
.bm-card .bm-label{position:absolute;left:0;right:0;bottom:0;text-align:center;font-size:11.5px;color:#fff;background:rgba(0,0,0,.5);padding:2px 0}
.bm-card .bm-check{display:none;position:absolute;right:2px;top:2px;width:17px;height:17px;border-radius:50%;background:#111;color:#fff;font-size:11px;line-height:17px;text-align:center;box-shadow:0 0 0 1px #fff}
.bm-card.active .bm-check{display:block}
.bm-switch.collapsed .bm-card.active .bm-check{font-size:0}
.bm-switch.collapsed .bm-card.active .bm-check::after{content:'▾';font-size:12px}
</style>
</head><body><div id="mapDiv"></div>
<div class="bm-switch collapsed" id="baseSwitch">
  <div class="bm-card" data-kind="vec" onclick="setBase('vec')"><div class="bm-thumb" style="background-image:url('https://api.tianditu.gov.cn/v4.0/image/map/maptype/vector.png')"></div><span class="bm-label">地图</span><i class="bm-check">✓</i></div>
  <div class="bm-card" data-kind="sat" onclick="setBase('sat')"><div class="bm-thumb" style="background-image:url('https://api.tianditu.gov.cn/v4.0/image/map/maptype/satellite.png')"></div><span class="bm-label">卫星</span><i class="bm-check">✓</i></div>
  <div class="bm-card active" data-kind="hyb" onclick="setBase('hyb')"><div class="bm-thumb" style="background-image:url('https://api.tianditu.gov.cn/v4.0/image/map/maptype/satellitepoi.png')"></div><span class="bm-label">卫星混合</span><i class="bm-check">✓</i></div>
</div>
<script>
(function(){
  var map = new T.Map('mapDiv', { projection:'EPSG:4326' });
  var pt = new T.LngLat($lng, $lat);
  map.centerAndZoom(pt, 14);
  map.addOverLay(new T.Marker(pt));
  var sw = document.getElementById('baseSwitch');
  var applyBase = function(kind) {
    var types = {
      vec: window.TMAP_NORMAL_MAP,
      sat: window.TMAP_SATELLITE_MAP,
      hyb: window.TMAP_HYBRID_MAP
    };
    if (types[kind]) map.setMapType(types[kind]);
    document.querySelectorAll('.bm-card').forEach(function(el) {
      el.classList.toggle('active', el.getAttribute('data-kind') === kind);
    });
  };
  // 默认收起只显示当前档（卫星混合）；点击展开三档，再点选档位并收起
  window.setBase = function(kind) {
    if (sw.classList.contains('collapsed')) { sw.classList.remove('collapsed'); return; }
    applyBase(kind);
    sw.classList.add('collapsed');
  };
  applyBase('hyb');
})();
</script></body></html>
""".trimIndent()
}
