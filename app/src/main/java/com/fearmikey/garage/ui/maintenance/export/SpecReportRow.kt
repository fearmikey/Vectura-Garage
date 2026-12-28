package com.fearmikey.garage.ui.maintenance.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.withTranslation
import com.fearmikey.garage.ui.vehicle.SpecSheetGroup

/**
 * One line of the report's Specifications section (issue #168): a group title, a subgroup name, or a spec with its value,
 * which wraps instead of being cut off. The page count and the drawing both use [height] and [neededHeight], so they
 * can't disagree.
 */
internal class SpecReportRow private constructor(
    private val label: StaticLayout,
    private val value: StaticLayout?,
    private val paddingTop: Float,
    /** The title to repeat when this line starts a new page in the middle of its group. */
    val repeatedTitle: SpecReportRow?,
    /** Height of the lines that must follow on the same page: a title is never left alone at the bottom. */
    private val keepWithNext: Float,
) {
    val height: Float = paddingTop + maxOf(label.height, value?.height ?: 0) + PADDING_BOTTOM

    val neededHeight: Float get() = height + keepWithNext

    /** Draws the line at the canvas origin. */
    fun draw(canvas: Canvas, width: Float, linePaint: Paint) {
        canvas.withTranslation(0f, paddingTop) { label.draw(this) }
        if (value != null) canvas.withTranslation(LABEL_WIDTH + COLUMN_GAP, paddingTop) { value.draw(this) }
        if (value != null) canvas.drawLine(0f, height - 1f, width, height - 1f, linePaint)
    }

    companion object {
        private const val LABEL_WIDTH = 190
        private const val COLUMN_GAP = 12f
        private const val PADDING_BOTTOM = 4f

        /** Far more than a real spec needs; keeps pasted text from outgrowing a page. */
        private const val MAX_LINES = 20

        /** Every line of [groups], in order. [labelPaint] sets the text size and color of the spec names. */
        fun of(groups: List<SpecSheetGroup>, labelPaint: TextPaint, printWidth: Float): List<SpecReportRow> {
            val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val valuePaint = TextPaint(labelPaint).apply { typeface = bold; color = Color.rgb(15, 23, 42) }
            val titlePaint = TextPaint(valuePaint).apply { textSize = labelPaint.textSize + 1f }
            val subgroupPaint = TextPaint(labelPaint).apply { typeface = bold }
            val valueWidth = (printWidth - LABEL_WIDTH - COLUMN_GAP).toInt()

            return groups.flatMap { group ->
                fun title(keepWithNext: Float) = SpecReportRow(layout(group.title, titlePaint, printWidth.toInt()), null, 6f, null, keepWithNext)
                val repeated = title(0f)
                val lines = group.blocks.flatMap { block ->
                    val rows = block.rows.map { (label, value) ->
                        SpecReportRow(layout(label, labelPaint, LABEL_WIDTH), layout(value, valuePaint, valueWidth), 2f, repeated, 0f)
                    }
                    val header = block.subgroup?.let {
                        SpecReportRow(layout(it, subgroupPaint, printWidth.toInt()), null, 4f, repeated, rows.first().height)
                    }
                    listOfNotNull(header) + rows
                }
                listOf(title(lines.first().neededHeight)) + lines
            }
        }

        private fun layout(text: String, paint: TextPaint, width: Int): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setLineSpacing(0f, 1.1f)
                .setIncludePad(false)
                .setMaxLines(MAX_LINES)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
    }
}
