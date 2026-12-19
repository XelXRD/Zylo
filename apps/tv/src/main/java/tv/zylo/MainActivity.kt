package tv.zylo

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface Screen {
  data object Main : Screen
  data object Settings : Screen
  data object Search : Screen
  data class Title(val item: Item) : Screen
  data class More(val title: String, val path: String, val type: String?) : Screen
  data class Grid(val title: String, val items: List<Item>) : Screen
  data class Person(val id: Int, val name: String) : Screen
  data class Rabbit(val item: Item) : Screen
  data object Calendar : Screen
  data object Wrapped : Screen
  data object MovieNight : Screen
  data object Trivia : Screen
  data object RabbitStart : Screen
  data object DeepCuts : Screen
  data object Franchises : Screen
  data object DoubleFeature : Screen
  data object Moodboard : Screen
  data object Challenges : Screen
  data object TimeMachine : Screen
  data object BlindDate : Screen
  data class ThisOrThat(val type: String) : Screen
  data class HelpMe(val type: String) : Screen
  data class Sources(val item: Item, val season: Int?, val episode: Int?, val episodeName: String = "", val autoplay: Boolean = false) : Screen
  data class Play(
    val item: Item, val season: Int?, val episode: Int?, val url: String, val headers: Map<String, String>, val subtitle: String, val source: String,
    val subs: List<Sub> = emptyList(), val signature: String = "",
  ) : Screen
  data object Profiles : Screen
  data object LivePlay : Screen
  data class Quiz(val type: String) : Screen
}

enum class Section(val label: String) { Home("Home"), Movies("Movies"), Series("Series"), Anime("Anime"), Live("Live TV"), Discover("Discover"), MyList("My List") }

/** State that outlives a screen, so rows, scroll and focus are where you left them when you come back. */
class UiState(private val store: Store) {
  var section by mutableStateOf(Section.Home)
  var stayInNav by mutableStateOf(true) // just opened, or switched section from the top bar: leave focus there
  val home = RowsState({ homeRows(store) }, ::latestReleases)
  val discover = RowsState({ DISCOVER_ROWS })
  val browse = mapOf(Section.Movies to BrowseState("movie"), Section.Series to BrowseState("tv"), Section.Anime to BrowseState("tv", anime = true))
  val live = LiveState()
  val myLists = MyListsState(store)
  val search = FocusMemory()
  val titles = HashMap<String, FocusMemory>()
  val content = FocusRequester() // the current page, so Down from the top bar always lands back in it
  val navActive = FocusRequester() // the current section in the top bar
  var navFocused by mutableStateOf(false)
  var rate by mutableStateOf<Item?>(null) // a film just finished: ask for a thumbs up or down
  val profile get() = store.profile // read fresh: a new picture or name shows on return from Settings
}

class Nav(private val stack: SnapshotStateList<Screen>, private val store: Store, val ui: UiState) {
  val top get() = stack.lastOrNull()
  fun push(s: Screen) {
    ui.stayInNav = false
    stack.add(s)
  }

  fun replace(s: Screen) {
    stack[stack.lastIndex] = s
  }

  fun back() {
    if (stack.size > 1) stack.removeAt(stack.lastIndex)
  }

  /** Play from the right place: a film from where you stopped; a series from your next episode (Zylo + Trakt history). */
  fun play(item: Item) {
    if (item.type == "movie") return push(Screen.Sources(item, null, null, autoplay = true))
    Trakt.io.launch {
      val t = runCatching { target(store, Tmdb(store.tmdb), item) }.getOrNull()
      withContext(Dispatchers.Main) { push(Screen.Sources(item, t?.season ?: 1, t?.episode ?: 1, autoplay = true)) }
    }
  }
}

class MainActivity : ComponentActivity() {
  // While the opening plays, any button skips it (and nothing reaches the app underneath).
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
    if (Intro.showing) { if (event.action == android.view.KeyEvent.ACTION_UP) Intro.skip(); return true }
    return super.dispatchKeyEvent(event)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val store = Store(this)
    Ratings.max = store.profile.kids
    Tmdb.noAnime = !store.showAnime
    // Keep the last crash's details (shown in Settings > About), then crash as normal.
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
      runCatching { getSharedPreferences("zylo", MODE_PRIVATE).edit().putString("last_crash", "${java.util.Date()}  ·  ${BuildConfig.VERSION_NAME}\n" + e.stackTraceToString().take(4000)).commit() }
      previous?.uncaughtException(t, e)
    }
    Dom.app = applicationContext
    Epg.dir = filesDir
    ChannelCache.dir = filesDir
    Logos.dir = filesDir
    Logos.load(store)
    LiveCaptions.dir = filesDir
    LiveCaptions.load(store)
    TmdbDisk.dir = java.io.File(cacheDir, "tmdb").apply { mkdirs() }
    // ponytail: 0.37.1 saved part-failed My Lists rows as complete; they lived here. Drop this line after a few releases.
    java.io.File(filesDir, "trakt").takeIf { it.exists() }?.deleteRecursively()
    Trakt.io.launch { runCatching { TmdbDisk.prune() } }
    val ui = UiState(store)
    coil.Coil.setImageLoader(coil.ImageLoader.Builder(this).crossfade(220).build()) // artwork fades in rather than popping
    Trakt.io.launch {
      // History and paused-elsewhere titles, at most every 15 minutes. A failure shows on the Trakt card and in Sync activity.
      runCatching { Trakt.sync(store) }.onFailure {
        store.setStatus("trakt", "fail:Couldn't sync. " + plainError(it, "Trakt"))
        Outbox.log(store, "trakt", "Sync from Trakt", plainError(it, "Trakt"), false)
      }
      Outbox.flush(store) // anything that couldn't be sent last time
    }
    setContent {
      ZTheme(store.reduceMotion) {
        // Several people on this TV: ask who's watching when the app opens (not when it rebuilds after a switch).
        val stack = remember { mutableStateListOf<Screen>(Screen.Main).apply { if (savedInstanceState == null && (store.profiles.size > 1 || Pins.of(store, store.profileId).isNotEmpty())) add(Screen.Profiles) } }
        val nav = remember { Nav(stack, store, ui) }
        var setup by rememberSaveable { mutableStateOf(store.tmdb.isEmpty()) } // first launch: the guided setup
        val saved = rememberSaveableStateHolder()
        BackHandler(stack.size > 1) {
          saved.removeState("${stack.lastIndex}${stack.last()}")
          stack.removeAt(stack.lastIndex)
        }
        val s = stack.last()
        saved.SaveableStateProvider("${stack.lastIndex}$s") {
          when (s) {
            Screen.Main -> if (setup) SetupScreen(store) { setup = false } else if (store.tmdb.isEmpty()) Welcome(nav) else Main(store, nav, ui)
            Screen.Settings -> SettingsGate(store, nav) { SettingsScreen(store) }
            Screen.Search -> SearchPage(store, nav, ui.search)
            is Screen.More -> MorePage(store, s, nav)
            is Screen.Grid -> GridPage(store, s, nav)
            is Screen.Person -> PersonPage(store, s, nav)
            is Screen.Rabbit -> RabbitHolePage(store, s.item, nav)
            Screen.Calendar -> CalendarPage(store, nav)
            Screen.Wrapped -> WrappedPage(store, nav)
            Screen.MovieNight -> MovieNightPage(store, nav)
            Screen.Trivia -> TriviaPage(store, nav)
            Screen.RabbitStart -> RabbitStartPage(store, nav)
            Screen.DeepCuts -> DeepCutsPage(store, nav)
            Screen.Franchises -> FranchisesPage(store, nav)
            Screen.DoubleFeature -> DoubleFeaturePage(store, nav)
            Screen.Moodboard -> MoodboardPage(store, nav)
            Screen.Challenges -> ChallengesPage(store, nav)
            Screen.TimeMachine -> TimeMachinePage(store, nav)
            Screen.BlindDate -> BlindDatePage(store, nav)
            is Screen.ThisOrThat -> ThisOrThatPage(store, s.type, nav)
            is Screen.HelpMe -> HelpMePage(s.type, nav)
            is Screen.Title -> TitlePage(store, s.item, nav)
            is Screen.Sources -> SourcesPage(store, s, nav)
            is Screen.Play -> PlayerPage(store, s, nav)
            Screen.Profiles -> ProfilesPage(store, nav)
            Screen.LivePlay -> LivePlayer(store, ui.live, nav)
            is Screen.Quiz -> QuizPage(store, s.type, nav)
          }
        }
        // A newer version on the update server: offered once per version (Settings > About can check again).
        if (s !is Screen.Play && s != Screen.LivePlay) UpdatePrompt(store, Updates.asked)
        // After a film: thumbs up or down. On Home: an episode or film you asked to be reminded about is out.
        ui.rate?.let { item -> if (s !is Screen.Play) RatePrompt(store, item) { ui.rate = null } }
        if (s == Screen.Main && ui.rate == null) EpisodeAlert(store, nav)
        // Live TV reminders, over anything (switching from a film or another channel is the point).
        if (Xtream.from(store) != null && ui.profile.kids == null) ReminderAlert(store, ui, nav)
        AskHost() // Zylo's text dialog and notices, over everything
        // The opening, over the app while it loads: cold start only (not a profile switch or a return from the background).
        var intro by remember { mutableStateOf(savedInstanceState == null && !store.reduceMotion) }
        if (intro) IntroScreen(store.introSound) { intro = false }
      }
    }
  }
}

@Composable
fun Main(store: Store, nav: Nav, ui: UiState) {
  // Back on a main page: up to the top bar first; from the top bar, Home; on Home's top bar, Back leaves the app.
  BackHandler(!ui.navFocused || ui.section != Section.Home) {
    if (!ui.navFocused) runCatching { ui.navActive.requestFocus() }
    else { ui.stayInNav = true; ui.section = Section.Home }
  }
  val restore = !ui.stayInNav
  // Once Home is up, load the other browsing sections behind it, so switching to one is instant.
  val homeReady = ui.home.rows.isNotEmpty()
  LaunchedEffect(homeReady) {
    if (!homeReady) return@LaunchedEffect
    val key = store.tmdb
    val t = Tmdb(key)
    if (ui.discover.loadedFor != key) runCatching { ui.discover.load(t, key) }
    ui.browse.values.forEach { b -> if (b.items.isEmpty()) runCatching { b.more(t) } }
  }
  Box(Modifier.fillMaxSize()) {
    // focusRestorer: coming back down from the top bar returns to the card you left, even if it scrolled away.
    Box(Modifier.fillMaxSize().focusRequester(ui.content).focusRestorer().focusGroup()) { key(ui.section) {
      when (val s = ui.section) {
        Section.Home -> RowsPage(store, ui.home, nav, restore, hero = true)
        Section.Discover -> RowsPage(store, ui.discover, nav, restore, title = "Discover", rowsFirst = false, extras = { DiscoverFront(store, nav, ui.discover) })
        Section.MyList -> MyListsPage(store, ui.myLists, nav, restore)
        Section.Live -> LivePage(store, ui.live, nav, restore)
        else -> BrowsePage(store, ui.browse.getValue(s), nav, s.label, restore)
      }
    } }
    TopNav(ui, nav)
  }
}

// --- Top navigation: logo, sections, search, settings. No sidebar outside Settings. ---------------

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TopNav(ui: UiState, nav: Nav) {
  val active = ui.navActive
  // Opening the app: focus starts (and stays) on the current section in the top bar, not on the hero's Play.
  LaunchedEffect(Unit) { if (ui.stayInNav) { delay(120); runCatching { active.requestFocus() } } }
  // Anime turned off while on the Anime page (Settings opens over it): back to Home.
  LaunchedEffect(Tmdb.noAnime) { if (Tmdb.noAnime && ui.section == Section.Anime) ui.section = Section.Home }
  fun go(s: Section) {
    ui.stayInNav = true
    ui.section = s
  }
  // Down from the top bar: the filter row on Movies, Series and Anime (Pick for Me lives there), else back into the page.
  val down = Modifier.focusProperties { this.down = ui.browse[ui.section]?.chips ?: ui.myLists.chips.takeIf { ui.section == Section.MyList && ui.myLists.hasChips } ?: ui.content }
  Row(
    Modifier.fillMaxWidth()
      // A soft scroll-edge fade, not a bar: artwork stays visible behind the navigation.
      .background(Brush.verticalGradient(listOf(Z.Bg.copy(alpha = 0.8f), Z.Bg.copy(alpha = 0.35f), Color.Transparent)))
      .padding(start = Z.Pad - 10.dp, end = Z.Pad - 10.dp, top = 14.dp, bottom = 22.dp)
      .focusProperties { @Suppress("DEPRECATION") enter = { active } } // coming up from content lands on the current section
      .onFocusChanged { ui.navFocused = it.hasFocus }
      .focusGroup(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) { Logo(28.dp) } // not a button
    Spacer(Modifier.width(20.dp))
    // No live channels on a kids profile; no Anime with Show anime off.
    Section.entries.filter { (it != Section.Live || ui.profile.kids == null) && (it != Section.Anime || !Tmdb.noAnime) }.forEach { s ->
      val selected = ui.section == s
      NavSurface({ go(s) }, down.then(if (selected) Modifier.focusRequester(active) else Modifier), selected) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          Text(s.label, style = MaterialTheme.typography.labelLarge)
          Box(Modifier.padding(top = 3.dp).width(16.dp).height(2.dp).background(if (selected) Z.Red else Color.Transparent))
        }
      }
    }
    Spacer(Modifier.weight(1f))
    BusyChip()
    NavIcon(Icons.Filled.Search, "Search", down) { nav.push(Screen.Search) }
    NavIcon(Icons.Filled.Settings, "Settings", down) { nav.push(Screen.Settings) }
    NavSurface({ nav.push(Screen.Profiles) }, down.semantics { contentDescription = "Profile: ${ui.profile.name}. Switch profile" }) { Box(Modifier.padding(5.dp)) { Avatar(ui.profile, 28.dp) } }
  }
}

@Composable
private fun NavSurface(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, content: @Composable BoxScope.() -> Unit) = Surface(
  onClick, modifier.padding(horizontal = 2.dp),
  shape = ClickableSurfaceDefaults.shape(Z.Small),
  colors = ClickableSurfaceDefaults.colors(
    containerColor = Color.Transparent, contentColor = if (selected) Z.Text else Z.Text2, focusedContainerColor = Z.Text, focusedContentColor = Z.Bg,
  ),
  scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
  content = content,
)

@Composable
private fun NavIcon(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) = NavSurface(onClick, modifier, selected = true) { Box(Modifier.padding(9.dp)) { Glyph(icon, 20.dp, label = label) } }

@Composable
fun Welcome(nav: Nav) {
  val r = remember { FocusRequester() }
  LaunchedEffect(Unit) { delay(80); runCatching { r.requestFocus() } }
  Column(Modifier.fillMaxSize().padding(horizontal = Z.Pad * 2), verticalArrangement = Arrangement.Center) {
    Logo(44.dp)
    Text("One interface. Your entire media world.", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleLarge, color = Z.Text2)
    Text(
      "To get started, add your TMDB key. It's free: sign up at themoviedb.org, then go to Settings > API. " +
        "The 32-character API key is the easiest to type; the Google TV app on your phone works as a keyboard.",
      Modifier.padding(top = 24.dp).fillMaxWidth(0.6f), style = MaterialTheme.typography.bodyLarge, color = Z.Text2,
    )
    ZButton("Open Settings", { nav.push(Screen.Settings) }, Modifier.padding(top = 28.dp).focusRequester(r), primary = true)
  }
}

@Composable
fun Loading(error: String?) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    ZMark(Modifier.height(40.dp).alpha(0.5f))
    if (error != null) Text(error, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Z.Text2)
  }
}

@Composable
fun rememberForeground(): Boolean {
  val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  return state.isAtLeast(Lifecycle.State.RESUMED)
}

/**
 * YouTube trailer through the official IFrame Player API, in a WebView that never takes focus. Muted unless
 * Settings > Playback > Trailer sound is on. Fades in once it is really playing (onPlaying lets the card hide its
 * text); gone when it ends, after 15 s without starting, or when the app is in the background.
 * [owner]: the title it belongs to, so opening that title can take over this very player ([TrailerHandoff.claim]) and
 * the trailer runs on into the title page without stopping or loading again; [adopt] is that player.
 */
@Composable
fun Trailer(
  youtubeKey: String, modifier: Modifier, sound: Boolean,
  cover: Boolean = false, // crop to fill a box wider than 16:9 (the Home hero) instead of fitting it exactly
  onPlaying: (Boolean) -> Unit = {}, onEnded: () -> Unit = {}, onFailed: () -> Unit = {},
  owner: String? = null, adopt: WebView? = null,
  start: Int = TRAILER_START, // seconds in
) = key(youtubeKey) { TrailerView(youtubeKey, modifier, sound, cover, onPlaying, onEnded, onFailed, owner, adopt, start) } // another video: a new player (the WebView loads once)

/** What the page in the WebView reports; whoever shows the player now listens (it moves from page to page). */
private class TrailerBridge {
  var shown = false
  var onState: (Int) -> Unit = {}
  var onFailed: () -> Unit = {}
  private val main = android.os.Handler(android.os.Looper.getMainLooper())
  @JavascriptInterface fun state(s: Int) = main.post { shown = s == 1; onState(s) }
  // YouTube refused it (removed, private, or its owner doesn't allow it outside YouTube): give up now, not in 15 s.
  @JavascriptInterface fun failed() = main.post { onFailed() }
}

/**
 * The trailer player that's on screen for a title, so opening that title can take it over: the same WebView moves to
 * the title page and keeps playing. [claim] happens as the title page is composed, before the page it came from lets go.
 */
object TrailerHandoff {
  private var live: Triple<String, String, WebView>? = null // (owner, YouTube key, player)
  private var claimed: WebView? = null
  fun register(owner: String, youtubeKey: String, view: WebView) { live = Triple(owner, youtubeKey, view) }
  /** [owner]'s trailer and the player it's in right now, if any: the player is the caller's from now on. */
  fun claim(owner: String): Pair<String, WebView>? =
    live?.takeIf { it.first == owner && it.third.parent != null }?.let { (_, k, v) -> claimed = v; k to v }
  /** Let go of a player when its page goes: false when another page has just taken it over (don't destroy it). */
  fun release(view: WebView): Boolean {
    if (claimed === view) { claimed = null; return false }
    if (live?.third === view) live = null
    return true
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TrailerView(
  youtubeKey: String, modifier: Modifier, sound: Boolean, cover: Boolean,
  onPlaying: (Boolean) -> Unit, onEnded: () -> Unit, onFailed: () -> Unit, owner: String?, adopt: WebView?, start: Int,
) {
  val adopted = remember { adopt }
  val bridge = remember { adopted?.tag as? TrailerBridge ?: TrailerBridge() }
  var playing by remember { mutableStateOf(bridge.shown) }
  var ended by remember { mutableStateOf(false) }
  var gaveUp by remember { mutableStateOf(false) }
  val failed by rememberUpdatedState(onFailed)
  DisposableEffect(bridge) {
    bridge.onState = { s -> if (s == 1) playing = true else if (s == 0) { playing = false; ended = true } else if (s == 2) playing = false }
    bridge.onFailed = { if (!playing) { gaveUp = true; failed() } }
    onDispose { bridge.onState = {}; bridge.onFailed = {} }
  }
  LaunchedEffect(playing) { onPlaying(playing) }
  LaunchedEffect(ended) { if (ended) onEnded() }
  DisposableEffect(Unit) { onDispose { onPlaying(false) } }
  LaunchedEffect(Unit) {
    delay(15_000) // longer than YouTube needs to load, start past the opening cards and settle (see trailerHtml)
    if (!playing) { gaveUp = true; failed() }
  }
  // Taken over already playing: no fade, it was on screen a moment ago.
  val alpha by animateFloatAsState(if (playing) 1f else 0f, if (adopted != null) snap() else tween(ms(250)), label = "trailer")
  if (!rememberForeground() || gaveUp) return
  AndroidView(
    modifier = modifier.alpha(alpha),
    factory = { ctx ->
      adopted?.apply {
        (parent as? ViewGroup)?.removeView(this)
        evaluateJavascript("setCover($cover)", null) // the same video, framed for its new box
      } ?: WebView(ctx).apply {
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.javaScriptEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        webChromeClient = WebChromeClient()
        tag = bridge
        addJavascriptInterface(bridge, "Zylo")
        // An https base URL gives YouTube the referrer it requires for embeds. It must be an address we own (the
        // project's GitHub Pages one), not someone else's domain.
        loadDataWithBaseURL("https://xelxrd.github.io/", trailerHtml(youtubeKey, sound, cover, start), "text/html", "utf-8", null)
      }.also { v -> owner?.let { TrailerHandoff.register(it, youtubeKey, v) } }
    },
    onRelease = { if (TrailerHandoff.release(it)) it.destroy() },
  )
}

// YouTube's own interface never shows inside Zylo. The player is drawn ~24% larger than the box and centred, so the
// channel badge and watermark in the corners fall outside it; playback starts a few seconds in (past rating cards and
// studio idents); Zylo only reports "playing" once the controls YouTube lays over the first ~3 s of playback (title bar,
// play icon, "More videos", its logo) have gone, so the artwork stays over them until then (silent, so sound never plays
// over a still picture); and it stops a few seconds before the end, before the suggested-videos screen. Checked on
// MuMu, Nov 2026: at 1.6 s and 2.5 s the controls still showed; that hidden time can't come down.
private const val TRAILER_START = 4
private const val TRAILER_SETTLE = 3.5
private const val TRAILER_TAIL = 3

private fun trailerHtml(key: String, sound: Boolean, cover: Boolean, start: Int) = """
<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
#p,iframe{position:fixed;top:-12%;left:-12%;width:124%!important;height:124%!important;border:0;pointer-events:none}
body.cover #p,body.cover iframe{left:50%;top:50%;width:max(124vw,220.4vh)!important;height:max(69.75vw,124vh)!important;transform:translate(-50%,-50%)}</style>
</head><body class="${if (cover) "cover" else ""}"><div id="p"></div>
<script>
var player,shown=false,timer=null,began=-1;
function check(){
  if(!player||!player.getCurrentTime)return;
  var t=player.getCurrentTime(),d=player.getDuration();
  if(player.getPlayerState()==1&&t>=$start-0.5&&began<0)began=t;
  if(!shown&&player.getPlayerState()==1&&began>=0&&t>=began+$TRAILER_SETTLE){shown=true;Zylo.state(1)${if (sound) ";soundUp()" else ""}}
  if(shown&&d>0&&d-t<=$TRAILER_TAIL){shown=false;clearInterval(timer);player.pauseVideo();Zylo.state(0)}
}
function onYouTubeIframeAPIReady(){player=new YT.Player('p',{width:'100%',height:'100%',videoId:'$key',playerVars:{autoplay:1,mute:1,controls:0,rel:0,playsinline:1,iv_load_policy:3,disablekb:1,fs:0,cc_load_policy:0,start:$start,origin:'https://zylo.tv'},
events:{onError:function(e){Zylo.failed()},onReady:function(e){e.target.mute();nocc();e.target.playVideo();timer=setInterval(check,250)},
onStateChange:function(e){if(e.data==1)nocc();if(e.data==0){shown=false;Zylo.state(0)}else if(e.data==2&&shown){shown=false;Zylo.state(2)}}}})}
// Silent while the artwork still covers the video; the sound comes up with the picture, over half a second.
function soundUp(){var v=0;player.setVolume(0);player.unMute();var f=setInterval(function(){v+=10;player.setVolume(v);if(v>=100)clearInterval(f)},50)}
// Moved to another box (a card's trailer carried on into its title page): framed for it, still playing.
function setCover(c){document.body.className=c?'cover':''}
function nocc(){try{player.unloadModule('captions');player.unloadModule('cc')}catch(x){}}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>
"""
