package io.github.gerruhtz.thunderclap

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Which screen you browse on. The other one shows the selected game. */
enum class Layout(val label: String) {
    BrowseOnTop("Browse on the top screen"),
    BrowseOnBottom("Browse on the bottom screen"),
}

sealed interface Page {
    data object Consoles : Page

    /** One console, or every game when [console] is null. */
    data class Games(val console: Console?) : Page
    data object Apps : Page
}

sealed interface Tile {
    val key: String

    data class LastPlayed(val game: Game) : Tile {
        override val key get() = "last"
    }

    data class AllGames(val count: Int) : Tile {
        override val key get() = "all"
    }

    data class OfConsole(val console: Console, val count: Int, val cover: Game) : Tile {
        override val key get() = "console:${console.id}"
    }

    data class OfGame(val game: Game) : Tile {
        override val key get() = game.uri
    }

    data class OfApp(val app: AppEntry) : Tile {
        override val key get() = app.component.flattenToString()
    }

    data object AllApps : Tile {
        override val key get() = "apps"
    }

    data object Settings : Tile {
        override val key get() = "settings"
    }

    data object AddFolder : Tile {
        override val key get() = "add"
    }
}

/** How many grid columns a tile takes up. */
val Tile.span: Int get() = if (this is Tile.LastPlayed) 2 else 1

/** The game a tile stands for, if it is about one game. */
val Tile.game: Game?
    get() = when (this) {
        is Tile.LastPlayed -> game
        is Tile.OfGame -> game
        else -> null
    }

class MenuItem(val label: String, val checked: Boolean = false, val run: (HomeActivity) -> Unit)

class Menu(val title: String, val items: List<MenuItem>)

/**
 * What both screens show. They share this one state, so the controls work the
 * same whichever screen Android sends them to. Main thread only.
 */
@SuppressLint("StaticFieldLeak") // Holds the application context only.
object Home {
    /** How far left and right jump in a list of games. */
    private const val LIST_JUMP = 5
    private const val DOWNLOADS_AT_ONCE = 4

    /** How long RetroArch gets to either show itself or quit. */
    private const val QUIT_CHECK_MS = 1500L

    private val scope = MainScope()
    private lateinit var context: Context
    private lateinit var store: LibraryStore
    private lateinit var artwork: Artwork

    private var games by mutableStateOf(emptyList<Game>())
    private var hasRoots by mutableStateOf(false)
    private var lastPlayed by mutableStateOf<String?>(null)
    private var dockKeys by mutableStateOf(emptyList<String>())
    private var relaunch: Job? = null
    private var artworkJob: Job? = null
    private val selections = mutableStateMapOf<Page, Int>()

    /** Go up when a choice or image changes, so the screens look again. */
    private var choicesMade by mutableIntStateOf(0)
    private var imagesFound by mutableIntStateOf(0)

    var apps by mutableStateOf(emptyList<AppEntry>())
        private set
    var page by mutableStateOf<Page>(Page.Consoles)
        private set
    var menu by mutableStateOf<Menu?>(null)
        private set
    var menuSelection by mutableIntStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** What is going on in the background, if anything. */
    var progress by mutableStateOf<String?>(null)
        private set
    var debug by mutableStateOf(false)

    /** Whether the bottom screen shows all apps instead of the selected game. */
    var drawerOpen by mutableStateOf(false)

    var layout by mutableStateOf(Layout.BrowseOnTop)
        private set

    /** How many home screens are showing on the bottom display. */
    var bottomScreens by mutableIntStateOf(0)

    /** False while an app has the bottom screen: browsing then moves to the top. */
    val browsingOnBottom: Boolean get() = layout == Layout.BrowseOnBottom && bottomScreens > 0

    /** The bottom screen is narrower. */
    val columns: Int get() = if (browsingOnBottom) 4 else 6

    /** Whether the top screen shows Thunderclap rather than a game or app. */
    var topShowing = false

    fun start(applicationContext: Context) {
        if (::context.isInitialized) return
        context = applicationContext
        store = LibraryStore(context)
        artwork = Artwork(context)
        hasRoots = store.roots().isNotEmpty()
        lastPlayed = store.lastPlayed()
        dockKeys = store.dock()
        layout = store.layout()
        scope.launch {
            games = withContext(Dispatchers.IO) { store.load() }
            if (hasRoots) rescan(quiet = true)
        }
        refreshApps()
    }

    fun refreshApps() {
        scope.launch { apps = withContext(Dispatchers.IO) { loadApps(context) } }
    }

    val tiles: List<Tile>
        get() = when (val page = page) {
            Page.Consoles -> buildList {
                games.find { it.uri == lastPlayed }?.let { add(Tile.LastPlayed(it)) }
                if (games.isNotEmpty()) add(Tile.AllGames(games.size))
                val byConsole = games.groupBy { it.consoleId }
                for (console in consoles) {
                    val owned = byConsole[console.id] ?: continue
                    add(Tile.OfConsole(console, owned.size, owned.first()))
                }
                add(Tile.AllApps)
                add(Tile.Settings)
                if (!hasRoots) add(Tile.AddFolder)
            }
            is Page.Games -> games.filter { page.console == null || it.consoleId == page.console.id }.map { Tile.OfGame(it) }
            Page.Apps -> apps.map { Tile.OfApp(it) }
        }

    val selection: Int get() = (selections[page] ?: 0).coerceIn(0, (tiles.size - 1).coerceAtLeast(0))

    val selected: Tile? get() = tiles.getOrNull(selection)

    val dock: List<AppEntry>
        get() = dockKeys.mapNotNull { key -> apps.find { it.component.flattenToString() == key } }

    fun emulatorName(game: Game): String {
        choicesMade // Read so that Compose updates the name after a choice.
        return store.emulatorFor(game)?.name ?: "No emulator installed"
    }

    fun image(game: Game, art: Art): File? {
        imagesFound // Read so that Compose shows an image once it is there.
        return artwork.find(game, art)
    }

    fun select(index: Int) {
        message = null
        selections[page] = index
    }

    /** Returns whether the key belongs to us, so the caller can swallow it. */
    fun onKey(activity: HomeActivity, event: KeyEvent): Boolean {
        val action: () -> Unit = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { { move(-1, 0) } }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { { move(1, 0) } }
            KeyEvent.KEYCODE_DPAD_UP -> { { move(0, -1) } }
            KeyEvent.KEYCODE_DPAD_DOWN -> { { move(0, 1) } }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { { activate(activity) } }
            KeyEvent.KEYCODE_BUTTON_B -> { { back() } }
            KeyEvent.KEYCODE_BUTTON_X -> { { openAppOnBottom(activity) } }
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START -> { { openMenu() } }
            else -> return false
        }
        // Touching the bottom screen sends the controls here while a game may be
        // running on top. If you can't see what they would do, they do nothing.
        if (activity !is MainActivity && !topShowing && !browsingOnBottom) return true
        val isDirection = event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if (event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 || isDirection)) action()
        return true
    }

    private fun move(dx: Int, dy: Int) {
        menu?.let {
            menuSelection = (menuSelection + dy).coerceIn(0, it.items.lastIndex)
            return
        }
        val tiles = tiles
        if (tiles.isEmpty()) return
        val target = if (page is Page.Games && !browsingOnBottom) {
            (selection + dy + dx * LIST_JUMP).coerceIn(0, tiles.lastIndex)
        } else {
            GridLayout(tiles.map { it.span }, columns).move(selection, dx, dy)
        }
        if (target != selection) select(target)
    }

    fun activate(activity: HomeActivity) {
        message = null
        menu?.let {
            chooseMenuItem(activity, menuSelection)
            return
        }
        when (val tile = selected) {
            is Tile.LastPlayed -> play(activity, tile.game)
            is Tile.AllGames -> page = Page.Games(null)
            is Tile.OfConsole -> page = Page.Games(tile.console)
            is Tile.OfGame -> play(activity, tile.game)
            is Tile.OfApp -> activity.launchOn(tile.app, TOP_DISPLAY)
            Tile.AllApps -> {
                refreshApps()
                page = Page.Apps
            }
            Tile.Settings -> openMenu()
            Tile.AddFolder -> activity.pickFolder()
            null -> Unit
        }
    }

    fun chooseMenuItem(activity: HomeActivity, index: Int) {
        val item = menu?.items?.getOrNull(index) ?: return
        menu = null
        item.run(activity)
    }

    fun back() {
        message = null
        when {
            debug -> debug = false
            drawerOpen -> drawerOpen = false
            menu != null -> menu = null
            else -> page = Page.Consoles
        }
    }

    private fun play(activity: HomeActivity, game: Game) {
        val emulator = store.emulatorFor(game)
        if (emulator == null) {
            message = "No installed emulator for ${consoleById(game.consoleId)?.name}"
            return
        }
        message = launchGame(activity, game, emulator)
        relaunch?.cancel()
        if (message != null) return
        store.setLastPlayed(game)
        val hadLastPlayed = games.any { it.uri == lastPlayed }
        lastPlayed = game.uri
        // The new tile pushes the others along, so keep the same one selected.
        if (!hadLastPlayed) selections[Page.Consoles] = (selections[Page.Consoles] ?: 0) + 1
        if (emulator.quitsWhenSwitching) {
            relaunch = scope.launch {
                delay(QUIT_CHECK_MS)
                if (topShowing) {
                    ProbeLog.add("${emulator.name} quit, starting it again")
                    message = launchGame(activity, game, emulator)
                }
            }
        }
    }

    /** The user went home on purpose, so don't push a game back in front of them. */
    fun onHomePressed() {
        relaunch?.cancel()
    }

    private fun openAppOnBottom(activity: HomeActivity) {
        (selected as? Tile.OfApp)?.let { openOnBottom(activity, it.app) }
    }

    fun openOnBottom(activity: HomeActivity, app: AppEntry) {
        drawerOpen = false
        val bottom = activity.bottomDisplayId()
        if (bottom == null) message = "There is no second screen" else activity.launchOn(app, bottom)
    }

    fun isDocked(app: AppEntry): Boolean = app.component.flattenToString() in dockKeys

    fun toggleDock(app: AppEntry) {
        val key = app.component.flattenToString()
        dockKeys = if (key in dockKeys) dockKeys - key else dockKeys + key
        store.setDock(dockKeys)
    }

    fun openMenu() {
        message = null
        menuSelection = 0
        val tile = selected
        val game = tile?.game
        menu = when {
            menu != null -> null
            game != null -> gameMenu(game)
            tile is Tile.OfApp -> Menu(
                tile.app.label,
                listOf(
                    MenuItem("Open on top screen") { it.launchOn(tile.app, TOP_DISPLAY) },
                    MenuItem("Open on bottom screen") { openOnBottom(it, tile.app) },
                    MenuItem(if (isDocked(tile.app)) "Remove from dock" else "Add to dock") { toggleDock(tile.app) },
                ),
            )
            else -> Menu(
                "Settings",
                Layout.entries.map { choice ->
                    MenuItem(choice.label, checked = choice == layout) {
                        layout = choice
                        store.setLayout(choice)
                    }
                } + listOf(
                    MenuItem("Scan for games") { rescan() },
                    MenuItem("Get missing artwork") { getArtwork(retry = true) },
                    MenuItem("Add ROM folder") { it.pickFolder() },
                    MenuItem("Hardware test") { debug = true },
                ),
            )
        }
    }

    private fun gameMenu(game: Game): Menu {
        val console = consoleById(game.consoleId)?.name.orEmpty()
        val current = store.emulatorFor(game)
        val installed = installedEmulators(context, game.consoleId)
        return Menu(
            game.title,
            listOf(MenuItem("Play") { play(it, game) }) +
                installed.map { emulator ->
                    MenuItem("This game: ${emulator.name}", emulator == current) {
                        store.chooseForGame(game, emulator)
                        choicesMade++
                    }
                } +
                installed.map { emulator ->
                    MenuItem("All $console: ${emulator.name}") {
                        store.chooseForConsole(game, emulator)
                        choicesMade++
                    }
                },
        )
    }

    fun addRoot(uri: Uri) {
        store.addRoot(uri)
        hasRoots = true
        rescan()
    }

    private fun rescan(quiet: Boolean = false) {
        if (progress != null) return
        progress = "Scanning for games…"
        scope.launch {
            try {
                games = withContext(Dispatchers.IO) { store.rescan() }
                if (!quiet) message = "Found ${games.size} games"
                ProbeLog.add("Found ${games.size} games: ${games.groupingBy { it.consoleId }.eachCount()}")
            } catch (e: SecurityException) {
                message = "Can't read a ROM folder. Add it again."
                ProbeLog.add("Scan refused: ${e.message}")
            } finally {
                progress = null
            }
            val network = context.getSystemService(ConnectivityManager::class.java)
            if (network.activeNetwork != null && !network.isActiveNetworkMetered) getArtwork(retry = false)
        }
    }

    private fun getArtwork(retry: Boolean) {
        if (artworkJob?.isActive == true) return
        artworkJob = scope.launch {
            val todo = withContext(Dispatchers.IO) { artwork.incomplete(games, retry) }
            if (todo.isEmpty()) {
                if (retry) message = "All games have artwork"
                return@launch
            }
            var done = 0
            val started = SystemClock.elapsedRealtime()
            try {
                for (batch in todo.chunked(DOWNLOADS_AT_ONCE)) {
                    progress = "Getting artwork… $done of ${todo.size}"
                    coroutineScope {
                        batch.map { async(Dispatchers.IO) { artwork.fetch(it) } }.awaitAll()
                    }
                    done += batch.size
                    imagesFound++
                }
                val without = todo.count { artwork.find(it, Art.Box) == null }
                val seconds = (SystemClock.elapsedRealtime() - started) / 1000
                ProbeLog.add("Artwork: looked up ${todo.size} games in $seconds s, $without without box art")
                if (retry) message = if (without == 0) "All games have artwork" else "No box art found for $without games"
            } catch (e: IOException) {
                ProbeLog.add("Artwork stopped: ${e.message}")
                message = "Couldn't reach the artwork server"
            } finally {
                progress = null
            }
        }
    }
}
