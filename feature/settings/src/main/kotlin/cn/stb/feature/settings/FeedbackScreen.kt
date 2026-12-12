package cn.stb.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.stb.core.designsystem.Spacing
import cn.stb.core.model.AppGraph
import cn.stb.core.model.FeedbackLink
import cn.stb.core.model.FeedbackMessage
import cn.stb.core.model.FeedbackThread
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TYPE_LABELS = mapOf(
    "bug" to "问题反馈",
    "feature" to "功能建议",
    "content" to "内容纠错",
    "other" to "其他",
)

private fun statusLabel(status: String): String = when (status) {
    "pending" -> "待处理"
    "in_progress" -> "处理中"
    "resolved" -> "已解决"
    "closed" -> "已关闭"
    else -> status
}

private fun shortTime(value: String): String =
    runCatching {
        Instant.parse(value)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    }.getOrDefault(value.take(16).replace('T', ' '))

/**
 * 独立意见反馈页：提交入口放在主页右上角，页面内再分「写反馈 / 我的」两个子页签。
 *
 * - 「我的」子页签在顶栏「刷新回复」左侧，原页面底部的反馈记录整体搬到这里；
 * - 每条反馈是一段对话：管理员在左、自己在右，最后一条消息收起时只露一行；
 * - 「补充说明」是对话式的追问窗口：管理员公开回复后才放开，补充完这一轮就收口，
 *   要等管理员下次回复才能继续（服务端按轮次判定，客户端只显示结果）；
 * - 被管理员链接合并的反馈会显示提示，并同步目标反馈的状态与公开回复。
 *
 * 回复按本机设备标识归集，不需要登录；打开页面时查询一次，手动刷新有 30 秒缓存。
 * 页面自己不轮询；主页入口的未读红点由云控在前台按 30 分钟节流查询来维护。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var type by rememberSaveable { mutableStateOf("other") }
    var title by rememberSaveable { mutableStateOf("") }
    var content by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var formMessage by remember { mutableStateOf("") }
    var threads by remember { mutableStateOf<List<FeedbackThread>>(emptyList()) }
    var loadingThreads by remember { mutableStateOf(false) }
    var threadMessage by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    var autoExpanded by rememberSaveable { mutableStateOf(false) }
    var drafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var replyErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var sendingId by remember { mutableStateOf<String?>(null) }

    suspend fun loadThreads(force: Boolean = false) {
        loadingThreads = true
        threadMessage = ""
        AppGraph.cloud.listFeedback(force = force)
            .onSuccess { threads = it }
            .onFailure { threadMessage = it.message ?: "暂时无法获取回复" }
        loadingThreads = false
    }

    LaunchedEffect(Unit) { loadThreads() }

    // 第一次拿到列表时自动展开最值得处理的一条：优先「可以补充说明」的，否则传最新的
    LaunchedEffect(threads, loadingThreads) {
        if (autoExpanded || loadingThreads || threads.isEmpty()) return@LaunchedEffect
        expandedId = threads.firstOrNull { it.canSupplement }?.id ?: threads.first().id
        autoExpanded = true
    }

    // 「我的」就是看回复的地方：切到这个页签且列表已经取回来，主页的红点就可以熄了
    LaunchedEffect(tabIndex, loadingThreads, threads) {
        if (tabIndex == 1 && !loadingThreads && threads.isNotEmpty()) {
            AppGraph.cloud.markFeedbackRead()
        }
    }

    fun submit() {
        if (submitting) return
        if (title.trim().length < 4 || content.trim().length < 4) {
            formMessage = "标题和描述至少各 4 个字"
            return
        }
        if (!AppGraph.cloud.isOnline()) {
            formMessage = "当前没有网络，联网后再提交"
            return
        }
        formMessage = ""
        submitting = true
        scope.launch {
            AppGraph.cloud.submitFeedback(
                type = type,
                title = title.trim(),
                content = content.trim(),
                contact = contact.trim(),
            ).onSuccess { ticket ->
                formMessage = "已提交，编号 ${ticket.number}；点上方「我的」查看处理进度。"
                title = ""
                content = ""
                contact = ""
                loadThreads(true)
            }.onFailure { error ->
                formMessage = error.message ?: "提交失败，请稍后再试"
            }
            submitting = false
        }
    }

    fun sendSupplement(thread: FeedbackThread) {
        if (sendingId != null) return
        val text = drafts[thread.id].orEmpty().trim()
        if (text.isEmpty()) return
        if (!AppGraph.cloud.isOnline()) {
            replyErrors = replyErrors + (thread.id to "当前没有网络，联网后再补充")
            return
        }
        sendingId = thread.id
        replyErrors = replyErrors - thread.id
        notice = ""
        scope.launch {
            AppGraph.cloud.supplementFeedback(thread.id, text)
                .onSuccess { updated ->
                    threads = updated
                    drafts = drafts - thread.id
                    notice = "补充说明已提交；管理员回复后会再提醒你。"
                    AppGraph.cloud.markFeedbackRead()
                }
                .onFailure { error ->
                    replyErrors = replyErrors +
                        (thread.id to (error.message ?: "补充失败，请稍后再试"))
                    // 能不能补充由服务端按轮次判定：失败时顺手拉一次最新状态，
                    // 别让界面停在旧轮次上（草稿不清，等下次放开还能接着写）
                    loadThreads(true)
                }
            sendingId = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("意见反馈") },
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
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 860.dp).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = Spacing.Xl,
                    end = Spacing.Xl,
                    top = Spacing.Sm,
                    bottom = Spacing.Xl,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md),
            ) {
                // 页签从顶栏挪到内容区顶部：顶栏只放页面标题与返回，
                // 「刷新」也不再和页签挤在同一行（写反馈时刷新本来就用不上）。
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = tabIndex == 0,
                            onClick = { tabIndex = 0 },
                            label = { Text("写反馈") },
                        )
                        Spacer(Modifier.width(Spacing.Sm))
                        FilterChip(
                            selected = tabIndex == 1,
                            onClick = {
                                tabIndex = 1
                                if (threads.isEmpty() && !loadingThreads) {
                                    scope.launch { loadThreads() }
                                }
                            },
                            label = { Text("我的") },
                        )
                        Spacer(Modifier.weight(1f))
                        if (tabIndex == 1) {
                            IconButton(
                                onClick = { scope.launch { loadThreads(true) } },
                                enabled = !loadingThreads,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = if (loadingThreads) "刷新中" else "刷新回复",
                                    tint = if (loadingThreads) {
                                        MaterialTheme.colorScheme.outline
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
                if (tabIndex == 0) {
                    item {
                        FeedbackGroup {
                            Text(
                                "反馈按本机设备标识归集，不需要登录。",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "设备标识：${AppGraph.cloud.deviceSn}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "遇到问题、发现内容错误，或者想加一个工具，都可以直接告诉我们；进度和回复在「我的」里查看，管理员回复后你还可以在那里补充说明。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    item {
                        FeedbackGroup(title = "写一条反馈") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                TYPE_LABELS.forEach { (value, label) ->
                                    FilterChip(
                                        selected = type == value,
                                        onClick = { type = value },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it.take(80) },
                                label = { Text("标题") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = content,
                                onValueChange = { content = it.take(2000) },
                                label = { Text("详细描述") },
                                placeholder = { Text("当时在哪个工具、点了什么、看到什么…写得越具体越好") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = contact,
                                onValueChange = { contact = it.take(80) },
                                label = { Text("联系方式（选填）") },
                                placeholder = { Text("QQ / 邮箱，方便回复你") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = ::submit,
                                    enabled = !submitting && title.isNotBlank() && content.isNotBlank(),
                                ) {
                                    Text(if (submitting) "提交中…" else "提交反馈")
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "同一设备每天最多 5 条，提交时才联网。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                            if (formMessage.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    formMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.semantics {
                                        liveRegion = LiveRegionMode.Polite
                                    },
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "我的反馈",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "设备 ${AppGraph.cloud.deviceSn}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                            Text(
                                if (threads.isEmpty()) "暂无记录" else "${threads.size} 条",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                    }

                    if (notice.isNotBlank()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Filled.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        notice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }

                    if (loadingThreads && threads.isEmpty()) {
                        item {
                            FeedbackGroup {
                                Text(
                                    "正在获取回复…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (threads.isEmpty()) {
                        item {
                            FeedbackGroup {
                                Text(
                                    threadMessage.ifBlank { "还没有提交过反馈；去「写反馈」提交后，这里会显示处理进度和回复。" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (threadMessage.isBlank()) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                )
                            }
                        }
                    } else {
                        items(threads, key = { it.id }) { thread ->
                            FeedbackThreadCard(
                                thread = thread,
                                expanded = expandedId == thread.id,
                                onToggle = {
                                    expandedId = if (expandedId == thread.id) null else thread.id
                                },
                                draft = drafts[thread.id].orEmpty(),
                                onDraftChange = { value ->
                                    drafts = drafts + (thread.id to value.take(2000))
                                },
                                sending = sendingId == thread.id,
                                error = replyErrors[thread.id].orEmpty(),
                                onSend = { sendSupplement(thread) },
                            )
                        }
                    }

                    if (threadMessage.isNotBlank() && threads.isNotEmpty()) {
                        item {
                            Text(
                                threadMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedbackGroup(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

/**
 * 一条反馈 = 一段对话。
 *
 * 收起时只露原始描述的最后几行和最后一条消息；展开后是完整的聊天气泡，
 * 末尾挂「补充说明」输入框——能不能发由 [FeedbackThread.canSupplement] 决定。
 */
@Composable
private fun FeedbackThreadCard(
    thread: FeedbackThread,
    expanded: Boolean,
    onToggle: () -> Unit,
    draft: String,
    onDraftChange: (String) -> Unit,
    sending: Boolean,
    error: String,
    onSend: () -> Unit,
) {
    val linked = thread.linked
    // 第一条 user 留言就是提交时的原始描述（和 thread.content 重复），正文单独展示，不算进对话
    val originalIndex = thread.messages.indexOfFirst {
        it.authorType == "user" && it.body == thread.content
    }
    val conversation = thread.messages.filterIndexed { index, message ->
        index != originalIndex &&
            !(linked != null && message.authorType == "system" && message.body.contains("链接并合并到"))
    }
    val lastMessage = conversation.lastOrNull()

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = if (thread.canSupplement) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        } else {
            null
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "#${thread.number}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.width(8.dp))
                StatusBadge(thread.status)
                if (linked != null) {
                    Spacer(Modifier.width(6.dp))
                    LinkedBadge()
                }
                Spacer(Modifier.weight(1f))
                Text(
                    shortTime(thread.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                thread.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                TYPE_LABELS[thread.type] ?: thread.type,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )

            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Text(
                    thread.content,
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 展开时把原始描述看全（最长 2000 字），收起只留 3 行
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (linked != null) {
                Spacer(Modifier.height(10.dp))
                LinkedNotice(linked)
            }

            if (conversation.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                if (expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        conversation.forEach { message ->
                            ThreadMessageRow(message)
                        }
                    }
                } else if (lastMessage != null) {
                    LastMessagePreview(lastMessage)
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (thread.canSupplement) {
                    SupplementChip()
                } else if (conversation.isEmpty()) {
                    Text(
                        "还没有回复，处理后会显示在这里。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                } else {
                    Text(
                        "${conversation.size} 条对话",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onToggle,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(
                        if (expanded) "收起" else "展开对话",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (expanded) {
                Spacer(Modifier.height(2.dp))
                if (thread.canSupplement) {
                    SupplementComposer(
                        draft = draft,
                        onDraftChange = onDraftChange,
                        sending = sending,
                        error = error,
                        onSend = onSend,
                    )
                } else {
                    SupplementLocked(
                        linked = linked,
                        alreadySupplemented = conversation.any { it.authorType == "user" },
                    )
                }
            }
        }
    }
}

/** 收起状态下的最后一条消息：一行作者 + 两行正文，不抢视线。 */
@Composable
private fun LastMessagePreview(message: FeedbackMessage) {
    val mine = message.authorType == "user"
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        MessageAvatar(
            label = if (mine) "我" else message.authorName.ifBlank { "管理员" },
            mine = mine,
            size = 24.dp,
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mine) {
                    SupplementTag()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        shortTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                } else {
                    Text(
                        message.authorName.ifBlank { "管理员" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        shortTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                message.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 后台合并后客户端看到的提示：链接到了内容大致一致的另一条反馈。 */
@Composable
private fun LinkedNotice(link: FeedbackLink) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "已链接到 #${link.number}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "「${link.title}」",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "管理员认为这条与新链接的反馈内容大致一致，已合并处理；进度和公开回复以 #${link.number} 为准（${statusLabel(link.status)}）。",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LinkedBadge() {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
    ) {
        Text(
            "已合并",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
}

/** 「可以补充说明」的小提示，收起时也能一眼看到。 */
@Composable
private fun SupplementChip() {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                "管理员已回复，可补充说明",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 单条留言：管理员在左、自己在右；系统流转等旁白居中用小字。 */
@Composable
private fun ThreadMessageRow(message: FeedbackMessage) {
    if (message.authorType == "system") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            ) {
                Text(
                    "${message.body} · ${shortTime(message.createdAt)}",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
        return
    }

    val mine = message.authorType == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!mine) {
            MessageAvatar(label = message.authorName.ifBlank { "管" }, mine = false)
            Spacer(Modifier.width(8.dp))
        }
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mine) {
                    SupplementTag()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        shortTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.outline,
                    )
                } else {
                    Text(
                        message.authorName.ifBlank { "管理员" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        shortTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = if (mine) {
                    RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
                } else {
                    RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                },
                color = if (mine) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                ),
            ) {
                Text(
                    message.body,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (mine) {
            Spacer(Modifier.width(8.dp))
            MessageAvatar(label = "我", mine = true)
        }
    }
}

@Composable
private fun MessageAvatar(label: String, mine: Boolean, size: Dp = 28.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (mine) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.take(1).ifBlank { "?" },
            style = MaterialTheme.typography.labelSmall,
            color = if (mine) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
    }
}

/** 用户补充说明的小标签：和原始描述区分开，控制台也认同一套语义。 */
@Composable
private fun SupplementTag() {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
    ) {
        Text(
            "补充说明",
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * 补充说明输入框。
 *
 * 有意做成聊天气泡后的「一口气说完」：发出后这一轮就结束，等管理员下次回复再来。
 */
@Composable
private fun SupplementComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    sending: Boolean,
    error: String,
    onSend: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 5,
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (draft.isEmpty()) {
                                Text(
                                    "补充说明：之前没描述清楚或说错的地方…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                Spacer(Modifier.width(10.dp))
                FilledIconButton(
                    onClick = onSend,
                    enabled = draft.isNotBlank() && !sending,
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "发送补充说明",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(11.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "发完这一轮就结束，等管理员下次回复再来补充",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${draft.length}/2000",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

/** 还没到补充的时候：说清楚为什么、下一步等什么。 */
@Composable
private fun SupplementLocked(linked: FeedbackLink?, alreadySupplemented: Boolean) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(9.dp))
            Column {
                Text(
                    when {
                        linked != null -> "这条反馈已合并到 #${linked.number}"
                        alreadySupplemented -> "已补充，等管理员下次回复"
                        else -> "管理员回复后可以补充说明"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        linked != null -> "进度和公开回复以那条反馈为准，等管理员在那条回复后即可补充。"
                        alreadySupplemented -> "这一轮已经说完了；管理员再次回复后会重新打开输入框。"
                        else -> "同一轮只能补充一次，发完等管理员下次回复。"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(status: String) {
    val color = when (status) {
        "resolved" -> MaterialTheme.colorScheme.primary
        "closed" -> MaterialTheme.colorScheme.outline
        "in_progress" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            statusLabel(status),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}
