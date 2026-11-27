package com.codex.juris.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.data.Prefs
import com.codex.juris.data.SearchHit
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjChip
import com.codex.juris.ui.EmptyState
import com.codex.juris.ui.MetaBadge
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

    LaunchedEffect(Unit) {
        norms = repo.norms()
        focusRequester.requestFocus()
    }

    LaunchedEffect(query, exact, scopeUid) {
        if (query.trim().length < 2) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(200)
        results = repo.search(query, scopeUid, exact)
        searching = false
        touched = true
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Pesquisa",
                    fontFamily = Cj.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = Cj.OnSurface
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${norms.sumOf { it.articleCount }} ARTIGOS",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    color = Cj.Secondary
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                singleLine = true,
                placeholder = {
                    Text(
                        "Termo, artigo ou expressão…",
                        fontSize = 13.sp,
                        color = Cj.OnSurfaceVariant.copy(alpha = 0.8f)
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = Cj.Primary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        Icon(
                            Icons.Filled.Clear,
                            contentDescription = "Limpar",
                            tint = Cj.OnSurfaceVariant,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { query = "" }
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    prefs.pushHistory(query)
                    history = prefs.history
                    focusManager.clearFocus()
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Cj.Primary,
                    unfocusedBorderColor = Cj.Outline,
                    focusedContainerColor = Cj.SurfaceContainer,
                    unfocusedContainerColor = Cj.SurfaceContainer,
                    focusedTextColor = Cj.OnSurface,
                    unfocusedTextColor = Cj.OnSurface,
                    cursorColor = Cj.Primary
                )
            )

            // Escopo
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CjChip("Toda a base", scope == null) { scopeUid = null }
                norms.forEach { norm ->
                    CjChip(norm.shortName, scope?.uid == norm.uid) { scopeUid = norm.uid }
                }
            }

            // Filtros
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CjChip("Termo exato", exact) { exact = !exact }
                Text(
                    "Use \"aspas\" para expressão exata e E / OU entre termos.",
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant,
                    lineHeight = 14.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            // Histórico
            if (query.isBlank() && history.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "RECENTES",
                        fontFamily = Cj.Mono,
                        fontSize = 9.sp,
                        letterSpacing = 0.6.sp,
                        color = Cj.OnSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Limpar",
                        fontSize = 10.sp,
                        color = Cj.Primary,
                        modifier = Modifier.clickable {
                            prefs.history = emptyList()
                            history = emptyList()
                        }
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    history.forEach { item ->
                        CjChip(item, false) { query = item }
                    }
                }
            }
        }

        Spacer(Modifier.size(10.dp))

        when {
            query.trim().length < 2 -> {
                EmptyState(
                    title = "Pesquise na legislação",
                    body = "Busque por termo livre, por número de artigo (ex.: 927) ou por expressão entre aspas."
                )
            }

            searching -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Cj.Primary, strokeWidth = 2.dp)
                }
            }

            results.isEmpty() && touched -> {
                EmptyState(
                    title = "Nenhum resultado",
                    body = "Tente remover operadores, usar um radical (usucapi) ou ampliar o escopo da base."
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text(
                            "${results.size} ${if (results.size == 1) "resultado" else "resultados"}",
                            fontFamily = Cj.Mono,
                            fontSize = 9.sp,
                            color = Cj.OnSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                    items(results, key = { it.article.uid }) { hit ->
                        SearchResultCard(hit) {
                            prefs.pushHistory(query)
                            history = prefs.history
                            onOpenArticle(hit.article.uid)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(hit: SearchHit, onClick: () -> Unit) {
    CjCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetaBadge(hit.shortName)
                Spacer(Modifier.size(6.dp))
                Text(
                    hit.article.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.OnSurface
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Filled.ArrowForward,
                    contentDescription = null,
                    tint = Cj.OnSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                hit.snippet,
                fontFamily = Cj.Serif,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Cj.OnSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                hit.normTitle,
                fontFamily = Cj.Mono,
                fontSize = 9.sp,
                color = Cj.OnSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
