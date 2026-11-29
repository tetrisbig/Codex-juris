package com.codex.juris.ui

import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.NavType
import com.codex.juris.data.IngestState
import com.codex.juris.data.LawRepository
import com.codex.juris.data.Prefs
import com.codex.juris.data.update.DataUpdateCoordinator
import com.codex.juris.ui.screens.ArticleScreen
import com.codex.juris.ui.screens.CompareScreen
import com.codex.juris.ui.screens.HubScreen
import com.codex.juris.ui.screens.JurisScreen
import com.codex.juris.ui.screens.NotesScreen
import com.codex.juris.ui.screens.ProfileScreen
import com.codex.juris.ui.screens.ReaderScreen
import com.codex.juris.ui.screens.SearchScreen
import com.codex.juris.ui.screens.ShareScreen
import com.codex.juris.ui.theme.Cj
import kotlinx.coroutines.launch

object Routes {
    const val HUB = "hub"
    const val SEARCH = "search"
    const val NOTES = "notes"
    const val PROFILE = "profile"
    const val JURIS = "juris"

    fun reader(normUid: String, articleUid: String? = null): String =
        "reader/${Uri.encode(normUid)}" + if (articleUid.isNullOrBlank()) "" else "?art=${Uri.encode(articleUid)}"

    fun article(uid: String) = "article/${Uri.encode(uid)}"
    fun compare(uid: String) = "compare/${Uri.encode(uid)}"
    fun share(uid: String) = "share/${Uri.encode(uid)}"
}

private data class Tab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val tabs = listOf(
    Tab(Routes.HUB, "Leis", Icons.Filled.List),
    Tab(Routes.SEARCH, "Pesquisa", Icons.Filled.Search),
    Tab(Routes.NOTES, "Anotações", Icons.Filled.Edit),
    Tab(Routes.JURIS, "Processos", Icons.Filled.Info),
    Tab(Routes.PROFILE, "Perfil", Icons.Filled.Person)
)

@Composable
fun CodexApp() {
    val context = LocalContext.current
    val repo = remember { LawRepository.get(context) }
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val ingest by repo.ingest.collectAsState()

    val coordenador = remember(prefs.updateBaseUrl, prefs.dataVersion) {
        DataUpdateCoordinator(
            raizDados = java.io.File(context.filesDir, "data"),
            raizTemporaria = java.io.File(context.filesDir, "updates"),
            baseUrl = prefs.updateBaseUrl,
            versaoAtual = { prefs.dataVersion.ifBlank { repo.versaoBase().orEmpty() } },
            aoAplicar = { versao, arquivos ->
                // O job diário só muda timeline.json. Nesse caso não relemos os
                // 21 MB de history.json nem mostramos a tela de ingestão: a OTA
                // roda em background e a interface abre normalmente.
                val resultado = when {
                    arquivos.isEmpty() -> Result.success(Unit)
                    arquivos == setOf("senado/timeline.json") -> repo.reingestTimelineOnly()
                    else -> repo.reingest(silencioso = true)
                }
                val ok = resultado.isSuccess
                runCatching { repo.registrarAtualizacao(versao, arquivos.size, ok) }
                if (ok) prefs.dataVersion = versao
                ok
            },
            assetLocal = { nome ->
                runCatching { context.assets.open(nome).use { it.readBytes() } }.getOrNull()
            },
        )
    }

    LaunchedEffect(Unit) {
        repo.ensureIngested()
        val estado = coordenador.verificarAoAbrir(prefs.lastUpdateCheck)
        prefs.lastUpdateCheck = System.currentTimeMillis()
        prefs.lastUpdateResult = estado.status.name +
            (estado.mensagem?.let { ": $it" } ?: "")
    }

    if (!ingest.done) {
        IngestScreen(ingest) {
            if (ingest.error != null) scope.launch { repo.ensureIngested() }
        }
        return
    }

    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = route in setOf(
        Routes.HUB, Routes.SEARCH, Routes.NOTES, Routes.JURIS, Routes.PROFILE
    )

    Scaffold(
        containerColor = Cj.Surface,
        bottomBar = {
            if (showBar) {
                BottomBar(route = route.orEmpty(), nav = nav)
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.HUB,
            modifier = Modifier.padding(padding)
        ) {
            composable(Routes.HUB) {
                HubScreen(
                    repo = repo,
                    onOpenNorm = { uid, articleUid -> nav.navigate(Routes.reader(uid, articleUid)) },
                    onOpenArticle = { uid -> nav.navigate(Routes.article(uid)) },
                    onSearch = { nav.navigate(Routes.SEARCH) },
                    onOpenNotes = { nav.navigate(Routes.NOTES) },
                    onOpenProfile = { nav.navigate(Routes.PROFILE) }
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    repo = repo,
                    prefs = prefs,
                    onOpenArticle = { uid -> nav.navigate(Routes.article(uid)) }
                )
            }

            composable(Routes.NOTES) {
                NotesScreen(
                    repo = repo,
                    onOpenArticle = { uid -> nav.navigate(Routes.article(uid)) }
                )
            }

            composable(Routes.PROFILE) {
                ProfileScreen(repo = repo, prefs = prefs, coordenador = coordenador)
            }

            composable(Routes.JURIS) {
                JurisScreen(
                    repo = repo,
                    prefs = prefs,
                    onBack = { nav.popBackStack() },
                    onOpenArticle = { uid -> nav.navigate(Routes.article(uid)) }
                )
            }

            composable(
                route = "reader/{uid}?art={art}",
                arguments = listOf(
                    navArgument("uid") { type = NavType.StringType },
                    navArgument("art") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) { entry ->
                val normUid = Uri.decode(entry.arguments?.getString("uid").orEmpty())
                val artUid = entry.arguments?.getString("art").orEmpty().let {
                    if (it.isBlank()) null else Uri.decode(it)
                }
                ReaderScreen(
                    repo = repo,
                    prefs = prefs,
                    normUid = normUid,
                    initialArticleUid = artUid,
                    onBack = { nav.popBackStack() },
                    onOpenArticle = { uid -> nav.navigate(Routes.article(uid)) },
                    onCompare = { uid -> nav.navigate(Routes.compare(uid)) },
                    onShare = { uid -> nav.navigate(Routes.share(uid)) },
                    onOpenJuris = { nav.navigate(Routes.JURIS) }
                )
            }

            composable("article/{uid}") { entry ->
                val uid = Uri.decode(entry.arguments?.getString("uid").orEmpty())
                ArticleScreen(
                    repo = repo,
                    prefs = prefs,
                    articleUid = uid,
                    onBack = { nav.popBackStack() },
                    onOpenArticle = { other -> nav.navigate(Routes.article(other)) },
                    onCompare = { nav.navigate(Routes.compare(uid)) },
                    onShare = { nav.navigate(Routes.share(uid)) },
                    onOpenJuris = { nav.navigate(Routes.JURIS) }
                )
            }

            composable("compare/{uid}") { entry ->
                val uid = Uri.decode(entry.arguments?.getString("uid").orEmpty())
                CompareScreen(
                    repo = repo,
                    articleUid = uid,
                    onBack = { nav.popBackStack() }
                )
            }

            composable("share/{uid}") { entry ->
                val uid = Uri.decode(entry.arguments?.getString("uid").orEmpty())
                ShareScreen(
                    repo = repo,
                    articleUid = uid,
                    onBack = { nav.popBackStack() }
                )
            }
        }
    }
}

@Composable
private fun BottomBar(route: String, nav: NavHostController) {
    Surface(color = Cj.Surface.copy(alpha = 0.96f), tonalElevation = 0.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(80.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = route == tab.route
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            if (!selected) {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) Cj.PrimaryContainer else Color.Transparent
                    ) {
                        Box(
                            modifier = Modifier.size(width = 56.dp, height = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) Cj.OnPrimaryContainer else Cj.OnSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Cj.OnSurface else Cj.OnSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun IngestScreen(state: IngestState, onRetry: () -> Unit) {
    val progress by animateFloatAsState(
        targetValue = state.progress,
        label = "ingest"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Cj.Surface)
            .statusBarsPadding()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Cj.SurfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, Cj.Outline)
            ) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    if (state.error == null) {
                        CircularProgressIndicator(
                            color = Cj.Primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(30.dp)
                        )
                    } else {
                        Text("!", color = Cj.Danger, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Text(
                text = if (state.error == null) "Preparando a base offline" else "Falha ao preparar a base",
                fontFamily = Cj.Serif,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Cj.OnSurface
            )
            Text(
                text = state.error
                    ?: "Indexando ${state.norms.coerceAtLeast(1)} normas e ${state.articles} artigos do LawCodex/br.",
                fontSize = 12.sp,
                color = Cj.OnSurfaceVariant
            )

            if (state.error == null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = Cj.Primary,
                    trackColor = Cj.Outline
                )
            }

            Text(
                text = "${(progress * 100).toInt()}%",
                fontFamily = Cj.Mono,
                fontSize = 11.sp,
                color = Cj.Secondary
            )

            if (state.error != null) {
                Surface(
                    modifier = Modifier.clickable(onClick = onRetry),
                    shape = RoundedCornerShape(10.dp),
                    color = Cj.Primary
                ) {
                    Text(
                        "Tentar novamente",
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}
