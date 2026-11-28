package com.example.glumon.presentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.glumon.model.GlucoseRangeStatus
import com.example.glumon.model.GlucoseReading
import com.example.glumon.model.GraphLayoutGeometry

/**
 * Generates a placeholder 320x200 px glucose trend graph bitmap representing the last 12 hours
 * of readings. In production, the companion phone app supplies this 320x200 image directly.
 */
object SampleGraphGenerator {
    fun createSampleGraphBitmap(readingsNewestFirst: List<GlucoseReading>): ImageBitmap {
        val width = GraphLayoutGeometry.GRAPH_WIDTH_PX
        val height = GraphLayoutGeometry.GRAPH_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Chart background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111824")
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val padLeft = 34f
        val padRight = 10f
        val padTop = 12f
        val padBottom = 22f
        val plotLeft = padLeft
        val plotRight = width - padRight
        val plotTop = padTop
        val plotBottom = height - padBottom
        val plotWidth = plotRight - plotLeft
        val plotHeight = plotBottom - plotTop

        val minMgDl = 40f
        val maxMgDl = 240f
        fun yForMgDl(mgDl: Float): Float {
            val clamped = mgDl.coerceIn(minMgDl, maxMgDl)
            val fraction = (clamped - minMgDl) / (maxMgDl - minMgDl)
            return plotBottom - fraction * plotHeight
        }

        // Target range band (70 - 180 mg/dL)
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1834D399")
            style = Paint.Style.FILL
        }
        canvas.drawRect(
            RectF(plotLeft, yForMgDl(180f), plotRight, yForMgDl(70f)),
            bandPaint,
        )

        // Horizontal grid & threshold lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            strokeWidth = 1f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 11f
            textAlign = Paint.Align.RIGHT
        }

        listOf(70, 180, 240).forEach { level ->
            val y = yForMgDl(level.toFloat())
            canvas.drawLine(plotLeft, y, plotRight, y, gridPaint)
            canvas.drawText(level.toString(), plotLeft - 5f, y + 4f, labelPaint)
        }

        // X-axis 12-hour labels
        val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 11f
            textAlign = Paint.Align.CENTER
        }
        val xTicks = listOf(0f to "-12h", 0.333f to "-8h", 0.667f to "-4h", 1f to "Now")
        xTicks.forEach { (fraction, label) ->
            val x = plotLeft + fraction * plotWidth
            xLabelPaint.textAlign = when (fraction) {
                0f -> Paint.Align.LEFT
                1f -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(label, x, height - 6f, xLabelPaint)
        }

        // Plot readings chronologically (left = oldest, right = newest)
        val chronological = readingsNewestFirst.reversed()
        if (chronological.size >= 2) {
            val linePath = Path()
            val points = chronological.mapIndexed { index, reading ->
                val x = plotLeft + (index.toFloat() / (chronological.size - 1)) * plotWidth
                val y = yForMgDl(reading.valueMgDl.toFloat())
                Triple(x, y, reading)
            }

            linePath.moveTo(points.first().first, points.first().second)
            for (i in 1 until points.size) {
                linePath.lineTo(points[i].first, points[i].second)
            }

            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#38BDF8")
                strokeWidth = 2.5f
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawPath(linePath, linePaint)

            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            points.forEachIndexed { idx, (x, y, reading) ->
                dotPaint.color = when (reading.rangeStatus) {
                    GlucoseRangeStatus.LOW -> Color.parseColor("#F87171")
                    GlucoseRangeStatus.HIGH -> Color.parseColor("#FBBF24")
                    GlucoseRangeStatus.IN_RANGE -> Color.parseColor("#34D399")
                }
                val dotRadius = if (idx == points.lastIndex) 4.2f else 2.5f
                canvas.drawCircle(x, y, dotRadius, dotPaint)
            }
        }

        // Crisp 1px border so the full 320x200 image frame is clearly visible
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        canvas.drawRect(0.75f, 0.75f, width - 0.75f, height - 0.75f, borderPaint)

        return bitmap.asImageBitmap()
    }
}
