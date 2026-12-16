package com.riseup.alarm.shield

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.riseup.alarm.ui.theme.RiseupPalette

const val GUARD_OVERLAY_MAX_MS = 400L

interface ShieldOverlayHost {
    fun attachOverlay(): Boolean
    fun detachOverlay(): Boolean
}

interface OverlayTimer {
    fun schedule(delayMs: Long, onTimeout: () -> Unit)
    fun cancel()
}

class HandlerOverlayTimer(
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : OverlayTimer {
    private var pendingRunnable: Runnable? = null

    override fun schedule(delayMs: Long, onTimeout: () -> Unit) {
        cancel()
        val runnable = Runnable {
            pendingRunnable = null
            onTimeout()
        }
        pendingRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    override fun cancel() {
        pendingRunnable?.let { handler.removeCallbacks(it) }
        pendingRunnable = null
    }
}

class AndroidShieldOverlayHost(
    private val context: Context,
    private val windowManager: WindowManager,
    private val overlayText: String,
) : ShieldOverlayHost {

    private var attachedView: View? = null

    override fun attachOverlay(): Boolean {
        if (attachedView != null) return true
        val view = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            val label = TextView(context).apply {
                text = overlayText
                setTextColor(RiseupPalette.DARK_TEXT_PRIMARY_HEX.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                val pad = (24 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
            }
            addView(
                label,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ),
            )
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.OPAQUE,
        )
        return runCatching {
            windowManager.addView(view, params)
            attachedView = view
            true
        }.getOrDefault(false)
    }

    override fun detachOverlay(): Boolean {
        val current = attachedView ?: return false
        attachedView = null
        return runCatching {
            windowManager.removeViewImmediate(current)
            true
        }.getOrElse {
            runCatching {
                windowManager.removeView(current)
                true
            }.getOrDefault(false)
        }
    }
}

/**
 * Ensures at most one temporary black accessibility guard overlay is active at a time
 * and guarantees clean teardown on timeout, front restoration, unbind, or destroy.
 */
class ShieldGuardOverlayController(
    private val host: ShieldOverlayHost,
    private val timer: OverlayTimer,
    private val maxDurationMs: Long = GUARD_OVERLAY_MAX_MS,
) {
    private val lock = Any()

    var isShowing: Boolean = false
        private set

    var addedCount: Int = 0
        private set

    var removedCount: Int = 0
        private set

    val activeWindowCount: Int
        get() = addedCount - removedCount

    fun onBlock() {
        synchronized(lock) {
            if (!isShowing) {
                if (host.attachOverlay()) {
                    isShowing = true
                    addedCount += 1
                } else {
                    return
                }
            }
            timer.schedule(maxDurationMs) {
                dismiss()
            }
        }
    }

    fun onMainActivityInFront() {
        dismiss()
    }

    fun releaseAll() {
        dismiss()
    }

    fun dismiss() {
        synchronized(lock) {
            timer.cancel()
            if (isShowing) {
                isShowing = false
                host.detachOverlay()
                removedCount += 1
            }
        }
    }
}
