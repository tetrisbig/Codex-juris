package com.codex.juris.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LawRepository
import com.codex.juris.data.NoteWithContext
import com.codex.juris.ui.formatDateTime
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

@Composable
fun NotesScreen(repo: LawRepository, onOpenArticle: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf<List<NoteWithContext>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { notes = repo.allNotes(); loaded = true }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Anotações", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
            Spacer(Modifier.weight(1f))
            Surface(shape = RoundedCornerShape(999.dp), color = Cj.SecondaryContainer) {
                Text("${notes.size}", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = Cj.OnSecondaryContainer, fontSize = 12.sp)
            }
        }
        if (notes.isEmpty() && loaded) {
            Surface(modifier = Modifier.padding(16.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Cj.SurfaceContainerLow) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Nenhuma anotação ainda", fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
                    Text("Abra um artigo e use Anotar. As notas ficam neste aparelho.", color = Cj.OnSurfaceVariant, fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(notes, key = { it.note.id }) { entry ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenArticle(entry.note.articleUid) },
                        shape = RoundedCornerShape(20.dp),
                        color = Cj.SurfaceContainer
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = RoundedCornerShape(999.dp), color = Cj.SecondaryContainer) {
                                    Text(entry.shortName, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 11.sp, color = Cj.OnSecondaryContainer)
                                }
                                Spacer(Modifier.size(8.dp))
                                Text(entry.articleLabel, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface, fontSize = 13.sp)
                                Spacer(Modifier.weight(1f))
                                Icon(Icons.Filled.Delete, "Excluir", tint = Cj.Outline, modifier = Modifier.size(18.dp).clickable { scope.launch { repo.deleteNote(entry.note.id); notes = repo.allNotes() } })
                            }
                            Text(entry.note.body, color = Cj.OnSurfaceVariant, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Text("${entry.normTitle} · ${formatDateTime(entry.note.updatedAt)}", color = Cj.Outline, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
