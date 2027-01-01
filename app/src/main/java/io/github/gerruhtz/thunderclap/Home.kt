package io.github.gerruhtz.thunderclap

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.KeyEvent
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/** Which screen you browse on. The other one shows the selected game. */
enum class Layout(val label: String) {
    BrowseOnTop("Tabs on the top screen"),
    BrowseOnBottom("Tiles on the bottom screen"),
}

/** Where a game on this device comes from. */
enum class Source(val label: String) {
    RomM("From RomM"),
    Manual("Added manually"),
}

/** Games put together by what the user does with them. */
enum class Collection(val label: String, val symbol: String) {
    Recent("Recently played", "Recent"),
    Favorites("Favorites", "★"),
}

sealed interface Page {
    data object Consoles : Page

    data class Collected(val collection: Collection) : Page

    /** One console, or every game when [console] is null. */
    data class Games(val console: Console?) : Page
    data object Apps : Page

    /** The consoles on the user's RomM server. */
    data object Remote : Page

    data class RemoteGames(val platform: Platform) : Page
    data object Settings : Page

    /** The user's games on RetroAchievements. */
    data object Achievements : Page

    data class GameAchievements(val id: Int, val title: String) : Page

    /** Games with [query] in their name, here and on RomM. */
    data class Search(val query: String) : Page
}

/** The top screen's tabs, each starting at [home]. */
enum class Tab(val label: String, val home: Page) {
    Games("Games", Page.Consoles),
    Apps("Android apps", Page.Apps),
    Achievements("RetroAchievements", Page.Achievements),
    RomM("RomM library", Page.Remote),
    Settings("Settings", Page.Settings),
}

val Page.tab: Tab
    get() = when (this) {
        Page.Consoles, is Page.Games, is Page.Collected, is Page.Search -> Tab.Games
        Page.Apps -> Tab.Apps
        Page.Remote, is Page.RemoteGames -> Tab.RomM
        Page.Achievements, is Page.GameAchievements -> Tab.Achievements
        Page.Settings -> Tab.Settings
    }

/** Pages with one game after another, which the top screen shows as a list. */
val Page.isList: Boolean get() = this is Page.Games || this is Page.Collected || this is Page.RemoteGames || this is Page.Search

/** Pages both screens show as lines in a panel. */
val Page.isPlainList: Boolean get() = this == Page.Settings || tab == Tab.Achievements

sealed interface Tile {
    val key: String

    data class LastPlayed(val game: Game) : Tile {
        override val key get() = "last"
    }

    data class AllGames(val count: Int) : Tile {
        override val key get() = "all"
    }

    data class OfCollection(val collection: Collection, val count: Int, val cover: Game) : Tile {
        override val key get() = "collection:${collection.name}"
    }

    data class OfConsole(val console: Console, val count: Int, val cover: Game) : Tile {
        override val key get() = "console:${console.id}"
    }

    data class OfGame(val game: Game) : Tile {
        override val key get() = game.uri
    }

    data object Remote : Tile {
        override val key get() = "romm"
    }

    data class OfPlatform(val platform: Platform) : Tile {
        override val key get() = "platform:${platform.id}"
    }

    data class OfRemote(val remote: RemoteGame) : Tile {
        override val key get() = remote.game.uri
    }

    data class OfApp(val app: AppEntry) : Tile {
        override val key get() = app.component.flattenToString()
    }

    data class OfPlayed(val played: PlayedGame) : Tile {
        override val key get() = "played:${played.id}"
    }

    data class OfAchievement(val achievement: Achievement) : Tile {
        override val key get() = "achievement:${achievement.id}"
    }

    data object Achievements : Tile {
        override val key get() = "achievements"
    }

    data object AllApps : Tile {
        override val key get() = "apps"
    }

    /** Changes with every setting, so it is known by its place in the list. */
    data class OfSetting(val item: MenuItem, val index: Int) : Tile {
        override val key get() = "setting:$index"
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
        is Tile.OfRemote -> remote.game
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
    private const val INFO_AT_ONCE = 16
    private const val JINGLE_DELAY_MS = 700L

    /** How long RetroArch gets to either show itself or quit. */
    private const val QUIT_CHECK_MS = 1500L
    private const val PRESSES_FOR_TEST = 7
    private const val CHECK_INTERVAL_MS = 2 * 60_000L
    private const val SAVES_DELAY_MS = 2000L
    private const val SAVES_INTERVAL_MS = 30_000L
    private const val SAVES_WAIT_MS = 4000L
    private const val RECENT_GAMES = 30
    private const val PROXY_PAGE = "https://github.com/misantronic/RAOfflineProxy/releases"

    private val scope = MainScope()
    private lateinit var context: Context
    private lateinit var store: LibraryStore
    private lateinit var artwork: Artwork
    private lateinit var jingles: Jingles
    private lateinit var info: InfoLibrary
    private var infoJob: Job? = null
    private var sources = emptyList<ArtSource>()
    private lateinit var remote: RemoteLibrary

    /** The download that waits for a folder we can save in. */
    private var waitingForFolder: RemoteGame? = null
    private val scanning = Mutex()
    private var lastScan = 0L
    /** Folders whose name says nothing about the console. */
    private var unknownFolders by mutableStateOf(emptyList<UnknownFolder>())

    /** The upload that waits for RomM's owner to allow it. */
    private var waitingForApproval: Game? = null

    private var games by mutableStateOf(emptyList<Game>())
    private var hasRoots by mutableStateOf(false)

    /** The addresses of the games that were played, latest first. */
    private var recent by mutableStateOf(emptyList<String>())
    private var favorites by mutableStateOf(emptySet<String>())
    private var dockKeys by mutableStateOf(emptyList<String>())
    private var relaunch: Job? = null
    private var artworkJob: Job? = null
    private var pairingJob: Job? = null
    /** Where the user was in the other tabs. */
    private val tabPages = mutableMapOf<Tab, Page>()
    private val selections = mutableStateMapOf<Page, Int>()

    /** Go up when a choice or image changes, so the screens look again. */
    private var choicesMade by mutableIntStateOf(0)
    private var imagesFound by mutableIntStateOf(0)
    private var jingleChoices by mutableIntStateOf(0)
    private var accountChanges by mutableIntStateOf(0)
    private var jinglesOn by mutableStateOf(false)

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
    /** The hardware test, for developers. Opens when you press the version in Settings a few times. */
    var debug by mutableStateOf(false)
    private var versionPresses = 0
    private val version: String by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        "${info.versionName} (${info.longVersionCode})"
    }

    /** The account being connected, if any. */
    var account by mutableStateOf<Account?>(null)
        private set
    var pairing by mutableStateOf<RommPairing?>(null)
        private set

    /** Whether the user is entering what to search for. */
    var searching by mutableStateOf(false)
        private set
    private var searchedFrom: Page = Page.Consoles

    /** Whether there is something to type in, which then needs the keyboard and controls. */
    val typing: Boolean get() = account != null || searching

    /** Whether the bottom screen shows all apps instead of the selected game. */
    var drawerOpen by mutableStateOf(false)

    var layout by mutableStateOf(Layout.BrowseOnTop)
        private set

    var theme by mutableStateOf(Theme.Dark)
        private set

    /** How many home screens are showing on the bottom display. */
    var bottomScreens by mutableIntStateOf(0)

    /** False while an app has the bottom screen: browsing then moves to the top. */
    val browsingOnBottom: Boolean get() = layout == Layout.BrowseOnBottom && bottomScreens > 0

    /** The bottom screen is narrower. */
    val columns: Int get() = if (browsingOnBottom) 4 else 6

    /** Whether the top screen shows Thunderclap rather than a game or app. */
    var topShowing by mutableStateOf(false)

    /** Whether the bottom screen was ours when Thunderclap last ran, such as before an update. */
    var hadBottomScreen: Boolean
        get() = store.hadBottomScreen()
        set(value) = store.setHadBottomScreen(value)

    private lateinit var achievements: AchievementLibrary
    private var achievementsFrom: Page = Page.Achievements
    private lateinit var proxy: OfflineProxy
    private var proxyStatus by mutableStateOf<ProxyStatus?>(null)
    private var proxyInstalled by mutableStateOf(false)
    private lateinit var saves: SaveSync
    private var savesJob: Job? = null
    private var savesChecked = 0L
    private var conflicts by mutableStateOf(emptyList<SaveConflict>())

    /** Whether the folder the user is choosing is for saves. */
    private var pickingSaves = false
    private var starting: Job? = null

    fun onTopShown() {
        topShowing = true
        syncSaves(quiet = true)
        checkForGames()
        refreshProxy()
    }

    fun start(applicationContext: Context) {
        if (::context.isInitialized) return
        context = applicationContext
        store = LibraryStore(context)
        artwork = Artwork(context)
        jingles = Jingles(context)
        info = InfoLibrary(context)
        saves = SaveSync(context, store)
        achievements = AchievementLibrary(scope, context)
        proxy = OfflineProxy(context)
        SleepWatcher(scope).register(context)
        jinglesOn = store.jinglesOn()
        remote = RemoteLibrary(scope, context, Downloader(context, store), Mover(context, ::keepSaves), ::addDownloaded, ::removeDeleted)
        loadSources()
        scope.launch { followJingles() }
        hasRoots = store.roots().isNotEmpty()
        recent = store.recent()
        favorites = store.favorites()
        dockKeys = store.dock()
        layout = store.layout()
        theme = store.theme()
        scope.launch {
            games = withContext(Dispatchers.IO) { store.load() }
            if (hasRoots) rescan(quiet = true)
        }
        refreshApps()
    }

    fun refreshApps() {
        scope.launch { apps = withContext(Dispatchers.IO) { loadApps(context) } }
    }

    val tiles: List<Tile> by derivedStateOf {
        when (val page = page) {
            Page.Consoles -> startTiles()
            is Page.Collected -> collected(page.collection).map { Tile.OfGame(it) }
            is Page.Games -> games.filter { page.console == null || it.consoleId == page.console.id }.map { Tile.OfGame(it) }
            Page.Apps -> apps.map { Tile.OfApp(it) }
            Page.Remote -> remote.platforms.map { Tile.OfPlatform(it) }
            is Page.RemoteGames -> remote.games(page.platform).map { Tile.OfRemote(it) }
            is Page.Search -> games.filter { matches(it.title, page.query) }.map { Tile.OfGame(it) } +
                remote.found.filter { localCopy(it) == null }.map { Tile.OfRemote(it) }
            Page.Achievements -> achievements.played.map { Tile.OfPlayed(it) }
            is Page.GameAchievements -> achievements.of(page.id).map { Tile.OfAchievement(it) }
            Page.Settings -> settings().mapIndexed { index, item -> Tile.OfSetting(item, index) }
        }
    }

    private fun startTiles(): List<Tile> = buildList {
        val played = collected(Collection.Recent)
        played.firstOrNull()?.let { add(Tile.LastPlayed(it)) }
        // One game is what the tile before this shows already.
        if (played.size > 1) add(Tile.OfCollection(Collection.Recent, played.size, played[1]))
        collected(Collection.Favorites).let {
            if (it.isNotEmpty()) add(Tile.OfCollection(Collection.Favorites, it.size, it.first()))
        }
        if (games.isNotEmpty()) add(Tile.AllGames(games.size))
        val byConsole = games.groupBy { it.consoleId }
        for (console in consoles) {
            val owned = byConsole[console.id] ?: continue
            add(Tile.OfConsole(console, owned.size, owned.first()))
        }
        // The top screen has tabs for these.
        if (browsingOnBottom) {
            if (achievements.connected) add(Tile.Achievements)
            if (remote.romm != null) add(Tile.Remote)
            add(Tile.AllApps)
            add(Tile.Settings)
        }
        if (!hasRoots) add(Tile.AddFolder)
    }

    private val gamesByUri by derivedStateOf { games.associateBy { it.uri } }

    /** Leaves out games that are gone, without forgetting them, as they may come back. */
    private fun collected(collection: Collection): List<Game> = when (collection) {
        Collection.Recent -> recent.mapNotNull { gamesByUri[it] }
        Collection.Favorites -> games.filter { it.uri in favorites }
    }

    /** Runs [change], which can add tiles to the start page, and keeps the same tile selected there. */
    private fun keepingStartTile(change: () -> Unit) {
        val key = startTiles().getOrNull(selections[Page.Consoles] ?: 0)?.key
        change()
        val index = startTiles().indexOfFirst { it.key == key }
        if (index >= 0) selections[Page.Consoles] = index
    }

    /** Why the page is empty. */
    val emptyReason: String?
        get() = when {
            tiles.isNotEmpty() -> null
            page.tab == Tab.RomM -> remote.status
            page.tab == Tab.Achievements -> achievements.status
            page is Page.Search -> remote.status ?: "Nothing found"
            page is Page.Collected -> "Nothing here yet"
            page.tab == Tab.Games && progress == null -> "No games found"
            else -> null
        }

    /** Only those the user has an account for. */
    val tabs: List<Tab>
        get() = Tab.entries.filter {
            when (it) {
                Tab.RomM -> remote.romm != null
                Tab.Achievements -> achievements.connected
                else -> true
            }
        }

    /** Goes back to where the user was in [tab], or to its start if it is already open. */
    fun openTab(tab: Tab) {
        message = null
        menu = null
        val current = page
        tabPages[current.tab] = current
        page = if (tab == current.tab) tab.home else tabPages[tab] ?: tab.home
        when (val opened = page) {
            Page.Remote -> remote.load(null)
            is Page.RemoteGames -> remote.load(opened.platform)
            Page.Apps -> refreshApps()
            Page.Achievements -> achievements.loadPlayed()
            is Page.GameAchievements -> achievements.loadGame(opened.id)
            else -> {}
        }
    }

    private fun nextTab(step: Int) {
        if (menu != null) return
        val tabs = tabs
        openTab(tabs[(tabs.indexOf(page.tab) + step).mod(tabs.size)])
    }

    /** Whether the page is one long list rather than a grid. */
    private val showsList: Boolean get() = page.isPlainList || (page.isList && !browsingOnBottom)

    val selection: Int get() = (selections[page] ?: 0).coerceIn(0, (tiles.size - 1).coerceAtLeast(0))

    val selected: Tile? get() = tiles.getOrNull(selection)

    val dock: List<AppEntry>
        get() = dockKeys.mapNotNull { key -> apps.find { it.component.flattenToString() == key } }

    fun emulatorName(game: Game): String {
        choicesMade // Read so that Compose updates the name after a choice.
        return store.emulatorFor(game)?.name ?: "No emulator installed"
    }

    /** What to say about a game below its title. */
    fun details(tile: Tile): String {
        val game = tile.game ?: return ""
        val console = consoleById(game.consoleId)?.name
        val transfer = remote.state(game.uri) ?: (tile as? Tile.OfRemote)?.let { localCopy(it.remote) }?.let { remote.state(it.uri) }
        if (tile !is Tile.OfRemote) return "$console  ·  ${transfer?.label ?: emulatorName(game)}"
        val state = transfer?.label ?: if (localCopy(tile.remote) != null) "On this device" else "On RomM"
        return "$console  ·  ${sizeOf(tile.remote)}  ·  $state"
    }

    /** Where a game on this device comes from: RomM, or the user put it there. Null when we don't know. */
    fun source(tile: Tile): Source? = when (tile) {
        is Tile.OfGame -> sourceOf(tile.game)
        is Tile.LastPlayed -> sourceOf(tile.game)
        else -> null
    }

    private fun sourceOf(game: Game): Source? =
        remote.hasCopy(game)?.let { if (it) Source.RomM else Source.Manual }

    /** A mark for games on RomM: whether we have it, or how far the download is. */
    fun mark(tile: Tile): String? {
        val game = tile.game ?: return null
        return when (val state = remote.state(game.uri)) {
            DownloadState.Waiting, is DownloadState.Busy -> "…"
            is DownloadState.Running -> "${state.percent}%"
            is DownloadState.Failed -> "!"
            null -> when {
                tile is Tile.OfRemote && localCopy(tile.remote) != null -> "✓"
                tile is Tile.OfGame && game.uri in favorites -> Collection.Favorites.symbol
                else -> null
            }
        }
    }

    /** What the A button does with a game. */
    fun gameAction(tile: Tile): String = when {
        tile !is Tile.OfRemote || localCopy(tile.remote) != null -> "Play"
        isDownloading(tile.remote) -> "Options"
        else -> "Download"
    }

    val downloadSummary: String? get() = if (::remote.isInitialized) remote.summary else null

    suspend fun remoteCover(game: Game, large: Boolean): File? = remote.cover(game, large)

    private val localNames by derivedStateOf { games.associateBy { it.consoleId to it.fileName.nameKey() } }

    private fun String.nameKey() = substringBeforeLast('.').lowercase()

    /** Our own copy, which may be unpacked and so have another extension. */
    private fun localCopy(remote: RemoteGame): Game? =
        localNames[remote.game.consoleId to remote.game.fileName.let { if (remote.singleFile) it.nameKey() else it.lowercase() }]

    private fun isDownloading(game: RemoteGame): Boolean =
        remote.state(game.game.uri).isActive

    private fun sizeOf(remote: RemoteGame): String = Formatter.formatShortFileSize(context, remote.size)

    fun image(game: Game, art: Art): File? {
        imagesFound // Read so that Compose shows an image once it is there.
        return artwork.find(game, art)
    }

    fun info(game: Game): GameInfo? {
        imagesFound // Info comes along with the images.
        return info.find(game)
    }

    suspend fun remoteInfo(game: Game): GameInfo? = remote.info(game)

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
            KeyEvent.KEYCODE_BUTTON_L1 -> { { if (browsingOnBottom) jumpLetter(forward = false) else nextTab(-1) } }
            KeyEvent.KEYCODE_BUTTON_R1 -> { { if (browsingOnBottom) jumpLetter(forward = true) else nextTab(1) } }
            KeyEvent.KEYCODE_BUTTON_L2 -> { { jumpLetter(forward = false) } }
            KeyEvent.KEYCODE_BUTTON_R2 -> { { jumpLetter(forward = true) } }
            KeyEvent.KEYCODE_BUTTON_X -> { { if (selected is Tile.OfApp) openAppOnBottom(activity) else startSearch() } }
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

    private fun jumpLetter(forward: Boolean) {
        if (menu != null || !page.isList || page == Page.Collected(Collection.Recent) || tiles.isEmpty()) return
        select(letterJump(tiles.map { it.game?.title.orEmpty() }, selection, forward))
    }

    private fun move(dx: Int, dy: Int) {
        menu?.let {
            menuSelection = (menuSelection + dy).coerceIn(0, it.items.lastIndex)
            return
        }
        val tiles = tiles
        if (tiles.isEmpty()) return
        val target = if (showsList) {
            (selection + dy + if (page != Page.Settings) dx * LIST_JUMP else 0).coerceIn(0, tiles.lastIndex)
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
            is Tile.OfCollection -> page = Page.Collected(tile.collection)
            is Tile.OfGame -> play(activity, tile.game)
            is Tile.OfRemote -> {
                val local = localCopy(tile.remote)
                when {
                    local != null -> play(activity, local)
                    isDownloading(tile.remote) -> openMenu()
                    else -> download(tile.remote)
                }
            }
            Tile.Remote -> {
                remote.load(null)
                page = Page.Remote
            }
            is Tile.OfPlatform -> {
                remote.load(tile.platform)
                page = Page.RemoteGames(tile.platform)
            }
            is Tile.OfApp -> activity.launchOn(tile.app, TOP_DISPLAY)
            Tile.Achievements -> {
                achievements.loadPlayed()
                page = Page.Achievements
            }
            is Tile.OfPlayed -> openAchievements(tile.played.id, tile.played.title)
            is Tile.OfAchievement -> Unit
            Tile.AllApps -> {
                refreshApps()
                page = Page.Apps
            }
            Tile.Settings -> page = Page.Settings
            is Tile.OfSetting -> tile.item.run(activity)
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
            searching -> searching = false
            account != null -> {
                pairingJob?.cancel()
                pairing = null
                account = null
                waitingForApproval = null
            }
            drawerOpen -> drawerOpen = false
            menu != null -> menu = null
            page is Page.RemoteGames -> page = Page.Remote
            page is Page.Search -> page = searchedFrom
            page is Page.GameAchievements -> page = achievementsFrom
            else -> page = Page.Consoles
        }
    }

    private fun openAchievements(id: Int, title: String) {
        achievementsFrom = page
        achievements.loadGame(id)
        page = Page.GameAchievements(id, title)
    }

    suspend fun badge(url: String): File? = achievements.image(url)

    private fun achievementItems(game: Game): List<MenuItem> {
        if (!achievements.connected || !hasAchievements(game.consoleId)) return emptyList()
        return listOf(
            MenuItem("Achievements") {
                message = "Looking for achievements…"
                scope.launch {
                    message = try {
                        val id = achievements.find(game)
                        if (id != null) openAchievements(id, game.title)
                        if (id == null) "RetroAchievements doesn't have ${game.title}" else null
                    } catch (e: IOException) {
                        "Can't reach RetroAchievements"
                    }
                }
            },
        )
    }

    /** Null for those who have no use for it. */
    private fun proxyItem(): MenuItem? {
        val status = proxyStatus
        if (status == null) {
            if (!achievements.connected) return null
            return MenuItem(if (proxyInstalled) "Update RAOfflineProxy" else "Get offline achievements") { openProxyMenu() }
        }
        return MenuItem("Offline achievements: ${status.label}", checked = status.running) { activity ->
            if (proxy.mayControl) switchProxy(!status.running) else activity.askToControlProxy()
        }
    }

    private fun openProxyMenu() {
        menuSelection = 0
        menu = Menu(
            if (proxyInstalled) {
                "This version of RAOfflineProxy doesn't answer Thunderclap. Get a newer one?"
            } else {
                "RAOfflineProxy keeps achievements you earn offline, and sends them once you're online. It is a separate, free app. " +
                    "After installing it, open it once to choose your emulators."
            },
            listOf(
                MenuItem("Open its download page") {
                    try {
                        it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PROXY_PAGE)))
                    } catch (e: ActivityNotFoundException) {
                        message = "There is no browser to open $PROXY_PAGE"
                    }
                },
                MenuItem("Cancel") {},
            ),
        )
    }

    fun onProxyAnswer(allowed: Boolean) {
        val status = proxyStatus ?: return
        if (allowed) switchProxy(!status.running) else message = "Offline achievements stay as they are"
    }

    private fun switchProxy(on: Boolean) {
        message = if (on) "Starting RAOfflineProxy…" else "Stopping RAOfflineProxy…"
        scope.launch {
            message = withContext(Dispatchers.IO) { proxy.switch(on) }
            refreshProxy()
        }
    }

    private fun refreshProxy() {
        scope.launch {
            val installed = proxy.isInstalled
            proxyStatus = withContext(Dispatchers.IO) { if (installed) proxy.status() else null }
            proxyInstalled = installed
        }
    }

    fun startSearch() {
        if (menu == null) searching = true
    }

    fun search(query: String) {
        searching = false
        if (query.isBlank()) return
        if (page !is Page.Search) searchedFrom = page
        remote.search(query.trim())
        page = Page.Search(query.trim())
    }

    private fun download(game: RemoteGame) {
        val console = consoleById(game.game.consoleId) ?: return
        val extension = game.game.fileName.substringAfterLast('.', "").lowercase()
        when {
            game.singleFile && extension !in console.extensions -> message = "Thunderclap doesn't know .$extension games for ${console.name}"
            !store.canSave() -> {
                menuSelection = 0
                menu = Menu(
                    "Choose your ROM folder again, so Thunderclap may save games in it",
                    listOf(
                        MenuItem("Choose folder") {
                            waitingForFolder = game
                            it.pickFolder(store.roots().firstOrNull())
                        },
                        MenuItem("Cancel") {},
                    ),
                )
            }
            else -> remote.download(game)
        }
    }

    private fun remoteMenu(game: RemoteGame): Menu {
        val local = localCopy(game)
        return Menu(
            game.game.title,
            when {
                isDownloading(game) -> listOf(MenuItem("Cancel download") { remote.cancel(game.game.uri) })
                local != null -> listOf(MenuItem("Play") { play(it, local) }) + moveItems(local)
                else -> listOf(MenuItem("Download (${sizeOf(game)})") { download(game) })
            },
        )
    }

    /** Frees up space. */
    private fun moveItems(game: Game): List<MenuItem> {
        val state = remote.state(game.uri)
        if (state.isActive) return listOf(MenuItem("Cancel (${state?.label})") { remote.cancel(game.uri) })
        val size = Formatter.formatShortFileSize(context, game.totalSize)
        return when (sourceOf(game)) {
            Source.RomM -> listOf(
                MenuItem("Delete from this device") {
                    confirm("Delete ${game.title}? It stays on RomM.", "Delete ($size)") { withWriteAccess { remote.deleteLocal(game) } }
                },
            )
            Source.Manual -> listOf(
                MenuItem("Delete from this device") {
                    menuSelection = 0
                    menu = Menu(
                        "RomM doesn't have ${game.title}. Upload it before deleting it here?",
                        listOf(
                            MenuItem("Upload, then delete ($size)") { withWriteAccess { moveToRomm(game) } },
                            MenuItem("Delete without uploading") {
                                confirm("Delete ${game.title} for good? You can't undo this.", "Delete ($size)") {
                                    withWriteAccess { remote.deleteForGood(game) }
                                }
                            },
                            MenuItem("Cancel") {},
                        ),
                    )
                },
            )
            null -> emptyList()
        }
    }

    private fun confirm(question: String, yes: String, run: (HomeActivity) -> Unit) {
        menuSelection = 0
        menu = Menu(question, listOf(MenuItem("Cancel") {}, MenuItem(yes, run = run)))
    }

    private fun withWriteAccess(run: () -> Unit) {
        if (store.canSave()) run() else message = "Choose your ROM folder again in Settings, Add ROM folder"
    }

    private fun moveToRomm(game: Game) {
        if (RommAccess.Upload in store.rommAccess()) {
            remote.moveToRomm(game)
            return
        }
        val (server, _) = store.login(Account.RomM) ?: return
        menuSelection = 0
        menu = Menu(
            "RomM only lets Thunderclap look and download. Ask it to allow uploads too?",
            listOf(
                MenuItem("Ask RomM") {
                    waitingForApproval = game
                    account = Account.RomM
                    connectRomm(server, RommAccess.Upload)
                },
                MenuItem("Cancel") {},
            ),
        )
    }

    private suspend fun removeDeleted(game: Game, onRomm: Boolean) {
        scan()
        message = if (onRomm) "${game.title} is now only on RomM" else "${game.title} is deleted"
    }

    /** Sends the saves of a game that is about to go, as we only sync those of games that are here. */
    private suspend fun keepSaves(id: Int, game: Game) {
        val romm = remote.romm ?: return
        if (!savesReady) return
        var differs = false
        val problem = trySync {
            val report = saves.sync(romm, mapOf(id to game))
            differs = report.conflicts.isNotEmpty()
            ProbeLog.add("Saves before deleting: ${report.uploaded} up, ${report.downloaded} down, ${report.conflicts.size} to choose")
        }
        if (differs) throw DownloadRefused("Its save differs from RomM's. Choose one in Settings, Sync saves.")
        if (problem != null) throw DownloadRefused("$problem, so the game stays here")
    }

    /** Shows a new game right away, and gets its artwork. */
    private suspend fun addDownloaded(downloaded: RemoteGame) {
        scan()
        remote.refreshCatalog(force = false)
        val game = localCopy(downloaded) ?: return
        val from = sources.map { (it as? Romm)?.artFor(downloaded) ?: it }
        scope.launch {
            val failed = withContext(Dispatchers.IO) { artwork.fetch(game, from, replace = false) }
            for ((source, error) in failed) ProbeLog.add("${source.name} failed: ${error.message}")
            imagesFound++
            getInfo()
        }
    }

    private val savesReady: Boolean
        get() = store.savesOn() && RommAccess.Saves in store.rommAccess() && remote.romm != null

    /** Keeps saves the same as on RomM. When [quiet], only problems the user must solve are shown. */
    private fun syncSaves(quiet: Boolean) {
        val romm = remote.romm ?: return
        val now = SystemClock.elapsedRealtime()
        if (!savesReady || savesJob?.isActive == true || (quiet && savesChecked > 0 && now - savesChecked < SAVES_INTERVAL_MS)) return
        val known = games.mapNotNull { game -> remote.idOf(game)?.let { it to game } }.toMap()
        if (known.isEmpty()) return
        savesChecked = now
        if (!quiet) message = "Syncing saves…"
        savesJob = scope.launch {
            // The emulator may still be writing.
            if (quiet) delay(SAVES_DELAY_MS)
            val problem = trySync {
                val report = saves.sync(romm, known)
                conflicts = report.conflicts
                ProbeLog.add("Saves: ${report.uploaded} up, ${report.downloaded} down, ${report.conflicts.size} to choose")
                if (!quiet) message = "Saves synced: ${report.uploaded} sent, ${report.downloaded} received"
                if (conflicts.isNotEmpty()) {
                    val what = if (conflicts.size == 1) "The save of ${conflicts[0].game.title} differs" else "${conflicts.size} saves differ"
                    message = "$what from RomM. Choose in Settings, Sync saves."
                }
            }
            if (problem != null && !quiet) message = problem
        }
    }

    /** What went wrong, or null. */
    private suspend fun trySync(block: suspend () -> Unit): String? = try {
        block()
        null
    } catch (e: IOException) {
        ProbeLog.add("Saves not synced: ${e.message}")
        "Couldn't sync saves: ${if (e is HttpException) e.message else "no connection to RomM"}"
    } catch (e: SecurityException) {
        ProbeLog.add("Saves not synced: ${e.message}")
        "Couldn't sync saves: choose the save folder again"
    } catch (e: IllegalArgumentException) {
        // What Android's file access throws when a file has just disappeared.
        ProbeLog.add("Saves not synced: ${e.message}")
        "Couldn't sync saves: a file disappeared"
    }

    /** Gets the newest save of [game] first, if RomM answers soon. */
    private fun play(activity: HomeActivity, game: Game) {
        if (starting?.isActive == true) return
        val romm = remote.romm
        val id = remote.idOf(game)
        if (!savesReady || romm == null || id == null) {
            launch(activity, game)
            return
        }
        message = "Checking your save…"
        starting = scope.launch {
            var report: SyncReport? = null
            val job = scope.launch { trySync { report = saves.sync(romm, mapOf(id to game)) } }
            withTimeoutOrNull(SAVES_WAIT_MS) { job.join() }
            job.cancel()
            message = null
            val conflict = report?.conflicts?.firstOrNull()
            if (conflict == null) launch(activity, game) else askWhichSave(conflict) { launch(it, game) }
        }
    }

    private fun askWhichSave(conflict: SaveConflict, then: (HomeActivity) -> Unit) {
        fun date(time: Long) = DateUtils.formatDateTime(
            context,
            time,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
        )
        fun choice(label: String, keepLocal: Boolean) = MenuItem(label) { activity ->
            val romm = remote.romm ?: return@MenuItem
            scope.launch {
                val problem = trySync {
                    saves.resolve(romm, conflict, keepLocal)
                    conflicts = conflicts.filter { it.key != conflict.key }
                }
                if (problem != null) message = problem else then(activity)
            }
        }
        val what = if (conflict.key.kind == SaveKind.State) "save state" else "save"
        menuSelection = 0
        menu = Menu(
            "The $what of ${conflict.game.title} changed both here and on RomM. Which one do you want?",
            listOf(
                choice("This device's, from ${date(conflict.local.modified)}", keepLocal = true),
                choice("RomM's, from ${date(conflict.remote.modified)}", keepLocal = false),
                MenuItem("Decide later", run = then),
            ),
        )
    }

    private fun openSavesMenu() {
        val (server, _) = store.login(Account.RomM) ?: return
        menuSelection = 0
        if (RommAccess.Saves !in store.rommAccess()) {
            menu = Menu(
                "RomM doesn't let Thunderclap at your saves yet. Ask it?",
                listOf(
                    MenuItem("Ask RomM") {
                        account = Account.RomM
                        connectRomm(server, RommAccess.Saves)
                    },
                    MenuItem("Cancel") {},
                ),
            )
            return
        }
        val folders = store.saveFolders()
        val add = MenuItem(if (folders.isEmpty()) "Choose folder" else "Add a folder with saves") {
            pickingSaves = true
            it.pickFolder()
        }
        if (folders.isEmpty()) {
            menu = Menu("Choose the RetroArch folder, or another folder with saves", listOf(add, MenuItem("Cancel") {}))
            return
        }
        menu = Menu(
            "Saves",
            conflicts.map { MenuItem("Choose for ${it.game.title}") { _ -> askWhichSave(it) {} } } + listOf(
                MenuItem("Sync now") { syncSaves(quiet = false) },
                MenuItem("Sync by itself", checked = store.savesOn()) {
                    store.setSavesOn(!store.savesOn())
                    accountChanges++
                    syncSaves(quiet = true)
                },
                add,
            ) + folders.map { folder ->
                MenuItem("Stop syncing ${folder.name}") {
                    store.removeSaveFolder(folder)
                    accountChanges++
                }
            },
        )
    }

    private fun saveItems(game: Game): List<MenuItem> {
        val id = remote.idOf(game) ?: return emptyList()
        if (!savesReady) return emptyList()
        return saves.backups(id).map { key ->
            val what = if (key.kind == SaveKind.State) "save state" else "save"
            MenuItem("Put back the previous $what") {
                scope.launch { message = trySync { saves.restore(key, game) } ?: "The previous $what is back" }
            }
        }
    }

    private fun launch(activity: HomeActivity, game: Game) {
        // From here on the emulator owns its saves.
        savesJob?.cancel()
        savesChecked = 0
        val emulator = store.emulatorFor(game)
        if (emulator == null) {
            message = "No installed emulator for ${consoleById(game.consoleId)?.name}"
            return
        }
        message = launchGame(activity, game, emulator)
        relaunch?.cancel()
        if (message != null) return
        keepingStartTile { recent = (listOf(game.uri) + (recent - game.uri)).take(RECENT_GAMES) }
        store.setRecent(recent)
        // It is now the first one there.
        selections[Page.Collected(Collection.Recent)] = 0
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
            tile is Tile.OfRemote -> remoteMenu(tile.remote)
            game != null -> gameMenu(game)
            tile is Tile.OfApp -> Menu(
                tile.app.label,
                listOf(
                    MenuItem("Open on top screen") { it.launchOn(tile.app, TOP_DISPLAY) },
                    MenuItem("Open on bottom screen") { openOnBottom(it, tile.app) },
                    MenuItem(if (isDocked(tile.app)) "Remove from dock" else "Add to dock") { toggleDock(tile.app) },
                ),
            )
            else -> {
                page = Page.Settings
                null
            }
        }
    }

    private fun settings(): List<MenuItem> {
        accountChanges // Read so that Compose updates the list after connecting.
        return Layout.entries.map { choice ->
            MenuItem(choice.label, checked = choice == layout) {
                layout = choice
                store.setLayout(choice)
            }
        } + listOf(
            MenuItem("Theme: ${theme.label}") { openThemeMenu() },
            MenuItem("Play jingles", checked = jinglesOn) {
                jinglesOn = !jinglesOn
                store.setJinglesOn(jinglesOn)
            },
            MenuItem("Scan for games") { rescan() },
            MenuItem("Add ROM folder") { it.pickFolder() },
        ) + listOfNotNull(
            if (unknownFolders.isEmpty()) null else MenuItem(unknownFoldersLabel()) { openUnknownFolders() },
        ) + listOf(
            MenuItem("Get missing artwork and info") {
                getArtwork(retry = true)
                info.forgetMissing(games)
                getInfo()
            },
            accountItem(Account.RomM),
        ) + listOfNotNull(
            if (remote.romm == null) null else MenuItem("Sync saves with RomM", checked = savesReady && store.saveFolders().isNotEmpty()) { openSavesMenu() },
            accountItem(Account.RetroAchievements),
            proxyItem(),
            accountItem(Account.SteamGridDB),
            MenuItem("Version $version") { if (++versionPresses % PRESSES_FOR_TEST == 0) debug = true },
        )
    }

    private fun skippedFolders(): List<UnknownFolder> = unknownFolders.filter { it.choice == null }

    private fun skippedMessage(skipped: List<UnknownFolder>): String {
        val what = skipped.singleOrNull()?.name ?: "${skipped.size} folders"
        return "Found ${games.size} games, skipped $what. See Unknown folders in Settings."
    }

    private fun unknownFoldersLabel(): String = skippedFolders().size.let { if (it == 0) "Unknown folders" else "Unknown folders ($it skipped)" }

    private fun openUnknownFolders() {
        menuSelection = 0
        menu = Menu(
            "Which console are these folders for?",
            unknownFolders.sortedBy { it.choice != null }.map { folder ->
                val state = when (val choice = folder.choice) {
                    is FolderChoice.For -> choice.console.name
                    FolderChoice.NoGames -> "No games"
                    null -> if (folder.files == 1) "1 file" else "${folder.files} files"
                }
                MenuItem("${folder.name}: $state", checked = folder.choice != null) { openFolderChoice(folder) }
            },
        )
    }

    private fun openFolderChoice(folder: UnknownFolder) {
        fun item(label: String, choice: FolderChoice) = MenuItem(label, checked = folder.choice == choice) {
            store.chooseForFolder(folder.uri, choice)
            rescan()
        }
        val items = folder.candidates.map { item(it.name, FolderChoice.For(it)) } + item("There are no games in here", FolderChoice.NoGames)
        menuSelection = items.indexOfFirst { it.checked }.coerceAtLeast(0)
        menu = Menu("Which console is ${folder.name} for?", items)
    }

    private fun openThemeMenu() {
        menuSelection = theme.ordinal
        menu = Menu(
            "Theme",
            Theme.entries.map { choice ->
                MenuItem(choice.label, checked = choice == theme) {
                    theme = choice
                    store.setTheme(choice)
                }
            },
        )
    }

    private fun gameMenu(game: Game): Menu {
        val console = consoleById(game.consoleId)?.name.orEmpty()
        val current = store.emulatorFor(game)
        val installed = installedEmulators(context, game.consoleId)
        return Menu(
            game.title,
            listOf(MenuItem("Play") { play(it, game) }, favoriteItem(game)) + achievementItems(game) + moveItems(game) + saveItems(game) + jingleItems(game) +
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

    private fun favoriteItem(game: Game): MenuItem {
        val isFavorite = game.uri in favorites
        return MenuItem("Favorite", checked = isFavorite) {
            keepingStartTile { favorites = if (isFavorite) favorites - game.uri else favorites + game.uri }
            store.setFavorites(favorites)
        }
    }

    /** The user closed the folder picker, so forget the download that needed it. */
    fun onNoFolder() {
        waitingForFolder = null
        pickingSaves = false
    }

    fun addRoot(uri: Uri) {
        if (pickingSaves) {
            pickingSaves = false
            if (store.addSaveFolder(uri)) {
                store.setSavesOn(true)
                accountChanges++
                syncSaves(quiet = false)
            } else {
                message = "Can't use that folder for saves"
            }
            return
        }
        store.addRoot(uri)
        hasRoots = true
        rescan()
        waitingForFolder?.let { if (store.canSave()) remote.download(it) else message = "Can't save games in that folder" }
        waitingForFolder = null
    }

    /** One at a time, as a finished download also scans. Returns the folders that couldn't be read. */
    private suspend fun scan(): List<Node> = scanning.withLock {
        val before = gamesByUri
        val known = games
        var unreadable = emptyList<Node>()
        var unknown = emptyList<UnknownFolder>()
        val found = withContext(Dispatchers.IO) {
            val scan = store.rescan(known)
            unreadable = scan.unreadable
            unknown = scan.unknown
            val found = scan.games
            // With another title, we may find what we didn't before.
            val renamed = found.filter { game -> before[game.uri].let { it != null && it.title != game.title } }
            artwork.forgetMissing(renamed)
            info.forgetMissing(renamed)
            found
        }
        lastScan = SystemClock.elapsedRealtime()
        keepingSelection { games = found }
        unknownFolders = unknown
        unreadable
    }

    /** Runs [change], which can add and remove games, and keeps the same ones selected. */
    private fun keepingSelection(change: () -> Unit) {
        val here = page
        val key = selected?.key
        keepingStartTile(change)
        val index = tiles.indexOfFirst { it.key == key }
        if (here != Page.Consoles && index >= 0) selections[here] = index
    }

    /** Finds games that were added or deleted outside Thunderclap. Stays silent unless there are new ones. */
    private fun checkForGames() {
        if (!hasRoots || lastScan == 0L || progress != null || scanning.isLocked) return
        if (SystemClock.elapsedRealtime() - lastScan < CHECK_INTERVAL_MS) return
        scope.launch {
            val before = gamesByUri.keys
            val skippedBefore = skippedFolders().map { it.uri }.toSet()
            val unreadable = scan()
            val added = games.filter { it.uri !in before }
            ProbeLog.add("Checked for games: ${added.size} new, ${(before - gamesByUri.keys).size} gone, ${unreadable.size} folders unreadable")
            val skipped = skippedFolders().filter { it.uri !in skippedBefore }
            if (skipped.isNotEmpty()) message = skippedMessage(skipped)
            if (added.isEmpty()) return@launch
            if (skipped.isEmpty()) message = added.singleOrNull()?.let { "New game: ${it.title}" } ?: "${added.size} new games"
            if (canDownload()) {
                getArtwork(retry = false)
                getInfo()
            }
        }
    }

    private fun rescan(quiet: Boolean = false) {
        if (progress != null) return
        progress = "Scanning for games…"
        scope.launch {
            try {
                val unreadable = scan()
                if (unreadable.isNotEmpty()) {
                    message = "Can't read the folder ${unreadable.joinToString { it.name }}. Is its memory card in?"
                } else if (!quiet) {
                    val skipped = skippedFolders()
                    message = if (skipped.isEmpty()) "Found ${games.size} games" else skippedMessage(skipped)
                }
                ProbeLog.add("Found ${games.size} games: ${games.groupingBy { it.consoleId }.eachCount()}")
            } finally {
                progress = null
            }
            if (canDownload()) {
                getArtwork(retry = false)
                getInfo()
            }
            remote.refreshCatalog(force = !quiet)
            syncSaves(quiet = true)
        }
    }

    /** Not on a metered connection. */
    private fun canDownload(): Boolean = context.getSystemService(ConnectivityManager::class.java)
        .let { it.activeNetwork != null && !it.isActiveNetworkMetered }

    /** Gets missing artwork, or when [from] is given, those sources' version of everything. */
    private fun getArtwork(retry: Boolean, from: List<ArtSource>? = null) {
        if (artworkJob?.isActive == true && from == null) return
        artworkJob?.cancel()
        artworkJob = scope.launch {
            var active = from ?: sources
            val todo = withContext(Dispatchers.IO) {
                if (from != null) games else artwork.incomplete(games, active, retry)
            }
            if (todo.isEmpty()) {
                if (retry) message = "All games have artwork"
                return@launch
            }
            var done = 0
            val started = SystemClock.elapsedRealtime()
            try {
                for (batch in todo.chunked(DOWNLOADS_AT_ONCE)) {
                    progress = "Getting artwork… $done of ${todo.size}"
                    val failed = coroutineScope {
                        batch.map { async(Dispatchers.IO) { artwork.fetch(it, active, replace = from != null) } }.awaitAll()
                    }.flatMap { it.entries }.associate { it.key to it.value }
                    for ((source, error) in failed) {
                        ProbeLog.add("${source.name} failed: ${error.message}")
                        message = "${source.name}: ${error.message}"
                    }
                    active = active - failed.keys
                    if (active.isEmpty()) return@launch
                    done += batch.size
                    imagesFound++
                }
                val seconds = (SystemClock.elapsedRealtime() - started) / 1000
                val counts = Art.entries.joinToString { art -> "${todo.count { artwork.find(it, art) != null }} ${art.name}" }
                ProbeLog.add("Artwork: looked up ${todo.size} games in $seconds s, now have $counts")
                val without = todo.count { artwork.find(it, Art.Box) == null }
                if (retry) message = if (without == 0) "All games have box art" else "No box art found for $without games"
            } finally {
                progress = null
            }
        }
    }

    /** Gets info on games we have none of, or with [replace] RomM's version of everything. */
    private fun getInfo(replace: Boolean = false) {
        val earlier = infoJob
        if (replace) earlier?.cancel()
        infoJob = scope.launch {
            // It asks slowly, so don't throw away what it is waiting for.
            earlier?.join()
            artworkJob?.join()
            val romm = listOfNotNull(remote.romm)
            // What RomM knows goes first, also where we have something already.
            if (replace && romm.isNotEmpty()) lookUp(games, romm, all = false)
            lookUp(withContext(Dispatchers.IO) { info.incomplete(games) }, romm + Wikipedia(), all = true)
        }
    }

    /** Doesn't show its progress, as it can take minutes. */
    private suspend fun lookUp(todo: List<Game>, sources: List<InfoSource>, all: Boolean) {
        if (todo.isEmpty()) return
        var active = sources
        for (batch in todo.chunked(INFO_AT_ONCE)) {
            val failed = withContext(Dispatchers.IO) { info.fetch(batch, active, all && active.size == sources.size) }
            for ((source, error) in failed) ProbeLog.add("No info from ${source.name}: ${error.message}")
            active = active - failed.keys
            imagesFound++
            if (active.isEmpty()) return
        }
        ProbeLog.add("Info: looked up ${todo.size} games, now have ${games.count { info.find(it) != null }} of ${games.size}")
    }

    /** Uses the accounts the user has connected, best source first. */
    private fun loadSources() {
        val romm = store.login(Account.RomM)?.let { (server, token) -> Romm(server, token) }
        val steamGridDb = store.login(Account.SteamGridDB)?.let { (key, _) -> SteamGridDb(key) }
        sources = listOfNotNull(romm, steamGridDb, Libretro())
        achievements.connect(store.login(Account.RetroAchievements)?.let { (user, key) -> RetroAchievements(user, key) })
        tabPages.remove(Tab.Achievements)
        if (page.tab == Tab.Achievements) page = Page.Consoles
        remote.connect(romm)
        accountChanges++
        // What was open there is from before.
        tabPages.remove(Tab.RomM)
        if (page.tab == Tab.RomM) page = Page.Consoles
    }

    /** Asks for [extra] on top of what we may do already. */
    fun connectRomm(address: String, extra: RommAccess? = null) {
        message = "Connecting…"
        pairingJob?.cancel()
        pairingJob = scope.launch {
            try {
                val started = withContext(Dispatchers.IO) { Romm.pair(address, store.deviceId(), store.rommAccess() + setOfNotNull(extra)) }
                pairing = started
                message = null
                var login: RommLogin? = null
                while (login == null) {
                    delay(started.interval * 1000L)
                    login = withContext(Dispatchers.IO) { Romm.login(started) }
                }
                store.setRommAccess(login.access)
                finishConnecting(Account.RomM, started.server to login.token)
                if (extra != null && extra !in login.access) message = "RomM didn't allow it"
                if (extra != null) {
                    if (extra == RommAccess.Saves && extra in login.access) openSavesMenu()
                    waitingForApproval?.let { if (RommAccess.Upload in login.access) remote.moveToRomm(it) }
                    waitingForApproval = null
                    return@launch
                }
                getArtwork(retry = true, from = listOfNotNull(remote.romm))
                getInfo(replace = true)
            } catch (e: IOException) {
                ProbeLog.add("RomM pairing failed: ${e.message}")
                pairing = null
                message = if (e is HttpException && e.status == 400) "The code was refused or expired" else "Couldn't connect: ${e.message}"
            } catch (e: IllegalArgumentException) {
                message = "That is not a valid address"
            }
        }
    }

    fun connectSteamGridDb(key: String) {
        message = "Connecting…"
        pairingJob?.cancel()
        pairingJob = scope.launch {
            try {
                withContext(Dispatchers.IO) { SteamGridDb(key).check() }
                finishConnecting(Account.SteamGridDB, key to "")
                // Replaces libretro's images, but not those from RomM.
                getArtwork(retry = true, from = sources.filter { it !is Libretro })
            } catch (e: IOException) {
                message = "Couldn't connect: ${e.message}"
            }
        }
    }

    fun connectRetroAchievements(user: String, key: String) {
        message = "Connecting…"
        pairingJob?.cancel()
        pairingJob = scope.launch {
            try {
                withContext(Dispatchers.IO) { RetroAchievements(user, key).check() }
                finishConnecting(Account.RetroAchievements, user to key)
            } catch (e: IOException) {
                message = "Couldn't connect: ${e.message}"
            }
        }
    }

    private fun finishConnecting(connected: Account, login: Pair<String, String>) {
        store.setLogin(connected, login)
        loadSources()
        pairing = null
        account = null
        message = "Connected to ${connected.name}"
    }

    private fun accountItem(kind: Account): MenuItem = if (store.login(kind) == null) {
        MenuItem("Connect ${kind.name}") { account = kind }
    } else {
        MenuItem("Disconnect ${kind.name}", checked = true) {
            store.setLogin(kind, null)
            if (kind == Account.RomM) {
                store.setRommAccess(emptySet())
                conflicts = emptyList()
                scope.launch { saves.forget() }
            }
            loadSources()
        }
    }

    /** Plays the selected game's jingle once the selection rests. */
    private suspend fun followJingles() {
        snapshotFlow {
            val game = if (jinglesOn && topShowing && (page is Page.Games || page is Page.Collected)) selected?.game else null
            game to jingleChoices
        }.distinctUntilChanged().collectLatest { (game, _) ->
            jingles.stop()
            if (game == null) return@collectLatest
            delay(JINGLE_DELAY_MS)
            try {
                val chosen = store.jingle(game)
                val file = withContext(Dispatchers.IO) { jingles.file(game, chosen, canDownload()) }
                if (file != null) jingles.play(file)
            } catch (e: IOException) {
                ProbeLog.add("No jingle: ${e.message}")
            }
        }
    }

    private fun jingleItems(game: Game): List<MenuItem> {
        val options = if (jinglesOn) jingles.known(game) else emptyList()
        if (options.size < 2) return emptyList()
        val current = options.indexOfFirst { it.file == store.jingle(game) }.coerceAtLeast(0)
        return listOf(
            MenuItem("Next jingle (${current + 1} of ${options.size})") {
                store.setJingle(game, options[(current + 1) % options.size].file)
                jingleChoices++
            },
        )
    }
}
