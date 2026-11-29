package com.codex.juris.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.data.Prefs
import com.codex.juris.data.Stats
import com.codex.juris.data.update.DataUpdateCoordinator
import com.codex.juris.ui.formatIsoDate
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

@Composable
fun ProfileScreen(repo: LawRepository, prefs: Prefs, coordenador: DataUpdateCoordinator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ingest by repo.ingest.collectAsState()
    var stats by remember { mutableStateOf<Stats?>(null) }
    var norms by remember { mutableStateOf<List<Norm>>(emptyList()) }
    var resultadoAtualizacao by remember { mutableStateOf(prefs.lastUpdateResult) }
    var verificando by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { stats = repo.stats(); norms = repo.norms() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Perfil e base", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("Normas", "${stats?.norms ?: 0}", Modifier.weight(1f))
            StatCard("Artigos", "${stats?.articles ?: 0}", Modifier.weight(1f))
            StatCard("Notas", "${stats?.notes ?: 0}", Modifier.weight(1f))
        }

        SectionCard("Atualização da base") {
            val versaoBase = prefs.dataVersion.ifBlank { "embutida no app" }
            val dataChecagem = if (prefs.lastUpdateCheck > 0L)
                formatIsoDate(Instant.ofEpochMilli(prefs.lastUpdateCheck).atZone(ZoneId.systemDefault()).toLocalDate().toString())
            else "ainda não verificada"
            Text("Versão: $versaoBase", color = Cj.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("Última verificação: $dataChecagem", color = Cj.OnSurfaceVariant, fontSize = 12.sp)
            Text(resultadoAtualizacao.ifBlank { "Sem verificação nesta sessão." }, color = Cj.OnSurfaceVariant, fontSize = 12.sp)
            ActionButton(if (verificando) "Verificando…" else "Verificar atualizações", primary = true, enabled = !verificando) {
                verificando = true
                scope.launch {
                    try {
                        val estado = coordenador.verificar()
                        prefs.lastUpdateCheck = System.currentTimeMillis()
                        prefs.lastUpdateResult = estado.status.name + (estado.mensagem?.let { ": $it" } ?: "")
                        resultadoAtualizacao = prefs.lastUpdateResult
                        stats = repo.stats(); norms = repo.norms()
                        val msg = when (estado.status) {
                            com.codex.juris.data.update.UpdateStatus.APLICADO -> "Base atualizada para ${estado.version}"
                            com.codex.juris.data.update.UpdateStatus.SEM_MUDANCA -> "Base já está na versão mais recente"
                            com.codex.juris.data.update.UpdateStatus.SILENCIOSO -> "Sem canal de atualização configurado"
                            else -> "Atualização não aplicada; base preservada"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } finally { verificando = false }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Reprocessar base local", color = Cj.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("Reprocessa os arquivos do app e registra nova versão quando o texto mudar.", color = Cj.OnSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
            if (ingest.running) {
                LinearProgressIndicator(progress = { ingest.progress }, modifier = Modifier.fillMaxWidth().height(4.dp), color = Cj.Primary, trackColor = Cj.OutlineVariant)
            }
            ActionButton(if (ingest.running) "Reprocessando…" else "Reprocessar agora", primary = false, enabled = !ingest.running) {
                scope.launch {
                    val resultado = repo.reingest()
                    stats = repo.stats(); norms = repo.norms()
                    if (resultado.isFailure) {
                        val versao = prefs.dataVersion.ifBlank { repo.versaoBase().orEmpty() }
                        runCatching { repo.registrarAtualizacao(versao, 0, ok = false) }
                    }
                    Toast.makeText(context, if (resultado.isSuccess) "Base reprocessada" else "Falha ao reprocessar — base anterior preservada", Toast.LENGTH_SHORT).show()
                }
            }
        }

        SectionCard("Base de dados") {
            Text("LawCodex/br · snapshot ${formatIsoDate(stats?.retrieved.orEmpty())}", color = Cj.OnSurfaceVariant, fontSize = 12.sp)
            norms.forEach { norm ->
                Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(norm.shortName, color = Cj.Secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp))
                    Text(norm.title, color = Cj.OnSurfaceVariant, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${norm.articleCount}", color = Cj.Outline, fontSize = 12.sp)
                }
            }
        }

        SectionCard("Sobre") {
            Text("Codex Juris 1.7", color = Cj.OnSurface, fontWeight = FontWeight.SemiBold)
            Text("Leitor offline de legislação, com busca, anotações, comparação e citações.", color = Cj.OnSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
            Text("Aviso: textos compilados não substituem o Diário Oficial. Este app não presta consultoria jurídica.", color = Cj.OnSurfaceVariant, fontSize = 11.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable private fun SectionCard(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = Cj.SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Cj.Primary)
            content()
        }
    }
}

@Composable private fun ActionButton(text: String, primary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = if (primary) Cj.PrimaryContainer else Cj.SurfaceContainerHigh,
        border = if (primary) null else BorderStroke(1.dp, Cj.OutlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text,
            modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = if (primary) Cj.OnPrimaryContainer else Cj.OnSurface,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
    }
}

@Composable private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(20.dp), color = Cj.SurfaceContainerLow) {
        Column(Modifier.padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Cj.OnSurface)
            Text(label, fontSize = 12.sp, color = Cj.OnSurfaceVariant)
        }
    }
}
