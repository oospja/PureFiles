package com.purefiles.explorer.core.designsystem

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalAccessibilityManager
import kotlinx.coroutines.delay

@Stable
internal class ViewerControls {
    var visible by mutableStateOf(true)
        private set
    private var pressed by mutableStateOf(false)
    private var revision by mutableLongStateOf(0)

    fun interact() {
        visible = true
        revision++
    }

    val input = Modifier.onPreviewKeyEvent { interact(); false }.pointerInput(Unit) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val down = event.changes.any { it.pressed }
                    if (!pressed || !down) interact()
                    pressed = down
                }
            }
        } finally {
            pressed = false
        }
    }

    @Composable
    fun Timer(enabled: Boolean, reset: Any?) {
        val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
            5000L, containsText = true, containsControls = true) ?: 5000L
        LaunchedEffect(enabled, reset, revision, pressed, timeout) {
            visible = true
            if (enabled && !pressed) {
                delay(timeout)
                visible = false
            }
        }
    }
}

@Composable
internal fun rememberViewerControls(enabled: Boolean, reset: Any? = null): ViewerControls =
    remember { ViewerControls() }.also { it.Timer(enabled, reset) }
