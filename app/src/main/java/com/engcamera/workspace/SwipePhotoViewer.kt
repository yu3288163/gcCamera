package com.engcamera.workspace

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput

/**
 * 通用大图查看器：左右直接滑动切图 + 双击放大/还原 + 放大后单指拖动。
 * 未放大时只挂 detectTapGestures（不消耗横向拖动），所以 HorizontalPager 的左右滑动完全跟手；
 * 放大后关闭 Pager 滚动并启用 detectTransformGestures，支持拖动与双指缩放。
 */
@Composable
fun SwipePhotoViewer(
    count: Int,
    index: Int,
    onIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    image: @Composable (Int) -> Unit,
) {
    if (count <= 0) return
    val safeIndex = index.coerceIn(0, count - 1)
    val pager = rememberPagerState(initialPage = safeIndex) { count }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(safeIndex) { zoomed = false }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != safeIndex) onIndexChange(pager.settledPage)
    }
    LaunchedEffect(safeIndex) {
        if (pager.currentPage != safeIndex) pager.animateScrollToPage(safeIndex)
    }
    HorizontalPager(
        state = pager,
        key = { it },
        userScrollEnabled = !zoomed,
        modifier = modifier.fillMaxSize(),
    ) { page ->
        ZoomablePhoto(onZoomChange = { zoomed = it }) { image(page) }
    }
}

@Composable
private fun ZoomablePhoto(
    onZoomChange: (Boolean) -> Unit,
    image: @Composable () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val zoomed = scale > 1.01f
    LaunchedEffect(zoomed) { onZoomChange(zoomed) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .pointerInput(zoomed) {
                if (zoomed) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 4f)
                        if (scale <= 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val maxX = size.width * (scale - 1f) / 2f
                            val maxY = size.height * (scale - 1f) / 2f
                            offset = Offset(
                                (offset.x + pan.x).coerceIn(-maxX, maxX),
                                (offset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.2f
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        image()
    }
}
