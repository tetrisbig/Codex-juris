package com.codex.juris.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.JurisCoverage
import com.codex.juris.data.JurisProcess
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Prefs
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

internal fun urlOficialF1(url: String): String? {
    val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val scheme = parsed.scheme ?: return null
    if (scheme.lowercase() != "https") return null
    val host = parsed.host.orEmpty().lowercase()
    if (host != "portal.stf.jus.br" && !host.endsWith(".jus.br")) return null
    return url
}

private fun badgeColor(badge: String): Color = if (badge == "OFICIAL") Cj.Tertiary else Cj.Secondary

@Composable
private fun OfficialLinkF1(url: String, rotulo: String) {
    val context = LocalContext.current
    val segura = urlOficialF1(url)
    if (segura == null) {
        Text("Link oficial indisponível para este registro.", color = Cj.OnSurfaceVariant, fontSize = 12.sp)
        return
    }
    Text(rotulo, color = Cj.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(segura))) }.onFailure { Toast.makeText(context, "Nenhum navegador disponível", Toast.LENGTH_SHORT).show() } })
}

@Composable
private fun AvisoIdade(processo: JurisProcess) {
    val horas = processo.idadeHoras
    if (horas >= 24) Text("Snapshot com ${horas / 24} dia(s) sem atualização; confirme no portal oficial.", color = Cj.Danger, fontSize = 12.sp)
}

@Composable
fun ProcessoCardF1(processo: JurisProcess, onAlternarAcompanhamento: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Cj.SurfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(processo.jurisRef, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Cj.OnSurface)
                Surface(shape = RoundedCornerShape(999.dp), color = badgeColor(processo.badge).copy(alpha = 0.16f)) {
                    Text(processo.badge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 11.sp, color = badgeColor(processo.badge))
                }
            }
            if (processo.numeroProcesso.isNotBlank()) Text("Número: ${processo.numeroProcesso}", fontSize = 13.sp, color = Cj.OnSurface)
            Text("${processo.tribunal} · ${processo.classe}", fontSize = 13.sp, color = Cj.OnSurfaceVariant)
            if (processo.orgaoJulgador.isNotBlank()) Text("Órgão julgador: ${processo.orgaoJulgador}", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            if (processo.relator.isNotBlank()) Text("Relator(a): ${processo.relator}", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            if (processo.assuntos.isNotEmpty()) Text("Assuntos: ${processo.assuntos.joinToString(", ")}", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            Text("Últimos andamentos", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Cj.OnSurface)
            if (processo.movimentos.isEmpty()) Text("LACUNA EXPLÍCITA: andamentos não confirmados na fonte oficial.", fontSize = 12.sp, color = Cj.Danger)
            else processo.movimentos.take(4).forEach { m ->
                Row(Modifier.fillMaxWidth()) { Text(m.data, fontSize = 12.sp, color = Cj.Outline, modifier = Modifier.weight(0.28f)); Text(m.descricao, fontSize = 12.sp, color = Cj.OnSurfaceVariant, modifier = Modifier.weight(0.72f)) }
            }
            Text("Origem: ${processo.source} · ${processo.checkedAt}", fontSize = 11.sp, color = Cj.Outline)
            AvisoIdade(processo)
            val alvo = processo.targets.firstOrNull()
            if (alvo != null && alvo.reviewStatus != "PENDENTE") Text("Vínculo: ${alvo.reviewStatus}${alvo.reviewedBy.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            else if (alvo != null) Text("Vínculo explícito: citação literal no dispositivo ${alvo.articleNumber} (sem veredito humano)", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                OfficialLinkF1(processo.evidenceUrl, "Abrir no site oficial")
                Text(if (processo.acompanhado) "★ Acompanhando" else "☆ Acompanhar", color = if (processo.acompanhado) Cj.Tertiary else Cj.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { onAlternarAcompanhamento(alvo?.refId.orEmpty()) })
            }
            if (urlOficialF1(processo.movementsUrl) != null) OfficialLinkF1(processo.movementsUrl, "Ver andamentos no portal")
        }
    }
}

@Composable
fun ProcessosRelacionados(repo: LawRepository, normUid: String, articleUid: String, modifier: Modifier = Modifier, onOpenArea: (() -> Unit)? = null) {
    var processos by remember { mutableStateOf<List<JurisProcess>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(normUid, articleUid) {
        val doArtigo = repo.jurisRefsForArticle(articleUid)
        val daNorma = repo.jurisRefsForNorm(normUid)
        processos = (doArtigo + daNorma).distinctBy { it.refId }
    }
    if (processos.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Processos relacionados", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Cj.OnSurface)
        Text("Vínculo a partir de citação literal no texto legal; sem texto decisório e sem tese inferida.", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
        processos.forEach { processo -> ProcessoCardF1(processo = processo, onAlternarAcompanhamento = { refId -> if (refId.isBlank()) return@ProcessoCardF1; scope.launch { repo.alternarJurisFavorito(refId) } }) }
        if (onOpenArea != null) Text("Ver todos em Processos e julgados", color = Cj.Primary, fontSize = 13.sp, textDecoration = TextDecoration.Underline, modifier = Modifier.clickable { onOpenArea() })
    }
}

@Composable
fun ProcessosRelacionadosResumo(repo: LawRepository, normUid: String, modifier: Modifier = Modifier, onOpenArea: () -> Unit) {
    var total by remember { mutableStateOf(0) }
    LaunchedEffect(normUid) { total = repo.jurisRefsForNorm(normUid).distinctBy { it.refId }.size }
    if (total == 0) return
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Cj.SurfaceContainerLow, onClick = onOpenArea) {
        Text("Processos relacionados ($total)", modifier = Modifier.padding(14.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cj.Primary)
    }
}

@Composable
fun JurisScreen(repo: LawRepository, prefs: Prefs, onBack: () -> Unit, onOpenArticle: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var processos by remember { mutableStateOf<List<JurisProcess>>(emptyList()) }
    var cobertura by remember { mutableStateOf<JurisCoverage?>(null) }
    var filtro by remember { mutableStateOf<String?>(null) }
    var avisoNovos by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val vistos = prefs.jurisSeen.split('\n').associate { linha -> val partes = linha.split('=', limit = 2); partes.first() to partes.getOrNull(1) }
        processos = repo.allJurisRefs(); cobertura = repo.jurisCoverage()
        avisoNovos = processos.any { p -> val anterior = vistos[p.refId]; anterior != null && anterior != p.movimentos.firstOrNull()?.data.orEmpty() }
        prefs.jurisSeen = processos.joinToString("\n") { p -> "${p.refId}=${p.movimentos.firstOrNull()?.data.orEmpty()}" }
    }

    val tribunais = remember(processos) { processos.map { it.tribunal }.distinct().sorted() }
    val visiveis = processos.filter { filtro == null || it.tribunal == filtro }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = Cj.SurfaceContainerHigh, modifier = Modifier.size(40.dp).clickable { onBack() }) { Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Cj.OnSurface) } }
            Spacer(Modifier.size(8.dp))
            Text("Processos e julgados", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
        }
        Spacer(Modifier.height(8.dp))
        Text("Capa processual oficial e links profundos. Sem tese, ementa ou texto de decisão.", fontSize = 12.sp, color = Cj.OnSurfaceVariant)
        if (avisoNovos) { Spacer(Modifier.height(8.dp)); Surface(shape = RoundedCornerShape(999.dp), color = Cj.Danger.copy(alpha = 0.14f)) { Text("Novo andamento desde a última visita", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = Cj.Danger, fontSize = 11.sp) } }
        cobertura?.let { info ->
            Spacer(Modifier.height(8.dp))
            Text("Cobertura: " + (info.porTribunal.joinToString(", ") { "${it.first} (${it.second})" }.ifBlank { "nenhuma capa confirmada" }), fontSize = 12.sp, color = Cj.OnSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill("Todos", filtro == null) { filtro = null }
            tribunais.forEach { t -> FilterPill(t, filtro == t) { filtro = t } }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(visiveis, key = { it.refId }) { processo ->
                ProcessoCardF1(processo = processo, onAlternarAcompanhamento = { refId ->
                    if (refId.isBlank()) return@ProcessoCardF1
                    scope.launch { val adicionado = repo.alternarJurisFavorito(refId); Toast.makeText(context, if (adicionado) "Processo acompanhado" else "Acompanhamento removido", Toast.LENGTH_SHORT).show() }
                })
                processo.targets.firstOrNull()?.let { alvo ->
                    Text("Dispositivo vinculado: ${alvo.articleNumber}", color = Cj.Primary, fontSize = 12.sp, textDecoration = TextDecoration.Underline, modifier = Modifier.padding(top = 4.dp).clickable { onOpenArticle(alvo.articleUid) })
                }
            }
            if (visiveis.isEmpty()) item { Text("Nenhuma capa confirmada neste filtro.", fontSize = 13.sp, color = Cj.Danger) }
        }
    }
}

@Composable private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(999.dp), color = if (selected) Cj.PrimaryContainer else Cj.SurfaceContainer, border = if (selected) null else BorderStroke(1.dp, Cj.OutlineVariant.copy(alpha = 0.4f))) {
        Text(text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 12.sp, color = if (selected) Cj.OnPrimaryContainer else Cj.OnSurfaceVariant)
    }
}
