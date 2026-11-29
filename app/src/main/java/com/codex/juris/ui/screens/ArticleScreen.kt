package com.codex.juris.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.Article
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Note
import com.codex.juris.data.Norm
import com.codex.juris.data.Prefs
import com.codex.juris.data.RemissaoDetalhe
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjChip
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.IconAction
import com.codex.juris.ui.LawText
import com.codex.juris.ui.MetaBadge
import com.codex.juris.ui.TtsController
import com.codex.juris.ui.abntCitation
import com.codex.juris.ui.formatDateTime
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

private val noteColors = listOf(
    "bronze" to Cj.Secondary,
    "steel" to Cj.Primary,
    "emerald" to Cj.Success,
    "rose" to Cj.Danger
)

private fun colorFor(name: String): Color =
    noteColors.firstOrNull { it.first == name }?.second ?: Cj.Secondary

@Composable
fun ArticleScreen(
    repo: LawRepository,
    prefs: Prefs,
    articleUid: String,
    onBack: () -> Unit,
    onOpenArticle: (String) -> Unit,
    onCompare: () -> Unit,
    onShare: () -> Unit,
    onOpenJuris: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val tts = remember { TtsController(context) }

    var article by remember { mutableStateOf<Article?>(null) }
    var norm by remember { mutableStateOf<Norm?>(null) }
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var bookmarked by remember { mutableStateOf(false) }
    var remissoes by remember { mutableStateOf<List<RemissaoDetalhe>>(emptyList()) }
    var tab by remember { mutableStateOf(0) }

    var showNoteDialog by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var noteColor by remember { mutableStateOf("bronze") }

    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }

    LaunchedEffect(articleUid) {
        val loaded = repo.article(articleUid)
        article = loaded
        norm = loaded?.let { repo.norm(it.normUid) }
        notes = repo.notes(articleUid)
        bookmarked = repo.isBookmarked(articleUid)

        // Remissões vêm do resolvedor estruturado: diploma de destino,
        // qualificador e situação. Nenhuma associação por número sozinho.
        remissoes = if (loaded != null) repo.remissoes(articleUid) else emptyList()
    }

    val currentArticle = article
    val currentNorm = norm

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(Icons.Filled.ArrowBack, "Voltar", onBack)
            Text(
                "Detalhe do artigo",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Cj.OnSurface
            )
            Spacer(Modifier.weight(1f))
            IconAction(
                icon = if (bookmarked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = "Favoritar",
                tint = if (bookmarked) Cj.Secondary else Cj.OnSurfaceVariant,
                onClick = {
                    val on = !bookmarked
                    bookmarked = on
                    scope.launch { repo.setBookmark(articleUid, on) }
                }
            )
            IconAction(Icons.Filled.Share, "Compartilhar", onShare)
        }

        CjDivider()

        if (currentArticle == null || currentNorm == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Artigo não encontrado.", fontSize = 13.sp, color = Cj.OnSurfaceVariant)
            }
            return@Column
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetaBadge(currentNorm.shortName)
                Spacer(Modifier.size(6.dp))
                Text(
                    currentArticle.divisionLabel,
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (currentNorm.status == "in_force") "Vigente" else "Revogada",
                    fontSize = 10.sp,
                    color = if (currentNorm.status == "in_force") Cj.Success else Cj.Danger
                )
                Surface(
                    shape = CircleShape,
                    color = if (currentNorm.status == "in_force") Cj.Success else Cj.Danger,
                    modifier = Modifier
                        .padding(start = 5.dp)
                        .size(5.dp)
                ) {}
            }

            // Texto do artigo
            CjCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MetaBadge(
                            currentArticle.divisionLabel.ifBlank { "ARTIGO" }.uppercase(),
                            color = Cj.Secondary
                        )
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier.clickable {
                                if (tts.speaking) tts.stop()
                                else tts.speak("${currentArticle.label}. ${currentArticle.text}")
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (tts.speaking) Icons.Filled.Close else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = Cj.Primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.size(4.dp))
                            Text(
                                if (tts.speaking) "Parar" else "Ouvir",
                                fontSize = 10.sp,
                                color = Cj.Primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        currentArticle.label,
                        fontFamily = Cj.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = Cj.Secondary
                    )

                    LawText(
                        text = currentArticle.text,
                        fontSize = prefs.fontSize,
                        serif = prefs.serif
                    )

                    CjDivider()

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionPill("Copiar citação", Cj.OnSurfaceVariant) {
                            clipboard.setText(
                                AnnotatedString(abntCitation(currentNorm, currentArticle))
                            )
                            Toast.makeText(context, "Citação ABNT copiada", Toast.LENGTH_SHORT).show()
                        }
                        ActionPill("Comparar", Cj.OnSurfaceVariant, onCompare)
                        ActionPill("Compartilhar", Cj.Primary, onShare)
                    }
                }
            }

            // F1: vínculo explícito por citação literal; nunca por tese inferida.
            ProcessosRelacionados(
                repo = repo,
                normUid = currentNorm.uid,
                articleUid = currentArticle.uid,
                onOpenArea = onOpenJuris
            )

            // Abas
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CjChip("Anotações (${notes.size})", tab == 0) { tab = 0 }
                CjChip("Remissões (${remissoes.size})", tab == 1) { tab = 1 }
            }

            if (tab == 0) {
                if (notes.isEmpty()) {
                    Text(
                        "Nenhuma anotação neste artigo. Suas notas ficam salvas apenas neste aparelho.",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = Cj.OnSurfaceVariant
                    )
                }
                notes.forEach { note ->
                    CjCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = CircleShape,
                                    color = colorFor(note.color),
                                    modifier = Modifier.size(7.dp)
                                ) {}
                                Spacer(Modifier.size(7.dp))
                                Text(
                                    "Anotação",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Cj.OnSurface
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    formatDateTime(note.updatedAt),
                                    fontSize = 9.sp,
                                    color = Cj.OnSurfaceVariant
                                )
                                Spacer(Modifier.size(6.dp))
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Excluir",
                                    tint = Cj.OnSurfaceVariant,
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable {
                                            scope.launch {
                                                repo.deleteNote(note.id)
                                                notes = repo.notes(articleUid)
                                            }
                                        }
                                )
                            }
                            Text(
                                note.body,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = Cj.OnSurfaceVariant
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            noteText = ""
                            noteColor = "bronze"
                            showNoteDialog = true
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = Cj.Primary
                ) {
                    Text(
                        "Adicionar nova nota",
                        modifier = Modifier.padding(vertical = 13.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            } else {
                if (remissoes.isEmpty()) {
                    Text(
                        "Nenhuma remissão reconhecida no texto deste artigo.",
                        fontSize = 11.sp,
                        color = Cj.OnSurfaceVariant
                    )
                }
                remissoes.forEach { ref ->
                    val modifier = Modifier.fillMaxWidth().then(
                        if (ref.podeAbrir) Modifier.clickable { ref.targetUid?.let(onOpenArticle) }
                        else Modifier
                    )
                    CjCard(modifier = modifier) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    listOf(ref.diploma, ref.targetLabel)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                        .ifBlank { ref.rawText },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Cj.Secondary
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    ref.rotuloStatus,
                                    fontSize = 10.sp,
                                    color = if (ref.podeAbrir) Cj.Primary else Cj.OnSurfaceVariant
                                )
                            }
                            if (ref.qualifier.isNotBlank()) {
                                Text(
                                    ref.qualifier,
                                    fontSize = 10.sp,
                                    color = Cj.OnSurfaceVariant
                                )
                            }
                            if (ref.excerpt.isNotBlank()) {
                                Text(
                                    ref.excerpt,
                                    fontFamily = Cj.Serif,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = Cj.OnSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!ref.podeAbrir && ref.note.isNotBlank()) {
                                Text(ref.note, fontSize = 10.sp, color = Cj.OnSurfaceVariant)
                            } else if (ref.podeAbrir) {
                                Text("Abrir dispositivo", fontSize = 10.sp, color = Cj.Primary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNoteDialog && currentArticle != null && currentNorm != null) {
        val articleRef = currentArticle
        val normRef = currentNorm
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            containerColor = Cj.SurfaceHigh,
            titleContentColor = Cj.OnSurface,
            textContentColor = Cj.OnSurfaceVariant,
            title = {
                Text(
                    "Nova anotação",
                    fontFamily = Cj.Serif,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${normRef.shortName} · ${articleRef.label}",
                        fontFamily = Cj.Mono,
                        fontSize = 10.sp,
                        color = Cj.Secondary
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("Sua análise, jurisprudência, mnemônico…", fontSize = 12.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Cj.Primary,
                            unfocusedBorderColor = Cj.Outline,
                            focusedTextColor = Cj.OnSurface,
                            unfocusedTextColor = Cj.OnSurface,
                            cursorColor = Cj.Primary
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        noteColors.forEach { (name, color) ->
                            Surface(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clickable { noteColor = name },
                                shape = CircleShape,
                                color = color,
                                border = if (noteColor == name) {
                                    BorderStroke(2.dp, Cj.OnSurface)
                                } else null
                            ) {}
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val body = noteText.trim()
                        if (body.isNotEmpty()) {
                            scope.launch {
                                repo.addNote(articleUid, body, noteColor)
                                notes = repo.notes(articleUid)
                                showNoteDialog = false
                            }
                        }
                    }
                ) {
                    Text("Salvar", color = Cj.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialog = false }) {
                    Text("Cancelar", color = Cj.OnSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun ActionPill(text: String, color: Color, onClick: () -> Unit = {}) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = Cj.Surface,
        border = BorderStroke(1.dp, Cj.Outline)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            fontSize = 10.sp,
            color = color
        )
    }
}
