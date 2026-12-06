package cn.stb.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cn.stb.core.model.AppGraph
import cn.stb.core.model.ChangeKind
import cn.stb.core.model.ContentChange
import cn.stb.core.model.ContentRelease

/**
 * 内容更新日志页：设置 → 关于 → 内容版本 → 内容日志。
 *
 * 数据来自「内容更新」后台：每个内容版本带一组 新增 / 优化 / 修复 条目。
 * 进页面先尝试刷新一次，失败就用本地缓存（覆盖层里的 `.changelog.json`），
 * 所以完全离线也能回看历史上发过什么。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentChangelogScreen(onBack: () -> Unit) {
    val releases by AppGraph.content.changelog.collectAsState()
    val contentVersion by AppGraph.content.version.collectAsState()

    // 只做一次：失败不影响页面，缓存照常展示
    LaunchedEffect(Unit) {
        // 进来就说明日志看过了：把已知的最新版本（本地已生效或云端待更新）记为已读，红点立刻熄灭
        val latest = maxOf(
            AppGraph.content.version.value,
            AppGraph.cloud.snapshot.value.content.version,
        )
        AppGraph.settings.update { current ->
            if (current.lastSeenContentVersion >= latest) current
            else current.copy(lastSeenContentVersion = latest)
        }
        AppGraph.content.refreshChangelog()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("内容更新日志") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 860.dp).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Text(
                        text = "这里是古诗词、公式与交互示意图等内容的更新记录，和应用版本分开发布。" +
                            "当前内容 v${contentVersion}。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (releases.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                                Text("还没有内容更新记录", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "学校发布第一版内容后，这里会按时间列出每次改了哪些示意图或文字。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                items(releases, key = { it.version }) { release ->
                    ContentReleaseCard(
                        release = release,
                        isCurrent = release.version == contentVersion,
                    )
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun ContentReleaseCard(release: ContentRelease, isCurrent: Boolean) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (isCurrent) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "内容 v${release.version}",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (isCurrent) {
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Text(
                            text = "当前内容",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    // publishedAt 是 ISO 时间，取日期段即可，避免再引一层时区处理
                    text = release.publishedAt.take(10),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (release.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(release.notes, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                release.changes.forEach { change -> ContentChangeRow(change) }
            }
        }
    }
}

@Composable
private fun ContentChangeRow(change: ContentChange) {
    val kind = when (change.kind) {
        "NEW" -> ChangeKind.NEW
        "FIX" -> ChangeKind.FIX
        else -> ChangeKind.IMPROVE
    }
    Row(verticalAlignment = Alignment.Top) {
        ContentKindTag(kind)
        Spacer(Modifier.width(10.dp))
        Text(
            text = change.text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 与 App 更新日志同一套配色：新增 / 优化 / 修复。 */
@Composable
private fun ContentKindTag(kind: ChangeKind) {
    val background: Color
    val foreground: Color
    when (kind) {
        ChangeKind.NEW -> {
            background = MaterialTheme.colorScheme.primaryContainer
            foreground = MaterialTheme.colorScheme.onPrimaryContainer
        }
        ChangeKind.IMPROVE -> {
            background = MaterialTheme.colorScheme.secondaryContainer
            foreground = MaterialTheme.colorScheme.onSecondaryContainer
        }
        ChangeKind.FIX -> {
            background = MaterialTheme.colorScheme.tertiaryContainer
            foreground = MaterialTheme.colorScheme.onTertiaryContainer
        }
    }
    Surface(shape = RoundedCornerShape(6.dp), color = background, contentColor = foreground) {
        Text(
            text = kind.label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}
