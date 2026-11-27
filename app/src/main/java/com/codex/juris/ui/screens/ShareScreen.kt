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
import androidx.compose.material.icons.filled.ArrowBack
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
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjChip
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.IconAction
import com.codex.juris.ui.abntCitation
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ShareScreen(
    repo: LawRepository,
    articleUid: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var article by remember { mutableStateOf<Article?>(null) }
    var norm by remember { mutableStateOf<Norm?>(null) }
    var format by remember { mutableStateOf(ShareFormat.STORY) }
    var theme by remember { mutableStateOf(ShareTheme.OBSIDIAN) }
    var showUrn by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }

    LaunchedEffect(articleUid) {
        val loaded = repo.article(articleUid)
        article = loaded
        norm = loaded?.let { repo.norm(it.normUid) }
    }

    val currentArticle = article
    val currentNorm = norm

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(Icons.Filled.ArrowBack, "Voltar", onBack)
            Text(
                "Compartilhar citação",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Cj.OnSurface
            )
            Spacer(Modifier.weight(1f))
            if (currentNorm != null) {
                Text(
                    currentNorm.shortName,
                    fontFamily = Cj.Mono,
                    fontSize = 10.sp,
                    color = Cj.Secondary
                )
            }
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Formato
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareFormat.entries.forEach { item ->
                    CjChip(item.label, format == item) { format = item }
                }
            }

            // Prévia
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                if (format == ShareFormat.ABNT) {
                    CjCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "REFERÊNCIA ABNT",
                                fontFamily = Cj.Mono,
                                fontSize = 9.sp,
                                letterSpacing = 0.6.sp,
                                color = Cj.Secondary
                            )
                            Text(
                                abntCitation(currentNorm, currentArticle),
                                fontFamily = Cj.Serif,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = Cj.OnSurface
                            )
                        }
                    }
                } else {
                    CitationPreview(
                        norm = currentNorm,
                        article = currentArticle,
                        theme = theme,
                        showUrn = showUrn,
                        story = format == ShareFormat.STORY,
                        modifier = Modifier.fillMaxWidth(0.62f)
                    )
                }
            }

            // Temas
            if (format != ShareFormat.ABNT) {
                Text(
                    "TEMA DO CARD",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShareTheme.entries.forEach { item ->
                        val selected = theme == item
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { theme = item },
                            shape = RoundedCornerShape(12.dp),
                            color = Color(item.bottom),
                            border = BorderStroke(
                                if (selected) 2.dp else 1.dp,
                                if (selected) Color(item.accent) else Cj.Outline
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(item.accent),
                                    modifier = Modifier.size(10.dp)
                                ) {}
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    item.label,
                                    fontSize = 9.sp,
                                    color = if (selected) Cj.OnSurface else Cj.OnSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "URN LexML no card",
                            fontSize = 12.sp,
                            color = Cj.OnSurface
                        )
                        Text(
                            "Identificador oficial da norma no rodapé",
                            fontSize = 10.sp,
                            color = Cj.OnSurfaceVariant
                        )
                    }
                    Switch(
                        checked = showUrn,
                        onCheckedChange = { showUrn = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Cj.Primary,
                            uncheckedThumbColor = Cj.OnSurfaceVariant,
                            uncheckedTrackColor = Cj.SurfaceHigh
                        )
                    )
                }
            }

            CjDivider()

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (working) return@clickable
                        working = true
                        scope.launch {
                            try {
                                val target = if (format == ShareFormat.ABNT) ShareFormat.POST else format
                                val file = withContext(Dispatchers.IO) {
                                    CardRenderer.render(
                                        context, currentNorm, currentArticle,
                                        target, theme, showUrn
                                    )
                                }
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(
                                    Intent.createChooser(intent, "Compartilhar citação")
                                )
                            } catch (t: Throwable) {
                                Toast.makeText(
                                    context,
                                    "Não foi possível gerar a imagem.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } finally {
                                working = false
                            }
                        }
                    },
                shape = RoundedCornerShape(12.dp),
                color = Cj.Primary
            ) {
                Text(
                    if (working) "Gerando imagem…" else "Compartilhar imagem",
                    modifier = Modifier.padding(vertical = 14.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            clipboard.setText(
                                AnnotatedString(abntCitation(currentNorm, currentArticle))
                            )
                            Toast.makeText(context, "Citação ABNT copiada", Toast.LENGTH_SHORT).show()
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = Cj.SurfaceContainer,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Text(
                        "Copiar ABNT",
                        modifier = Modifier.padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Cj.OnSurface
                    )
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            clipboard.setText(AnnotatedString(currentArticle.text))
                            Toast.makeText(context, "Texto do artigo copiado", Toast.LENGTH_SHORT).show()
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = Cj.SurfaceContainer,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Text(
                        "Copiar texto",
                        modifier = Modifier.padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Cj.OnSurface
                    )
                }
            }

            Text(
                "A imagem é gerada em 1080 px de largura, pronta para Stories (9:16) e Feed (1:1).",
                fontSize = 9.sp,
                lineHeight = 14.sp,
                color = Cj.OnSurfaceVariant.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun CitationPreview(
    norm: Norm,
    article: Article,
    theme: ShareTheme,
    showUrn: Boolean,
    story: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .aspectRatio(if (story) 9f / 16f else 1f)
            .background(
                Brush.verticalGradient(listOf(Color(theme.top), Color(theme.bottom))),
                RoundedCornerShape(18.dp)
            )
            .padding(18.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "CODEX JURIS",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurface
                )
                Spacer(Modifier.size(5.dp))
                Text(
                    "· CITAÇÃO",
                    fontFamily = Cj.Mono,
                    fontSize = 6.sp,
                    color = Cj.OnSurfaceVariant
                )
            }

            Spacer(Modifier.height(if (story) 18.dp else 10.dp))

            Surface(
                shape = RoundedCornerShape(5.dp),
                color = Color(theme.accent).copy(alpha = 0.18f)
            ) {
                Text(
                    "${norm.shortName} • ${article.label.uppercase()}",
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    fontFamily = Cj.Mono,
                    fontSize = 6.sp,
                    color = Color(theme.accent),
                    maxLines = 1
                )
            }

            Spacer(Modifier.height(if (story) 14.dp else 8.dp))

            Text(
                article.text,
                fontFamily = Cj.Serif,
                fontSize = if (story) 12.sp else 10.sp,
                lineHeight = if (story) 18.sp else 15.sp,
                color = Cj.OnSurface,
                maxLines = if (story) 16 else 9,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            CjDivider(Modifier.padding(vertical = 8.dp))

            Text(
                norm.title,
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                color = Cj.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                norm.citation,
                fontFamily = Cj.Mono,
                fontSize = 6.sp,
                color = Cj.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showUrn) {
                Text(
                    norm.uid,
                    fontFamily = Cj.Mono,
                    fontSize = 5.sp,
                    color = Cj.OnSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
            }
            Text(
                "Texto compilado — não substitui o DOU.",
                fontSize = 5.sp,
                color = Cj.OnSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}
