package me.Integer.WorkTimer.ui

import android.animation.AnimatorSet
import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.google.android.material.button.MaterialButton

/**
 * Centralized, reduced-motion-aware UI animation helpers for tactile feedback, smooth transitions,
 * and visual polish across the app.
 */
object MotionEffects {

    private val STANDARD_INTERPOLATOR = FastOutSlowInInterpolator()
    private val SPRING_INTERPOLATOR = OvershootInterpolator(1.7f)

    fun enabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

    /**
     * Attaches a subtle press-down (0.96x) and springy release bounce without consuming clicks.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun attachSpringPress(view: View) {
        view.setOnTouchListener { target, event ->
            if (!enabled() || !target.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    target.animate().cancel()
                    target.animate()
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .setDuration(80L)
                        .setInterpolator(STANDARD_INTERPOLATOR)
                        .start()
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    target.animate().cancel()
                    target.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(SPRING_INTERPOLATOR)
                        .start()
                }
            }
            false
        }
    }

    /**
     * Staggered upward slide & fade reveal on initial screen launch.
     */
    fun animateEntrance(views: List<View>) {
        if (!enabled()) return
        val offsetPx = views.firstOrNull()?.resources?.displayMetrics?.density?.times(18f) ?: 36f
        views.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = offsetPx
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay((index * 42L).coerceAtMost(320L))
                .setDuration(320L)
                .setInterpolator(STANDARD_INTERPOLATOR)
                .start()
        }
    }

    /**
     * Subtle elastic pop acknowledging an action (e.g. toggling a punch, schedule day, or badge).
     */
    fun popFeedback(view: View, peakScale: Float = 1.05f) {
        if (!enabled()) return
        view.animate().cancel()
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.animate()
            .scaleX(peakScale)
            .scaleY(peakScale)
            .setDuration(110L)
            .setInterpolator(STANDARD_INTERPOLATOR)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .setInterpolator(SPRING_INTERPOLATOR)
                    .start()
            }
            .start()
    }

    /**
     * Pops a newly-revealed badge or check icon in from zero scale.
     */
    fun popIn(view: View) {
        if (!enabled()) {
            view.scaleX = 1f
            view.scaleY = 1f
            view.alpha = 1f
            return
        }
        view.animate().cancel()
        view.scaleX = 0.3f
        view.scaleY = 0.3f
        view.alpha = 0f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(260L)
            .setInterpolator(SPRING_INTERPOLATOR)
            .start()
    }

    /**
     * Directional horizontal slide + fade when switching months left/right.
     */
    fun slideFadeIn(view: View, fromRight: Boolean) {
        if (!enabled()) return
        val distance = view.resources.displayMetrics.density * 18f * if (fromRight) 1f else -1f
        view.animate().cancel()
        view.translationX = distance
        view.alpha = 0.35f
        view.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(220L)
            .setInterpolator(STANDARD_INTERPOLATOR)
            .start()
    }

    /**
     * Smoothly morphs a [MaterialButton]'s background tint from [fromColor] to [toColor].
     */
    fun animateButtonTint(button: MaterialButton, fromColor: Int, toColor: Int) {
        if (!enabled() || fromColor == toColor) {
            button.backgroundTintList = ColorStateList.valueOf(toColor)
            return
        }
        ValueAnimator.ofArgb(fromColor, toColor).apply {
            duration = 260L
            interpolator = STANDARD_INTERPOLATOR
            addUpdateListener { anim ->
                button.backgroundTintList = ColorStateList.valueOf(anim.animatedValue as Int)
            }
            start()
        }
    }

    /**
     * Starts a gentle breathing pulse on a live indicator dot. Returns the running [AnimatorSet]
     * so the caller can stop it cleanly on pause or clock-out.
     */
    fun startPulse(view: View): AnimatorSet? {
        if (!enabled()) return null
        val scaleX = ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, 1.38f).apply {
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }
        val scaleY = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, 1.38f).apply {
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }
        val alpha = ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0.45f).apply {
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }
        return AnimatorSet().apply {
            playTogether(scaleX, scaleY, alpha)
            duration = 1_100L
            interpolator = STANDARD_INTERPOLATOR
            start()
        }
    }

    fun stopPulse(animator: AnimatorSet?, view: View) {
        animator?.cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
    }

    /**
     * Enables smooth child add/remove/height transitions on a container.
     */
    fun enableSmoothLayoutTransitions(container: ViewGroup) {
        if (!enabled()) return
        container.layoutTransition = LayoutTransition().apply {
            enableTransitionType(LayoutTransition.CHANGING)
            setDuration(220L)
        }
    }
}
