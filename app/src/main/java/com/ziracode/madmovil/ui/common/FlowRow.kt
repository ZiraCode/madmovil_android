package com.ziracode.madmovil.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import com.ziracode.madmovil.R
import kotlin.math.max

/**
 * Children side by side, wrapping to a new line when the next one does not
 * fit (stop header: accessibility grade and single ticket share a line with
 * standard text and stack with large text). Child margins are ignored: the
 * gaps are [itemSpacing] and [lineSpacing], which may be negative so 48 dp
 * touch targets keep the rhythm of text lines.
 */
class FlowRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    var itemSpacing: Int = 0
        set(value) {
            field = value
            requestLayout()
        }

    var lineSpacing: Int = 0
        set(value) {
            field = value
            requestLayout()
        }

    init {
        context.obtainStyledAttributes(attrs, R.styleable.FlowRow).apply {
            itemSpacing = getDimensionPixelSize(R.styleable.FlowRow_itemSpacing, 0)
            lineSpacing = getDimensionPixelSize(R.styleable.FlowRow_lineSpacing, 0)
            recycle()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val available = if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val childWidthSpec = MeasureSpec.makeMeasureSpec(max(available, 0), if (mode == MeasureSpec.UNSPECIFIED) MeasureSpec.UNSPECIFIED else MeasureSpec.AT_MOST)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

        var lineWidth = 0
        var lineHeight = 0
        var widest = 0
        var height = 0
        var lines = 0
        for (child in visibleChildren()) {
            child.measure(childWidthSpec, childHeightSpec)
            val w = child.measuredWidth
            if (lineWidth > 0 && lineWidth + itemSpacing + w > available) {
                height += lineHeight
                widest = max(widest, lineWidth)
                lineWidth = 0
                lineHeight = 0
            }
            if (lineWidth == 0) {
                if (lines > 0) height += lineSpacing
                lines++
                lineWidth = w
            } else {
                lineWidth += itemSpacing + w
            }
            lineHeight = max(lineHeight, child.measuredHeight)
        }
        height += lineHeight
        widest = max(widest, lineWidth)
        setMeasuredDimension(
            resolveSize(widest + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(max(height, 0) + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val width = r - l
        val available = width - paddingLeft - paddingRight
        var x = 0
        var y = paddingTop
        var lineHeight = 0
        for (child in visibleChildren()) {
            val w = child.measuredWidth
            val h = child.measuredHeight
            if (x > 0 && x + itemSpacing + w > available) {
                y += lineHeight + lineSpacing
                x = 0
                lineHeight = 0
            }
            if (x > 0) x += itemSpacing
            val left = if (rtl) width - paddingRight - x - w else paddingLeft + x
            child.layout(left, y, left + w, y + h)
            x += w
            lineHeight = max(lineHeight, h)
        }
    }

    private fun visibleChildren(): Sequence<View> =
        (0 until childCount).asSequence().map(::getChildAt).filter { it.visibility != GONE }
}
