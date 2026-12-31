package io.github.gerruhtz.thunderclap

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.delay

private val Slate = Color(0xFF7C86C9)

private val TAB_BAR_HEIGHT = 48.dp

private const val LARGE = 1000
private const val SMALL = 300
private const val COVER_DELAY_MS = 120L
private const val SCENERY_DELAY_MS = 180L
private const val SCENERY_FADE_MS = 450

/** The field can only take focus after the activity has allowed it. */
private const val FOCUS_DELAY_MS = 200L

private fun consoleColor(id: String): Color = consoleById(id)?.let { Color(it.color) } ?: Slate

private fun Tile.color(): Color = when (this) {
    is Tile.OfConsole -> Color(console.color)
    is Tile.OfPlatform -> Color(platform.console.color)
    else -> game?.let { consoleColor(it.consoleId) } ?: Slate
}

private fun Tile.subtitle(): String? = when (this) {
    is Tile.OfPlayed -> played.console
    is Tile.OfAchievement -> achievement.description + (achievement.earned?.let { "  ·  Earned ${it.take(10)}" } ?: "")
    else -> null
}

private fun Tile.label(): String = when (this) {
    is Tile.OfPlayed -> played.title
    is Tile.OfAchievement -> achievement.title
    Tile.Achievements -> "RetroAchievements"
    is Tile.LastPlayed -> game.title
    is Tile.AllGames -> "All games"
    is Tile.OfConsole -> console.name
    is Tile.OfCollection -> collection.label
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
    val page = Home.page
    val showsOne = page.isList && !Home.browsingOnBottom
    GlassScene(backdrop = { Scenery(soft = !showsOne) }) {
        // Each page gets its own scroll position.
        key(page) {
            when {
                page.isPlainList -> ListPage(activity)
                showsOne -> GamesPage(activity)
                else -> TilesPage(activity)
            }
        }
        if (!Home.browsingOnBottom) TabBar(Modifier.align(Alignment.TopCenter))
        Home.emptyReason?.let {
            Text(
                text = it,
                modifier = Modifier.align(Alignment.Center).glass(PillShape).padding(horizontal = 24.dp, vertical = 12.dp),
                color = palette.text,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Home.menu?.let { MenuPanel(activity, it) }
        if (Home.searching) SearchPrompt()
    }
}

/** What is behind the glass: art of the selected game or console, or just light in its colour. */
@Composable
private fun Scenery(soft: Boolean) {
    val tile = Home.selected
    // Follows once the selection rests, as moving fast would only make it flicker.
    val shown by produceState(tile, tile) {
        if (value != tile) delay(SCENERY_DELAY_MS)
        value = tile
    }
    Crossfade(shown, animationSpec = tween(SCENERY_FADE_MS), label = "scenery") { current ->
        val game = current?.game ?: (current as? Tile.OfConsole)?.cover ?: (current as? Tile.OfCollection)?.cover
        Box(Modifier.fillMaxSize().background(palette.background)) {
            if (game != null) Backdrop(game, soft) else Lights(current?.color() ?: Slate)
        }
    }
}

/** Coloured light, for when there is no art. */
@Composable
fun Lights(color: Color) {
    // Pure black has to stay black.
    if (palette.background == Color.Black) return
    val strength = if (palette.light) 0.35f else 0.5f
    Box(
        Modifier.fillMaxSize().drawBehind {
            fun light(tint: Color, x: Float, y: Float, size: Float) {
                val center = Offset(this.size.width * x, this.size.height * y)
                val radius = this.size.maxDimension * size
                drawRect(Brush.radialGradient(listOf(tint, Color.Transparent), center, radius))
            }
            light(color.copy(alpha = strength), 0.15f, 0.1f, 0.6f)
            light(Color(0xFF7B3FF2).copy(alpha = strength * 0.7f), 0.9f, 0.3f, 0.5f)
            light(Lightning.copy(alpha = strength * 0.3f), 0.55f, 1.1f, 0.5f)
        },
    )
}

/** Keeps a page clear of the system bars, and of the tabs if there are any. */
@Composable
private fun Modifier.pagePadding(): Modifier =
    safeDrawingPadding().padding(top = if (Home.browsingOnBottom) 0.dp else TAB_BAR_HEIGHT)

@Composable
private fun TabBar(modifier: Modifier) {
    Box(modifier.safeDrawingPadding().height(TAB_BAR_HEIGHT), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.glass(PillShape).padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ButtonGlyph("L1")
            Home.tabs.forEach { tab ->
                val selected = tab == Home.page.tab
                val background by animateColorAsState(if (selected) Lightning else Lightning.copy(alpha = 0f), label = "tab")
                Text(
                    text = tab.label,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(background)
                        .clickable { Home.openTab(tab) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    color = if (selected) OnLightning else palette.text,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            ButtonGlyph("R1")
        }
    }
}

/** A button of the controller. */
@Composable
private fun ButtonGlyph(button: String) {
    Text(
        text = button,
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .clip(PillShape)
            .background(palette.text.copy(alpha = 0.16f))
            .padding(horizontal = 7.dp, vertical = 1.dp),
        color = palette.text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun ListPage(activity: HomeActivity) {
    val tiles = Home.tiles
    val selection = Home.selection
    val state = rememberLazyListState()
    LaunchedEffect(selection) { state.keepVisible(selection) }
    Column(Modifier.fillMaxSize().pagePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = if (Home.page == Page.Settings) 560.dp else 760.dp)
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .glass(PanelShape),
            state = state,
            contentPadding = PaddingValues(10.dp),
        ) {
            itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
                val checked = (tile as? Tile.OfSetting)?.item?.checked == true
                val trailing = when (tile) {
                    is Tile.OfPlayed -> "${tile.played.earned} of ${tile.played.total}"
                    is Tile.OfAchievement -> "${tile.achievement.points}"
                    else -> if (checked) "✓" else null
                }
                val icon = (tile as? Tile.OfPlayed)?.played?.icon ?: (tile as? Tile.OfAchievement)?.achievement?.badge
                PanelRow(tile.label(), index == selection, trailing, tile.subtitle(), icon) {
                    Home.select(index)
                    Home.activate(activity)
                }
            }
        }
        val page = Home.page
        when (page) {
            is Page.GameAchievements -> {
                val all = tiles.mapNotNull { (it as? Tile.OfAchievement)?.achievement }
                val earned = all.filter { it.earned != null }
                Footer(
                    "${page.title}  ·  ${earned.size} of ${all.size}  ·  ${earned.sumOf { it.points }} points",
                    listOf("B" to "Back"),
                )
            }
            Page.Achievements -> Footer("RetroAchievements", listOf("A" to "Achievements", "B" to "Back"))
            else -> Footer("Settings", listOf("A" to "Choose", "B" to "Back"))
        }
    }
}

/** An image from RetroAchievements. */
@Composable
private fun Badge(url: String) {
    val file by produceState<File?>(null, url) {
        delay(COVER_DELAY_MS)
        value = Home.badge(url)
    }
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(palette.text.copy(alpha = 0.1f))) {
        rememberImage(file, SMALL)?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

/** A line in a glass panel. */
@Composable
private fun PanelRow(
    label: String,
    selected: Boolean,
    trailing: String? = null,
    subtitle: String? = null,
    icon: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Lightning else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (icon == null) 12.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Badge(icon)
        Column(Modifier.weight(1f)) {
            Text(label, color = if (selected) OnLightning else palette.text)
            if (subtitle != null) {
                Text(subtitle, color = if (selected) OnLightning else palette.soft, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (trailing != null) Text(trailing, color = if (selected) OnLightning else palette.accentText)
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
            is Tile.OfCollection -> games(tile.count)
            is Tile.OfPlatform -> games(tile.platform.count)
            Tile.Remote -> Home.downloadSummary ?: "Games on your server"
            else -> null
        }
        val hints = buildList {
            when (tile) {
                is Tile.OfApp -> {
                    add("A" to "Top screen")
                    add("X" to "Bottom screen")
                }
                is Tile.OfGame, is Tile.OfRemote, is Tile.LastPlayed -> add("A" to Home.gameAction(tile))
                else -> add("A" to "Open")
            }
            if (tile !is Tile.OfPlatform) add("Y" to "Options")
            if (tile !is Tile.OfApp) add("X" to "Search")
            if (Home.page != Page.Consoles) add("B" to "Back")
        }
        // The preview on top already names the selected tile.
        val title = if (Home.browsingOnBottom) "" else listOfNotNull(tile?.label(), detail).joinToString("  ·  ")
        Footer(title, hints)
    }
}

@Composable
private fun Footer(title: String, hints: List<Pair<String, String>>) {
    val message = Home.message
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message ?: title,
            modifier = Modifier.weight(1f),
            color = if (message != null) palette.accentText else palette.text,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.glass(PillShape).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            val progress = Home.progress
            if (progress != null) {
                Text(progress, color = palette.text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            } else {
                hints.forEach { (button, action) ->
                    ButtonGlyph(button)
                    Text(
                        text = action,
                        modifier = Modifier.padding(end = 8.dp),
                        color = palette.text,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }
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
    val color = tile.color()
    val artShape = RoundedCornerShape(17.dp)
    Column(
        modifier = Modifier.lift(selected).glass(CardShape, selected).then(modifier).padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(artShape)
                .background(Brush.linearGradient(listOf(color.copy(alpha = 0.75f), color.copy(alpha = 0.25f)))),
            contentAlignment = Alignment.Center,
        ) {
            when (tile) {
                is Tile.LastPlayed -> GameImage(tile.game, Art.Screen, Art.Box, SMALL * 2, Modifier.fillMaxSize())
                is Tile.OfConsole -> {
                    GameImage(tile.cover, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize(), alpha = 0.35f)
                    Symbol(tile.console.short)
                }
                is Tile.OfCollection -> {
                    GameImage(tile.cover, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize(), alpha = 0.35f)
                    Symbol(tile.collection.symbol)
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
                Tile.Achievements, is Tile.OfPlayed, is Tile.OfAchievement -> Symbol("RA")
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
            color = palette.text,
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
                title = when (page) {
                    is Page.RemoteGames -> "RomM  ·  $title"
                    is Page.Search -> "Search: ${page.query}"
                    is Page.Collected -> page.collection.label
                    else -> title
                },
                hints = listOf(
                    "A" to (tile?.let(Home::gameAction) ?: "Play"),
                    "Y" to "Options",
                    "X" to "Search",
                    "L2 R2" to "Letter",
                    "B" to "Back",
                ).filter { it.first != "L2 R2" || page != Page.Collected(Collection.Recent) },
            )
        }
    }
}

@Composable
private fun Backdrop(game: Game, soft: Boolean) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(palette.background, consoleColor(game.consoleId)))))
    val hero = Home.image(game, Art.Hero)
    if (hero != null) {
        rememberImage(hero, LARGE)?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().then(if (soft) Modifier.blur(18.dp) else Modifier),
                contentScale = ContentScale.Crop,
            )
        }
    } else {
        GameImage(game, Art.Box, Art.Screen, SMALL, Modifier.fillMaxSize().blur(28.dp), alpha = 0.7f)
    }
    Box(Modifier.fillMaxSize().background(palette.background.copy(alpha = palette.veil)))
    // Most text is near the bottom.
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to palette.background.copy(alpha = 0.85f))))
}

@Composable
private fun GameList(activity: HomeActivity, console: Console?, modifier: Modifier) {
    val tiles = Home.tiles
    val selection = Home.selection
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selection - 3).coerceAtLeast(0))
    LaunchedEffect(selection) { state.keepVisible(selection) }
    LazyColumn(
        modifier = modifier.glass(PanelShape, solid = 0.35f),
        state = state,
        contentPadding = PaddingValues(10.dp),
    ) {
        itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
            val selected = index == selection
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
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
                    .shadow(24.dp, RoundedCornerShape(16.dp)),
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
        textAlign = TextAlign.Center,
    )
    val info = gameInfo(game)
    if (info != null && info.facts.isNotEmpty()) {
        Text(
            text = info.facts,
            color = palette.soft,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    // The bottom screen shows all of it, unless it is used for something else.
    if (info?.summary != null && (Home.browsingOnBottom || Home.bottomScreens == 0)) {
        Text(
            text = info.summary,
            modifier = Modifier.widthIn(max = 640.dp),
            color = palette.text,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Home.source(tile)?.let { SourceLabel(it) }
}

/** Games on RomM get theirs when it is needed. */
@Composable
private fun gameInfo(game: Game): GameInfo? {
    if (!game.isRemote) return Home.info(game)
    return key(game.uri) {
        produceState<GameInfo?>(null) {
            delay(COVER_DELAY_MS)
            value = Home.remoteInfo(game)
        }.value
    }
}

/** What the game is about, which scrolls when it is long. */
@Composable
private fun Summary(info: GameInfo) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 132.dp)
            .glass(PanelShape, solid = 0.35f)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(info.summary.orEmpty(), color = palette.text, style = MaterialTheme.typography.bodyMedium)
        Text("From ${info.source}", color = palette.soft, style = MaterialTheme.typography.labelSmall)
    }
}

/** Yellow for RomM and glass for manual, so you see the difference at a glance. */
@Composable
private fun SourceLabel(source: Source) {
    val fromRomm = source == Source.RomM
    Text(
        text = source.label,
        modifier = (if (fromRomm) Modifier.clip(PillShape).background(Lightning) else Modifier.glass(PillShape))
            .padding(horizontal = 14.dp, vertical = 5.dp),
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
    GlassScene(backdrop = { Scenery(soft = false) }) {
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
                val count = (tile as? Tile.OfConsole)?.count ?: (tile as? Tile.OfCollection)?.count ?: (tile as? Tile.OfPlatform)?.platform?.count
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
    GlassScene(backdrop = { Scenery(soft = true) }) {
        val tile = Home.selected
        val game = tile?.game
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
            val info = game?.let { gameInfo(it) }
            if (info?.summary != null && !Home.drawerOpen) {
                Spacer(Modifier.height(10.dp))
                key(game.uri) { Summary(info) }
            }
            Dock(activity)
        }
    }
}

/** Your favorite apps, which open on this screen. */
@Composable
private fun Dock(activity: HomeActivity) {
    Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.glass(PanelShape).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockButton("Apps", lit = Home.drawerOpen) {
                Home.refreshApps()
                Home.drawerOpen = !Home.drawerOpen
            }
            if (Home.browsingOnBottom) DockButton("Search", lit = false) { Home.startSearch() }
            Home.dock.take(6).forEach { app ->
                Image(
                    bitmap = app.icon,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .combinedClickable(
                            onLongClick = { Home.toggleDock(app) },
                            onClick = { Home.openOnBottom(activity, app) },
                        ),
                )
            }
        }
    }
}

@Composable
private fun DockButton(label: String, lit: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (lit) Lightning else palette.text.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (lit) OnLightning else palette.text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** Asks what to look for. */
@Composable
private fun SearchPrompt() {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(FOCUS_DELAY_MS)
        focus.requestFocus()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable { Home.back() }
            .safeDrawingPadding()
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .glass(PanelShape, solid = 0.7f)
                .padding(16.dp)
                .focusRequester(focus),
            label = { Text("Search your games and RomM") },
            singleLine = true,
            shape = CardShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { Home.search(query) }),
        )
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
            modifier = Modifier.glass(PanelShape),
            contentPadding = PaddingValues(12.dp),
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
                .glass(PanelShape, solid = 0.72f)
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
                    PanelRow(item.label, selected = index == Home.menuSelection, trailing = if (item.checked) "✓" else null) {
                        Home.chooseMenuItem(activity, index)
                    }
                }
            }
        }
    }
}
