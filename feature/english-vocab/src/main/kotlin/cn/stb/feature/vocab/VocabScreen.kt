package cn.stb.feature.vocab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.stb.core.data.DictDatabase
import cn.stb.core.data.VocabStore
import cn.stb.core.designsystem.EmptyState
import cn.stb.core.designsystem.Spacing
import cn.stb.core.designsystem.accentOnSurface
import cn.stb.core.designsystem.cardBorderColor
import cn.stb.core.designsystem.cardContainerColor
import cn.stb.core.designsystem.cardElevation
import cn.stb.core.designsystem.pageGutter
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

class VocabToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("english.vocabulary"),
        subjectId = SubjectId("english"),
        title = "背单词",
        summary = "人教版词表 · 翻卡自测 · 错词重练",
        glyph = "背",
        icon = ToolIcon.VOCAB,
        keywords = listOf("英语", "单词", "背单词", "词汇", "词表", "生词本", "听写"),
    )

    @Composable
    override fun Content(host: ToolHost) {
        VocabScreen(onBack = host::close)
    }
}

private val VocabAccent = Color(0xFF2E7D6F)

/** 今日概览的四个数。 */
private data class TodayStats(
    val newCount: Int = 0,
    val reviewCount: Int = 0,
    val masteredCount: Int = 0,
    val queuedCount: Int = 0,
)

/** 上一题的结果提示。模糊不是对错，不加对勾也不标红。 */
private data class Feedback(val mark: String, val correct: Boolean, val text: String)

/** 上次留在本地的设置，首屏一次性读出来。 */
private data class SavedSettings(
    val mode: String,
    val dailyNew: String,
    val includeProper: String,
    val book: String,
    val unit: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { VocabRepository(context) }
    val store = remember { VocabStore(context) }
    val dict = remember { DictDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val tts = rememberVocabTts()

    var deck by remember { mutableStateOf<VocabDeck?>(null) }
    var loading by remember { mutableStateOf(true) }
    var mode by remember { mutableStateOf(VocabMode.FLIP) }
    var dailyNew by remember { mutableIntStateOf(15) }
    var includeProper by remember { mutableStateOf(false) }
    var selectedBook by remember { mutableStateOf<String?>(null) }
    var selectedUnits by remember { mutableStateOf(setOf<String>()) }
    var stats by remember { mutableStateOf(TodayStats()) }
    var queue by remember { mutableStateOf<List<StudyCard>>(emptyList()) }
    /** 本轮开始时队列有多长，进度条拿它当分母。 */
    var roundTotal by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    var spelling by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<Feedback?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val builder = remember(deck) { deck?.let { VocabQueueBuilder(it, store, dict) } }

    // 首屏：读词书与上次留下的设置
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { repository.load() }
        val saved = withContext(Dispatchers.IO) {
            SavedSettings(
                mode = store.setting(VocabStore.KEY_MODE, VocabMode.FLIP.name),
                dailyNew = store.setting(VocabStore.KEY_DAILY_NEW, "15"),
                includeProper = store.setting(VocabStore.KEY_INCLUDE_PROPER, "0"),
                book = store.setting(VocabStore.KEY_BOOK, ""),
                unit = store.setting(VocabStore.KEY_UNIT, ""),
            )
        }
        mode = runCatching { VocabMode.valueOf(saved.mode) }.getOrDefault(VocabMode.FLIP)
        dailyNew = saved.dailyNew.toIntOrNull()?.coerceIn(5, 60) ?: 15
        includeProper = saved.includeProper == "1"
        if (loaded != null) {
            val book = loaded.books.firstOrNull { it.id == saved.book } ?: loaded.books.firstOrNull()
            selectedBook = book?.id
            selectedUnits = loaded.unitOf(saved.unit)?.let { setOf(it.id) }
                ?: book?.units?.firstOrNull()?.let { setOf(it.id) }
                ?: emptySet()
        }
        deck = loaded
        loading = false
    }

    // 设置变了就落盘，下次进来还在原处
    LaunchedEffect(mode, dailyNew, includeProper, selectedBook, selectedUnits) {
        if (loading) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            store.putSetting(VocabStore.KEY_MODE, mode.name)
            store.putSetting(VocabStore.KEY_DAILY_NEW, dailyNew.toString())
            store.putSetting(VocabStore.KEY_INCLUDE_PROPER, if (includeProper) "1" else "0")
            selectedBook?.let { store.putSetting(VocabStore.KEY_BOOK, it) }
            selectedUnits.firstOrNull()?.let { store.putSetting(VocabStore.KEY_UNIT, it) }
        }
    }

    // 选中范围或设置变了就重算今日概览
    LaunchedEffect(deck, selectedUnits, dailyNew, includeProper) {
        val current = deck ?: return@LaunchedEffect
        stats = withContext(Dispatchers.IO) { computeStats(current, store, selectedUnits, includeProper) }
    }

    fun start() {
        val currentDeck = deck ?: return
        val queueBuilder = builder ?: return
        scope.launch {
            val today = VocabScheduler.today()
            val cards = withContext(Dispatchers.IO) {
                queueBuilder.build(selectedUnits.toList(), dailyNew, includeProper, today)
            }
            if (cards.isEmpty()) {
                notice = "今天没有要背的词：换个单元，或者把每日新词调高一点"
                return@launch
            }
            notice = null
            feedback = null
            revealed = false
            spelling = ""
            queue = cards
            roundTotal = cards.size
            started = true
            stats = withContext(Dispatchers.IO) {
                computeStats(currentDeck, store, selectedUnits, includeProper)
            }
        }
    }

    fun submit(card: StudyCard, grade: VocabGrade) {
        scope.launch {
            val today = VocabScheduler.today()
            val now = System.currentTimeMillis()
            val old = withContext(Dispatchers.IO) { store.progressOf(card.key) }
            val updated = VocabScheduler.advance(old, card.key, grade, today, now)
            withContext(Dispatchers.IO) {
                store.save(updated)
                // 词典加进来的词答对了就出队，不再反复出现
                if (card.fromQueue && grade == VocabGrade.KNOWN) store.dequeue(card.key)
            }
            val repeat = VocabScheduler.shouldRepeat(card, grade, updated.level)
            val rest = queue.drop(1)
            queue = if (repeat) {
                rest + card.copy(streak = if (grade == VocabGrade.KNOWN) card.streak + 1 else 0)
            } else {
                rest
            }
            feedback = Feedback(
                mark = when (grade) {
                    VocabGrade.KNOWN -> "✓"
                    VocabGrade.VAGUE -> ""
                    VocabGrade.UNKNOWN -> "✗"
                },
                correct = grade != VocabGrade.UNKNOWN,
                text = when (grade) {
                    VocabGrade.KNOWN -> "${card.word.word}　${card.word.plain}"
                    VocabGrade.VAGUE -> "再记一次：${card.word.word}　${card.word.plain}"
                    VocabGrade.UNKNOWN -> "正确答案：${card.word.word}　${card.word.plain}"
                },
            )
            revealed = false
            spelling = ""
            deck?.let { current ->
                stats = withContext(Dispatchers.IO) {
                    computeStats(current, store, selectedUnits, includeProper)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("背单词") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier.padding(padding).fillMaxSize().background(MaterialTheme.colorScheme.background)
        ) {
            val currentDeck = deck
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                currentDeck == null -> EmptyState(
                    glyph = "词",
                    title = "词书还没准备好",
                    description = "同步一次内容后再打开，或联系老师更新词书",
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> {
                    val wide = maxWidth >= 840.dp
                    val panel: @Composable (Modifier) -> Unit = { modifier ->
                        SidePanel(
                            deck = currentDeck,
                            mode = mode,
                            onModeChange = { mode = it },
                            dailyNew = dailyNew,
                            onDailyNewChange = { dailyNew = it },
                            includeProper = includeProper,
                            onIncludeProperChange = { includeProper = it },
                            selectedBook = selectedBook,
                            onBookChange = { book ->
                                selectedBook = book.id
                                selectedUnits = book.units.firstOrNull()?.let { setOf(it.id) } ?: emptySet()
                            },
                            selectedUnits = selectedUnits,
                            onUnitToggle = { unitId ->
                                selectedUnits = if (unitId in selectedUnits) {
                                    selectedUnits - unitId
                                } else {
                                    selectedUnits + unitId
                                }
                            },
                            stats = stats,
                            notice = notice,
                            onStart = ::start,
                            onImportWordbook = {
                                scope.launch {
                                    val added = withContext(Dispatchers.IO) {
                                        builder?.importWordbook() ?: 0
                                    }
                                    notice = if (added > 0) "已从生词本导入 $added 个词" else "生词本里没有新词可导入"
                                    stats = withContext(Dispatchers.IO) {
                                        computeStats(currentDeck, store, selectedUnits, includeProper)
                                    }
                                }
                            },
                            modifier = modifier,
                        )
                    }

                    val study: @Composable (Modifier, Boolean) -> Unit = { modifier, scrollable ->
                        StudyArea(
                            deck = currentDeck,
                            mode = mode,
                            cards = queue,
                            roundTotal = roundTotal,
                            started = started,
                            revealed = revealed,
                            feedback = feedback,
                            spelling = spelling,
                            onSpellingChange = { spelling = it },
                            onReveal = { revealed = true },
                            onGrade = { card, grade -> submit(card, grade) },
                            onSpeak = { tts.speak(it) },
                            ttsAvailable = tts.available,
                            onRestart = ::start,
                            scrollable = scrollable,
                            modifier = modifier,
                        )
                    }

                    if (wide) {
                        Row(Modifier.fillMaxSize()) {
                            panel(Modifier.width(340.dp).fillMaxSize())
                            study(Modifier.weight(1f).fillMaxSize(), true)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = Spacing.Xl),
                        ) {
                            item { panel(Modifier.fillMaxWidth()) }
                            item { study(Modifier.fillMaxWidth().heightIn(min = 420.dp), false) }
                        }
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------
 * 左栏：词书、单元、模式与今日概览
 * ---------------------------------------------------------------- */

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SidePanel(
    deck: VocabDeck,
    mode: VocabMode,
    onModeChange: (VocabMode) -> Unit,
    dailyNew: Int,
    onDailyNewChange: (Int) -> Unit,
    includeProper: Boolean,
    onIncludeProperChange: (Boolean) -> Unit,
    selectedBook: String?,
    onBookChange: (VocabBook) -> Unit,
    selectedUnits: Set<String>,
    onUnitToggle: (String) -> Unit,
    stats: TodayStats,
    notice: String?,
    onStart: () -> Unit,
    onImportWordbook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = VocabAccent.accentOnSurface()
    val book = deck.books.firstOrNull { it.id == selectedBook } ?: deck.books.firstOrNull()

    Column(
        modifier = modifier
            .padding(horizontal = pageGutter(), vertical = Spacing.Lg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.Lg),
    ) {
        Text(
            text = deck.title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // 今日概览
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = cardContainerColor(),
            border = BorderStroke(1.dp, cardBorderColor()),
            shadowElevation = cardElevation(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(Spacing.Lg),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatCell("新词", stats.newCount, accent)
                StatCell("复习", stats.reviewCount, accent)
                StatCell("已掌握", stats.masteredCount, accent)
                StatCell("待背", stats.queuedCount, accent)
            }
        }

        // 开始按钮放在概览下面：不用滚动就能点到
        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = accent),
        ) {
            Text("开始学习")
        }

        if (notice != null) {
            Text(
                text = notice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 册次
        Text("册次", style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
        ) {
            deck.books.forEach { item ->
                FilterChip(
                    selected = item.id == book?.id,
                    onClick = { onBookChange(item) },
                    label = { Text(item.name) },
                )
            }
        }

        // 单元
        if (book != null) {
            Text("单元（可多选）", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
            ) {
                book.units.forEach { unit ->
                    FilterChip(
                        selected = unit.id in selectedUnits,
                        onClick = { onUnitToggle(unit.id) },
                        label = { Text("${unit.name} · ${unit.words.size}") },
                    )
                }
            }
        }

        // 练习方式
        Text("练习方式", style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
        ) {
            VocabMode.entries.forEach { item ->
                FilterChip(
                    selected = item == mode,
                    onClick = { onModeChange(item) },
                    label = { Text(item.label) },
                )
            }
        }
        Text(
            text = mode.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // 每日新词
        Text("每日新词：$dailyNew 个", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = dailyNew.toFloat(),
            onValueChange = { onDailyNewChange(it.toInt().coerceIn(5, 60)) },
            valueRange = 5f..60f,
            steps = 10,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("包含人名地名", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "教材单词表附录里的专有名词，默认不背",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = includeProper, onCheckedChange = onIncludeProperChange)
        }

        OutlinedButton(
            onClick = onImportWordbook,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        ) {
            Text("把生词本导入待背")
        }
    }
}

@Composable
private fun StatCell(label: String, value: Int, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = accent,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/* ------------------------------------------------------------------
 * 右栏：词卡与作答
 * ---------------------------------------------------------------- */

@Composable
private fun StudyArea(
    deck: VocabDeck,
    mode: VocabMode,
    cards: List<StudyCard>,
    roundTotal: Int,
    started: Boolean,
    revealed: Boolean,
    feedback: Feedback?,
    spelling: String,
    onSpellingChange: (String) -> Unit,
    onReveal: () -> Unit,
    onGrade: (StudyCard, VocabGrade) -> Unit,
    onSpeak: (String) -> Unit,
    ttsAvailable: Boolean,
    onRestart: () -> Unit,
    scrollable: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val card = cards.firstOrNull()
    val options = remember(card?.key, mode, deck) {
        card?.let { buildOptions(it, deck) } ?: emptyList()
    }

    Column(
        modifier = modifier
            .padding(horizontal = pageGutter(), vertical = Spacing.Lg)
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement = Arrangement.spacedBy(Spacing.Lg),
    ) {
        if (card == null) {
            if (started) {
                EmptyState(
                    glyph = "背",
                    title = "今天的词背完了",
                    description = "明天到期的词会自动出现在「复习」里；想加量可以换个单元再开一轮",
                    actionLabel = "再来一轮",
                    onAction = onRestart,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                EmptyState(
                    glyph = "背",
                    title = "选好单元就能开始",
                    description = "左边挑册次和单元，再点「开始学习」；也可以先在词典里把词加入背诵计划",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            return@Column
        }

        val total = roundTotal.coerceAtLeast(cards.size).coerceAtLeast(1)
        LinearProgressIndicator(
            progress = { ((total - cards.size).toFloat() / total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "本轮还剩 ${cards.size} 个",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = cardContainerColor(),
            border = BorderStroke(1.dp, cardBorderColor()),
            shadowElevation = cardElevation(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = card.word.word,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    if (ttsAvailable) {
                        IconButton(onClick = { onSpeak(card.word.word) }) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "朗读",
                                tint = VocabAccent.accentOnSurface(),
                            )
                        }
                    }
                }

                if (card.word.phonetic.isNotBlank()) {
                    Text(
                        text = "/${card.word.phonetic}/",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = FontFamily.Default,
                    )
                }

                if (card.fromQueue) {
                    Text(
                        text = "来自待背队列",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                when (mode) {
                    VocabMode.FLIP -> FlipBody(card, revealed, onReveal) { grade -> onGrade(card, grade) }
                    VocabMode.CHOICE -> ChoiceBody(card, options) { onGrade(card, it) }
                    VocabMode.SPELL -> SpellBody(
                        card = card,
                        spelling = spelling,
                        onSpellingChange = onSpellingChange,
                        onSubmit = { correct ->
                            onGrade(card, if (correct) VocabGrade.KNOWN else VocabGrade.UNKNOWN)
                        },
                    )
                }
            }
        }

        if (feedback != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cardContainerColor(),
                border = BorderStroke(1.dp, cardBorderColor()),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (feedback.mark.isEmpty()) feedback.text else "${feedback.mark} ${feedback.text}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (feedback.correct) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.padding(Spacing.Lg),
                )
            }
        }
    }
}

@Composable
private fun FlipBody(
    card: StudyCard,
    revealed: Boolean,
    onReveal: () -> Unit,
    onGrade: (VocabGrade) -> Unit,
) {
    if (!revealed) {
        Text(
            text = "先自己想一想意思",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onReveal,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("显示释义")
        }
        return
    }

    Text(
        text = card.word.plain,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
        OutlinedButton(onClick = { onGrade(VocabGrade.UNKNOWN) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("不认识")
        }
        OutlinedButton(onClick = { onGrade(VocabGrade.VAGUE) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("模糊")
        }
        Button(onClick = { onGrade(VocabGrade.KNOWN) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("认识")
        }
    }
}

@Composable
private fun ChoiceBody(
    card: StudyCard,
    options: List<String>,
    onGrade: (VocabGrade) -> Unit,
) {
    Text(
        text = "选出正确的释义",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
    ) {
        options.forEach { option ->
            OutlinedButton(
                onClick = { onGrade(if (option == card.word.primary) VocabGrade.KNOWN else VocabGrade.UNKNOWN) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(option, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SpellBody(
    card: StudyCard,
    spelling: String,
    onSpellingChange: (String) -> Unit,
    onSubmit: (Boolean) -> Unit,
) {
    val hint = card.word.word.firstOrNull()?.toString().orEmpty()
    Text(
        text = card.word.plain,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
    Text(
        text = "首字母：$hint",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = spelling,
        onValueChange = onSpellingChange,
        singleLine = true,
        placeholder = { Text("输入单词") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = { onSubmit(isSpellingCorrect(spelling, card.word.word)) },
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onSubmit(isSpellingCorrect(spelling, card.word.word)) },
        enabled = spelling.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text("提交")
    }
}

/* ------------------------------------------------------------------
 * 纯逻辑
 * ---------------------------------------------------------------- */

/** 拼写判定：忽略大小写与多余空格。 */
internal fun isSpellingCorrect(input: String, answer: String): Boolean {
    val a = input.trim().replace(" ", "")
    val b = answer.trim().replace(" ", "")
    return a.isNotEmpty() && a.equals(b, ignoreCase = true)
}

/**
 * 选择题选项：正确答案 + 三个干扰项。
 *
 * 干扰项从同一本词书里按词形哈希取，保证同一个词每次选项都一样；
 * 释义相同或互相包含的词不取，否则会出现「两个都像对的」。
 */
internal fun buildOptions(card: StudyCard, deck: VocabDeck): List<String> {
    val correct = card.word.primary
    if (correct.isBlank()) return emptyList()
    val random = Random(card.key.hashCode().toLong())
    val options = mutableListOf(correct)
    val pool = deck.words
    if (pool.isEmpty()) return options
    var guard = 0
    while (options.size < 4 && guard < 400) {
        guard++
        val candidate = pool[random.nextInt(pool.size)]
        if (candidate.proper) continue
        val text = candidate.primary
        if (text.isBlank()) continue
        if (options.any { it == text || it.contains(text) || text.contains(it) }) continue
        options += text
    }
    return options.shuffled(Random(card.key.hashCode().toLong() + 1))
}

private fun computeStats(
    deck: VocabDeck,
    store: VocabStore,
    unitIds: Set<String>,
    includeProper: Boolean,
): TodayStats {
    val today = VocabScheduler.today()
    val progress = store.allProgress()
    val words = unitIds.flatMap { deck.unitOf(it)?.words.orEmpty() }
        .mapNotNull { deck.words.getOrNull(it) }
        .filter { includeProper || !it.proper }
    var newCount = 0
    var reviewCount = 0
    var masteredCount = 0
    for (word in words) {
        val record = progress[word.key]
        when {
            record == null -> newCount++
            record.level >= VocabScheduler.MAX_LEVEL -> masteredCount++
            record.dueDay <= today -> reviewCount++
        }
    }
    return TodayStats(
        newCount = newCount,
        reviewCount = reviewCount,
        masteredCount = masteredCount,
        queuedCount = store.queue().size,
    )
}
