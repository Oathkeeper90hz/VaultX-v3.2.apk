package com.raju.vaultx.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.data.db.CustomIconEntity
import com.raju.vaultx.data.prefs.IconPackStyle
import com.raju.vaultx.ui.components.CUSTOM_GLYPH_OPTIONS
import com.raju.vaultx.ui.components.CUSTOM_TINT_SWATCHES

@Composable
fun CustomItemIconDialog(
    itemName: String,
    existing: CustomIconEntity?,
    onSave: (glyphKey: String, tintArgb: Long) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedGlyph by remember { mutableStateOf(existing?.glyphKey ?: "folder") }
    var selectedTint by remember { mutableLongStateOf(existing?.tintArgb ?: CUSTOM_TINT_SWATCHES.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change Icon: $itemName", maxLines = 1, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Select Tint Color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CUSTOM_TINT_SWATCHES.take(5).forEach { argb -> ColorDot(argb, selectedTint == argb) { selectedTint = argb } }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CUSTOM_TINT_SWATCHES.drop(5).forEach { argb -> ColorDot(argb, selectedTint == argb) { selectedTint = argb } }
                }

                Text("Select Icon Glyph", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    modifier = Modifier.height(175.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(CUSTOM_GLYPH_OPTIONS) { opt ->
                        val active = opt.key == selectedGlyph
                        val tintColor = Color(selectedTint)
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) tintColor.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant)
                                .border(if (active) 2.dp else 0.dp, if (active) tintColor else Color.Transparent, RoundedCornerShape(10.dp))
                                .clickable { selectedGlyph = opt.key },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(opt.vector, contentDescription = opt.label, tint = tintColor, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(selectedGlyph, selectedTint) }) { Text("Save Icon") } },
        dismissButton = {
            Row {
                if (existing != null) TextButton(onClick = onReset) { Text("Reset") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
private fun ColorDot(argb: Long, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color(argb))
            .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
            .clickable(onClick = onClick)
    )
}

@Composable
fun GlobalIconPackDialog(
    current: IconPackStyle,
    onSelect: (IconPackStyle) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Global Icon Pack", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                IconPackStyle.entries.forEach { pack ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(pack); onDismiss() }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = pack == current, onClick = { onSelect(pack); onDismiss() })
                        Spacer(Modifier.width(8.dp))
                        Text(pack.label, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
