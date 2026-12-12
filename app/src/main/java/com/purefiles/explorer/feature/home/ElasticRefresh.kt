package com.purefiles.explorer.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

// Material handles nested scroll, threshold and overscroll resistance. The same
// spring drives both the header and the list, without delaying the refresh job.
@OptIn(ExperimentalMaterial3Api::class)
private class ElasticState : PullToRefreshState {
    private val pull = Animatable(0f, visibilityThreshold = .001f)
    var motion = true
    override val distanceFraction get() = pull.value
    override val isAnimating get() = pull.isRunning

    override suspend fun snapTo(targetValue: Float) {
        pull.snapTo(targetValue)
    }

    private suspend fun settle(target: Float) {
        if (motion) pull.animateTo(target, spring(dampingRatio = .58f, stiffness = 520f))
        else pull.snapTo(target)
    }

    override suspend fun animateToThreshold() = settle(1f)
    override suspend fun animateToHidden() = settle(0f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ElasticRefresh(
    motion: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val pull = remember { ElasticState() }
    SideEffect { pull.motion = motion }
    val colors = MaterialTheme.colorScheme
    PullToRefreshBox(isRefreshing, onRefresh, modifier.clipToBounds(), state = pull, indicator = {
        val wave = remember { Path() }
        Canvas(Modifier.fillMaxWidth().height(144.dp)) {
            val amount = pull.distanceFraction.coerceIn(0f, 2f)
            if (amount <= 0f || !motion) return@Canvas
            val h = 70.dp.toPx() * amount
            val w = size.width
            wave.reset()
            wave.moveTo(0f, 0f)
            wave.cubicTo(w * .24f, 0f, w * .28f, h, w / 2, h)
            wave.cubicTo(w * .72f, h, w * .76f, 0f, w, 0f)
            wave.close()
            drawPath(wave, colors.primaryContainer)
        }
        Box(Modifier.align(Alignment.TopCenter).size(24.dp).graphicsLayer {
            val amount = pull.distanceFraction.coerceIn(0f, 2f)
            translationY = 37.dp.toPx() * amount - size.height / 2
            scaleX = amount.coerceAtMost(1f)
            scaleY = scaleX
            alpha = scaleX
            rotationZ = if (motion && !isRefreshing) (amount - 1f) * 120f else 0f
        }, contentAlignment = Alignment.Center) {
            val tint = if (motion) colors.onPrimaryContainer else colors.primary
            if (isRefreshing) CircularProgressIndicator(Modifier.size(22.dp), color = tint, strokeWidth = 2.5.dp)
            else Canvas(Modifier.size(19.dp)) {
                drawArc(tint, startAngle = -55f, sweepAngle = 290f, useCenter = false,
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            translationY = if (motion) 72.dp.toPx() * pull.distanceFraction.coerceIn(-.14f, 2f) else 0f
        }) { content() }
    }
}
