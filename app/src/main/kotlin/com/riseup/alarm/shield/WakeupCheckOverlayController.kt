package com.riseup.alarm.shield

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.riseup.alarm.R
import com.riseup.alarm.engine.ActiveWakeupCheck
import com.riseup.alarm.engine.WAKEUP_CHECK_TIMEOUT_MS
import com.riseup.alarm.ui.theme.RiseupPalette

class WakeupCheckOverlayController(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootView: FrameLayout? = null
    private var promptView: TextView? = null
    private var progressBarFill: View? = null
    private var progressTrackWidthPx: Int = 0
    private var buttonsContainer: FrameLayout? = null
    private var currentStartedAtMs: Long = 0L
    private var tickRunnable: Runnable? = null

    fun showOrUpdate(
        check: ActiveWakeupCheck,
        onTapNumber: (Int) -> Unit,
    ): Boolean {
        val showAction = {
            runCatching {
                ensureRootAttached()
                currentStartedAtMs = check.startedAtMillis
                promptView?.text = context.getString(R.string.wakeup_check_prompt, check.challenge.targetNumber)
                rebuildButtons(check, onTapNumber)
                startProgressTicker()
            }.isSuccess
        }
        return if (Looper.myLooper() == Looper.getMainLooper()) {
            showAction()
        } else {
            mainHandler.post { showAction() }
            true
        }
    }

    fun dismiss() {
        val removeAction = {
            tickRunnable?.let { mainHandler.removeCallbacks(it) }
            tickRunnable = null
            val view = rootView
            rootView = null
            promptView = null
            progressBarFill = null
            buttonsContainer = null
            if (view != null) {
                runCatching { windowManager.removeViewImmediate(view) }.onFailure {
                    runCatching { windowManager.removeView(view) }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeAction()
        } else {
            mainHandler.post { removeAction() }
        }
    }

    private fun ensureRootAttached() {
        if (rootView != null) return
        val density = context.resources.displayMetrics.density
        val padPx = (16 * density).toInt()
        val barHeightPx = (8 * density).toInt()
        val screenWidthPx = context.resources.displayMetrics.widthPixels
        progressTrackWidthPx = (screenWidthPx - padPx * 2).coerceAtLeast(1)

        val root = FrameLayout(context).apply {
            setBackgroundColor(RiseupPalette.DARK_BACKGROUND_HEX.toInt())
        }

        val prompt = TextView(context).apply {
            setTextColor(RiseupPalette.DARK_TEXT_PRIMARY_HEX.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            setPadding(padPx, (32 * density).toInt(), padPx, (12 * density).toInt())
        }
        root.addView(
            prompt,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )

        val track = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(RiseupPalette.DARK_SURFACE_HIGH_HEX.toInt())
                cornerRadius = barHeightPx / 2f
            }
        }
        val fill = View(context).apply {
            background = GradientDrawable().apply {
                setColor(RiseupPalette.ACCENT_HEX.toInt())
                cornerRadius = barHeightPx / 2f
            }
        }
        track.addView(
            fill,
            FrameLayout.LayoutParams(progressTrackWidthPx, barHeightPx, Gravity.START),
        )
        root.addView(
            track,
            FrameLayout.LayoutParams(progressTrackWidthPx, barHeightPx, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = (96 * density).toInt()
            },
        )

        val btnLayer = FrameLayout(context)
        root.addView(
            btnLayer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.OPAQUE,
        )
        windowManager.addView(root, params)
        rootView = root
        promptView = prompt
        progressBarFill = fill
        buttonsContainer = btnLayer
    }

    private fun rebuildButtons(
        check: ActiveWakeupCheck,
        onTapNumber: (Int) -> Unit,
    ) {
        val container = buttonsContainer ?: return
        container.removeAllViews()
        val density = context.resources.displayMetrics.density
        for (placement in check.challenge.buttons) {
            val wPx = (placement.widthDp * density).toInt()
            val hPx = (placement.heightDp * density).toInt()
            val xPx = (placement.xDp * density).toInt()
            val yPx = (placement.yDp * density).toInt()

            val btn = TextView(context).apply {
                text = placement.number.toString()
                setTextColor(RiseupPalette.DARK_TEXT_PRIMARY_HEX.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    setColor(RiseupPalette.DARK_SURFACE_HIGH_HEX.toInt())
                    cornerRadius = 12f * density
                    setStroke((1 * density).toInt(), RiseupPalette.DARK_OUTLINE_HEX.toInt())
                }
                setOnClickListener { onTapNumber(placement.number) }
            }
            val lp = FrameLayout.LayoutParams(wPx, hPx, Gravity.TOP or Gravity.START).apply {
                leftMargin = xPx
                topMargin = yPx
            }
            container.addView(btn, lp)
        }
    }

    private fun startProgressTicker() {
        tickRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                val fill = progressBarFill ?: return
                val elapsed = (System.currentTimeMillis() - currentStartedAtMs).coerceAtLeast(0L)
                val remainingFraction = (1f - (elapsed.toFloat() / WAKEUP_CHECK_TIMEOUT_MS.toFloat()))
                    .coerceIn(0f, 1f)
                val lp = fill.layoutParams
                lp.width = (progressTrackWidthPx * remainingFraction).toInt().coerceAtLeast(0)
                fill.layoutParams = lp
                if (remainingFraction > 0f && rootView != null) {
                    mainHandler.postDelayed(this, 100L)
                }
            }
        }
        tickRunnable = r
        mainHandler.post(r)
    }
}
