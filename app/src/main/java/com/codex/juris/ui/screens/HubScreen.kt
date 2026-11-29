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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LastRead
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.ui.formatDateTime
import com.codex.juris.ui.formatIsoDate
import com.codex.juris.ui.theme.Cj

private val filters = listOf("Todos", "Constituição", "Códigos", "Sociais")

private fun matchesFilter(norm: Norm, filter: String): Boolean = when (filter) {
    "Constituição" -> norm.type == "constitution"
    "Códigos" -> norm.type == "code" && norm.shortName in setOf("CC", "CPC", "CP", "CTN")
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

    LaunchedEffect(Unit) { norms = repo.norms(); last = repo.lastRead() }

    val filtered = remember(norms, filter) { norms.filter { matchesFilter(it, filter) } }
    val featured = norms.firstOrNull { it.type == "constitution" }
    val showFeatured = featured != null && (filter == "Todos" || filter == "Constituição")
    val cards = filtered.filter { it.uid != featured?.uid || !showFeatured }
    val totalArticles = norms.sumOf { it.articleCount }
    val snapshot = norms.firstOrNull { it.retrieved.isNotBlank() }?.retrieved.orEmpty()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = Cj.SurfaceContainerHigh) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Star, null, tint = Cj.Primary, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Codex Juris", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
                Text("Vade mecum digital offline", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            }
            Surface(shape = CircleShape, color = Cj.PrimaryContainer, modifier = Modifier.size(36.dp).clickable(onClick = onOpenProfile)) {
                Box(contentAlignment = Alignment.Center) { Text("CJ", color = Cj.OnPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onSearch),
            shape = RoundedCornerShape(28.dp),
            color = Cj.SurfaceContainerHigh
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, tint = Cj.Primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Buscar artigo, lei ou termo…", color = Cj.OnSurfaceVariant, fontSize = 14.sp)
            }
        }

        Surface(shape = RoundedCornerShape(20.dp), color = Cj.SurfaceContainerLow) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, null, tint = Cj.Tertiary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Base offline completa", fontWeight = FontWeight.SemiBold, color = Cj.OnSurface, fontSize = 13.sp)
                    Text(if (snapshot.isBlank()) "$totalArticles artigos · ${norms.size} normas" else "$totalArticles artigos · Planalto ${formatIsoDate(snapshot)}", fontSize = 11.sp, color = Cj.OnSurfaceVariant)
                }
            }
        }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { item ->
                val selected = filter == item
                Surface(
                    onClick = { filter = item },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) Cj.PrimaryContainer else Cj.SurfaceContainer
                ) {
                    Text(item, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (selected) Cj.OnPrimaryContainer else Cj.OnSurfaceVariant)
                }
            }
        }

        if (featured != null && showFeatured) {
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onOpenNorm(featured.uid, null) },
                shape = RoundedCornerShape(24.dp),
                color = Cj.SurfaceContainer
            ) {
                Box(Modifier.background(Brush.linearGradient(listOf(Cj.SurfaceContainerHigh, Cj.SurfaceContainer)))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(shape = RoundedCornerShape(999.dp), color = Cj.SecondaryContainer) {
                            Text("${featured.shortName} · NORMA FUNDAMENTAL", fontSize = 10.sp, color = Cj.OnSecondaryContainer, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                        Text(featured.title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface, lineHeight = 30.sp)
                        Text(featured.ementa.ifBlank { featured.citation }, fontSize = 13.sp, color = Cj.OnSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${featured.articleCount} artigos", fontSize = 12.sp, color = Cj.Secondary)
                            Spacer(Modifier.weight(1f))
                            Text("Consultar", color = Cj.Primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Cj.Primary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        cards.forEach { norm ->
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onOpenNorm(norm.uid, null) },
                shape = RoundedCornerShape(20.dp),
                color = Cj.SurfaceContainer
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(14.dp), color = Cj.SurfaceContainerHighest, modifier = Modifier.size(44.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text(norm.shortName.take(3), color = Cj.Secondary, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(norm.title, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(norm.citation, fontSize = 11.sp, color = Cj.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${norm.articleCount} artigos", fontSize = 11.sp, color = Cj.Secondary)
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Cj.Outline, modifier = Modifier.size(18.dp))
                }
            }
        }

        last?.let { read ->
            Text("Continuar leitura", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onOpenNorm(read.normUid, read.articleUid) },
                shape = RoundedCornerShape(20.dp),
                color = Cj.SurfaceContainerLow,
                border = BorderStroke(1.dp, Cj.OutlineVariant.copy(alpha = 0.4f))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { Text("${read.shortName} · ${read.articleLabel.ifBlank { "início" }}", fontSize = 11.sp, color = Cj.Secondary); Spacer(Modifier.weight(1f)); Text(formatDateTime(read.updatedAt), fontSize = 10.sp, color = Cj.Outline) }
                    Text(read.normTitle, color = Cj.OnSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
