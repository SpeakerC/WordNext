package com.wordnext.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wordnext.app.model.*
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WordNextTheme { WordNext() } }
    }
}

private val light = lightColorScheme(
    primary = Color(0xFF215445), onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F0DC), onPrimaryContainer = Color(0xFF102E24),
    secondaryContainer = Color(0xFFE1EBE2), onSecondaryContainer = Color(0xFF1F3428),
    background = Color(0xFFF8FAF5), onBackground = Color(0xFF17221B),
    surface = Color(0xFFF8FAF5), onSurface = Color(0xFF17221B),
    surfaceVariant = Color(0xFFE4EBE3), onSurfaceVariant = Color(0xFF424D43),
    outlineVariant = Color(0xFFC5D0C5)
)
private val dark = darkColorScheme(
    primary = Color(0xFFA9D8BC), onPrimary = Color(0xFF123728),
    primaryContainer = Color(0xFF214535), onPrimaryContainer = Color(0xFFDAF1DF),
    secondaryContainer = Color(0xFF283B30), onSecondaryContainer = Color(0xFFD5EBDD),
    background = Color(0xFF111913), onBackground = Color(0xFFE4ECE2),
    surface = Color(0xFF111913), onSurface = Color(0xFFE4ECE2),
    surfaceVariant = Color(0xFF2D3A31), onSurfaceVariant = Color(0xFFBFCEC1),
    outlineVariant = Color(0xFF445249)
)

@Composable private fun WordNextTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
}

private enum class Tab(val title: String, val icon: ImageVector) {
    Practice("练习", Icons.Default.PlayArrow), Review("复习", Icons.Default.Refresh),
    Library("词库", Icons.Default.MenuBook)
}

private val Kind.title get() = when (this) {
    Kind.FLASH -> "英文闪卡"
    Kind.MEANING -> "英文释义选择"
    Kind.CONTEXT -> "英文语境选词"
    Kind.COLLOCATION -> "搭配选择"
    Kind.LISTENING -> "听句选义"
}
private val Kind.icon get() = when (this) {
    Kind.FLASH -> Icons.Default.Style
    Kind.MEANING -> Icons.Default.ShortText
    Kind.CONTEXT -> Icons.Default.Edit
    Kind.COLLOCATION -> Icons.Default.Link
    Kind.LISTENING -> Icons.Default.Headphones
}
private fun fraction(correct: Int, total: Int) = if (total == 0) "—" else "${(100.0 * correct / total).roundToInt()}%"

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun WordNext(model: WordNextModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.Practice) }
    var detailHistory by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val detail = detailHistory.lastOrNull()
    fun openWord(id: String) { detailHistory = ArrayList(detailHistory + id) }
    var mistake by rememberSaveable { mutableStateOf<String?>(null) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    val catalog = model.catalog
    val learning = model.learning
    val round = model.round
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model.error, catalog) {
        if (catalog != null) model.error?.let {
            snackbar.showSnackbar(it)
            model.clearError()
        }
    }
    val atHome = round == null && detail == null && mistake == null && !settings
    fun back() {
        when {
            round?.card != null -> if (!model.busy) confirmExit = true
            round != null -> model.closeRound()
            detail != null -> detailHistory = ArrayList(detailHistory.dropLast(1))
            mistake != null -> mistake = null
            else -> settings = false
        }
    }
    BackHandler(enabled = !atHome, onBack = ::back)
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("结束本轮练习？") },
        text = { Text("已经提交的作答会保留。") },
        confirmButton = { TextButton(onClick = { confirmExit = false; model.closeRound() }) { Text("结束练习") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续练习") } }
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    when {
                        round != null -> Text(if (round.card == null) "本轮结果" else round.card!!.kind.title)
                        detail != null -> Text("词条详情")
                        mistake != null -> Text("错题详情")
                        settings -> Text("设置")
                        tab == Tab.Practice -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = Color.White, shape = MaterialTheme.shapes.small) {
                                Image(painterResource(R.drawable.logo), null, Modifier.size(32.dp).padding(1.dp))
                            }
                            Spacer(Modifier.width(9.dp))
                            Text("WordNext", fontWeight = FontWeight.Bold)
                        }
                        else -> Text(tab.title, fontWeight = FontWeight.Bold)
                    }
                },
                navigationIcon = {
                    if (!atHome) IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    if (atHome && tab == Tab.Practice) IconButton(onClick = { settings = true }) {
                        Icon(Icons.Default.Settings, "设置")
                    }
                    catalog?.wordsById?.get(detail)?.let { word ->
                        val saved = word.id in learning?.favorites.orEmpty()
                        IconButton(enabled = !model.busy, onClick = { model.favorite(word) }) {
                            Icon(if (saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                if (saved) "取消收藏" else "收藏词条")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (atHome && catalog != null) NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(selected = tab == item, onClick = { tab = item },
                        icon = { Icon(item.icon, null) }, label = { Text(item.title) })
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val body = Modifier.widthIn(max = 650.dp).fillMaxWidth()
            when {
                catalog == null || learning == null -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (model.error != null && !model.busy) {
                        Text(requireNotNull(model.error))
                        TextButton(onClick = model::refresh) { Text("重试") }
                    } else CircularProgressIndicator()
                }
                round != null -> if (round.card == null) {
                    Summary(body, round, model::closeRound)
                } else key(round.card!!.attemptId) { Quiz(body, round, model) }
                detail != null -> catalog.wordsById[detail]?.let { word ->
                    key(word.id) { WordDetail(body, word, learning, model, ::openWord) }
                }
                mistake != null -> catalog.sensesById[mistake]?.let { sense ->
                    MistakeDetail(body, sense, catalog.forMistake(sense.id, learning.progress[sense.id]?.mistakeId), model)
                }
                settings -> Page(body) {
                    ListItem(headlineContent = { Text("自动显示中文辅助") },
                        supportingContent = { Text("答题后显示已收录的中文释义和例句翻译。") },
                        trailingContent = { Switch(model.chinese, model::changeChinesePreference, modifier = Modifier.semantics {
                            contentDescription = "自动显示中文辅助"
                        }) })
                }
                tab == Tab.Practice -> Practice(body, learning, model)
                tab == Tab.Review -> Review(body, learning, model) { mistake = it }
                else -> Library(body, catalog, learning, query, { query = it }, favoritesOnly,
                    { favoritesOnly = !favoritesOnly }, ::openWord)
            }
        }
    }
}

@Composable private fun Page(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
        .padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable private fun Heading(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold)
}

@Composable private fun Secondary(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun Tile(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable private fun Practice(modifier: Modifier, learning: Learning, model: WordNextModel) {
    val planner = model.planner()
    val due = planner.due(learning.progress, model.day).size
    val new = planner.newSenses(learning.progress).size
    val count = (due + new).coerceAtMost(10)
    val next = planner.nextDate(learning.progress)
    Page(modifier) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("今日练习", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold)
                Text(when {
                    count == 0 && next != null -> "下次复习 $next"
                    count == 0 -> "今天已练完"
                    else -> "$count 道题 · ${due.coerceAtMost(count)} 个到期义项"
                })
                Spacer(Modifier.height(4.dp))
                if (count > 0) Button(onClick = { model.start(Mode.TODAY) }, enabled = !model.busy) {
                    Text("开始练习")
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
                }
            }
        }
        Heading("专项练习")
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column {
                val kinds = requireNotNull(model.catalog).practiceKinds
                kinds.forEachIndexed { index, kind ->
                    ListItem(
                        modifier = Modifier.clickable(enabled = !model.busy) { model.start(Mode.SPECIAL, kind) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(kind.title) },
                        leadingContent = { Icon(kind.icon, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp)) }
                    )
                    if (index != kinds.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                }
            }
        }
        Heading("最近 7 天")
        Tile {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Metric(Modifier.weight(1f), learning.total.toString(), "已作答")
                Metric(Modifier.weight(1f), fraction(learning.correct, learning.objective), "客观题正确率")
            }
            Secondary("客观题答对 ${learning.correct} / ${learning.objective}")
            val peak = learning.week.maxOf { it.total }.coerceAtLeast(1)
            learning.week.forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("${entry.day.monthValue}/${entry.day.dayOfMonth}", Modifier.widthIn(min = 42.dp),
                        style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { entry.total.toFloat() / peak }, Modifier.weight(1f))
                    Text(entry.total.toString(), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable private fun Metric(modifier: Modifier, amount: String, label: String) {
    Column(modifier) {
        Text(amount, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Secondary(label)
    }
}

@Composable private fun Review(modifier: Modifier, learning: Learning, model: WordNextModel, open: (String) -> Unit) {
    val planner = model.planner()
    val due = planner.due(learning.progress, model.day)
    val mistakes = planner.mistakes(learning.progress)
    Page(modifier) {
        Tile {
            Heading("到期复习")
            if (due.isEmpty()) {
                Secondary(planner.nextDate(learning.progress)?.let { "下次复习 $it" } ?: "完成今日练习后会安排复习。")
            } else {
                Secondary("${due.size} 个义项待复习")
                Button(onClick = { model.start(Mode.DUE) }, enabled = !model.busy) { Text("开始复习") }
            }
        }
        Heading("最近错题")
        if (mistakes.isEmpty()) Secondary("还没有错题。") else {
            OutlinedButton(onClick = { model.start(Mode.MISTAKES) }, enabled = !model.busy) { Text("重练错题") }
            mistakes.forEach { sense ->
                ListItem(modifier = Modifier.clickable { open(sense.id) },
                    headlineContent = { Text(sense.word, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(sense.definition) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp)) })
            }
        }
    }
}

@Composable private fun Library(modifier: Modifier, catalog: Catalog, learning: Learning, query: String,
    search: (String) -> Unit, favorites: Boolean, filter: () -> Unit, open: (String) -> Unit) {
    val words = remember(catalog, learning.favorites, query, favorites) {
        catalog.words.filter { it.text.contains(query.trim(), ignoreCase = true) && (!favorites || it.id in learning.favorites) }
            .sortedBy { it.text }
    }
    Column(modifier.fillMaxHeight().padding(horizontal = 18.dp)) {
        OutlinedTextField(value = query, onValueChange = search, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("搜索英文词头") }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.isNotEmpty()) {{ IconButton(onClick = { search("") }) { Icon(Icons.Default.Close, "清除搜索") } }} else null)
        FilterChip(selected = favorites, onClick = filter, label = { Text("仅看收藏") },
            leadingIcon = { Icon(Icons.Default.BookmarkBorder, null, Modifier.size(18.dp)) })
        if (words.isEmpty()) Secondary(if (favorites && query.isBlank()) "还没有收藏的词条。" else "没有找到匹配的词条。")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(words, key = { it.id }) { word ->
                ListItem(modifier = Modifier.clickable { open(word.id) },
                    headlineContent = { Text(word.text, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text("${word.senses.size} 个义项") },
                    trailingContent = { Icon(if (word.id in learning.favorites) Icons.Default.Bookmark else Icons.AutoMirrored.Filled.ArrowForward,
                        if (word.id in learning.favorites) "已收藏" else null, Modifier.size(18.dp)) })
                HorizontalDivider()
            }
        }
    }
}

@Composable private fun WordDetail(modifier: Modifier, word: Word, learning: Learning, model: WordNextModel, openWord: (String) -> Unit) {
    var levelId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = word.senses.firstOrNull { it.id == levelId }
    if (editing != null) {
        var level by rememberSaveable(editing.id) { mutableIntStateOf(learning.progress[editing.id]?.level ?: 0) }
        AlertDialog(onDismissRequest = { levelId = null }, title = { Text("设置掌握等级") },
            text = {
                Column {
                    for (value in 0..7) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { level = value },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = level == value, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
                        Text(if (value == 0) "0 · 未掌握" else "$value 级 · ${Scheduler.intervals[value]} 天后复习")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { model.setLevel(editing, level); levelId = null }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { levelId = null }) { Text("取消") } })
    }
    Page(modifier) {
        Text(word.text, Modifier.semantics { heading() }, style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold)
        word.senses.forEach { sense ->
            val state = learning.progress[sense.id]
            Tile {
                Secondary(sense.part)
                LinkedDefinition(sense.definition, word, requireNotNull(model.catalog), openWord)
                Text(sense.example)
                Chinese(sense, model.chinese)
                OutlinedButton(enabled = !model.busy, onClick = { levelId = sense.id }) {
                    Text("掌握等级 ${state?.level ?: 0} / 7")
                }
                state?.due?.let { Secondary("下次复习 $it") }
            }
        }
        if (word.phrases.isNotEmpty()) Heading("常见搭配")
        word.phrases.forEach { phrase ->
            Tile {
                Text(phrase.text, fontWeight = FontWeight.Bold)
                Secondary(phrase.meaning)
                Text(phrase.example)
                if (model.chinese && phrase.chinese.isNotBlank()) Secondary(phrase.chinese)
            }
        }
    }
}

@Composable private fun Chinese(sense: Sense, defaultOpen: Boolean) {
    if (sense.chinese.isBlank() && sense.translation.isBlank()) return
    var expanded by rememberSaveable(sense.id, defaultOpen) { mutableStateOf(defaultOpen) }
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起中文辅助" else "显示中文辅助") }
    if (expanded) {
        if (sense.chinese.isNotBlank()) Secondary(sense.chinese)
        if (sense.translation.isNotBlank()) Secondary(sense.translation)
    }
}

@Composable private fun QuizChinese(card: Card, question: Question, catalog: Catalog, defaultOpen: Boolean) {
    val translation = card.sense.translation.takeIf { question.sentence == card.sense.example && it.isNotBlank() }
    val options = card.choices.mapIndexedNotNull { index, choice ->
        catalog.choiceTranslation(question, choice)?.let { ('A' + index) to it }
    }
    if (translation == null && options.isEmpty()) return
    var expanded by rememberSaveable(card.attemptId, defaultOpen) { mutableStateOf(defaultOpen) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "收起中文辅助" else "显示中文辅助")
    }
    if (expanded) {
        translation?.let { Secondary("题干译文 · $it") }
        if (options.isNotEmpty()) Secondary("选项释义")
        options.forEach { (letter, meaning) -> Secondary("$letter · $meaning") }
    }
}

@Composable private fun MistakeDetail(modifier: Modifier, sense: Sense, question: Question?, model: WordNextModel) {
    Page(modifier) {
        Heading(sense.word)
        if (question != null) Tile {
            Secondary(question.type.title)
            Text(question.sentence, style = MaterialTheme.typography.titleLarge)
            Text(question.correct, fontWeight = FontWeight.SemiBold)
            Text(question.explanation)
            Chinese(sense, model.chinese)
        }
        Button(enabled = !model.busy, onClick = { model.start(Mode.MISTAKES, senseId = sense.id) }) { Text("重练这道题") }
    }
}

@Composable private fun Quiz(modifier: Modifier, round: Round, model: WordNextModel) {
    val card = requireNotNull(round.card)
    val question = card.question
    val feedback = round.feedback
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var listened by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(feedback) { if (feedback != null) scroll.animateScrollTo(scroll.maxValue) }
    Column(modifier.fillMaxHeight().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Secondary("${round.index + 1} / ${round.cards.size}")
            Secondary(when (round.mode) {
                Mode.TODAY -> "今日练习"
                Mode.DUE -> "到期复习"
                Mode.SPECIAL -> "专项练习"
                Mode.MISTAKES -> "错题重练"
            })
        }
        LinearProgressIndicator(progress = { (round.index + if (feedback != null) 1f else 0f) / round.cards.size },
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (question == null) {
                Tile {
                    Text(card.sense.word, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                    Text(card.sense.example, style = MaterialTheme.typography.titleLarge)
                    if (round.flipped) {
                        HorizontalDivider()
                        Secondary(card.sense.part)
                        Text(card.sense.definition, fontWeight = FontWeight.SemiBold)
                        model.catalog?.wordsById?.get(card.sense.wordId)?.phrases.orEmpty().forEach { phrase ->
                            Text(phrase.text, fontWeight = FontWeight.SemiBold)
                            Secondary(phrase.meaning)
                        }
                        Chinese(card.sense, model.chinese)
                    }
                }
            } else {
                Tile {
                    Text(when (card.kind) {
                        Kind.MEANING -> "Choose the meaning of the highlighted word."
                        Kind.CONTEXT -> "Choose the best word to complete the sentence."
                        Kind.COLLOCATION -> "Choose the word that completes the expression."
                        else -> "Listen and choose the meaning of the target word."
                    }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    if (card.kind != Kind.LISTENING || feedback != null) {
                        val sentence = if (feedback == null) question.prompt else question.sentence
                        val highlight = if (card.kind == Kind.MEANING) question.target else if (feedback == null) "____" else ""
                        Text(markTarget(sentence, highlight, MaterialTheme.colorScheme.primary),
                            style = MaterialTheme.typography.headlineSmall)
                    }
                    question.audio?.let { path ->
                        Text(question.target, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        val failed = model.playback == Playback.FAILED
                        if (failed) Text("无法播放这段音频。", color = MaterialTheme.colorScheme.error)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(enabled = model.playback != Playback.PLAYING, onClick = {
                                listened = true; model.play(path)
                            }) {
                                Icon(Icons.Default.VolumeUp, null, Modifier.size(19.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(when {
                                    failed -> "重试播放"
                                    model.playback == Playback.PLAYING -> "正在播放"
                                    listened -> "重听"
                                    else -> "播放句子"
                                })
                            }
                            if (failed && feedback == null) TextButton(onClick = { model.next(skip = true) }) { Text("跳过") }
                        }
                    }
                }
                card.choices.forEachIndexed { index, choice ->
                    val chosen = selected == choice
                    val correct = feedback != null && question.correct == choice
                    val wrong = feedback != null && chosen && !feedback.correct
                    val tone = when {
                        correct -> MaterialTheme.colorScheme.primaryContainer
                        wrong -> MaterialTheme.colorScheme.errorContainer
                        chosen -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surface
                    }
                    OutlinedCard(onClick = { if (feedback == null) selected = choice },
                        modifier = Modifier.fillMaxWidth(), enabled = feedback == null && !model.busy,
                        colors = CardDefaults.outlinedCardColors(containerColor = tone, disabledContainerColor = tone,
                            disabledContentColor = MaterialTheme.colorScheme.onSurface)) {
                        Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (correct || wrong) Icon(if (correct) Icons.Default.Check else Icons.Default.Close,
                                if (correct) "正确答案" else "你的错误选项", Modifier.size(20.dp))
                            else Text(('A' + index).toString(), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary)
                            Text(choice, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (feedback == null) RadioButton(selected = chosen, onClick = null)
                        }
                    }
                }
                if (feedback != null) Tile {
                    Text(if (feedback.correct) "答对了" else "再看一遍", fontWeight = FontWeight.Bold)
                    Text(question.explanation, style = MaterialTheme.typography.bodyLarge)
                    QuizChinese(card, question, requireNotNull(model.catalog), model.chinese)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (question == null && round.flipped) {
                OutlinedButton(enabled = !model.busy, modifier = Modifier.weight(1f),
                    onClick = { model.answer(remembered = false) }) { Text("再练") }
                Button(enabled = !model.busy, modifier = Modifier.weight(1f),
                    onClick = { model.answer(remembered = true) }) { Text("记得") }
            } else {
                val allowAnswer = question == null || feedback != null || (
                    selected != null && (question.audio == null || listened && model.playback == Playback.IDLE))
                Button(enabled = !model.busy && allowAnswer, modifier = Modifier.fillMaxWidth(), onClick = {
                    when {
                        question == null -> model.flip()
                        feedback != null -> model.next()
                        else -> model.answer(selected)
                    }
                }) { Text(when {
                    question == null -> "翻面"
                    feedback == null -> "提交答案"
                    round.index == round.cards.lastIndex -> "查看结果"
                    else -> "下一题"
                }) }
            }
        }
    }
}

private fun markTarget(sentence: String, target: String, color: Color) = buildAnnotatedString {
    val pattern = if (target == "____") Regex("____") else
        Regex("\\b" + Regex.escape(target.removeSuffix("e")) + "[A-Za-z]*\\b", RegexOption.IGNORE_CASE)
    val match = if (target.isBlank()) null else pattern.find(sentence)
    if (match == null) append(sentence) else {
        append(sentence.substring(0, match.range.first))
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(match.value) }
        append(sentence.substring(match.range.last + 1))
    }
}

@Composable private fun Summary(modifier: Modifier, round: Round, close: () -> Unit) {
    val objective = round.results.filter { it.card.kind != Kind.FLASH }
    val flash = round.results.filter { it.card.kind == Kind.FLASH }
    val misses = objective.filterNot { it.correct }
    Page(modifier) {
        Heading("练习完成")
        Tile {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric(Modifier.weight(1f), objective.size.toString(), "客观题作答")
                Metric(Modifier.weight(1f), (objective.size - misses.size).toString(), "答对")
                Metric(Modifier.weight(1f), fraction(objective.size - misses.size, objective.size), "正确率")
            }
            if (flash.isNotEmpty()) Secondary("闪卡自评 · 记得 ${flash.count { it.correct }} · 再练 ${flash.count { !it.correct }}")
            if (round.skipped > 0) Secondary("已跳过 ${round.skipped} 题")
        }
        if (misses.isNotEmpty()) Heading("本轮错题")
        misses.forEach { result ->
            val question = requireNotNull(result.card.question)
            Tile {
                Text(question.sentence, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                result.choice?.let { Secondary("你的选择 · $it") }
                Text("正确答案 · ${question.correct}")
                Secondary(question.explanation)
            }
        }
        Button(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("完成") }
    }
}
