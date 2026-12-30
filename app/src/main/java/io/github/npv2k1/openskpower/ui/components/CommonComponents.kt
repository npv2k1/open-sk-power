package io.github.npv2k1.openskpower.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun NoticeBanner(
    title: String,
    message: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.9f)
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = contentColor, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Validated numeric setpoint control with:
 * - Numeric input box validating full device range [minValue, maxValue]
 * - Quick step buttons
 * - Slider that ONLY sends a write command on onValueChangeFinished (never continuously while dragging!)
 */
@Composable
fun SetpointControlCard(
    title: String,
    unit: String,
    currentValue: Double?,
    minValue: Double,
    maxValue: Double,
    decimals: Int,
    stepSmall: Double,
    stepLarge: Double,
    accentColor: Color,
    enabled: Boolean,
    onApply: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val fmt = remember(decimals) { "%.${decimals}f" }
    var textValue by remember { mutableStateOf("") }
    var isEditing by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(minValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentValue) {
        if (currentValue != null && !isEditing && !isDragging) {
            textValue = String.format(Locale.US, fmt, currentValue)
            sliderValue = currentValue.toFloat().coerceIn(minValue.toFloat(), maxValue.toFloat())
            errorText = null
        }
    }

    fun tryParse(): Double? {
        val normalized = textValue.trim().replace(',', '.')
        val v = normalized.toDoubleOrNull()
        if (v == null || !v.isFinite()) {
            errorText = "Số không hợp lệ"
            return null
        }
        if (v < minValue || v > maxValue) {
            errorText = String.format(
                Locale.US,
                "Giới hạn: %s – %s %s",
                String.format(Locale.US, fmt, minValue),
                String.format(Locale.US, fmt, maxValue),
                unit
            )
            return null
        }
        errorText = null
        return v
    }

    fun applyClamped(next: Double) {
        val clamped = next.coerceIn(minValue, maxValue)
        textValue = String.format(Locale.US, fmt, clamped)
        sliderValue = clamped.toFloat()
        errorText = null
        isEditing = false
        onApply(clamped)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (currentValue != null) {
                        "Mạch: ${String.format(Locale.US, fmt, currentValue)} $unit"
                    } else {
                        "Mạch: —"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    color = accentColor
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = textValue,
                    onValueChange = {
                        isEditing = true
                        textValue = it
                        errorText = null
                    },
                    label = { Text("Giá trị ($unit)") },
                    isError = errorText != null,
                    supportingText = {
                        if (errorText != null) {
                            Text(errorText!!)
                        } else {
                            Text(
                                String.format(
                                    Locale.US,
                                    "Dải thiết bị: %s – %s %s",
                                    String.format(Locale.US, fmt, minValue),
                                    String.format(Locale.US, fmt, maxValue),
                                    unit
                                )
                            )
                        }
                    },
                    singleLine = true,
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val parsed = tryParse() ?: return@Button
                        isEditing = false
                        onApply(parsed)
                    },
                    enabled = enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                ) {
                    Text("Đặt")
                }
            }

            Slider(
                value = sliderValue,
                onValueChange = {
                    isDragging = true
                    sliderValue = it
                    textValue = String.format(Locale.US, fmt, it.toDouble())
                },
                onValueChangeFinished = {
                    isDragging = false
                    if (enabled) {
                        onApply(sliderValue.toDouble())
                    }
                },
                valueRange = minValue.toFloat()..maxValue.toFloat(),
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val base = currentValue ?: sliderValue.toDouble()
                OutlinedButton(
                    onClick = { applyClamped(base - stepLarge) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("-${formatStep(stepLarge)}")
                }
                FilledTonalButton(
                    onClick = { applyClamped(base - stepSmall) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("-${formatStep(stepSmall)}")
                }
                FilledTonalButton(
                    onClick = { applyClamped(base + stepSmall) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+${formatStep(stepSmall)}")
                }
                OutlinedButton(
                    onClick = { applyClamped(base + stepLarge) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+${formatStep(stepLarge)}")
                }
            }
        }
    }
}

private fun formatStep(step: Double): String =
    if (step % 1.0 == 0.0) step.toInt().toString() else step.toString()

@Composable
fun ConfirmPowerActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message) },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
