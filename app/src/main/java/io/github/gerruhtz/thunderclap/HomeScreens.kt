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

private val Slate = Color(0xFF7C86C9)

/** Behind the symbols on tiles, which are white in every theme. */
private val TileBase = Color(0xFF14172B)

private const val LARGE = 1000
private const val SMALL = 300

private fun consoleColor(id: String): Color = consoleById(id)?.let { Color(it.color) } ?: Slate

private fun Tile.color(): Color = when (this) {
    is Tile.OfConsole -> Color(console.color)
    else -> game?.let { consoleColor(it.consoleId) } ?: Slate
}

private fun Tile.label(): String = when (this) {
    is Tile.LastPlayed -> game.title
    is Tile.AllGames -> "All games"
    is Tile.OfConsole -> console.name
    is Tile.OfGame -> game.title
    is Tile.OfApp -> app.label
    Tile.AllApps -> "Apps"
    Tile.Settings -> "Settings"
    Tile.AddFolder -> "Add ROM folder"
}

private fun games(count: Int) = if (count == 1) "1 game" else "$count games"

/** Where you browse, on either screen. */
@Composable
fun BrowseScreen(activity: HomeActivity) {
    Box(Modifier.fillMaxSize().background(palette.background)) {
        // Each page gets its own scroll position.
        key(Home.page) {
            if (Home.page is Page.Games && !Home.browsingOnBottom) GamesPage(activity) else TilesPage(activity)
        }
        Home.menu?.let { MenuPanel(activity, it) }
    }
}

@Composable
private fun TilesPage(activity: HomeActivity) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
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
            else -> null
        }
        val hints = when (tile) {
            is Tile.OfApp -> "A  Top screen     X  Bottom screen     Y  Options     B  Back"
            is Tile.LastPlayed -> "A  Play     Y  Options"
            is Tile.OfGame -> "A  Play     Y  Options     B  Back"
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
                        val opens = tile !is Tile.OfGame || index == selection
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
                is Tile.OfGame -> GameImage(tile.game, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize())
                is Tile.OfApp -> Image(tile.app.icon, contentDescription = null, modifier = Modifier.size(56.dp))
                is Tile.AllGames -> Symbol("All")
                Tile.AddFolder -> Symbol("+")
                Tile.Settings -> Symbol("⚙")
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
private fun Symbol(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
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
    val image = rememberImage(Home.image(game, art) ?: Home.image(game, fallback), size) ?: return
    Image(image, contentDescription = null, modifier = modifier, contentScale = scale, alpha = alpha)
}

/** The list of games, next to the art of the selected one. */
@Composable
private fun GamesPage(activity: HomeActivity) {
    val console = (Home.page as? Page.Games)?.console
    val game = Home.selected?.game
    Box(Modifier.fillMaxSize()) {
        if (game != null) Backdrop(game)
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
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
                    if (game != null) GameDetails(activity, game)
                }
            }
            Footer(console?.name ?: "All games", "A  Play     Y  Options     B  Back")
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
private fun ColumnScope.GameDetails(activity: HomeActivity, game: Game) {
    Box(
        modifier = Modifier.weight(1f, fill = false).clickable { Home.activate(activity) },
        contentAlignment = Alignment.Center,
    ) {
        val image = rememberImage(Home.image(game, Art.Box) ?: Home.image(game, Art.Screen), LARGE)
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
        text = "${consoleById(game.consoleId)?.name}  ·  ${Home.emulatorName(game)}",
        color = palette.soft,
        style = MaterialTheme.typography.bodyMedium,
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
            if (game != null) {
                GameDetails(activity, game)
            } else if (tile != null) {
                Text(
                    text = tile.label(),
                    color = palette.text,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                if (tile is Tile.OfConsole) {
                    Text(games(tile.count), color = palette.soft, style = MaterialTheme.typography.titleLarge)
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
