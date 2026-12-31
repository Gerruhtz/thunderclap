package io.github.gerruhtz.thunderclap

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File

private val Slate = Color(0xFF7C86C9)

/** Behind the symbols on tiles, which are white in every theme. */
private val TileBase = Color(0xFF14172B)

private val TAB_BAR_HEIGHT = 48.dp

private const val LARGE = 1000
private const val SMALL = 300
private const val COVER_DELAY_MS = 120L

private fun consoleColor(id: String): Color = consoleById(id)?.let { Color(it.color) } ?: Slate

private fun Tile.color(): Color = when (this) {
    is Tile.OfConsole -> Color(console.color)
    is Tile.OfPlatform -> Color(platform.console.color)
    else -> game?.let { consoleColor(it.consoleId) } ?: Slate
}

private fun Tile.label(): String = when (this) {
    is Tile.LastPlayed -> game.title
    is Tile.AllGames -> "All games"
    is Tile.OfConsole -> console.name
    is Tile.OfGame -> game.title
    is Tile.OfApp -> app.label
    Tile.Remote -> "RomM"
    is Tile.OfPlatform -> platform.console.name
    is Tile.OfRemote -> remote.game.title
    Tile.AllApps -> "Apps"
    Tile.Settings -> "Settings"
    is Tile.OfSetting -> item.label
    Tile.AddFolder -> "Add ROM folder"
}

private fun games(count: Int) = if (count == 1) "1 game" else "$count games"

/** Where you browse, on either screen. */
@Composable
fun BrowseScreen(activity: HomeActivity) {
    Box(Modifier.fillMaxSize().background(palette.background)) {
        // Each page gets its own scroll position.
        key(Home.page) {
            when {
                Home.page == Page.Settings -> SettingsPage(activity)
                Home.page.isList && !Home.browsingOnBottom -> GamesPage(activity)
                else -> TilesPage(activity)
            }
        }
        if (!Home.browsingOnBottom) TabBar(Modifier.align(Alignment.TopCenter))
        Home.emptyReason?.let {
            Text(it, Modifier.align(Alignment.Center), color = palette.soft, style = MaterialTheme.typography.titleMedium)
        }
        Home.menu?.let { MenuPanel(activity, it) }
    }
}

/** Keeps a page clear of the system bars, and of the tabs if there are any. */
@Composable
private fun Modifier.pagePadding(): Modifier =
    safeDrawingPadding().padding(top = if (Home.browsingOnBottom) 0.dp else TAB_BAR_HEIGHT)

@Composable
private fun TabBar(modifier: Modifier) {
    Row(
        modifier = modifier.safeDrawingPadding().height(TAB_BAR_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ButtonHint("L1")
        Home.tabs.forEach { tab ->
            val selected = tab == Home.page.tab
            Text(
                text = tab.label,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (selected) Lightning else palette.panel.copy(alpha = 0.8f))
                    .clickable { Home.openTab(tab) }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                color = if (selected) OnLightning else palette.text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        ButtonHint("R1")
    }
}

@Composable
private fun ButtonHint(button: String) {
    Text(
        text = button,
        modifier = Modifier.padding(horizontal = 8.dp),
        color = palette.soft,
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
private fun SettingsPage(activity: HomeActivity) {
    val tiles = Home.tiles
    val selection = Home.selection
    val state = rememberLazyListState()
    LaunchedEffect(selection) { state.keepVisible(selection) }
    Column(Modifier.fillMaxSize().pagePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyColumn(
            modifier = Modifier.weight(1f).widthIn(max = 560.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            state = state,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
                val selected = index == selection
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Lightning else palette.panel)
                        .clickable {
                            Home.select(index)
                            Home.activate(activity)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    val color = if (selected) OnLightning else palette.text
                    Text(tile.label(), Modifier.weight(1f), color = color)
                    if ((tile as? Tile.OfSetting)?.item?.checked == true) {
                        Text("✓", color = if (selected) OnLightning else palette.accentText)
                    }
                }
            }
        }
        Footer("Settings", "A  Choose     B  Back")
    }
}

@Composable
private fun TilesPage(activity: HomeActivity) {
    Column(Modifier.fillMaxSize().pagePadding()) {
        if (Home.browsingOnBottom && Home.drawerOpen) {
            AppDrawer(activity, Modifier.weight(1f).padding(20.dp))
        } else {
            TileGrid(activity, Modifier.weight(1f))
        }
        if (Home.browsingOnBottom) Dock(activity)
        val tile = Home.selected
        val detail = when (tile) {
            is Tile.LastPlayed -> "Last played"
            is Tile.AllGames -> games(tile.count)
            is Tile.OfConsole -> games(tile.count)
            is Tile.OfPlatform -> games(tile.platform.count)
            Tile.Remote -> Home.downloadSummary ?: "Games on your server"
            else -> null
        }
        val hints = when (tile) {
            is Tile.OfApp -> "A  Top screen     X  Bottom screen     Y  Options     B  Back"
            is Tile.LastPlayed -> "A  Play     Y  Options"
            is Tile.OfGame -> "A  Play     Y  Options     B  Back"
            is Tile.OfRemote -> "A  ${Home.gameAction(tile)}     Y  Options     B  Back"
            is Tile.OfPlatform -> "A  Open     B  Back"
            else -> "A  Open     Y  Options"
        }
        // The preview on top already names the selected tile.
        val title = if (Home.browsingOnBottom) "" else listOfNotNull(tile?.label(), detail).joinToString("  ·  ")
        Footer(title, hints)
    }
}

@Composable
private fun Footer(title: String, hints: String) {
    val message = Home.message
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = message ?: title,
            modifier = Modifier.weight(1f),
            color = if (message != null) palette.accentText else palette.text,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(Home.progress ?: hints, color = palette.soft, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

@Composable
private fun TileGrid(activity: HomeActivity, modifier: Modifier) {
    val tiles = Home.tiles
    val selection = Home.selection
    val state = rememberLazyGridState(initialFirstVisibleItemIndex = selection)
    // Also when tiles appear, because the grid then holds on to its old position.
    LaunchedEffect(selection, tiles.size) {
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.find { it.index == selection }
        val fits = item != null &&
            layout.totalItemsCount == tiles.size &&
            item.offset.y >= 0 &&
            item.offset.y + item.size.height <= layout.viewportEndOffset
        if (!fits) state.animateScrollToItem(selection)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(Home.columns),
        modifier = modifier.fillMaxWidth(),
        state = state,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(
            items = tiles,
            key = { _, tile -> tile.key },
            span = { _, tile -> GridItemSpan(tile.span) },
        ) { index, tile ->
            TileCard(
                tile = tile,
                selected = index == selection,
                modifier = Modifier.combinedClickable(
                    onLongClick = {
                        Home.select(index)
                        Home.openMenu()
                    },
                    onClick = {
                        // A first tap on a game only shows it, a second one plays it.
                        val opens = (tile !is Tile.OfGame && tile !is Tile.OfRemote) || index == selection
                        Home.select(index)
                        if (opens) Home.activate(activity)
                    },
                ),
            )
        }
    }
}

@Composable
private fun TileCard(tile: Tile, selected: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val color = tile.color()
    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) Lightning else palette.panel)
            .then(modifier)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(TileBase)
                .background(Brush.linearGradient(listOf(color.copy(alpha = 0.7f), color.copy(alpha = 0.2f))))
                .border(2.dp, color, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when (tile) {
                is Tile.LastPlayed -> GameImage(tile.game, Art.Screen, Art.Box, SMALL * 2, Modifier.fillMaxSize())
                is Tile.OfConsole -> {
                    GameImage(tile.cover, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize(), alpha = 0.25f)
                    Symbol(tile.console.short)
                }
                is Tile.OfGame -> {
                    GameImage(tile.game, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize())
                    Home.mark(tile)?.let { Mark(it, Modifier.align(Alignment.TopEnd)) }
                }
                is Tile.OfRemote -> {
                    GameImage(tile.remote.game, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize())
                    Home.mark(tile)?.let { Mark(it, Modifier.align(Alignment.TopEnd)) }
                }
                is Tile.OfPlatform -> Symbol(tile.platform.console.short)
                Tile.Remote -> Symbol("RomM")
                is Tile.OfApp -> Image(tile.app.icon, contentDescription = null, modifier = Modifier.size(56.dp))
                is Tile.AllGames -> Symbol("All")
                Tile.AddFolder -> Symbol("+")
                Tile.Settings, is Tile.OfSetting -> Symbol("⚙")
                Tile.AllApps -> Symbol("Apps")
            }
        }
        Text(
            text = tile.label(),
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            color = if (selected) OnLightning else palette.text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Mark(text: String, modifier: Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Lightning).padding(horizontal = 6.dp),
        color = OnLightning,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun Symbol(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

/** Games on RomM only have a cover, which we get when it is needed. */
@Composable
private fun imageFile(game: Game, art: Art, fallback: Art, size: Int): File? {
    if (!game.isRemote) return Home.image(game, art) ?: Home.image(game, fallback)
    val large = size > SMALL
    return key(game.uri, large) {
        produceState<File?>(null) {
            // Not for games that only scroll by.
            delay(COVER_DELAY_MS)
            value = Home.remoteCover(game, large)
        }.value
    }
}

/** Shows [art], or [fallback] when the game has no such image. */
@Composable
private fun GameImage(
    game: Game,
    art: Art,
    fallback: Art,
    size: Int,
    modifier: Modifier,
    scale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
) {
    val image = rememberImage(imageFile(game, art, fallback, size), size) ?: return
    Image(image, contentDescription = null, modifier = modifier, contentScale = scale, alpha = alpha)
}

/** The list of games, next to the art of the selected one. */
@Composable
private fun GamesPage(activity: HomeActivity) {
    val page = Home.page
    val console = if (page is Page.RemoteGames) page.platform.console else (page as? Page.Games)?.console
    val tile = Home.selected
    val game = tile?.game
    Box(Modifier.fillMaxSize()) {
        if (game != null) Backdrop(game)
        Column(Modifier.fillMaxSize().pagePadding()) {
            Row(
                modifier = Modifier.weight(1f).padding(start = 20.dp, top = 12.dp, end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                GameList(activity, console, Modifier.fillMaxHeight().weight(0.38f))
                Column(
                    modifier = Modifier.fillMaxHeight().weight(0.62f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    if (tile != null && game != null) GameDetails(activity, tile, game)
                }
            }
            val title = console?.name ?: "All games"
            Footer(
                title = if (page is Page.RemoteGames) "RomM  ·  $title" else title,
                hints = "A  ${tile?.let(Home::gameAction) ?: "Play"}     Y  Options     L2 R2  Letter     B  Back",
            )
        }
    }
}

@Composable
private fun Backdrop(game: Game) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(palette.background, consoleColor(game.consoleId)))))
    val hero = Home.image(game, Art.Hero)
    if (hero != null) {
        rememberImage(hero, LARGE)?.let {
            Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    } else {
        GameImage(game, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize().blur(28.dp), alpha = 0.6f)
    }
    Box(Modifier.fillMaxSize().background(palette.background.copy(alpha = palette.veil)))
}

@Composable
private fun GameList(activity: HomeActivity, console: Console?, modifier: Modifier) {
    val tiles = Home.tiles
    val selection = Home.selection
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selection - 3).coerceAtLeast(0))
    LaunchedEffect(selection) { state.keepVisible(selection) }
    LazyColumn(
        modifier = modifier.clip(RoundedCornerShape(20.dp)).background(palette.background.copy(alpha = 0.75f)),
        state = state,
        contentPadding = PaddingValues(10.dp),
    ) {
        itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
            val selected = index == selection
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) Lightning else Color.Transparent)
                    .combinedClickable(
                        onLongClick = {
                            Home.select(index)
                            Home.openMenu()
                        },
                        // A first tap only shows the game, a second one plays it.
                        onClick = { if (selected) Home.activate(activity) else Home.select(index) },
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tile.label(),
                    modifier = Modifier.weight(1f),
                    color = if (selected) OnLightning else palette.text,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Home.mark(tile)?.let {
                    Text(it, color = if (selected) OnLightning else palette.accentText, style = MaterialTheme.typography.labelSmall)
                }
                if (console == null) {
                    Text(
                        text = tile.game?.let { consoleById(it.consoleId)?.short }.orEmpty(),
                        color = if (selected) OnLightning else palette.soft,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.GameDetails(activity: HomeActivity, tile: Tile, game: Game) {
    Box(
        modifier = Modifier.weight(1f, fill = false).clickable { Home.activate(activity) },
        contentAlignment = Alignment.Center,
    ) {
        val image = rememberImage(imageFile(game, Art.Box, Art.Screen, LARGE), LARGE)
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                // As large as fits, with the rounded corners on the image itself.
                modifier = Modifier
                    .aspectRatio(image.width.toFloat() / image.height)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Fit,
            )
        }
    }
    Text(
        text = game.title,
        color = palette.text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        text = Home.details(tile),
        color = palette.soft,
        style = MaterialTheme.typography.bodyMedium,
    )
    Home.source(tile)?.let { SourceLabel(it) }
}

/** Filled for RomM and outlined for manual, so you see the difference at a glance. */
@Composable
private fun SourceLabel(source: Source) {
    val shape = RoundedCornerShape(12.dp)
    val fromRomm = source == Source.RomM
    Text(
        text = source.label,
        modifier = Modifier
            .clip(shape)
            .background(if (fromRomm) Lightning else palette.background.copy(alpha = 0.5f))
            .border(1.dp, if (fromRomm) Lightning else palette.soft, shape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        color = if (fromRomm) OnLightning else palette.text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
    )
}

private suspend fun LazyListState.keepVisible(index: Int) {
    val visible = layoutInfo.visibleItemsInfo
    val fits = visible.any {
        it.index == index && it.offset >= 0 && it.offset + it.size <= layoutInfo.viewportEndOffset
    }
    if (visible.isNotEmpty() && !fits) animateScrollToItem((index - 3).coerceAtLeast(0))
}

/** The top screen while browsing on the bottom: a large view of the selection. */
@Composable
fun PreviewScreen(activity: HomeActivity) {
    val tile = Home.selected
    val game = tile?.game
    val shown = game ?: (tile as? Tile.OfConsole)?.cover
    Box(Modifier.fillMaxSize().background(palette.background)) {
        if (shown != null) Backdrop(shown)
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            if (tile != null && game != null) {
                GameDetails(activity, tile, game)
            } else if (tile != null) {
                Text(
                    text = tile.label(),
                    color = palette.text,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                val count = (tile as? Tile.OfConsole)?.count ?: (tile as? Tile.OfPlatform)?.platform?.count
                if (count != null) {
                    Text(games(count), color = palette.soft, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** The bottom screen while browsing on top. */
@Composable
fun CompanionScreen(activity: HomeActivity) {
    Box(Modifier.fillMaxSize().background(palette.background)) {
        val tile = Home.selected
        val game = tile?.game
        val shown = game ?: (tile as? Tile.OfConsole)?.cover
        if (shown != null) {
            GameImage(shown, Art.Screen, Art.Box, SMALL, Modifier.fillMaxSize().blur(24.dp), alpha = 0.4f)
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    Home.drawerOpen -> AppDrawer(activity, Modifier.fillMaxSize())
                    game != null && Home.image(game, Art.Screen) != null -> GameImage(
                        game,
                        Art.Screen,
                        Art.Box,
                        LARGE,
                        Modifier.fillMaxSize(),
                        scale = ContentScale.Fit,
                    )
                    tile != null -> Text(
                        text = tile.label(),
                        color = palette.text,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Dock(activity)
        }
    }
}

/** Your favorite apps, which open on this screen. */
@Composable
private fun Dock(activity: HomeActivity) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
    ) {
        val shape = RoundedCornerShape(14.dp)
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(shape)
                .background(if (Home.drawerOpen) Lightning else palette.panel)
                .clickable {
                    Home.refreshApps()
                    Home.drawerOpen = !Home.drawerOpen
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("Apps", color = if (Home.drawerOpen) OnLightning else palette.text, style = MaterialTheme.typography.labelMedium)
        }
        Home.dock.take(6).forEach { app ->
            Image(
                bitmap = app.icon,
                contentDescription = app.label,
                modifier = Modifier
                    .size(56.dp)
                    .clip(shape)
                    .combinedClickable(
                        onLongClick = { Home.toggleDock(app) },
                        onClick = { Home.openOnBottom(activity, app) },
                    ),
            )
        }
    }
}

@Composable
private fun AppDrawer(activity: HomeActivity, modifier: Modifier) {
    Column(modifier) {
        Text(
            text = "Tap to open here, hold to add to the dock",
            modifier = Modifier.padding(bottom = 12.dp),
            color = palette.soft,
            style = MaterialTheme.typography.bodyMedium,
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(Home.apps, key = { it.component.flattenToString() }) { app ->
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (Home.isDocked(app)) Lightning.copy(alpha = 0.3f) else Color.Transparent)
                        .combinedClickable(
                            onLongClick = { Home.toggleDock(app) },
                            onClick = { Home.openOnBottom(activity, app) },
                        )
                        .padding(8.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(app.icon, contentDescription = null, modifier = Modifier.size(48.dp))
                    Text(
                        text = app.label,
                        color = palette.text,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuPanel(activity: HomeActivity, menu: Menu) {
    val state = rememberLazyListState()
    LaunchedEffect(Home.menuSelection) { state.keepVisible(Home.menuSelection) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable { Home.back() }
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(palette.panel)
                .padding(12.dp),
        ) {
            Text(
                text = menu.title,
                modifier = Modifier.padding(12.dp),
                color = palette.text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            LazyColumn(state = state) {
                itemsIndexed(menu.items) { index, item ->
                    val isSelected = index == Home.menuSelection
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) Lightning else Color.Transparent)
                            .clickable { Home.chooseMenuItem(activity, index) }
                            .padding(12.dp),
                    ) {
                        Text(
                            text = item.label,
                            modifier = Modifier.weight(1f),
                            color = if (isSelected) OnLightning else palette.text,
                        )
                        if (item.checked) Text("✓", color = if (isSelected) OnLightning else palette.accentText)
                    }
                }
            }
        }
    }
}
