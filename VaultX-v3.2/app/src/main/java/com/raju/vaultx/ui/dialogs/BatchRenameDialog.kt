package com.raju.vaultx.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.data.fs.BatchRenameMode
import com.raju.vaultx.data.fs.BatchRenameSpec
import com.raju.vaultx.data.fs.CaseMode
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.RenamePreviewItem
import com.raju.vaultx.ui.theme.LocalVxColors

@Composable
fun BatchRenameDialog(
    selectedItems: List<FileItem>,
    previewBuilder: (BatchRenameSpec) -> List<RenamePreviewItem>,
    onApply: (List<RenamePreviewItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val vx = LocalVxColors.current
    var spec by remember { mutableStateOf(BatchRenameSpec(mode = BatchRenameMode.CHANGE_EXTENSION)) }
    val previews = remember(spec, selectedItems) { previewBuilder(spec) }
    val conflictCount = previews.count { it.hasConflict }
    val changedCount = previews.count { !it.hasConflict && it.newName != it.originalName }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bulk Rename (${selectedItems.size} items)", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BatchRenameMode.entries.forEach { mode ->
                        FilterChip(
                            selected = spec.mode == mode,
                            onClick = { spec = spec.copy(mode = mode) },
                            label = { Text(mode.label, fontSize = 11.sp) }
                        )
                    }
                }

                when (spec.mode) {
                    BatchRenameMode.CHANGE_EXTENSION -> {
                        OutlinedTextField(
                            value = spec.newExtension,
                            onValueChange = { spec = spec.copy(newExtension = it.trim()) },
                            label = { Text("New Extension (e.g. jpg, mp4, md)") },
                            enabled = !spec.removeExtension,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = spec.removeExtension, onCheckedChange = { spec = spec.copy(removeExtension = it) })
                            Text("Remove extension completely", fontSize = 13.sp)
                        }
                    }

                    BatchRenameMode.FIND_REPLACE -> {
                        OutlinedTextField(value = spec.findText, onValueChange = { spec = spec.copy(findText = it) }, label = { Text("Find text") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = spec.replaceText, onValueChange = { spec = spec.copy(replaceText = it) }, label = { Text("Replace with") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = spec.ignoreCase, onCheckedChange = { spec = spec.copy(ignoreCase = it) })
                            Text("Ignore case", fontSize = 13.sp)
                        }
                    }

                    BatchRenameMode.PREFIX_SUFFIX -> {
                        OutlinedTextField(value = spec.prefix, onValueChange = { spec = spec.copy(prefix = it) }, label = { Text("Prefix (before name)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = spec.suffix, onValueChange = { spec = spec.copy(suffix = it) }, label = { Text("Suffix (before extension)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }

                    BatchRenameMode.SEQUENTIAL -> {
                        OutlinedTextField(value = spec.baseName, onValueChange = { spec = spec.copy(baseName = it) }, label = { Text("Base Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = spec.startIndex.toString(),
                                onValueChange = { v -> spec = spec.copy(startIndex = v.filter { it.isDigit() }.toIntOrNull() ?: 1) },
                                label = { Text("Start #") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = spec.zeroPadDigits.toString(),
                                onValueChange = { v -> spec = spec.copy(zeroPadDigits = v.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 6) ?: 3) },
                                label = { Text("Digits (Pad)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    BatchRenameMode.CASE_CONVERT -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CaseMode.entries.forEach { cm ->
                                FilterChip(selected = spec.caseMode == cm, onClick = { spec = spec.copy(caseMode = cm) }, label = { Text(cm.label, fontSize = 12.sp) })
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Live Preview ($changedCount ready)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    if (conflictCount > 0) {
                        Text("$conflictCount conflict(s)", fontSize = 12.sp, color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(previews, key = { it.originalPath }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (item.hasConflict) Color(0x33EF4444) else Color.Transparent)
                                .padding(4.dp)
                        ) {
                            Text(item.originalName, fontSize = 11.sp, color = vx.subtitleText, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                            Text(
                                "→ ${item.newName}" + if (item.hasConflict) "  [${item.conflictReason}]" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (item.hasConflict) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(previews) }, enabled = changedCount > 0 && conflictCount == 0) {
                Text("Apply ($changedCount)")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
