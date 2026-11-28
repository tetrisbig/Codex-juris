package com.codex.juris.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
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
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjChip
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.IconAction
import com.codex.juris.ui.MetaBadge
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

/** F1: apenas HTTPS em domínio judicial oficial; nunca montar URL a partir do número. */
internal fun urlOficialF1(url: String): String? {
    val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val scheme = parsed.scheme ?: return null
    if (scheme.lowercase() != "https") return null
    val host = parsed.host.orEmpty().lowercase()
    if (host != "portal.stf.jus.br" && !host.endsWith(".jus.br")) return null
    return url
}

private fun badgeColor(badge: String): Color =
    if (badge == "OFICIAL") Cj.Success else Cj.Secondary

@Composable
private fun OfficialLinkF1(url: String, rotulo: String) {
    val context = LocalContext.current
    val segura = urlOficialF1(url)
    if (segura == null) {
        Text(
            text = "Link oficial indisponível para este registro.",
            color = Cj.OnSurfaceVariant,
            fontSize = 12.sp
        )
        return
    }
    Text(
        text = rotulo,
        color = Cj.Primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(segura)))
            }.onFailure {
                Toast.makeText(context, "Nenhum navegador disponível", Toast.LENGTH_SHORT).show()
            }
        }
    )
}

@Composable
private fun AvisoIdade(processo: JurisProcess) {
    val horas = processo.idadeHoras
    if (horas >= 24) {
        val dias = horas / 24
        Text(
            text = "Snapshot com $dias dia(s) sem atualização; confirme no portal oficial.",
            color = Cj.Danger,
            fontSize = 12.sp
        )
    }
}

@Composable
fun ProcessoCardF1(
    processo: JurisProcess,
    onAlternarAcompanhamento: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CjCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = processo.jurisRef,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = Cj.OnSurface
                )
                MetaBadge(
                    text = processo.badge,
                    color = badgeColor(processo.badge)
                )
            }
            if (processo.numeroProcesso.isNotBlank()) {
                Text(
                    text = "Número: ${processo.numeroProcesso}",
                    fontSize = 13.sp,
                    color = Cj.OnSurface
                )
            }
            Text(text = "${processo.tribunal} · ${processo.classe}", fontSize = 13.sp,
                color = Cj.OnSurfaceVariant)
            if (processo.orgaoJulgador.isNotBlank()) {
                Text(text = "Órgão julgador: ${processo.orgaoJulgador}", fontSize = 12.sp,
                    color = Cj.OnSurfaceVariant)
            }
            if (processo.relator.isNotBlank()) {
                Text(text = "Relator(a): ${processo.relator}", fontSize = 12.sp,
                    color = Cj.OnSurfaceVariant)
            }
            if (processo.redator.isNotBlank()) {
                Text(text = "Redator(a): ${processo.redator}", fontSize = 12.sp,
                    color = Cj.OnSurfaceVariant)
            }
            if (processo.assuntos.isNotEmpty()) {
                Text(text = "Assuntos: ${processo.assuntos.joinToString(", ")}",
                    fontSize = 12.sp, color = Cj.OnSurfaceVariant)
            }
            CjDivider()
            Text(text = "Últimos andamentos", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (processo.movimentos.isEmpty()) {
                Text(text = "LACUNA EXPLÍCITA: andamentos não confirmados na fonte oficial.",
                    fontSize = 12.sp, color = Cj.Danger)
            } else {
                processo.movimentos.take(4).forEach { movimento ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(text = movimento.data, fontSize = 12.sp,
                            color = Cj.OnSurfaceVariant, modifier = Modifier.weight(0.28f))
                        Text(text = movimento.descricao, fontSize = 12.sp,
                            color = Cj.OnSurface, modifier = Modifier.weight(0.72f))
                    }
                }
            }
            CjDivider()
            Text(text = "Origem: ${processo.source}", fontSize = 12.sp,
                color = Cj.OnSurfaceVariant)
            Text(text = "Atualizado em: ${processo.checkedAt}", fontSize = 12.sp,
                color = Cj.OnSurfaceVariant)
            AvisoIdade(processo)
            val alvo = processo.targets.firstOrNull()
            if (alvo != null && alvo.reviewStatus != "PENDENTE") {
                Text(
                    text = "Vínculo: ${alvo.reviewStatus}" +
                        (alvo.reviewedBy.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    fontSize = 12.sp, color = Cj.OnSurfaceVariant
                )
            } else if (alvo != null) {
                Text(
                    text = "Vínculo explícito: citação literal no dispositivo " +
                        alvo.articleNumber + " (sem veredito humano)",
                    fontSize = 12.sp, color = Cj.OnSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OfficialLinkF1(processo.evidenceUrl, "Abrir no site oficial")
                Text(
                    text = if (processo.acompanhado) "★ Acompanhando" else "☆ Acompanhar",
                    color = if (processo.acompanhado) Cj.Success else Cj.Primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        onAlternarAcompanhamento(alvo?.refId.orEmpty())
                    }
                )
            }
            if (urlOficialF1(processo.movementsUrl) != null) {
                OfficialLinkF1(processo.movementsUrl, "Ver andamentos no portal")
            }
        }
    }
}

/** Seção na tela da norma/artigo. Nunca infere processo a partir de tese. */
@Composable
fun ProcessosRelacionados(
    repo: LawRepository,
    normUid: String,
    articleUid: String,
    modifier: Modifier = Modifier,
    onOpenArea: (() -> Unit)? = null
) {
    var processos by remember { mutableStateOf<List<JurisProcess>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(normUid, articleUid) {
        val doArtigo = repo.jurisRefsForArticle(articleUid)
        val daNorma = repo.jurisRefsForNorm(normUid)
        processos = (doArtigo + daNorma).distinctBy { it.refId }
    }
    if (processos.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "Processos relacionados", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            text = "Vínculo a partir de citação literal no texto legal; " +
                "sem texto decisório e sem tese inferida.",
            fontSize = 12.sp, color = Cj.OnSurfaceVariant
        )
        processos.forEach { processo ->
            ProcessoCardF1(
                processo = processo,
                onAlternarAcompanhamento = { refId ->
                    if (refId.isBlank()) return@ProcessoCardF1
                    scope.launch { repo.alternarJurisFavorito(refId) }
                }
            )
        }
        if (onOpenArea != null) {
            Text(
                text = "Ver todos em Processos e julgados",
                color = Cj.Primary,
                fontSize = 13.sp,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { onOpenArea() }
            )
        }
    }
}

/** Resumo na tela da norma; leva à área própria sem reveal de tese. */
@Composable
fun ProcessosRelacionadosResumo(
    repo: LawRepository,
    normUid: String,
    modifier: Modifier = Modifier,
    onOpenArea: () -> Unit
) {
    var total by remember { mutableStateOf(0) }
    LaunchedEffect(normUid) {
        total = repo.jurisRefsForNorm(normUid).distinctBy { it.refId }.size
    }
    if (total == 0) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenArea() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Processos relacionados ($total)",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Cj.Primary,
            textDecoration = TextDecoration.Underline
        )
    }
}

/** Área própria com cobertura declarada, limitações e acompanhamento individual. */
@Composable
fun JurisScreen(
    repo: LawRepository,
    prefs: Prefs,
    onBack: () -> Unit,
    onOpenArticle: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var processos by remember { mutableStateOf<List<JurisProcess>>(emptyList()) }
    var cobertura by remember { mutableStateOf<JurisCoverage?>(null) }
    var filtro by remember { mutableStateOf<String?>(null) }
    var avisoNovos by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val vistos = prefs.jurisSeen.split('\n').associate { linha ->
            val partes = linha.split('=', limit = 2)
            partes.first() to partes.getOrNull(1)
        }
        processos = repo.allJurisRefs()
        cobertura = repo.jurisCoverage()
        avisoNovos = processos.any { processo ->
            val anterior = vistos[processo.refId]
            anterior != null && anterior != processo.movimentos.firstOrNull()?.data.orEmpty()
        }
        prefs.jurisSeen = processos.joinToString("\n") { processo ->
            "${processo.refId}=${processo.movimentos.firstOrNull()?.data.orEmpty()}"
        }
    }

    val tribunais = remember(processos) {
        processos.map { it.tribunal }.distinct().sorted()
    }
    val visiveis = processos.filter { filtro == null || it.tribunal == filtro }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.ArrowBack,
                contentDescription = "Voltar",
                tint = Cj.Primary,
                modifier = Modifier.clickable { onBack() }
            )
            Spacer(Modifier.padding(horizontal = 6.dp))
            Text(
                text = "Processos e julgados",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Cj.OnSurface,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = "Capa processual oficial e links profundos. Nenhuma tese, ementa " +
                "ou texto de decisão é exibido neste app.",
            fontSize = 12.sp, color = Cj.OnSurfaceVariant
        )
        if (avisoNovos) {
            Spacer(Modifier.height(8.dp))
            MetaBadge(text = "Novo andamento desde a última visita", color = Cj.Danger)
        }
        cobertura?.let { info ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Cobertura declarada por tribunal: " +
                    (info.porTribunal.joinToString(", ") { "${it.first} (${it.second})" }
                        .ifBlank { "nenhuma capa confirmada" }),
                fontSize = 12.sp, color = Cj.OnSurfaceVariant
            )
            Text(
                text = "Limitações: " +
                    info.lacunas.joinToString("; ").ifBlank { "nenhuma registrada" },
                fontSize = 11.sp, color = Cj.OnSurfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CjChip(text = "Todos", selected = filtro == null) { filtro = null }
            tribunais.forEach { tribunal ->
                CjChip(text = tribunal, selected = filtro == tribunal) { filtro = tribunal }
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(visiveis, key = { it.refId }) { processo ->
                ProcessoCardF1(
                    processo = processo,
                    onAlternarAcompanhamento = { refId ->
                        if (refId.isBlank()) return@ProcessoCardF1
                        scope.launch {
                            val adicionado = repo.alternarJurisFavorito(refId)
                            Toast.makeText(
                                context,
                                if (adicionado) "Processo acompanhado" else "Acompanhamento removido",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
                val alvo = processo.targets.firstOrNull()
                if (alvo != null) {
                    Text(
                        text = "Dispositivo vinculado: ${alvo.articleNumber}",
                        color = Cj.Primary,
                        fontSize = 12.sp,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onOpenArticle(alvo.articleUid) }
                    )
                }
            }
            if (visiveis.isEmpty()) {
                item {
                    Text(
                        text = "Nenhuma capa confirmada neste filtro. " +
                            "Lacuna explícita vale mais que metadado inferido.",
                        fontSize = 13.sp, color = Cj.Danger
                    )
                }
            }
        }
    }
}
