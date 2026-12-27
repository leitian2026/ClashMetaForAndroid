package com.github.kr328.clash.custom

import android.content.Context

// CUSTOM (CUSTOM.md #156 step 33): the "in use" badge of the history list, moved out of EditorActivity unchanged.
internal fun Context.inUseBadge(painted: CharSequence, range: IntRange): CharSequence =
    android.text.SpannableStringBuilder(painted).apply {
        // CUSTOM.md #156 step 33: pill badge (fully rounded, bright green + dark green text in both day and night)
        val density = resources.displayMetrics.density
        val horizontalPadding = 8f * density
        val verticalPadding = 3f * density
        val badgeColor = android.graphics.Color.parseColor("#3DD64F") // same bright green day and night
        val textColor = android.graphics.Color.parseColor("#0B5A1A")
        val background = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = badgeColor }
        setSpan(
            object : android.text.style.ReplacementSpan() {
                private fun boldPaint(paint: android.graphics.Paint) = android.graphics.Paint(paint).apply {
                    typeface = android.graphics.Typeface.create(paint.typeface, android.graphics.Typeface.BOLD)
                    color = textColor
                }

                override fun getSize(
                    paint: android.graphics.Paint,
                    text: CharSequence,
                    start: Int,
                    end: Int,
                    fm: android.graphics.Paint.FontMetricsInt?,
                ): Int {
                    return (boldPaint(paint).measureText(text, start, end) + horizontalPadding * 2).toInt()
                }

                override fun draw(
                    canvas: android.graphics.Canvas,
                    text: CharSequence,
                    start: Int,
                    end: Int,
                    x: Float,
                    top: Int,
                    y: Int,
                    bottom: Int,
                    paint: android.graphics.Paint,
                ) {
                    val bold = boldPaint(paint)
                    val width = bold.measureText(text, start, end)
                    val metrics = bold.fontMetrics
                    val rect = android.graphics.RectF(
                        x,
                        y + metrics.ascent - verticalPadding,
                        x + width + horizontalPadding * 2,
                        y + metrics.descent + verticalPadding,
                    )
                    val radius = rect.height() / 2f
                    canvas.drawRoundRect(rect, radius, radius, background)
                    canvas.drawText(text.subSequence(start, end).toString(), x + horizontalPadding, y.toFloat(), bold)
                }
            },
            range.first,
            range.last + 1,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }
