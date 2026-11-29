package com.codex.juris.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.data.Prefs
import com.codex.juris.data.SearchEngine
import com.codex.juris.data.SearchHit
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    repo: LawRepository,
    prefs: Prefs,
    onOpenArticle: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var exact by rememberSaveable { mutableStateOf(false) }
    var scopeUid by rememberSaveable { mutableStateOf<String?>(null) }
    var norms by remember { mutableStateOf<List<Norm>>(emptyList()) }
    var results by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(prefs.history) }
    var touched by remember { mutableStateOf(false) }

    val scope = norms.firstOrNull { it.uid == scopeUid }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) { norms = repo.norms() }

    LaunchedEffect(query, exact, scopeUid) {
        if (query.trim().length < 2) {
            results = emptyList(); searching = false; return@LaunchedEffect
        }
        searching = true
        delay(200)
        results = repo.search(query, scopeUid, exact)
        searching = false
        touched = true
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Cj.Surface),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)
    ) {
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Pesquisa",
                    fontFamily = Cj.Sans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 30.sp,
                    lineHeight = 36.sp,
                    color = Cj.OnSurface
                )

                // M3 pill search field
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Cj.SurfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Search, null, tint = Cj.Primary, modifier = Modifier.size(22.dp))
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f).focusRequester(focusRequester),
                            placeholder = { Text("Pesquisar artigos, termos ou número...", color = Cj.OnSurfaceVariant, fontSize = 14.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                prefs.pushHistory(query); history = prefs.history; focusManager.clearFocus()
                            }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                cursorColor = Cj.Primary,
                                focusedTextColor = Cj.OnSurface,
                                unfocusedTextColor = Cj.OnSurface
                            )
                        )
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Filled.Close, "Limpar", tint = Cj.OnSurfaceVariant,
                                modifier = Modifier.size(20.dp).clickable { query = "" }
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (touched && query.trim().length >= 2) "${results.size} resultados" else "Busca offline na base local",
                        fontFamily = Cj.Sans, fontSize = 12.sp, color = Cj.OnSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Surface(shape = RoundedCornerShape(999.dp), color = Cj.SurfaceContainerLow) {
                        Text(
                            if (touched && query.trim().length >= 2)
                                SearchEngine.descricao(SearchEngine.modo(query))
                            else "FTS local",
                            fontSize = 11.sp, color = Cj.Primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // Filter chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChipM3("Toda a base", scope == null, null) { scopeUid = null }
                    norms.forEach { norm ->
                        FilterChipM3(norm.shortName, scope?.uid == norm.uid, null) { scopeUid = norm.uid }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChipM3("Termo exato", exact, null) { exact = !exact }
                    if (!exact) {
                        Text("Use \"aspas\" para expressão exata", fontSize = 11.sp, color = Cj.Outline)
                    }
                }
            }
        }

        when {
            query.trim().length < 2 -> {
                if (history.isNotEmpty()) {
                    item { RecentHeader { prefs.history = emptyList(); history = emptyList() } }
                    items(history, key = { "h:$it" }) { item ->
                        RecentItem(item, onClick = { query = item }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                } else {
                    item { EmptyM3("Pesquise na legislação", "Busque por termo livre, número de artigo ou lei (ex.: 15.487/2026).") }
                }
            }
            searching -> {
                item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cj.Primary, strokeWidth = 2.dp) } }
            }
            results.isEmpty() && touched -> {
                item { EmptyM3("Nenhum resultado", "Tente remover operadores, usar um radical ou ampliar o escopo.") }
            }
            else -> {
                items(results, key = { it.article.uid }) { hit ->
                    ResultCardM3(
                        hit = hit,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        onOpen = {
                            prefs.pushHistory(query); history = prefs.history; onOpenArticle(hit.article.uid)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChipM3(label: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) Cj.SecondaryContainer else Cj.SurfaceContainer,
        border = if (selected) null else BorderStroke(1.dp, Cj.OutlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) Icon(icon, null, tint = if (selected) Cj.OnSurface else Cj.OnSurfaceVariant, modifier = Modifier.size(16.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (selected) Cj.OnSurface else Cj.OnSurfaceVariant)
        }
    }
}

@Composable
private fun ResultCardM3(hit: SearchHit, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Cj.SurfaceContainer,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(999.dp), color = Cj.SecondaryContainer) {
                    Text(hit.shortName, fontSize = 11.sp, color = Cj.OnSecondaryContainer, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
                Text(hit.normTitle, fontSize = 11.sp, color = Cj.Outline, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            Text(hit.article.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Cj.Primary)
            if (hit.relation.isNotBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(shape = RoundedCornerShape(999.dp), color = Cj.SurfaceContainerHigh) {
                        Text(
                            hit.relation,
                            fontSize = 11.sp,
                            color = if (hit.confidence == "BAIXA") Cj.Secondary else Cj.Primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(hit.kind.label, fontSize = 10.sp, color = Cj.Outline)
                }
            }
            Text(hit.snippet, fontSize = 14.sp, lineHeight = 22.sp, color = Cj.OnSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(onClick = onOpen, shape = RoundedCornerShape(999.dp), color = Cj.PrimaryContainer) {
                    Text("Abrir no Leitor", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnPrimaryContainer, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun RecentHeader(onClear: () -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Search, null, tint = Cj.Secondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Consultas Recentes", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Cj.OnSurface)
        Spacer(Modifier.weight(1f))
        Text("Limpar histórico", fontSize = 12.sp, color = Cj.Outline, modifier = Modifier.clickable(onClick = onClear))
    }
}

@Composable
private fun RecentItem(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Cj.SurfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(shape = CircleShape, color = Cj.SurfaceContainerHighest, modifier = Modifier.size(32.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Search, null, tint = Cj.OnSurfaceVariant, modifier = Modifier.size(16.dp)) }
            }
            Spacer(Modifier.width(12.dp))
            Text(text, fontSize = 15.sp, color = Cj.OnSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("↖", color = Cj.Outline, fontSize = 14.sp)
        }
    }
}

@Composable
private fun EmptyM3(title: String, body: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(shape = CircleShape, color = Cj.SurfaceContainerHigh, modifier = Modifier.size(64.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Search, null, tint = Cj.Primary, modifier = Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
        Text(body, fontSize = 13.sp, lineHeight = 20.sp, color = Cj.OnSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
