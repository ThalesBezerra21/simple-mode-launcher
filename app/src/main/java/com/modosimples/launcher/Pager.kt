package com.modosimples.launcher

import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import com.modosimples.launcher.Ui.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Páginas lado a lado, trocadas com um deslize horizontal (como na tela inicial do Android).
 * Cada filho ocupa uma página inteira.
 */
class Pager(ctx: Context) : ViewGroup(ctx) {

    var currentPage = 0
        private set

    /** Chamado quando a página atual muda. */
    var onPageChanged: ((Int) -> Unit)? = null

    /** Chamado quando o tamanho muda (as páginas precisam ser remontadas). */
    var onResize: (() -> Unit)? = null

    val pageCount get() = childCount

    private val scroller = OverScroller(ctx, DecelerateInterpolator(2f))
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val flingVelocity = ctx.dp(350) // px/s para trocar de página com um "peteleco"
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val cw = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val ch = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cw, ch)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scrollTo(currentPage * w, 0)
        if (w != oldw || h != oldh) onResize?.invoke()
    }

    /** Vai para a página indicada (com ou sem animação). */
    fun setPage(page: Int, animate: Boolean = true) {
        val target = page.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (!scroller.isFinished) scroller.abortAnimation()
        val dest = target * width
        if (animate && width > 0) {
            val dx = dest - scrollX
            val duration = (220 + 180 * abs(dx).toFloat() / width).toInt().coerceAtMost(450)
            scroller.startScroll(scrollX, 0, dx, 0, duration)
            postInvalidateOnAnimation()
        } else {
            scrollTo(dest, 0)
        }
        if (target != currentPage) {
            currentPage = target
            onPageChanged?.invoke(target)
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    private fun track(ev: MotionEvent) {
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.addMovement(ev)
    }

    private fun startDragIfNeeded(ev: MotionEvent): Boolean {
        if (dragging || pageCount < 2) return dragging
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (abs(dx) > slop && abs(dx) > abs(dy)) {
            dragging = true
            lastX = ev.x
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return dragging
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
                // Tocar durante a animação "segura" a página.
                dragging = !scroller.isFinished
                if (dragging) scroller.abortAnimation()
            }
            MotionEvent.ACTION_MOVE -> startDragIfNeeded(ev)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) settle(ev.actionMasked == MotionEvent.ACTION_CANCEL)
                dragging = false
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
            }
            MotionEvent.ACTION_MOVE -> if (startDragIfNeeded(ev)) {
                val dx = lastX - ev.x
                lastX = ev.x
                val max = (pageCount - 1) * width
                val next = scrollX + dx
                // Resistência nas pontas (primeira e última página).
                val step = if (next < 0 || next > max) dx / 3f else dx
                scrollBy(step.roundToInt(), 0)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) settle(false) else performClick()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) settle(true)
                dragging = false
            }
        }
        return true
    }

    override fun performClick() = super.performClick()

    /** Ao soltar o dedo: vai para a página seguinte/anterior ou volta para a atual. */
    private fun settle(cancelled: Boolean) {
        val t = tracker
        var target = if (width > 0) (scrollX.toFloat() / width).roundToInt() else currentPage
        if (!cancelled && t != null) {
            t.computeCurrentVelocity(1000)
            val vx = t.xVelocity
            if (vx < -flingVelocity) target = currentPage + 1
            else if (vx > flingVelocity) target = currentPage - 1
        }
        if (cancelled) target = currentPage
        tracker?.recycle(); tracker = null
        setPage(target)
    }

    // Leitor de tela: rolar para frente/trás troca de página.
    override fun getAccessibilityClassName(): CharSequence = "android.widget.HorizontalScrollView"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = pageCount > 1
        if (currentPage > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (currentPage < pageCount - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> if (currentPage < pageCount - 1) {
                setPage(currentPage + 1); announceForAccessibility(context.getString(R.string.page_of, currentPage + 1, pageCount)); return true
            }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> if (currentPage > 0) {
                setPage(currentPage - 1); announceForAccessibility(context.getString(R.string.page_of, currentPage + 1, pageCount)); return true
            }
        }
        return super.performAccessibilityAction(action, arguments)
    }
}
