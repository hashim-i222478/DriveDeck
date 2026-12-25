package com.drivedeck.ui.anim

import android.animation.TimeInterpolator
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.animation.LinearInterpolator
import com.drivedeck.R

/**
 * Lightweight 60 FPS UI animation engine backed directly by [Choreographer] and
 * [SystemClock.elapsedRealtime].
 *
 * Unlike Android's [android.animation.ValueAnimator] and [android.view.ViewPropertyAnimator],
 * this engine is completely unaffected when an aftermarket car head unit ships with
 * `Settings.Global.ANIMATOR_DURATION_SCALE = 0x` (system animations disabled).
 */
object UiAnimator {

    interface Cancelable {
        fun cancel()
    }

    private val defaultInterpolator: TimeInterpolator = LinearInterpolator()

    /** Cancels any active [animateView] animation currently running on [view]. */
    fun cancel(view: View?) {
        val existing = view?.getTag(R.id.tag_ui_animator) as? Cancelable
        existing?.cancel()
    }

    /** Starts a fluent property animation on [view] (drop-in replacement for `view.animate()`). */
    fun animateView(view: View): ViewAnimationBuilder = ViewAnimationBuilder(view)

    /**
     * Smoothly animates a scalar float from [from] to [to] over [durationMs] at display refresh rate,
     * auto-cancelling if [view] detaches from its window.
     */
    fun animateFloat(
        view: View,
        from: Float,
        to: Float,
        durationMs: Long,
        interpolator: TimeInterpolator = defaultInterpolator,
        startDelayMs: Long = 0L,
        onUpdate: (Float) -> Unit,
        onEnd: (() -> Unit)? = null
    ): Cancelable {
        val runner = FrameRunner(
            view = view,
            bindToViewTag = false,
            durationMs = durationMs.coerceAtLeast(1L),
            startDelayMs = startDelayMs.coerceAtLeast(0L),
            interpolator = interpolator,
            onProgress = { eased -> onUpdate(from + (to - from) * eased) },
            onEnd = onEnd
        )
        runner.start()
        return runner
    }

    class ViewAnimationBuilder internal constructor(private val view: View) {
        private var targetAlpha: Float? = null
        private var targetTx: Float? = null
        private var targetTy: Float? = null
        private var targetSx: Float? = null
        private var targetSy: Float? = null
        private var durationMs: Long = 220L
        private var startDelayMs: Long = 0L
        private var interpolator: TimeInterpolator = defaultInterpolator
        private var endAction: (() -> Unit)? = null

        fun alpha(value: Float): ViewAnimationBuilder = apply { targetAlpha = value }
        fun translationX(value: Float): ViewAnimationBuilder = apply { targetTx = value }
        fun translationY(value: Float): ViewAnimationBuilder = apply { targetTy = value }
        fun scaleX(value: Float): ViewAnimationBuilder = apply { targetSx = value }
        fun scaleY(value: Float): ViewAnimationBuilder = apply { targetSy = value }
        fun setDuration(ms: Long): ViewAnimationBuilder = apply { durationMs = ms }
        fun setStartDelay(ms: Long): ViewAnimationBuilder = apply { startDelayMs = ms }
        fun setInterpolator(interp: TimeInterpolator): ViewAnimationBuilder = apply { interpolator = interp }
        fun withEndAction(action: () -> Unit): ViewAnimationBuilder = apply { endAction = action }

        fun start(): Cancelable {
            cancel(view)

            val hasAlpha = targetAlpha != null
            val hasTx = targetTx != null
            val hasTy = targetTy != null
            val hasSx = targetSx != null
            val hasSy = targetSy != null

            val startAlpha = if (hasAlpha) view.alpha else 0f
            val endAlpha = targetAlpha ?: 0f
            val startTx = if (hasTx) view.translationX else 0f
            val endTx = targetTx ?: 0f
            val startTy = if (hasTy) view.translationY else 0f
            val endTy = targetTy ?: 0f
            val startSx = if (hasSx) view.scaleX else 1f
            val endSx = targetSx ?: 1f
            val startSy = if (hasSy) view.scaleY else 1f
            val endSy = targetSy ?: 1f

            val runner = FrameRunner(
                view = view,
                bindToViewTag = true,
                durationMs = durationMs.coerceAtLeast(1L),
                startDelayMs = startDelayMs.coerceAtLeast(0L),
                interpolator = interpolator,
                onProgress = { eased ->
                    if (hasAlpha) view.alpha = startAlpha + (endAlpha - startAlpha) * eased
                    if (hasTx) view.translationX = startTx + (endTx - startTx) * eased
                    if (hasTy) view.translationY = startTy + (endTy - startTy) * eased
                    if (hasSx) view.scaleX = startSx + (endSx - startSx) * eased
                    if (hasSy) view.scaleY = startSy + (endSy - startSy) * eased
                },
                onEnd = endAction
            )
            runner.start()
            return runner
        }
    }

    private class FrameRunner(
        private val view: View,
        private val bindToViewTag: Boolean,
        private val durationMs: Long,
        private val startDelayMs: Long,
        private val interpolator: TimeInterpolator,
        private val onProgress: (Float) -> Unit,
        private val onEnd: (() -> Unit)?
    ) : Cancelable, Choreographer.FrameCallback, View.OnAttachStateChangeListener {

        private val choreographer = Choreographer.getInstance()
        private var startTimeMs: Long = 0L
        private var cancelled: Boolean = false
        private var finished: Boolean = false

        fun start() {
            startTimeMs = SystemClock.elapsedRealtime() + startDelayMs
            if (bindToViewTag) {
                view.setTag(R.id.tag_ui_animator, this)
            }
            view.addOnAttachStateChangeListener(this)
            choreographer.postFrameCallback(this)
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (cancelled || finished) return
            val nowMs = SystemClock.elapsedRealtime()
            val elapsed = nowMs - startTimeMs
            if (elapsed < 0L) {
                choreographer.postFrameCallback(this)
                return
            }

            val rawFraction = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val eased = interpolator.getInterpolation(rawFraction)
            onProgress(eased)

            if (rawFraction >= 1f) {
                finished = true
                cleanup()
                onEnd?.invoke()
            } else {
                choreographer.postFrameCallback(this)
            }
        }

        override fun cancel() {
            if (cancelled || finished) return
            cancelled = true
            choreographer.removeFrameCallback(this)
            cleanup()
        }

        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) {
            cancel()
        }

        private fun cleanup() {
            view.removeOnAttachStateChangeListener(this)
            if (bindToViewTag && view.getTag(R.id.tag_ui_animator) === this) {
                view.setTag(R.id.tag_ui_animator, null)
            }
        }
    }
}
