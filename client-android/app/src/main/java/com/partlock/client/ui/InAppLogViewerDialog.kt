package com.partlock.client.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.partlock.client.ui.components.GlassCard
import com.partlock.client.ui.theme.LiquidGlassTheme
import com.partlock.client.utils.AppLogger
import com.partlock.client.utils.LogEntry

@Composable
fun InAppLogViewerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val logs by AppLogger.logs.collectAsState()
    val listState = rememberLazyListState()

    var filterLevel by remember { mutableStateOf<String?>("ALL") }

    val filteredLogs = remember(logs, filterLevel) {
        if (filterLevel == "ALL" || filterLevel == null) logs
        else logs.filter { it.level == filterLevel }
    }

    LaunchedEffect(filteredLogs.size) {
        if (filteredLogs.isNotEmpty()) {
            listState.animateScrollToItem(filteredLogs.size - 1)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            color = colors.background,
            border = colors.glassBorderStroke,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Live Client Logs (${filteredLogs.size})",
                            color = colors.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textMuted)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Toolbar: Filter chips & actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL", "E", "W", "I", "D").forEach { lvl ->
                            val selected = filterLevel == lvl
                            FilterChip(
                                selected = selected,
                                onClick = { filterLevel = lvl },
                                label = {
                                    Text(
                                        when (lvl) {
                                            "ALL" -> "All"
                                            "E" -> "Error"
                                            "W" -> "Warn"
                                            "I" -> "Info"
                                            "D" -> "Debug"
                                            else -> lvl
                                        },
                                        fontSize = 11.sp,
                                        color = if (selected) Color.White else colors.textMuted
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = when (lvl) {
                                        "E" -> colors.error
                                        "W" -> colors.warning
                                        "I" -> colors.success
                                        else -> colors.primary
                                    },
                                    containerColor = colors.surfaceGlassLight
                                )
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                val text = AppLogger.getAllLogsText()
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("PartLock Client Logs", text))
                                Toast.makeText(context, "Copied logs to clipboard", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Logs", tint = colors.primary, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = {
                                AppLogger.clearLogs()
                                Toast.makeText(context, "Logs cleared", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Clear Logs", tint = colors.error, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Terminal Log Display
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.surfaceGlass, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    if (filteredLogs.isEmpty()) {
                        Text(
                            text = "No logs recorded yet.",
                            color = colors.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredLogs, key = { it.id }) { log ->
                                LogItemRow(log)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LogItemRow(log: LogEntry) {
    val colors = LiquidGlassTheme.colors
    val levelColor = when (log.level) {
        "E" -> colors.error
        "W" -> colors.warning
        "I" -> colors.success
        else -> colors.textMuted
    }

    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Row {
            Text(
                text = "${log.timeFormatted} ",
                color = colors.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
            Text(
                text = "[${log.level}/${log.tag}] ",
                color = levelColor,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
            Text(
                text = log.message,
                color = colors.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        if (log.throwableMessage != null) {
            Text(
                text = "  ↳ ${log.throwableMessage}",
                color = colors.error,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
    }
}
