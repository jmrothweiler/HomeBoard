package org.rothweiler.homeboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun toHex(c: Int) = String.format("#%06x", c and 0xFFFFFF)

private fun hsvOf(hex: String): FloatArray {
    val out = FloatArray(3)
    runCatching { android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(hex.take(7)), out) }
        .onFailure { out[0] = 200f; out[1] = 0.7f; out[2] = 0.85f }
    return out
}

private fun hsvHex(h: Float, s: Float, v: Float) = toHex(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))

private val RAINBOW = listOf(Color(0xFFFF4D4D), Color(0xFFFFC24B), Color(0xFF6CE06C), Color(0xFF4FD1E5), Color(0xFF5A7BFF), Color(0xFFD45AFF), Color(0xFFFF4D4D))

/**
 * The "custom color" swatch that goes at the end of every row of color choices.
 * It shows a rainbow with "+", or the chosen custom color with a ring when one is picked.
 */
@Composable
fun CustomColorSwatch(selected: String, presets: List<String>, size: Dp = 48.dp, shape: Shape = CircleShape, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val isCustom = presets.none { it.equals(selected, ignoreCase = true) }
    Box(
        Modifier.size(size).clip(shape)
            .background(if (isCustom) Brush.linearGradient(listOf(hexColor(selected), hexColor(selected))) else Brush.sweepGradient(RAINBOW))
            .border(3.dp, if (isCustom) HB.text else Color.Transparent, shape)
            .clickable { open = true },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size * 0.5f).clip(CircleShape).background(Color.White.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
            Text(if (isCustom) "✎" else "+", color = Color(0xFF1E2230), fontWeight = FontWeight.Bold, fontSize = (size.value * 0.32f).sp)
        }
    }
    if (open) CustomColorDialog(selected) { c -> if (c != null) onPick(c); open = false }
}

/** Pick any color with hue / saturation / brightness sliders, or type a hex code. */
@Composable
fun CustomColorDialog(initial: String, onDone: (String?) -> Unit) {
    val start = remember { hsvOf(initial) }
    var h by remember { mutableStateOf(start[0]) }
    var s by remember { mutableStateOf(start[1].coerceAtLeast(0.05f)) }
    var v by remember { mutableStateOf(start[2].coerceAtLeast(0.15f)) }
    val hex = hsvHex(h, s, v)
    var typed by remember { mutableStateOf(hex) }

    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Custom color") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(hexColor(hex)).border(1.dp, HB.line, RoundedCornerShape(16.dp)))
                    OutlinedTextField(typed, { t ->
                        typed = t
                        val clean = if (t.startsWith("#")) t else "#$t"
                        if (Regex("^#[0-9a-fA-F]{6}$").matches(clean)) { val x = hsvOf(clean); h = x[0]; s = x[1]; v = x[2] }
                    }, label = { Text("Hex code") }, singleLine = true, modifier = Modifier.width(170.dp))
                }
                ColorTrack("Color", Brush.horizontalGradient(RAINBOW), h, 0f..360f) { h = it; typed = hsvHex(h, s, v) }
                ColorTrack("Richness", Brush.horizontalGradient(listOf(Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 0f, v))),
                    Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, v))))), s, 0f..1f) { s = it; typed = hsvHex(h, s, v) }
                ColorTrack("Brightness", Brush.horizontalGradient(listOf(Color.Black, Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, 1f))))), v, 0.1f..1f) { v = it; typed = hsvHex(h, s, v) }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(hex) }) { Text("Use this color") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun ColorTrack(label: String, brush: Brush, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label, color = HB.muted, fontSize = 14.sp)
    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(16.dp).clip(RoundedCornerShape(8.dp)).background(brush))
        Slider(value, onChange, valueRange = range, modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
    }
}
