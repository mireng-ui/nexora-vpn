package com.nexora.vpn

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun describe(result: ImportResult): String = when {
    result.added == 0 && result.skipped == 0 -> "Ссылки vless:// и hysteria2:// не найдены"
    result.skipped > 0 -> "Добавлено: ${result.added}, пропущено: ${result.skipped}"
    else -> "Добавлено: ${result.added}"
}

@Composable
fun ServersDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val servers by ServerStore.servers.collectAsStateWithLifecycle()
    val selectedId by ServerStore.selected.collectAsStateWithLifecycle()

    var showUrl by remember { mutableStateOf(false) }
    var subscriptionUrl by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                info = try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()
                            ?.use { it.readText() }
                            .orEmpty()
                    }
                    describe(ServerStore.importText(text))
                } catch (e: Exception) {
                    "Не удалось прочитать файл"
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(CardColor)
                .padding(20.dp)
        ) {
            Text(
                text = "Серверы",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                ActionChip(Icons.Rounded.ContentPaste, "Из буфера", Modifier.weight(1f)) {
                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = manager.primaryClip
                        ?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)
                        ?.coerceToText(context)
                        ?.toString()
                        .orEmpty()
                    info = if (text.isBlank()) "Буфер обмена пуст" else describe(ServerStore.importText(text))
                }
                ActionChip(Icons.Rounded.Link, "Подписка", Modifier.weight(1f)) {
                    showUrl = !showUrl
                }
                ActionChip(Icons.Rounded.Folder, "Файл", Modifier.weight(1f)) {
                    filePicker.launch(arrayOf("*/*"))
                }
            }

            if (showUrl) {
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = subscriptionUrl,
                    onValueChange = { subscriptionUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("https://…", color = SecondaryText) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Purple,
                        unfocusedBorderColor = SecondaryText.copy(alpha = 0.4f),
                        cursorColor = Purple
                    )
                )

                Spacer(Modifier.height(8.dp))

                ActionChip(
                    icon = Icons.Rounded.Link,
                    label = if (loading) "Загрузка…" else "Загрузить подписку",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!loading && subscriptionUrl.isNotBlank()) {
                        loading = true
                        scope.launch {
                            info = try {
                                val body = ServerStore.fetchSubscription(subscriptionUrl)
                                describe(ServerStore.importText(body))
                            } catch (e: Exception) {
                                e.message ?: "Не удалось загрузить подписку"
                            }
                            loading = false
                        }
                    }
                }
            }

            info?.let {
                Spacer(Modifier.height(12.dp))
                Text(text = it, color = Cyan, fontSize = 13.sp)
            }

            Spacer(Modifier.height(16.dp))

            if (servers.isEmpty()) {
                Text(
                    text = "Пока пусто. Вставьте ключ vless:// или hysteria2:// из буфера, либо добавьте подписку.",
                    color = SecondaryText,
                    fontSize = 13.sp
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    items(servers, key = { it.id }) { server ->
                        ServerRow(
                            server = server,
                            selected = server.id == selectedId,
                            onSelect = { ServerStore.select(server.id) },
                            onDelete = { ServerStore.delete(server.id) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            ActionChip(
                icon = Icons.Rounded.CheckCircle,
                label = "Готово",
                modifier = Modifier.fillMaxWidth(),
                accent = true,
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun ActionChip(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (accent) Purple else Purple.copy(alpha = 0.15f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) Color.White else Purple,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ServerRow(
    server: Server,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Purple.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(if (selected) Green else SecondaryText.copy(alpha = 0.4f), CircleShape)
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = server.name,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = server.protocol, color = SecondaryText, fontSize = 12.sp)
        }

        Icon(
            imageVector = Icons.Rounded.Delete,
            contentDescription = "Удалить",
            tint = SecondaryText,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onDelete)
                .padding(7.dp)
        )
    }
}
