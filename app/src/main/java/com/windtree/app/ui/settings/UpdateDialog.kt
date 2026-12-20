package com.windtree.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.windtree.app.BuildConfig
import com.windtree.app.updater.ReleaseInfo
import com.windtree.app.updater.UpdateState
import com.windtree.app.util.Formatters
import java.io.File

@Composable
fun AppUpdateDialog(
    state: UpdateState,
    onStartDownload: (ReleaseInfo) -> Unit,
    onInstallApk: (File) -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        is UpdateState.Available -> {
            val rel = state.release
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("发现新版本 ${rel.tagName}") },
                text = {
                    Column {
                        Text(
                            text = "当前版本：v${BuildConfig.VERSION_NAME}  →  最新版本：${rel.tagName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (rel.apkSizeBytes > 0L) {
                            Text(
                                text = "安装包大小：${Formatters.formatFileSize(rel.apkSizeBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = rel.changelog.take(800),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { onStartDownload(rel) }) {
                        Text("立即更新")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("稍后再说") }
                }
            )
        }

        is UpdateState.Downloading -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("正在下载 ${state.release.tagName}") },
                text = {
                    Column {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "进度：${(state.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {}
            )
        }

        is UpdateState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("下载完成") },
                text = {
                    Text("新版本 ${state.release.tagName} 已下载就绪，点击「立即安装」覆盖更新（首次更新若系统提示授权「安装未知应用」，允许后再次点击安装即可）。")
                },
                confirmButton = {
                    Button(onClick = { onInstallApk(state.apkFile) }) {
                        Text("立即安装")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            )
        }

        else -> Unit
    }
}
