package com.codex.juris.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LastRead
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjChip
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.IconAction
import com.codex.juris.ui.MetaBadge
import com.codex.juris.ui.SectionTitle
import com.codex.juris.ui.formatDateTime
import com.codex.juris.ui.formatIsoDate
import com.codex.juris.ui.theme.Cj

private val filters = listOf("Todos", "Constituição", "Códigos", "Sociais")

private fun matchesFilter(norm: Norm, filter: String): Boolean = when (filter) {
    "Constituição" -> norm.type == "constitution"
    "Códigos" -> norm.type == "code" &&
        norm.shortName in setOf("CC", "CPC", "CP", "CTN")
    "Sociais" -> norm.shortName in setOf("CLT", "CDC", "ECA")
    else -> true
}

@Composable
fun HubScreen(
    repo: LawRepository,
    onOpenNorm: (String, String?) -> Unit,
    onOpenArticle: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenProfile: () -> Unit
) {
    var norms by remember { mutableStateOf<List<Norm>>(emptyList()) }
    var last by remember { mutableStateOf<LastRead?>(null) }
    var filter by rememberSaveable { mutableStateOf("Todos") }

    LaunchedEffect(Unit) {
        norms = repo.norms()
        last = repo.lastRead()
    }

    val filtered = remember(norms, filter) {
        norms.filter { matchesFilter(it, filter) }
    }
    val featured = norms.firstOrNull { it.type == "constitution" }
    val showFeatured = featured != null && (filter == "Todos" || filter == "Constituição")
    val cards = filtered.filter { it.uid != featured?.uid || !showFeatured }
    val totalArticles = norms.sumOf { it.articleCount }
    val snapshot = norms.firstOrNull { it.retrieved.isNotBlank() }?.retrieved.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Cabeçalho
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Cj.SurfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, Cj.Outline)
            ) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        tint = Cj.Primary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Codex Juris",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.OnSurface
                )
                Text(
                    "VADE MECUM DIGITAL",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.8.sp,
                    color = Cj.OnSurfaceVariant
                )
            }
            IconAction(Icons.Filled.Search, "Pesquisar", onSearch)
            IconAction(Icons.Filled.Favorite, "Anotações", onOpenNotes)
            Surface(
                modifier = Modifier
                    .size(34.dp)
                    .clickable(onClick = onOpenProfile),
                shape = CircleShape,
                color = Cj.Primary.copy(alpha = 0.18f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Cj.Primary.copy(alpha = 0.4f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        "CJ",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Cj.Primary
                    )
                }
            }
        }

        // Status da base
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(6.dp)
                    .background(Cj.Success, CircleShape)
            )
            Spacer(Modifier.size(7.dp))
            Text(
                "LawCodex/br · base local",
                fontSize = 11.sp,
                color = Cj.OnSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${norms.size} NORMAS",
                fontFamily = Cj.Mono,
                fontSize = 9.sp,
                color = Cj.Secondary
            )
        }

        // Título
        Column {
            Text(
                buildAnnotatedString {
                    append("Vade Mecum ")
                    withStyle(SpanStyle(color = Cj.Primary)) { append("Digital") }
                },
                fontFamily = Cj.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 27.sp,
                color = Cj.OnSurface
            )
            Text(
                "Consulta à legislação federal compilada, com leitura offline.",
                fontSize = 12.sp,
                color = Cj.OnSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // Busca
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSearch),
            shape = RoundedCornerShape(12.dp),
            color = Cj.SurfaceContainer,
            border = androidx.compose.foundation.BorderStroke(1.dp, Cj.Outline)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = Cj.OnSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.size(9.dp))
                Text(
                    "Buscar artigo, lei ou termo…",
                    fontSize = 12.sp,
                    color = Cj.OnSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Base offline
        CjCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = Cj.Secondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Base offline completa",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Cj.OnSurface
                    )
                    Text(
                        if (snapshot.isBlank()) "$totalArticles artigos · base local"
                        else "$totalArticles artigos · Planalto ${formatIsoDate(snapshot)}",
                        fontSize = 10.sp,
                        color = Cj.OnSurfaceVariant
                    )
                }
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = Cj.Success,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Filtros
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filters.forEach { item ->
                CjChip(text = item, selected = filter == item, onClick = { filter = item })
            }
        }

        // Destaque: Constituição
        if (featured != null && showFeatured) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenNorm(featured.uid, null) },
                shape = RoundedCornerShape(18.dp),
                color = Cj.SurfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, Cj.Outline)
            ) {
                Box(
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(Cj.SurfaceHigh, Cj.SurfaceContainer)
                        )
                    )
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                MetaBadge(
                                    text = "${featured.shortName} · NORMA FUNDAMENTAL",
                                    color = Cj.Secondary
                                )
                                Text(
                                    featured.title,
                                    fontFamily = Cj.Serif,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = Cj.OnSurface,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                                Text(
                                    featured.ementa.ifBlank { featured.citation },
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = Cj.OnSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Cj.Primary.copy(alpha = 0.12f),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp, Cj.Primary.copy(alpha = 0.25f)
                                )
                            ) {
                                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = null,
                                        tint = Cj.Primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        CjDivider(Modifier.padding(vertical = 12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${featured.articleCount} artigos",
                                fontFamily = Cj.Mono,
                                fontSize = 10.sp,
                                color = Cj.OnSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "Consultar",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Cj.Primary
                            )
                            Icon(
                                Icons.Filled.ArrowForward,
                                contentDescription = null,
                                tint = Cj.Primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        // Grade de códigos
        if (cards.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cards.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { norm ->
                            NormCard(
                                norm = norm,
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenNorm(norm.uid, null) }
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else if (norms.isNotEmpty()) {
            Text(
                "Nenhuma norma nesta categoria.",
                fontSize = 12.sp,
                color = Cj.OnSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        }

        // Continuar leitura
        last?.let { read ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Continuar leitura", Icons.Filled.Info)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenNorm(read.normUid, read.articleUid) },
                    shape = RoundedCornerShape(14.dp),
                    color = Cj.SurfaceContainer,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Cj.Outline)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${read.shortName} · ${read.articleLabel.ifBlank { "início" }}",
                                fontFamily = Cj.Mono,
                                fontSize = 10.sp,
                                color = Cj.Secondary
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                formatDateTime(read.updatedAt),
                                fontSize = 9.sp,
                                color = Cj.OnSurfaceVariant
                            )
                        }
                        Text(
                            read.normTitle,
                            fontFamily = Cj.Serif,
                            fontSize = 14.sp,
                            color = Cj.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NormCard(norm: Norm, modifier: Modifier, onClick: () -> Unit) {
    CjCard(modifier = modifier.clickable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetaBadge(norm.shortName)
                Spacer(Modifier.weight(1f))
                Text(
                    "${norm.articleCount}",
                    fontFamily = Cj.Mono,
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant
                )
            }
            Text(
                norm.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp,
                color = Cj.OnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                norm.citation,
                fontFamily = Cj.Mono,
                fontSize = 9.sp,
                color = Cj.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
