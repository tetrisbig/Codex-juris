package com.codex.juris.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.Article
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.data.Prefs
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.IconAction
import com.codex.juris.ui.LawText
import com.codex.juris.ui.MetaBadge
import com.codex.juris.ui.TtsController
import com.codex.juris.ui.normalizeArticleNumber
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun ReaderScreen(
    repo: LawRepository,
    prefs: Prefs,
    normUid: String,
    initialArticleUid: String?,
    onBack: () -> Unit,
    onOpenArticle: (String) -> Unit,
    onCompare: (String) -> Unit,
    onShare: (String) -> Unit,
    onOpenJuris: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val tts = remember { TtsController(context) }

    var norm by remember { mutableStateOf<Norm?>(null) }
    var articles by remember { mutableStateOf<List<Article>>(emptyList()) }
    var noteCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var bookmarks by remember { mutableStateOf<Set<String>>(emptySet()) }

    var fontSize by remember { mutableIntStateOf(prefs.fontSize) }
    var serif by remember { mutableStateOf(prefs.serif) }

    var showJump by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var jumpError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }

    LaunchedEffect(normUid) {
        norm = repo.norm(normUid)
        articles = repo.articles(normUid)
        noteCounts = repo.noteCounts(normUid)
        bookmarks = repo.bookmarks(normUid)
    }

    LaunchedEffect(articles, initialArticleUid) {
        if (articles.isEmpty()) return@LaunchedEffect
        val target = initialArticleUid
            ?.let { uid -> articles.indexOfFirst { it.uid == uid } }
            ?.takeIf { it > 0 } ?: 0
        if (target > 0) listState.scrollToItem(target)
    }

    LaunchedEffect(articles, listState) {
        if (articles.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .debounce(700)
            .collect { index ->
                articles.getOrNull(index)?.let { repo.saveReading(normUid, it.uid) }
            }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Barra superior
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 12.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconAction(Icons.Filled.ArrowBack, "Voltar", onBack)
                if (norm != null) {
                    MetaBadge(norm!!.shortName)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        norm!!.title,
                        fontSize = 12.sp,
                        color = Cj.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }

            // Barra de leitura
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Cj.SurfaceContainer,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Row {
                        SegmentButton("Serif", serif) {
                            serif = true
                            prefs.serif = true
                        }
                        SegmentButton("Sans", !serif) {
                            serif = false
                            prefs.serif = false
                        }
                    }
                }

                Spacer(Modifier.size(8.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Cj.SurfaceContainer,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "A−",
                            fontSize = 12.sp,
                            color = Cj.OnSurfaceVariant,
                            modifier = Modifier
                                .clickable {
                                    fontSize = (fontSize - 2).coerceAtLeast(15)
                                    prefs.fontSize = fontSize
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                        )
                        Text(
                            "$fontSize",
                            fontFamily = Cj.Mono,
                            fontSize = 9.sp,
                            color = Cj.Primary
                        )
                        Text(
                            "A+",
                            fontSize = 12.sp,
                            color = Cj.OnSurfaceVariant,
                            modifier = Modifier
                                .clickable {
                                    fontSize = (fontSize + 2).coerceAtMost(23)
                                    prefs.fontSize = fontSize
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                Surface(
                    modifier = Modifier.clickable {
                        val index = listState.firstVisibleItemIndex
                        val current = articles.getOrNull(index)
                        if (tts.speaking) {
                            tts.stop()
                        } else if (current != null) {
                            tts.speak("${current.label}. ${current.text}")
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = if (tts.speaking) Cj.Secondary else Cj.Primary
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (tts.speaking) Icons.Filled.Close else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = if (tts.speaking) Cj.Surface else androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.size(5.dp))
                        Text(
                            if (tts.speaking) "Parar" else "Ouvir",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tts.speaking) Cj.Surface else androidx.compose.ui.graphics.Color.White
                        )
                    }
                }
            }

            CjDivider()

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ProcessosRelacionadosResumo(
                        repo = repo,
                        normUid = normUid,
                        onOpenArea = onOpenJuris
                    )
                }
                itemsIndexed(articles, key = { _, article -> article.uid }) { index, article ->
                    val previous = articles.getOrNull(index - 1)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (previous == null || previous.divisionPath != article.divisionPath) {
                            Text(
                                article.divisionLabel.uppercase(),
                                fontFamily = Cj.Mono,
                                fontSize = 9.sp,
                                letterSpacing = 0.6.sp,
                                color = Cj.Secondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = if (index == 0) 0.dp else 8.dp)
                            )
                        }
                        ArticleBlock(
                            article = article,
                            fontSize = fontSize,
                            serif = serif,
                            noteCount = noteCounts[article.uid] ?: 0,
                            bookmarked = bookmarks.contains(article.uid),
                            onOpen = { onOpenArticle(article.uid) },
                            onBookmark = {
                                val on = !bookmarks.contains(article.uid)
                                bookmarks = if (on) bookmarks + article.uid else bookmarks - article.uid
                                scope.launch { repo.setBookmark(article.uid, on) }
                            },
                            onCompare = { onCompare(article.uid) },
                            onShare = { onShare(article.uid) }
                        )
                    }
                }

                if (articles.isEmpty()) {
                    item {
                        Text(
                            "Nenhum artigo reconhecido nesta norma.",
                            fontSize = 12.sp,
                            color = Cj.OnSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                jumpInput = ""
                jumpError = null
                showJump = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 18.dp),
            containerColor = Cj.Primary,
            contentColor = androidx.compose.ui.graphics.Color.White,
            shape = RoundedCornerShape(28.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(7.dp))
                Text("Ir para Art.", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showJump) {
        AlertDialog(
            onDismissRequest = { showJump = false },
            containerColor = Cj.SurfaceHigh,
            titleContentColor = Cj.OnSurface,
            textContentColor = Cj.OnSurfaceVariant,
            title = { Text("Ir para artigo", fontFamily = Cj.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Digite o número do artigo nesta norma.", fontSize = 12.sp)
                    OutlinedTextField(
                        value = jumpInput,
                        onValueChange = {
                            jumpInput = it
                            jumpError = null
                        },
                        singleLine = true,
                        placeholder = { Text("927", fontSize = 13.sp) },
                        isError = jumpError != null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Cj.Primary,
                            unfocusedBorderColor = Cj.Outline,
                            focusedTextColor = Cj.OnSurface,
                            unfocusedTextColor = Cj.OnSurface,
                            cursorColor = Cj.Primary
                        )
                    )
                    jumpError?.let {
                        Text(it, fontSize = 11.sp, color = Cj.Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val number = normalizeArticleNumber(jumpInput)
                    val index = articles.indexOfFirst { it.number == number }
                    if (index >= 0) {
                        showJump = false
                        scope.launch { listState.animateScrollToItem(index) }
                    } else {
                        jumpError = "Artigo $number não encontrado nesta norma."
                    }
                }) {
                    Text("Ir", color = Cj.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJump = false }) {
                    Text("Cancelar", color = Cj.OnSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun SegmentButton(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = if (selected) Cj.Primary else Cj.SurfaceContainer,
        shape = RoundedCornerShape(7.dp)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            fontFamily = Cj.Serif,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) androidx.compose.ui.graphics.Color.White else Cj.OnSurfaceVariant
        )
    }
}

@Composable
private fun ArticleBlock(
    article: Article,
    fontSize: Int,
    serif: Boolean,
    noteCount: Int,
    bookmarked: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
    onCompare: () -> Unit,
    onShare: () -> Unit
) {
    CjCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    article.label,
                    fontFamily = Cj.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = Cj.Secondary
                )
                Spacer(Modifier.weight(1f))
                if (noteCount > 0) {
                    Text(
                        "$noteCount ${if (noteCount == 1) "nota" else "notas"}",
                        fontFamily = Cj.Mono,
                        fontSize = 9.sp,
                        color = Cj.OnSurfaceVariant
                    )
                    Spacer(Modifier.size(6.dp))
                }
                Icon(
                    if (bookmarked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Favoritar",
                    tint = if (bookmarked) Cj.Secondary else Cj.OnSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onBookmark)
                )
            }

            LawText(
                text = article.text,
                fontSize = fontSize,
                serif = serif
            )

            CjDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Anotar",
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant,
                    modifier = Modifier
                        .clickable(onClick = onOpen)
                        .padding(end = 14.dp, top = 2.dp, bottom = 2.dp)
                )
                Text(
                    "Comparar",
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant,
                    modifier = Modifier
                        .clickable(onClick = onCompare)
                        .padding(end = 14.dp, top = 2.dp, bottom = 2.dp)
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Filled.Share,
                    contentDescription = "Compartilhar",
                    tint = Cj.OnSurfaceVariant,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable(onClick = onShare)
                )
            }
        }
    }
}
