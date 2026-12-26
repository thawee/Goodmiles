package apincer.android.dashboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * Tells a drag from a tap. A tap goes to the content; once the finger has moved past the slop the frame takes the touch
 * over, so the content sees a cancel and never a click. Distances are screen pixels from where the finger went down,
 * which stay true while the window moves under it.
 */
abstract class DragFrame(context: Context) : FrameLayout(context) {
    /** Wider than Android's own slop, since a finger in a moving van is less steady. */
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    abstract fun onDrag(byX: Float, byY: Float, dropped: Boolean)

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        track(e)
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        track(e)
        val ended = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (dragging) onDrag(e.rawX - downX, e.rawY - downY, dropped = ended)
        if (ended) dragging = false
        return true
    }

    private fun track(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> if (hypot(e.rawX - downX, e.rawY - downY) > slop) dragging = true
        }
    }
}
