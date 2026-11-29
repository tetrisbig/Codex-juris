package com.codex.juris.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.codex.juris.data.Article
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.share.CardRenderer
import com.codex.juris.share.ShareFormat
import com.codex.juris.share.ShareTheme
import com.codex.juris.ui.abntCitation
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ShareScreen(repo: LawRepository, articleUid: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var article by remember { mutableStateOf<Article?>(null) }
    var norm by remember { mutableStateOf<Norm?>(null) }
    var format by remember { mutableStateOf(ShareFormat.STORY) }
    var theme by remember { mutableStateOf(ShareTheme.OBSIDIAN) }
    var showUrn by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }

    LaunchedEffect(articleUid) { val loaded = repo.article(articleUid); article = loaded; norm = loaded?.let { repo.norm(it.normUid) } }
    val currentArticle = article
    val currentNorm = norm

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = Cj.SurfaceContainerHigh, modifier = Modifier.size(40.dp).clickable(onClick = onBack)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Cj.OnSurface) }
            }
            Spacer(Modifier.size(8.dp))
            Text("Compartilhar citação", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
        }

        if (currentArticle == null || currentNorm == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Artigo não encontrado.", color = Cj.OnSurfaceVariant) }
            return@Column
        }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareFormat.entries.forEach { item ->
                    val selected = format == item
                    Surface(onClick = { format = item }, shape = RoundedCornerShape(999.dp), color = if (selected) Cj.PrimaryContainer else Cj.SurfaceContainer) {
                        Text(item.label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = if (selected) Cj.OnPrimaryContainer else Cj.OnSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (format == ShareFormat.ABNT) {
                    Surface(shape = RoundedCornerShape(20.dp), color = Cj.SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("REFERÊNCIA ABNT", fontSize = 11.sp, color = Cj.Secondary, fontWeight = FontWeight.SemiBold)
                            Text(abntCitation(currentNorm, currentArticle), fontFamily = Cj.Serif, fontSize = 14.sp, lineHeight = 22.sp, color = Cj.OnSurface)
                        }
                    }
                } else {
                    CitationPreview(currentNorm, currentArticle, theme, showUrn, format == ShareFormat.STORY, Modifier.fillMaxWidth(0.62f))
                }
            }

            if (format != ShareFormat.ABNT) {
                Text("Tema", color = Cj.OnSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShareTheme.entries.forEach { item ->
                        val selected = theme == item
                        Surface(
                            modifier = Modifier.weight(1f).clickable { theme = item },
                            shape = RoundedCornerShape(16.dp),
                            color = Color(item.bottom),
                            border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Color(item.accent) else Cj.OutlineVariant)
                        ) {
                            Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Surface(shape = CircleShape, color = Color(item.accent), modifier = Modifier.size(10.dp)) {}
                                Spacer(Modifier.height(6.dp))
                                Text(item.label, fontSize = 10.sp, color = Cj.OnSurfaceVariant)
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("URN LexML no card", color = Cj.OnSurface); Text("Identificador no rodapé", color = Cj.OnSurfaceVariant, fontSize = 11.sp) }
                    Switch(checked = showUrn, onCheckedChange = { showUrn = it }, colors = SwitchDefaults.colors(checkedTrackColor = Cj.PrimaryContainer, checkedThumbColor = Cj.OnPrimaryContainer))
                }
            }

            Surface(onClick = {
                if (working) return@Surface
                working = true
                scope.launch {
                    try {
                        val target = if (format == ShareFormat.ABNT) ShareFormat.POST else format
                        val file = withContext(Dispatchers.IO) { CardRenderer.render(context, currentNorm, currentArticle, target, theme, showUrn) }
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply { type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                        context.startActivity(Intent.createChooser(intent, "Compartilhar citação"))
                    } catch (_: Throwable) { Toast.makeText(context, "Não foi possível gerar a imagem.", Toast.LENGTH_SHORT).show() }
                    finally { working = false }
                }
            }, shape = RoundedCornerShape(999.dp), color = Cj.PrimaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(if (working) "Gerando imagem…" else "Compartilhar imagem", modifier = Modifier.padding(vertical = 14.dp).fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Cj.OnPrimaryContainer, fontWeight = FontWeight.SemiBold)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionSmall("Copiar ABNT", Modifier.weight(1f)) { clipboard.setText(AnnotatedString(abntCitation(currentNorm, currentArticle))); Toast.makeText(context, "Citação ABNT copiada", Toast.LENGTH_SHORT).show() }
                ActionSmall("Copiar texto", Modifier.weight(1f)) { clipboard.setText(AnnotatedString(currentArticle.text)); Toast.makeText(context, "Texto copiado", Toast.LENGTH_SHORT).show() }
            }
        }
    }
}

@Composable private fun ActionSmall(text: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(999.dp), color = Cj.SurfaceContainerHigh, border = BorderStroke(1.dp, Cj.OutlineVariant.copy(alpha = 0.4f))) {
        Text(text, modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Cj.OnSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CitationPreview(norm: Norm, article: Article, theme: ShareTheme, showUrn: Boolean, story: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.aspectRatio(if (story) 9f / 16f else 1f)
            .background(Brush.verticalGradient(listOf(Color(theme.top), Color(theme.bottom))), RoundedCornerShape(24.dp))
            .padding(18.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Text("CODEX JURIS · CITAÇÃO", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Cj.OnSurfaceVariant)
            Spacer(Modifier.height(if (story) 18.dp else 10.dp))
            Surface(shape = RoundedCornerShape(999.dp), color = Color(theme.accent).copy(alpha = 0.18f)) {
                Text("${norm.shortName} • ${article.label.uppercase()}", modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 7.sp, color = Color(theme.accent))
            }
            Spacer(Modifier.height(if (story) 14.dp else 8.dp))
            Text(article.text, fontFamily = Cj.Serif, fontSize = if (story) 12.sp else 10.sp, lineHeight = if (story) 18.sp else 15.sp, color = Cj.OnSurface, maxLines = if (story) 16 else 9, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(norm.title, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(norm.citation, fontSize = 6.sp, color = Cj.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showUrn) Text(norm.uid, fontSize = 5.sp, color = Cj.OnSurfaceVariant.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
