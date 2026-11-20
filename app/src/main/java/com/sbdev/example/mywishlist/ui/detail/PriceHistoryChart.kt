package com.sbdev.example.mywishlist.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sbdev.example.mywishlist.domain.model.PricePoint

/**
 * Step-free line chart of price over time (x is evenly spaced by entry, since price changes
 * are sparse and irregular). Optional dashed line marks the target price.
 */
@Composable
fun PriceHistoryChart(
    history: List<PricePoint>,
    targetPrice: Double?,
    description: String,
    modifier: Modifier = Modifier,
) {
    val line = MaterialTheme.colorScheme.primary
    val target = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
            .semantics { contentDescription = description },
    ) {
        if (history.isEmpty()) return@Canvas
        val prices = history.map { it.price }
        val minP = minOf(prices.min(), targetPrice ?: prices.min())
        val maxP = maxOf(prices.max(), targetPrice ?: prices.max())
        val range = (maxP - minP).takeIf { it > 0 } ?: (maxP.takeIf { it > 0 } ?: 1.0)
        val pad = 8.dp.toPx()
        val h = size.height - pad * 2
        val w = size.width - pad * 2

        fun y(price: Double): Float =
            if (maxP == minP) size.height / 2 else (pad + h * (1 - (price - minP) / range)).toFloat()

        fun x(index: Int): Float =
            if (history.size == 1) size.width / 2 else pad + w * index / (history.size - 1)

        // Baseline grid.
        listOf(minP, maxP).distinct().forEach { p ->
            drawLine(grid, Offset(0f, y(p)), Offset(size.width, y(p)), strokeWidth = 1.dp.toPx())
        }

        targetPrice?.let {
            drawLine(
                color = target,
                start = Offset(0f, y(it)),
                end = Offset(size.width, y(it)),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
            )
        }

        if (history.size > 1) {
            val path = Path().apply {
                moveTo(x(0), y(prices[0]))
                prices.drop(1).forEachIndexed { i, p -> lineTo(x(i + 1), y(p)) }
            }
            val fill = Path().apply {
                addPath(path)
                lineTo(x(prices.lastIndex), size.height)
                lineTo(x(0), size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.18f), line.copy(alpha = 0f))))
            drawPath(path, line, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        prices.forEachIndexed { i, p ->
            drawCircle(line, radius = 3.5.dp.toPx(), center = Offset(x(i), y(p)))
        }
    }
}
