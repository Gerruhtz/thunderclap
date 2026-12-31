package io.github.gerruhtz.thunderclap

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val Night = Color(0xFF0E1020)
private val Panel = Color(0xFF1B1F38)
private val Lightning = Color(0xFFFFD54A)
private val Slate = Color(0xFF39406B)

private fun Tile.color(): Color = when (this) {
    is Tile.OfConsole -> Color(console.color)
    is Tile.OfGame -> consoleById(game.consoleId)?.let { Color(it.color) } ?: Slate
    else -> Slate
}

private fun Tile.label(): String = when (this) {
    is Tile.OfConsole -> console.short
    is Tile.OfGame -> game.title
    is Tile.OfApp -> app.label
    Tile.AllApps -> "Apps"
    Tile.AddFolder -> "Add ROM folder"
}

/** The large view of the selected tile. */
@Composable
fun PreviewScreen() {
    val tile = Home.selected
    val color = tile?.color() ?: Slate
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Night)
            .background(Brush.radialGradient(listOf(color.copy(alpha = 0.75f), Color.Transparent)))
            .safeDrawingPadding()
            .padding(32.dp),
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val title = if (tile is Tile.OfConsole) tile.console.name else tile?.label().orEmpty()
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            val detail = when (tile) {
                is Tile.OfConsole -> if (tile.count == 1) "1 game" else "${tile.count} games"
                is Tile.OfGame -> "${consoleById(tile.game.consoleId)?.name}  ·  ${Home.emulatorName(tile.game)}"
                else -> null
            }
            if (detail != null) {
                Text(detail, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

/** The grid you navigate, with its header, hints and menu. */
@Composable
fun BrowseScreen(activity: HomeActivity) {
    Box(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            val title = when (val page = Home.page) {
                Page.Consoles -> "Thunderclap"
                is Page.Games -> page.console.name
                Page.Apps -> "Apps"
            }
            Text(
                text = title,
                modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            // Each page gets its own scroll position.
            key(Home.page) { TileGrid(activity, Modifier.weight(1f)) }
            Hints()
        }
        Home.menu?.let { MenuPanel(activity, it) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileGrid(activity: HomeActivity, modifier: Modifier) {
    val tiles = Home.tiles
    val selection = Home.selection
    val state = rememberLazyGridState(initialFirstVisibleItemIndex = selection)
    LaunchedEffect(selection) {
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.find { it.index == selection }
        val fits = item != null &&
            item.offset.y >= 0 &&
            item.offset.y + item.size.height <= layout.viewportEndOffset
        if (!fits) state.animateScrollToItem(selection)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(Home.columns),
        modifier = modifier.fillMaxWidth(),
        state = state,
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
            val shape = RoundedCornerShape(16.dp)
            val isConsole = tile is Tile.OfConsole
            Box(
                modifier = Modifier
                    .aspectRatio(1f)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(tile.color(), tile.color().copy(alpha = 0.55f))))
                    .then(if (index == selection) Modifier.border(4.dp, Lightning, shape) else Modifier)
                    .combinedClickable(
                        onLongClick = {
                            Home.select(index)
                            Home.openMenu()
                        },
                        onClick = {
                            // A first tap on a game or app only shows it on the other screen.
                            val opens = index == selection || Home.page == Page.Consoles
                            Home.select(index)
                            if (opens) Home.activate(activity)
                        },
                    )
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tile.label(),
                    color = Color.White,
                    style = if (isConsole) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = if (isConsole) 1 else 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Hints() {
    val hints = when (Home.page) {
        Page.Consoles -> "A  Open     Y  Menu"
        is Page.Games -> "A  Play     Y  Emulator     B  Back"
        Page.Apps -> "A  Top screen     X  Bottom screen     B  Back"
    }
    Text(
        text = if (Home.scanning) "Scanning for games…" else Home.message ?: hints,
        modifier = Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 12.dp),
        color = if (Home.message != null) Lightning else Color.White.copy(alpha = 0.8f),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun MenuPanel(activity: HomeActivity, menu: Menu) {
    val state = rememberLazyListState()
    LaunchedEffect(Home.menuSelection) {
        val visible = state.layoutInfo.visibleItemsInfo
        val fits = visible.any {
            it.index == Home.menuSelection && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset
        }
        if (visible.isNotEmpty() && !fits) state.animateScrollToItem(Home.menuSelection)
    }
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
                .background(Panel)
                .padding(12.dp),
        ) {
            Text(
                text = menu.title,
                modifier = Modifier.padding(12.dp),
                color = Color.White,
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
                            color = if (isSelected) Night else Color.White,
                        )
                        if (item.checked) Text("✓", color = if (isSelected) Night else Lightning)
                    }
                }
            }
        }
    }
}
