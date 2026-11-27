package com.codex.juris.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LawRepository
import com.codex.juris.data.NoteWithContext
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.EmptyState
import com.codex.juris.ui.MetaBadge
import com.codex.juris.ui.formatDateTime
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

@Composable
fun NotesScreen(
    repo: LawRepository,
    onOpenArticle: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf<List<NoteWithContext>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        notes = repo.allNotes()
        loaded = true
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Anotações",
                fontFamily = Cj.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = Cj.OnSurface
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${notes.size}",
                fontFamily = Cj.Mono,
                fontSize = 10.sp,
                color = Cj.Secondary
            )
        }

        if (notes.isEmpty() && loaded) {
            EmptyState(
                title = "Nenhuma anotação ainda",
                body = "Abra um artigo no leitor e use “Anotar” para guardar sua análise. As notas ficam neste aparelho."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(notes, key = { it.note.id }) { entry ->
                    CjCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenArticle(entry.note.articleUid) }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MetaBadge(entry.shortName)
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    entry.articleLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Cj.OnSurface
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    formatDateTime(entry.note.updatedAt),
                                    fontSize = 9.sp,
                                    color = Cj.OnSurfaceVariant
                                )
                                Spacer(Modifier.size(6.dp))
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Excluir anotação",
                                    tint = Cj.OnSurfaceVariant,
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable {
                                            scope.launch {
                                                repo.deleteNote(entry.note.id)
                                                notes = repo.allNotes()
                                            }
                                        }
                                )
                            }
                            Text(
                                entry.note.body,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = Cj.OnSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = CircleShape,
                                    color = colorOf(entry.note.color),
                                    modifier = Modifier.size(6.dp)
                                ) {}
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    entry.normTitle,
                                    fontFamily = Cj.Mono,
                                    fontSize = 9.sp,
                                    color = Cj.OnSurfaceVariant.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun colorOf(name: String): Color = when (name) {
    "steel" -> Cj.Primary
    "emerald" -> Cj.Success
    "rose" -> Cj.Danger
    else -> Cj.Secondary
}
