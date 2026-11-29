package com.codex.juris.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.ui.theme.Cj

@Composable
fun CjCard(
    modifier: Modifier = Modifier,
    color: Color = Cj.SurfaceContainer,
    borderColor: Color = Cj.Outline,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
fun CjChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Cj.Primary else Cj.SurfaceContainer,
        border = BorderStroke(1.dp, if (selected) Cj.Primary else Cj.Outline)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else Cj.OnSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
fun MetaBadge(
    text: String,
    color: Color = Cj.Primary,
    background: Color = color.copy(alpha = 0.16f),
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = background,
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            fontFamily = Cj.Mono,
            fontSize = 10.sp,
            color = color,
            maxLines = 1
        )
    }
}

@Composable
fun SectionTitle(text: String, icon: ImageVector? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Cj.Primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
        }
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Cj.OnSurface
        )
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun CjDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Cj.Outline)
    )
}

@Composable
fun IconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = Cj.OnSurfaceVariant,
    size: Int = 20
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size.dp))
    }
}

@Composable
fun EmptyState(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
        Text(body, fontSize = 12.sp, color = Cj.OnSurfaceVariant, lineHeight = 18.sp)
    }
}

/**
 * Corpo normativo: parágrafos separados, remissões ("art. 186") em azul e o
 * rótulo do artigo em bronze. Sem markdown cru na tela.
 */
@Composable
fun LawText(
    text: String,
    fontSize: Int,
    serif: Boolean,
    modifier: Modifier = Modifier,
    label: String? = null
) {
    val annotated: AnnotatedString = buildAnnotatedString {
        if (label != null) {
            withStyle(SpanStyle(color = Cj.Secondary, fontWeight = FontWeight.Bold)) {
                append(label)
            }
            append("  ")
        }
        val body = text.replace("**", "").replace(Regex("""(^|\n)\*([^*\n]+)\*"""), "$1$2")
        var i = 0
        val remissao = Regex("""(?i)\barts?\.\s*\d[\d.]*(?:\s*(?:,|e)\s*\d[\d.]*)*""")
        remissao.findAll(body).forEach { match ->
            append(body.substring(i, match.range.first))
            withStyle(SpanStyle(color = Cj.Primary)) { append(match.value) }
            i = match.range.last + 1
        }
        append(body.substring(i))
    }

    Text(
        text = annotated,
        modifier = modifier,
        fontFamily = if (serif) Cj.Serif else Cj.Sans,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.62f).sp,
        color = Cj.OnSurface
    )
}

@Composable
fun ItalicNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontFamily = Cj.Serif,
        fontStyle = FontStyle.Italic,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = Cj.OnSurfaceVariant
    )
}
