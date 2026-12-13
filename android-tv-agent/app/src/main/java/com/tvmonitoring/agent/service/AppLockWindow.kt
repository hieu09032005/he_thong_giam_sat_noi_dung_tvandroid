package com.tvmonitoring.agent.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.tvmonitoring.agent.data.applock.LockDecision
import com.tvmonitoring.agent.ui.screen.ApplicationLockOverlay
import com.tvmonitoring.agent.ui.theme.TVMonitoringAgentTheme

internal class AppLockWindow(
    context: Context,
    initial: LockDecision.Restricted,
    private val onFocus: (Boolean) -> Unit,
    onParentUnlock: () -> Unit,
    onPin: (CharArray) -> Unit,
    onAllow: (Int) -> Unit,
    private val onBack: () -> Unit,
    onHome: () -> Unit,
) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    var restriction by mutableStateOf(initial)
    var stage by mutableStateOf(UnlockStage.Locked)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    private var attached = false
    private var removeBackCallback: (() -> Unit)? = null

    private val root = object : FrameLayout(context) {
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (attached) post { if (attached && this.hasWindowFocus() == hasWindowFocus) onFocus(hasWindowFocus) }
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack()
            return true
        }
    }
    private val content = ComposeView(context).apply {
        isFocusableInTouchMode = true
        setContent {
            TVMonitoringAgentTheme {
                ApplicationLockOverlay(
                    restriction, stage, busy, message,
                    onParentUnlock, onPin, onAllow, onBack, onHome,
                )
            }
        }
    }

    fun show() {
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        owner.registry.currentState = Lifecycle.State.RESUMED
        manager.addView(
            root,
            WindowManager.LayoutParams(
                -1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_SECURE,
                PixelFormat.TRANSLUCENT,
            ).apply { title = "TVMonitoring App Lock" },
        )
        attached = true
        if (Build.VERSION.SDK_INT >= 33) removeBackCallback = runCatching { registerSystemBack() }.getOrNull()
        content.requestFocus()
        if (root.hasWindowFocus()) onFocus(true)
    }

    fun dismiss() {
        val wasAttached = attached
        attached = false
        runCatching { removeBackCallback?.invoke() }
        removeBackCallback = null
        content.disposeComposition()
        try {
            if (wasAttached) manager.removeViewImmediate(root)
        } catch (_: IllegalArgumentException) {
            // The system may already have removed the accessibility window.
        } finally {
            owner.registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    @RequiresApi(33)
    private fun registerSystemBack(): (() -> Unit)? {
        val dispatcher = root.findOnBackInvokedDispatcher() ?: return null
        val callback = OnBackInvokedCallback { onBack() }
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        return { dispatcher.unregisterOnBackInvokedCallback(callback) }
    }

    private class OverlayOwner : SavedStateRegistryOwner {
        val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = controller.savedStateRegistry

        init {
            controller.performAttach()
            controller.performRestore(null)
            registry.currentState = Lifecycle.State.CREATED
        }
    }
}

internal enum class UnlockStage { Locked, Pin, Duration }
