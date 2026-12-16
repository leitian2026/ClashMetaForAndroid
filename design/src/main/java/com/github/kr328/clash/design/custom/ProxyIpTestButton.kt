package com.github.kr328.clash.design.custom

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.core.graphics.drawable.DrawableCompat
import com.github.kr328.clash.common.compat.getDrawableCompat
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.component.ProxyView
import com.github.kr328.clash.design.component.ProxyViewState

/**
 * CUSTOM.md #1: the small lightning button in the top right corner of a node card on the proxy page.
 * Tapping it tests only the addresses shown on that card. Drawing and touch handling live here; ProxyView
 * only forwards onDraw / onTouchEvent / attach / detach.
 *
 * Power: no timer. The spinner is a ValueAnimator that exists only while this card is being tested
 * and while the view is attached; it is cancelled as soon as the test ends or the view is detached.
 */
class ProxyIpTestButton(private val view: ProxyView) {
    var onClick: (() -> Unit)? = null

    var testing: Boolean = false
        set(value) {
            if (field == value) return

            field = value

            if (value) startSpin() else stopSpin()

            invalidateButton()
        }

    private val hit = RectF()
    private val arcRect = RectF()
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bolt by lazy { view.context.getDrawableCompat(R.drawable.ic_baseline_flash_on)?.mutate() }

    private var angle = 0f
    private var animator: ValueAnimator? = null
    private var pressed = false

    // Only nodes that have IPv4 rows get a button: groups have nothing to test, IPv6 rows are display-only.
    private fun shown(state: ProxyViewState): Boolean {
        return onClick != null && !state.proxy.isGroup && state.proxy.ipDelays.any { it.ip.indexOf(':') < 0 }
    }

    private fun iconSize(state: ProxyViewState): Float = state.config.textSize * 1.3f

    private fun layout(state: ProxyViewState) {
        val config = state.config
        val icon = iconSize(state)
        val side = config.textSize * 2.4f
        val right = view.width - config.layoutPadding - config.contentPadding + (side - icon) / 2f

        hit.set(right - side, config.layoutPadding, right, config.layoutPadding + side)
    }

    /** Width the card title must leave free so that it does not run under the button. */
    fun reserve(): Float {
        val state = view.state ?: return 0f

        return if (shown(state)) iconSize(state) else 0f
    }

    fun draw(canvas: Canvas) {
        val state = view.state ?: return

        if (!shown(state)) return

        layout(state)

        val icon = iconSize(state)
        val cx = hit.centerX()
        val cy = hit.centerY()

        if (testing) {
            val radius = icon * 0.42f

            arcPaint.color = state.controls
            arcPaint.alpha = 0xB4
            arcPaint.strokeWidth = icon * 0.14f
            arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

            canvas.drawArc(arcRect, angle, 270f, false, arcPaint)
        } else {
            val drawable = bolt ?: return

            drawable.setBounds(
                (cx - icon / 2f).toInt(),
                (cy - icon / 2f).toInt(),
                (cx + icon / 2f).toInt(),
                (cy + icon / 2f).toInt(),
            )

            DrawableCompat.setTint(drawable, state.controls)
            drawable.setAlpha(0xB4)
            drawable.draw(canvas)
        }
    }

    /** @return true when the event belongs to the button (the card itself must not react to it). */
    fun onTouch(event: MotionEvent): Boolean {
        val state = view.state ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!shown(state)) return false

                layout(state)

                pressed = hit.contains(event.x, event.y)

                return pressed
            }
            MotionEvent.ACTION_UP -> {
                if (!pressed) return false

                pressed = false

                layout(state)

                if (!testing && hit.contains(event.x, event.y)) onClick?.invoke()

                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val was = pressed

                pressed = false

                return was
            }
            else -> return pressed
        }
    }

    fun attach() {
        if (testing) startSpin()
    }

    fun detach() {
        stopSpin()
    }

    private fun startSpin() {
        if (animator != null || !view.isAttachedToWindow) return

        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 900L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE

            addUpdateListener { animation ->
                angle = animation.animatedValue as Float

                invalidateButton()
            }

            start()
        }
    }

    private fun stopSpin() {
        animator?.cancel()
        animator = null
    }

    private fun invalidateButton() {
        if (hit.isEmpty) {
            view.invalidate()
        } else {
            view.invalidate(
                hit.left.toInt(),
                hit.top.toInt(),
                hit.right.toInt() + 1,
                hit.bottom.toInt() + 1,
            )
        }
    }
}

/** CUSTOM.md #1: called from ProxyAdapter.onBindViewHolder for every bound card. */
fun ProxyView.bindIpTest(name: String, click: ((String) -> Unit)?, testing: Boolean) {
    ipTestButton.onClick = if (click == null) null else fun() { click(name) }
    ipTestButton.testing = testing
}
