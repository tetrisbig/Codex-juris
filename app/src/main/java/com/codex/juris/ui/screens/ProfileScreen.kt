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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Norm
import com.codex.juris.data.Prefs
import com.codex.juris.data.Stats
import com.codex.juris.data.update.DataUpdateCoordinator
import java.time.Instant
import java.time.ZoneId
import com.codex.juris.ui.CjCard
import com.codex.juris.ui.CjDivider
import com.codex.juris.ui.formatIsoDate
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    repo: LawRepository,
    prefs: Prefs,
    coordenador: DataUpdateCoordinator,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ingest by repo.ingest.collectAsState()

    var stats by remember { mutableStateOf<Stats?>(null) }
    var norms by remember { mutableStateOf<List<Norm>>(emptyList()) }
    var resultadoAtualizacao by remember { mutableStateOf(prefs.lastUpdateResult) }
    var verificando by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        stats = repo.stats()
        norms = repo.norms()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "Perfil e base",
            fontFamily = Cj.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = Cj.OnSurface
        )

        // Estatísticas
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("NORMAS", "${stats?.norms ?: 0}", Modifier.weight(1f))
            StatCard("ARTIGOS", "${stats?.articles ?: 0}", Modifier.weight(1f))
            StatCard("NOTAS", "${stats?.notes ?: 0}", Modifier.weight(1f))
        }

        CjCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "BASE DE DADOS",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurfaceVariant
                )
                Text(
                    "LawCodex/br",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.OnSurface
                )
                Text(
                    "Legislação federal brasileira compilada a partir do Portal da Legislação do Planalto, " +
                        "distribuída em Markdown. Snapshot de ${formatIsoDate(stats?.retrieved.orEmpty())}.",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = Cj.OnSurfaceVariant
                )
                CjDivider()
                norms.forEach { norm ->
                    Row(
                        modifier = Modifier.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            norm.shortName,
                            fontFamily = Cj.Mono,
                            fontSize = 10.sp,
                            color = Cj.Secondary,
                            modifier = Modifier.width(56.dp)
                        )
                        Text(
                            norm.title,
                            fontSize = 11.sp,
                            color = Cj.OnSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${norm.articleCount}",
                            fontFamily = Cj.Mono,
                            fontSize = 10.sp,
                            color = Cj.OnSurfaceVariant
                        )
                    }
                }
            }
        }

        CjCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "ATUALIZAÇÃO",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurfaceVariant
                )
                val versaoBase = prefs.dataVersion.ifBlank { "embutida no app" }
                val dataChecagem = if (prefs.lastUpdateCheck > 0L) {
                    formatIsoDate(
                        Instant.ofEpochMilli(prefs.lastUpdateCheck)
                            .atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    )
                } else {
                    "ainda não verificada"
                }
                Text(
                    "Base jurídica: versão $versaoBase — verificada em $dataChecagem",
                    fontSize = 11.sp,
                    color = Cj.OnSurface
                )
                Text(
                    resultadoAtualizacao.ifBlank { "Sem verificação de atualização nesta sessão." },
                    fontSize = 10.sp,
                    color = Cj.OnSurfaceVariant
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!verificando) {
                                verificando = true
                                scope.launch {
                                    try {
                                        val estado = coordenador.verificar()
                                        prefs.lastUpdateCheck = System.currentTimeMillis()
                                        prefs.lastUpdateResult = estado.status.name +
                                            (estado.mensagem?.let { ": $it" } ?: "")
                                        resultadoAtualizacao = prefs.lastUpdateResult
                                        stats = repo.stats()
                                        norms = repo.norms()
                                        Toast.makeText(
                                            context,
                                            when (estado.status) {
                                                com.codex.juris.data.update.UpdateStatus.APLICADO ->
                                                    "Base atualizada para ${estado.version}"
                                                com.codex.juris.data.update.UpdateStatus.SEM_MUDANCA ->
                                                    "Base já está na versão mais recente"
                                                com.codex.juris.data.update.UpdateStatus.SILENCIOSO ->
                                                    "Sem canal de atualização configurado"
                                                else -> "Atualização não aplicada; base preservada"
                                            },
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } finally {
                                        verificando = false
                                    }
                                }
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = Cj.Surface,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Text(
                        if (verificando) "Verificando…" else "Verificar atualizações",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 11.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Cj.Primary
                    )
                }
                CjDivider()
                Text(
                    "Reverificar a base local",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.OnSurface
                )
                Text(
                    "Reprocessa os arquivos incluídos no app e registra uma nova versão de cada artigo " +
                        "cujo texto tenha mudado — é o que alimenta a comparação de versões.",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = Cj.OnSurfaceVariant
                )

                if (ingest.running) {
                    LinearProgressIndicator(
                        progress = { ingest.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = Cj.Primary,
                        trackColor = Cj.Outline
                    )
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!ingest.running) {
                                scope.launch {
                                    val resultado = repo.reingest()
                                    stats = repo.stats()
                                    norms = repo.norms()
                                    if (resultado.isFailure) {
                                        val versao = prefs.dataVersion.ifBlank {
                                            repo.versaoBase().orEmpty()
                                        }
                                        runCatching {
                                            repo.registrarAtualizacao(versao, 0, ok = false)
                                        }
                                    }
                                    Toast.makeText(
                                        context,
                                        if (resultado.isSuccess) "Base reprocessada"
                                        else "Falha ao reprocessar — base anterior preservada",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = Cj.Surface,
                    border = BorderStroke(1.dp, Cj.Outline)
                ) {
                    Text(
                        if (ingest.running) "Reprocessando…" else "Reprocessar agora",
                        modifier = Modifier.padding(vertical = 11.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Cj.Primary
                    )
                }
            }
        }

        CjCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "SOBRE",
                    fontFamily = Cj.Mono,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    color = Cj.OnSurfaceVariant
                )
                Text(
                    "Codex Juris 1.0",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.OnSurface
                )
                Text(
                    "Leitor de legislação offline-first com busca full-text, anotações locais, " +
                        "comparação de redações e geração de cards de citação.",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = Cj.OnSurfaceVariant
                )
                CjDivider()
                Text(
                    "Aviso legal",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cj.Secondary
                )
                Text(
                    "Os textos são compilados e não substituem o publicado no Diário Oficial da União. " +
                        "O status de vigência é indicativo, conforme as anotações do Planalto. " +
                        "Este aplicativo não presta consultoria jurídica.",
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    color = Cj.OnSurfaceVariant
                )
                Text(
                    "Dados: github.com/LawCodex/br · textos legislativos não são protegidos por direito autoral (Lei 9.610/1998, art. 8º, IV).",
                    fontSize = 9.sp,
                    lineHeight = 14.sp,
                    color = Cj.OnSurfaceVariant.copy(alpha = 0.75f)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Cj.SurfaceContainer,
        border = BorderStroke(1.dp, Cj.Outline)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                value,
                fontFamily = Cj.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = Cj.OnSurface
            )
            Text(
                label,
                fontFamily = Cj.Mono,
                fontSize = 8.sp,
                letterSpacing = 0.5.sp,
                color = Cj.OnSurfaceVariant
            )
        }
    }
}
