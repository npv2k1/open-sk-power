package io.github.npv2k1.openskpower.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.npv2k1.openskpower.data.ChartPoint
import io.github.npv2k1.openskpower.ui.theme.LocalSkColors
import java.util.Locale

@Composable
fun LiveTelemetryChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier
) {
    val skColors = LocalSkColors.current
    var showV by remember { mutableStateOf(true) }
    var showI by remember { mutableStateOf(true) }
    var showP by remember { mutableStateOf(true) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Biểu đồ theo thời gian",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${points.size} điểm",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = showV,
                    onClick = { showV = !showV },
                    label = { Text("Áp (V)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = skColors.voltage.copy(alpha = 0.2f),
                        selectedLabelColor = skColors.voltage
                    )
                )
                FilterChip(
                    selected = showI,
                    onClick = { showI = !showI },
                    label = { Text("Dòng (A)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = skColors.current.copy(alpha = 0.2f),
                        selectedLabelColor = skColors.current
                    )
                )
                FilterChip(
                    selected = showP,
                    onClick = { showP = !showP },
                    label = { Text("CS (W)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = skColors.power.copy(alpha = 0.2f),
                        selectedLabelColor = skColors.power
                    )
                )
            }
            Spacer(Modifier.height(10.dp))

            val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            if (points.size < 2) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Chưa đủ dữ liệu để vẽ biểu đồ (cần ít nhất 2 lần đọc).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val maxV = (points.maxOf { it.voltageV } * 1.15).coerceAtLeast(1.0)
                val maxI = (points.maxOf { it.currentA } * 1.15).coerceAtLeast(0.5)
                val maxP = (points.maxOf { it.powerW } * 1.15).coerceAtLeast(1.0)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    for (step in 0..4) {
                        val y = h * step / 4f
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                    }

                    fun drawSeries(values: List<Double>, maxVal: Double, color: Color) {
                        val path = Path()
                        values.forEachIndexed { idx, v ->
                            val x = if (values.size == 1) w else (idx.toFloat() / (values.size - 1)) * w
                            val norm = (v / maxVal).coerceIn(0.0, 1.0).toFloat()
                            val y = h - norm * (h - 8f) - 4f
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = color,
                            style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    if (showV) drawSeries(points.map { it.voltageV }, maxV, skColors.voltage)
                    if (showI) drawSeries(points.map { it.currentA }, maxI, skColors.current)
                    if (showP) drawSeries(points.map { it.powerW }, maxP, skColors.power)
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format(Locale.US, "Đỉnh V: %.2fV", points.maxOf { it.voltageV }),
                        style = MaterialTheme.typography.labelSmall,
                        color = skColors.voltage
                    )
                    Text(
                        text = String.format(Locale.US, "Đỉnh I: %.3fA", points.maxOf { it.currentA }),
                        style = MaterialTheme.typography.labelSmall,
                        color = skColors.current
                    )
                    Text(
                        text = String.format(Locale.US, "Đỉnh P: %.2fW", points.maxOf { it.powerW }),
                        style = MaterialTheme.typography.labelSmall,
                        color = skColors.power
                    )
                }
            }
        }
    }
}
