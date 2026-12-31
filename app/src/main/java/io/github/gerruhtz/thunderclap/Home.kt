package io.github.gerruhtz.thunderclap

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Page {
    data object Consoles : Page
    data class Games(val console: Console) : Page
    data object Apps : Page
}

sealed interface Tile {
    val key: String

    data class OfConsole(val console: Console, val count: Int) : Tile {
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

    data object AddFolder : Tile {
        override val key get() = "add"
    }
}

class MenuItem(val label: String, val checked: Boolean = false, val run: (HomeActivity) -> Unit)

class Menu(val title: String, val items: List<MenuItem>)

/**
 * What both screens show. They share this one state, so the controls work the
 * same whichever screen Android sends them to. Main thread only.
 */
@SuppressLint("StaticFieldLeak") // Holds the application context only.
object Home {
    /** How long RetroArch gets to either show itself or quit. */
    private const val QUIT_CHECK_MS = 1500L

    private val scope = MainScope()
    private lateinit var context: Context
    private lateinit var store: LibraryStore

    private var games by mutableStateOf(emptyList<Game>())
    private var apps by mutableStateOf(emptyList<AppEntry>())
    /** Goes up when an emulator is chosen, so the screens show the new one. */
    private var choicesMade by mutableIntStateOf(0)
    private var hasRoots by mutableStateOf(false)
    private var relaunch: Job? = null
    private val selections = mutableStateMapOf<Page, Int>()

    var page by mutableStateOf<Page>(Page.Consoles)
        private set
    var menu by mutableStateOf<Menu?>(null)
        private set
    var menuSelection by mutableIntStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var scanning by mutableStateOf(false)
        private set
    var debug by mutableStateOf(false)

    /** How many home screens are showing on the bottom display. */
    var bottomScreens by mutableIntStateOf(0)

    /** Whether the top screen shows Thunderclap rather than a game or app. */
    var topShowing = false

    /** The top screen is wider, so it fits more tiles in a row. */
    val columns: Int get() = if (bottomScreens > 0) 4 else 6

    fun start(applicationContext: Context) {
        if (::context.isInitialized) return
        context = applicationContext
        store = LibraryStore(context)
        hasRoots = store.roots().isNotEmpty()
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
            Page.Consoles -> consoles.mapNotNull { console ->
                val count = games.count { it.consoleId == console.id }
                if (count > 0) Tile.OfConsole(console, count) else null
            } + Tile.AllApps + if (hasRoots) emptyList() else listOf(Tile.AddFolder)
            is Page.Games -> games.filter { it.consoleId == page.console.id }.map { Tile.OfGame(it) }
            Page.Apps -> apps.map { Tile.OfApp(it) }
        }

    val selection: Int get() = (selections[page] ?: 0).coerceIn(0, (tiles.size - 1).coerceAtLeast(0))

    val selected: Tile? get() = tiles.getOrNull(selection)

    fun emulatorName(game: Game): String {
        choicesMade // Read so that Compose updates the name after a choice.
        return store.emulatorFor(game)?.name ?: "No emulator installed"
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
            KeyEvent.KEYCODE_BUTTON_Y -> { { openMenu() } }
            else -> return false
        }
        val isDirection = event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if (event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 || isDirection)) action()
        return true
    }

    private fun move(dx: Int, dy: Int) {
        menu?.let {
            menuSelection = (menuSelection + dy).coerceIn(0, it.items.lastIndex)
            return
        }
        val count = tiles.size
        if (count == 0) return
        val target = selection + dx + dy * columns
        when {
            target in 0 until count -> select(target)
            // Down from above a half-filled last row goes to its last tile.
            dy > 0 && selection / columns < (count - 1) / columns -> select(count - 1)
        }
    }

    fun activate(activity: HomeActivity) {
        message = null
        menu?.let {
            chooseMenuItem(activity, menuSelection)
            return
        }
        when (val tile = selected) {
            is Tile.OfConsole -> page = Page.Games(tile.console)
            is Tile.OfGame -> play(activity, tile.game)
            is Tile.OfApp -> activity.launchOn(tile.app, TOP_DISPLAY)
            Tile.AllApps -> {
                refreshApps()
                page = Page.Apps
            }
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
        if (message == null && emulator.quitsWhenSwitching) {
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
        val app = (selected as? Tile.OfApp)?.app ?: return
        val bottom = activity.bottomDisplayId()
        if (bottom == null) message = "There is no second screen" else activity.launchOn(app, bottom)
    }

    fun openMenu() {
        message = null
        menuSelection = 0
        val tile = selected
        menu = when {
            menu != null -> null
            tile is Tile.OfGame -> gameMenu(tile.game)
            tile is Tile.OfApp -> Menu(
                tile.app.label,
                listOf(
                    MenuItem("Open on top screen") { it.launchOn(tile.app, TOP_DISPLAY) },
                    MenuItem("Open on bottom screen") { openAppOnBottom(it) },
                ),
            )
            else -> Menu(
                "Thunderclap",
                listOf(
                    MenuItem("Scan for games") { rescan() },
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
        if (scanning) return
        scanning = true
        scope.launch {
            try {
                games = withContext(Dispatchers.IO) { store.rescan() }
                if (!quiet) message = "Found ${games.size} games"
                ProbeLog.add("Found ${games.size} games: ${games.groupingBy { it.consoleId }.eachCount()}")
            } catch (e: SecurityException) {
                message = "Can't read a ROM folder. Add it again."
                ProbeLog.add("Scan refused: ${e.message}")
            } finally {
                scanning = false
            }
        }
    }
}
