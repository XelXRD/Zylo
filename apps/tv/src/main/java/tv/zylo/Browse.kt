// Home, Discover, Movies / Series / Anime grids, My List and Search.
package tv.zylo

import android.graphics.drawable.GradientDrawable
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// --- Rows pages (Home, Discover) ---------------------------------------------------------------

/**
 * [empty]: what to say when every row comes back empty (default: TMDB couldn't be reached). [lazy]: each row loads when
 * the page reaches it (My Lists, where a big Trakt account has dozens of rows), not all of them up front.
 */
class RowsState(private val specs: () -> List<RowSpec>, private val hero: ((Tmdb) -> List<Item>)? = null, private val empty: String? = null, val lazy: Boolean = false) {
  var heroItems by mutableStateOf<List<Item>>(emptyList())
  private var heroPool = emptyList<Item>() // all the hero could show; a fresh 8 each launch and every 4 hours

  /** A new set of hero titles from the pool. */
  fun reshuffle() { if (heroPool.isNotEmpty()) { heroItems = heroPool.shuffled().take(8); heroIndex = 0 } }
  var heroIndex by mutableIntStateOf(0)
  var heroFocused by mutableStateOf(false)
  var heroPlaying by mutableStateOf(false)
  var nextUps by mutableStateOf<List<NextUp>>(emptyList()) // next episodes of series you're watching (Home only)
  var rows by mutableStateOf<List<Pair<String, List<Item>>>>(emptyList())
  var error by mutableStateOf<String?>(null)
  var loadedFor = ""
  var specsByTitle = emptyMap<String, RowSpec>() // for Show More: the TMDB list behind each row
  val list = LazyListState()
  val rowLists = HashMap<String, LazyListState>()
  // Up/Down between poster rows goes to the card directly below/above on screen (Alex, 13 Nov).
  var order = emptyList<String>() // poster rows, top to bottom
  private val cards = HashMap<String, FocusRequester>()
  fun card(row: String, i: Int) = cards.getOrPut("$row#$i") { FocusRequester() }
  val focus = FocusMemory()
  var focused by mutableStateOf<String?>(null) // card that has focus now
  var opened by mutableStateOf<String?>(null) // card that focus has rested on briefly: shown wide
  var expanded by mutableStateOf<String?>(null) // card that has been focused long enough to preview
  var waiting by mutableStateOf<Set<String>>(emptySet()) // lazy rows not loaded yet this visit

  suspend fun load(t: Tmdb, key: String) = withContext(Dispatchers.IO) {
    loadedFor = key
    error = null
    val all = specs() // once: building them can mean a network call (Trakt lists)
    specsByTitle = all.associateBy { it.title }
    if (lazy) {
      // Every row at once, as it was last time (or a placeholder); each refreshes itself when the page reaches it.
      val old = rows.toMap()
      waiting = all.map { it.title }.toSet()
      rows = all.map { it.title to (old[it.title] ?: emptyList()) }
      if (all.isEmpty()) error = empty
      return@withContext
    }
    val got = all.map { spec ->
      async {
        spec.title to runCatching { spec.load?.invoke(t) ?: t.list(spec.path, spec.type) }.getOrElse {
          if (it is HttpError && it.code == 401) error = "TMDB didn't accept your key. Check it in Settings > Integrations."
          emptyList()
        }
      }
    }.awaitAll()
    val full = got.filter { it.second.isNotEmpty() } // only rows that have something in them
    // The hero is set before the rows: added afterwards, the list kept the rows in place and pushed the hero off the top.
    heroPool = hero?.let { h -> runCatching { h(t) }.getOrDefault(emptyList()).filter { it.backdrop != null } }.orEmpty()
      .ifEmpty { if (hero != null) full.firstOrNull()?.second?.filter { it.backdrop != null }.orEmpty() else emptyList() }
    heroItems = heroPool.shuffled().take(8)
    rows = full
    if (rows.isEmpty() && error == null) error = empty ?: "Couldn't reach TMDB. Check the internet connection."
  }

  /** A lazy row, now that the page has reached it. A row that comes back empty is taken off the page. */
  suspend fun loadRow(t: Tmdb, title: String) {
    if (title !in waiting) return
    val spec = specsByTitle[title] ?: return
    val got = withContext(Dispatchers.IO) {
      runCatching { spec.load?.invoke(t) ?: t.list(spec.path, spec.type) }.onFailure { android.util.Log.w("Zylo", "Row \"$title\" didn't load", it) }.getOrDefault(emptyList())
    }
    waiting = waiting - title
    rows = if (got.isEmpty()) rows.filter { it.first != title } else rows.map { if (it.first == title) title to got else it }
    if (rows.isEmpty() && waiting.isEmpty()) error = empty ?: "Couldn't reach TMDB. Check the internet connection."
  }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RowsPage(store: Store, s: RowsState, nav: Nav, restore: Boolean, hero: Boolean = false, title: String? = null, rowsFirst: Boolean = true, extras: (@Composable () -> Unit)? = null) {
  val key = store.tmdb
  LaunchedEffect(key) { if (s.loadedFor != key) s.load(Tmdb(key), key) }
  // The app stays open for days on a TV: new hero titles every 4 hours.
  if (hero) LaunchedEffect(Unit) { while (true) { delay(4 * 3_600_000L); s.reshuffle() } }
  // Preview timer: restarts on every focus move, so scrolling quickly through a row never starts a trailer.
  // Watched as a flow, not a LaunchedEffect key: a key is read here, so every focus move would redraw the whole page.
  LaunchedEffect(s) {
    snapshotFlow { s.focused }.collectLatest { k ->
      s.opened = null
      s.expanded = null
      if (k == null) return@collectLatest
      // Passing along a row costs nothing: a card only opens, and loads its artwork, once focus stops on it.
      delay(store.openDelay)
      s.opened = k
      delay(Z.PreviewAfterOpen)
      s.expanded = k
    }
  }
  RestoreFocus(s.focus, s.rows.isNotEmpty() && restore)
  // A lazy page keeps its title and extras (My Lists' chips) on screen while it starts, so they don't jump in later.
  val holdPage = s.lazy && extras != null
  if (s.rows.isEmpty() && !holdPage) return if (s.error != null) Loading(s.error) else RowsSkeleton(top = if (hero) 440.dp else 120.dp)

  // Continue Watching: what you stopped partway through, plus the next episode of each series you're watching.
  LaunchedEffect(hero) { if (hero) s.nextUps = withContext(Dispatchers.IO) { runCatching { nextUps(store, Tmdb(key)) }.getOrDefault(s.nextUps) } }
  val inProgress = remember { if (hero) store.continueWatching() else emptyList() }
  // Kept between redraws: a new list each time makes every row below redraw with it.
  val watching = remember(inProgress, s.nextUps) { (inProgress.map { ContinueEntry(it.key, it.item, it.season, it.episode, listOfNotNull(it.season?.let { n -> "S$n E${it.episode}" }, it.left).joinToString("  ·  "), it.fraction, it.at) } +
    s.nextUps.map { ContinueEntry("next/${it.item.key}", it.item, it.season, it.episode, "S${it.season} E${it.episode} · " + if (it.isNew) "New episode" else "Next episode", null, it.at, it.name, it.isNew) })
    .sortedByDescending { it.at } }
  val mine = remember { if (hero) store.myList else emptyList() }
  // A thumbs down keeps a title out of the rows.
  val disliked = remember(s.rows) { Thumbs.disliked(store) }
  val rows = remember(mine, s.rows, disliked) { (if (mine.isNotEmpty()) listOf("My List" to mine) else emptyList()) + s.rows.map { (n, l) -> n to l.filter { it.key !in disliked } } }
  s.order = rows.filter { it.second.isNotEmpty() }.map { it.first } // up/down skips rows still loading
  val featured = if (hero) s.heroItems.getOrNull(s.heroIndex.coerceIn(0, (s.heroItems.size - 1).coerceAtLeast(0))) else null
  // Focus in the hero keeps the page at the very top, so the hero is never cut off.
  LaunchedEffect(s.heroFocused, watching.size) { if (s.heroFocused) s.list.animateScrollToItem(0) }
  // Up in the top bar: the page goes back to the top too, so it shows the hero (or the page title), not the faded
  // band left above a row that was centred. Down returns to the card you left, which scrolls it back into place.
  LaunchedEffect(nav.ui.navFocused) { if (nav.ui.navFocused && s.list.firstVisibleItemIndex + s.list.firstVisibleItemScrollOffset > 0) s.list.animateScrollToItem(0) }
  val density = LocalDensity.current
  // The hero's artwork sits behind the whole page and fades away as the rows scroll up over it.
  val artAlpha by remember {
    derivedStateOf {
      if (s.list.firstVisibleItemIndex > 0) 0f
      else 1f - (s.list.firstVisibleItemScrollOffset / with(density) { 300.dp.toPx() }).coerceIn(0f, 1f)
    }
  }
  val artFull by remember { derivedStateOf { artAlpha == 1f } } // changes once, not on every scroll frame
  Box(Modifier.fillMaxSize()) {
    if (featured != null) HeroBackdrop(store, s, featured, active = s.heroFocused || (nav.ui.navFocused && artFull), Modifier.fillMaxSize().graphicsLayer { alpha = artAlpha }) // read while drawing, so scrolling never rebuilds the page
    // The focused row moves to the middle of the screen (Alex: a focal point, never cut off at the bottom). In the hero
    // the page stays at the top. Rows supply their own sideways behaviour (PivotRow).
    // The top item fades out over [over] of scrolling, so nothing of it is left to show through under the top bar.
    fun firstAlpha(over: androidx.compose.ui.unit.Dp) =
      if (s.list.firstVisibleItemIndex > 0) 0f else 1f - (s.list.firstVisibleItemScrollOffset / with(density) { over.toPx() }).coerceIn(0f, 1f)
    val centre = remember(s) {
      object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (s.heroFocused) 0f else offset - (containerSize - size) / 2f
      }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides centre) {
    LazyColumn(Modifier.fillMaxSize(), state = s.list, contentPadding = PaddingValues(top = if (hero) 0.dp else 84.dp, bottom = 56.dp)) {
      if (title != null) item("title") { Text(title, Modifier.padding(start = Z.Pad, bottom = 14.dp).graphicsLayer { alpha = firstAlpha(26.dp) }, style = MaterialTheme.typography.displaySmall) }
      if (extras != null) item("extras") { extras() }
      if (featured != null) item("hero") { Box(Modifier.graphicsLayer { alpha = firstAlpha(170.dp) }) { HeroInfo(store, s, featured, nav) } }
      if (watching.isNotEmpty()) item("continue") { ContinueRow(store, watching, s, nav) }
      if (hero) item("live") { LiveHome(store, s.focus, nav) }
      if (holdPage && rows.isEmpty()) item("wait") {
        if (s.error != null) Text(s.error!!, Modifier.padding(start = Z.Pad, top = 24.dp), style = MaterialTheme.typography.bodyLarge, color = Z.Text2)
        else RowsSkeleton(top = 24.dp)
      }
      items(rows, key = { it.first }) { (name, items) -> PosterRow(store, name, items, s, nav, default = rowsFirst && !hero && name == rows.first().first) }
    }
    }
    val scrolled by remember { derivedStateOf { s.list.firstVisibleItemIndex > 0 || s.list.firstVisibleItemScrollOffset > with(density) { 24.dp.toPx() } } }
    NavShade(scrolled)
  }
}

/** Placeholder rows in the shape of what's loading. */

@Composable
fun RowsSkeleton(top: androidx.compose.ui.unit.Dp) = Column(Modifier.fillMaxSize().padding(start = Z.Pad, top = top), verticalArrangement = Arrangement.spacedBy(16.dp)) {
  repeat(2) {
    Skeleton(Modifier.width(160.dp).height(16.dp))
    Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(8) { Skeleton(Modifier.width(RowCard * 2 / 3).height(RowCard)) } }
  }
}

private fun RowsState.moveHero(step: Int) {
  if (heroItems.isNotEmpty()) heroIndex = (heroIndex.coerceIn(0, heroItems.lastIndex) + step + heroItems.size) % heroItems.size
}

/**
 * The featured title's artwork, full-bleed behind the page (and the top bar). With focus in the hero, its trailer loads
 * at once (it shows as soon as it's playing) and the next title follows when it ends. With focus in the top bar, or no
 * trailer, it moves on after a while.
 */
@Composable
private fun HeroBackdrop(store: Store, s: RowsState, item: Item, active: Boolean, modifier: Modifier) {
  val look = rememberLook(store, item)
  val trailer = Tmdb.trailer(look?.details)
  var trailerOn by remember(item) { mutableStateOf(false) }
  LaunchedEffect(item, active, trailer, s.heroFocused) {
    trailerOn = false
    s.heroPlaying = false
    if (!active) return@LaunchedEffect
    // From the top bar the artwork still moves on, but trailers wait until you're in the hero itself.
    // A short rest first: creating the player stalls the screen briefly, so it waits until you've stopped in the hero.
    if (trailer != null && store.previews && s.heroFocused) { delay(Z.HeroTrailerDelay); trailerOn = true }
    else { delay(8_000); s.moveHero(1) }
  }
  Box(modifier) {
    Crossfade(look?.background ?: img(item.backdrop, "w1280"), animationSpec = tween(ms(500), easing = Z.EaseInOut), label = "heroArt") { url ->
      AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
    if (trailerOn) key(trailer) {
      Trailer(trailer!!, Modifier.fillMaxSize(), store.trailerSound, cover = true, onPlaying = { s.heroPlaying = it }, onEnded = { s.moveHero(1) }, onFailed = { s.moveHero(1) }, owner = item.key)
    }
    // Readability without a panel: a vignette from the left where the text sits, and a long fade into the rows below.
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Z.Bg.copy(alpha = 0.92f), 0.42f to Z.Bg.copy(alpha = 0.55f), 0.75f to Color.Transparent)))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 0.82f to Z.Bg.copy(alpha = 0.92f), 1f to Z.Bg)))
  }
}

/**
 * The hero's text and buttons. Left on Play / Right on My List moves between titles. On a change, the title block
 * makes one short rise-and-fade; the buttons stay exactly where they are, so focus never jumps.
 */
@Composable
private fun HeroInfo(store: Store, s: RowsState, item: Item, nav: Nav) {
  fun Modifier.edge(key: Key, step: Int) = onPreviewKeyEvent { e ->
    if (e.type == KeyEventType.KeyDown && e.key == key) { s.moveHero(step); true } else false
  }
  val fade by animateFloatAsState(if (s.heroPlaying) 0f else 1f, tween(ms(400), easing = Z.EaseOut), label = "synopsis")
  val enter = ms(300)
  Column(Modifier.fillMaxWidth().height(440.dp).padding(start = Z.Pad, bottom = 22.dp), verticalArrangement = Arrangement.Bottom) {
    Box(Modifier.fillMaxWidth(0.48f).height(206.dp), contentAlignment = Alignment.BottomStart) {
      AnimatedContent(item, transitionSpec = {
        (fadeIn(tween(enter, delayMillis = enter / 6, easing = Z.EaseOut)) + slideInVertically(tween(enter, easing = Z.EaseOut)) { it / 14 }) togetherWith
          fadeOut(tween(enter / 3)) using SizeTransform(clip = false)
      }, contentAlignment = Alignment.BottomStart, label = "heroText") { shown ->
        val look = rememberLook(store, shown)
        Column {
          TitleLogo(look, shown.title, MaterialTheme.typography.displayLarge, 360.dp, 100.dp)
          Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            MetaLine(Tmdb.meta(shown, look?.details), color = Z.Text.copy(alpha = 0.8f))
            Spacer(Modifier.width(14.dp))
            Rating(shown.rating)
          }
          // The synopsis steps aside once the trailer is playing.
          Text(shown.overview, Modifier.padding(top = 10.dp).alpha(fade), style = MaterialTheme.typography.bodyMedium, color = Z.Text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
      }
    }
    Row(Modifier.padding(top = 18.dp).onFocusChanged { s.heroFocused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      ZButton("Play", { nav.play(item) }, Modifier.focusMemory(s.focus, "hero/play", default = true).edge(Key.DirectionLeft, -1), primary = true, icon = Icons.Filled.PlayArrow)
      ZButton("More Info", { nav.push(Screen.Title(item)) }, Modifier.focusMemory(s.focus, "hero/info"), icon = Icons.Filled.Info)
      MyListButton(store, item, Modifier.focusMemory(s.focus, "hero/list").edge(Key.DirectionRight, 1))
    }
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
      val index = s.heroIndex.coerceIn(0, (s.heroItems.size - 1).coerceAtLeast(0))
      s.heroItems.indices.forEach { i ->
        val w by animateDpAsState(if (i == index) 20.dp else 6.dp, tween(ms(240), easing = Z.EaseOut), label = "dot")
        Box(Modifier.width(w).height(4.dp).background(if (i == index) Z.Text else Z.Text.copy(alpha = 0.3f), Z.Small))
      }
    }
  }
}

/**
 * The My List button. Without Trakt it adds to or removes from Zylo's own list. With Trakt it asks which Trakt list:
 * your watchlist or one of your own (ticked where it already is); Zylo's list isn't offered.
 */
@Composable
fun MyListButton(store: Store, item: Item, modifier: Modifier) {
  var inList by remember(item) { mutableStateOf(store.inMyList(item)) }
  var choosing by remember { mutableStateOf(false) }
  ZButton("My List", { if (Trakt.connected(store)) choosing = true else inList = store.toggleMyList(item) }, modifier, icon = if (inList) Icons.Filled.Check else Icons.Filled.Add)
  if (choosing) SaveTo(store, item) { saved -> choosing = false; if (saved != null) inList = saved }
}

/** Add to (or take out of) your Trakt library. Only shown with Trakt connected. */
@Composable
fun LibraryButton(store: Store, item: Item, modifier: Modifier) {
  var inLibrary by remember(item) { mutableStateOf(Trakt.inLibrary(store, item)) }
  ZButton(if (inLibrary) "In Library" else "Add to Library", { inLibrary = !inLibrary; Trakt.setInLibrary(store, item, inLibrary) }, modifier,
    icon = if (inLibrary) Icons.Filled.Check else Icons.Filled.Add)
}

/**
 * Hold OK on a title in a row: the whole row as a grid, and, for My Lists' rows, a place on Home. Pinned rows show on
 * Home from its next visit.
 */
@Composable
private fun RowMenu(store: Store, name: String, all: List<Item>, more: RowSpec?, pin: HomePin?, s: RowsState, nav: Nav, close: () -> Unit) = androidx.compose.ui.window.Dialog(onDismissRequest = close) {
  var pinned by remember { mutableStateOf(pin != null && HomePins.has(store, pin.id)) }
  val first = remember { FocusRequester() }
  LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
  Column(Modifier.width(440.dp).background(Z.Surface, Z.Large).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(name, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    ZButton("See All", { close(); nav.push(if (more != null) Screen.More(more.title, more.path, more.type) else Screen.Grid(name, all)) }, Modifier.fillMaxWidth().focusRequester(first))
    if (pin != null) ZButton(if (pinned) "Remove from Home" else "Pin to Home", {
      pinned = !pinned
      HomePins.set(store, pin, pinned)
      nav.ui.home.loadedFor = "" // Home rebuilds its rows next time it's opened
      if (!pinned && s === nav.ui.home) s.rows = s.rows.filter { it.first != name } // taken off Home while on it: gone now
      toast(Dom.app, if (pinned) "${pin.title} is on Home now" else "${pin.title} is off Home")
      close()
    }, Modifier.fillMaxWidth(), icon = if (pinned) Icons.Filled.Close else Icons.Filled.Add)
  }
}

@Composable
private fun SaveTo(store: Store, item: Item, close: (saved: Boolean?) -> Unit) = androidx.compose.ui.window.Dialog(onDismissRequest = { close(null) }) {
  var watchlist by remember { mutableStateOf<Boolean?>(null) }
  var lists by remember { mutableStateOf<List<Pair<TraktList, Boolean>>?>(null) }
  val ref = Ref(item.type, item.id)
  LaunchedEffect(Unit) {
    withContext(Dispatchers.IO) {
      watchlist = runCatching { ref in Trakt.watchlist(store) }.getOrDefault(false)
      lists = runCatching { Trakt.ownLists(store).map { l -> l to runCatching { ref in Trakt.listItems(store, l) }.getOrDefault(false) } }.getOrDefault(emptyList())
    }
  }
  val first = remember { FocusRequester() }
  LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
  @Composable
  fun Entry(label: String, on: Boolean?, modifier: Modifier = Modifier, toggle: () -> Unit) =
    ZSurface({ if (on != null) toggle() }, modifier.fillMaxWidth(), container = Z.Card) {
      Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        when (on) {
          null -> Text("…", style = MaterialTheme.typography.labelLarge)
          true -> StatusChip("Saved", Z.Success)
          false -> Text("Add", style = MaterialTheme.typography.labelLarge)
        }
      }
    }
  Column(Modifier.width(520.dp).heightIn(max = 600.dp).background(Z.Surface, Z.Large).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Save ${item.title} to", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(6.dp))
    // Many lists scroll here, so Done always stays on screen.
    Column(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Entry("Trakt Watchlist", watchlist, Modifier.focusRequester(first)) { val add = watchlist != true; Trakt.setWatchlisted(store, item, add); watchlist = add }
      lists?.forEachIndexed { i, (l, on) ->
        Entry(l.name, on) { Trakt.setListed(store, item, l, !on); lists = lists?.toMutableList()?.also { it[i] = l to !on } }
      } ?: Text("Loading your Trakt lists…", style = MaterialTheme.typography.bodyMedium, color = Z.Text2)
    }
    Spacer(Modifier.height(6.dp))
    // Saved anywhere: the button shows a tick (left as it was if Trakt hasn't answered yet).
    ZButton("Done", { close(watchlist?.let { w -> w || lists.orEmpty().any { it.second } }) }, primary = true)
  }
}

@Composable
fun Rating(rating: Double, modifier: Modifier = Modifier) {
  if (rating <= 0) return
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Glyph(Icons.Filled.Star, 14.dp, Z.Red)
    Spacer(Modifier.width(5.dp))
    Text("%.1f".format(rating), style = MaterialTheme.typography.labelLarge, color = Z.Text)
    Spacer(Modifier.width(5.dp))
    Text("TMDB", style = MaterialTheme.typography.labelSmall, color = Z.Muted)
  }
}

/** Films released for home viewing (digital or physical) in the last three months, most popular first. */
fun latestReleases(t: Tmdb): List<Item> {
  val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.UK)
  val now = Date()
  val from = Date(now.time - 90L * 86_400_000)
  val path = "/discover/movie?region=GB&with_release_type=4%7C5&release_date.gte=${fmt.format(from)}&release_date.lte=${fmt.format(now)}&sort_by=popularity.desc&vote_count.gte=20"
  return (t.list(path, "movie") + runCatching { t.list("$path&page=2", "movie") }.getOrDefault(emptyList())).distinctBy { it.key } // ~40 to choose from
}

/**
 * A shelf of posters, every row the same height (a row that grew on focus moved the page while it was scrolling to centre
 * it). Once focus rests on a poster it opens into a wide still with its title logo, and what it is (meta and a two-line
 * synopsis) sits under the row, off the artwork.
 */
@Composable
fun PosterRow(store: Store, name: String, items: List<Item>, s: RowsState, nav: Nav, default: Boolean) = Column {
  // A lazy row loads (or refreshes what it showed last time) once the page comes near it.
  if (s.lazy) LaunchedEffect(name) { s.loadRow(Tmdb(store.tmdb), name) }
  if (items.isEmpty()) {
    Text(name, Modifier.padding(start = Z.Pad, top = 10.dp), style = MaterialTheme.typography.titleLarge, color = Z.Text2)
    Row(Modifier.padding(start = Z.Pad, top = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      repeat(8) { Skeleton(Modifier.width(RowCard * 2 / 3).height(RowCard)) }
    }
    return@Column
  }
  var menu by remember { mutableStateOf(false) }
  val more = s.specsByTitle[name]?.takeIf { it.load == null && it.path.isNotEmpty() }
  val ranked = s.specsByTitle[name]?.ranked == true
  // Rows that load a whole list (My Lists, your Trakt lists) show the first [RowCap]; Show More opens all of it as a grid.
  val all = items
  val items = if (more == null && all.size > RowCap) all.take(RowCap) else all
  val grid = more == null && all.size > RowCap
  // Only this row's own answer is watched, so a focus move redraws the row it left and the row it entered, not every row.
  val active by remember(name) { derivedStateOf { s.focused?.startsWith("$name/") == true } }
  val height = RowCard
  Text(name, Modifier.padding(start = Z.Pad, top = 10.dp), style = MaterialTheme.typography.titleLarge)
  // A Top 10 pivots on the focused title's rank, not its card, so the number stays on screen beside it.
  val measurer = androidx.compose.ui.text.rememberTextMeasurer()
  val rankStyle = rankStyle(RowCard)
  val overlap = with(LocalDensity.current) { RankOverlap.toPx() }
  // Each rank's width, measured once rather than on every scroll.
  val rankWidths = remember(ranked, items.size, rankStyle) { if (!ranked) emptyList() else (1..items.size).map { measurer.measure("$it", rankStyle, softWrap = false).size.width } }
  PivotRow(lead = {
    val i = items.indexOfFirst { s.focused == "$name/${it.key}" }
    rankWidths.getOrNull(i)?.let { it - overlap } ?: 0f
  }) {
  LazyRow(
    state = s.rowLists.getOrPut(name) { LazyListState() },
    contentPadding = PaddingValues(start = Z.Pad, end = 600.dp, top = 14.dp, bottom = 14.dp), // end room so the last card can reach the pivot
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
      val k = "$name/${item.key}"
      val lit by remember(k) { derivedStateOf { s.focused == k } } // only the card that gains or loses focus redraws
      val wide by remember(k) { derivedStateOf { s.opened == k } }
      val trailer by remember(k) { derivedStateOf { s.expanded == k } }
      // A Top 10: each card stands just over its rank (drawn after it, so the card overlaps the numeral's edge).
      Row(horizontalArrangement = Arrangement.spacedBy(if (ranked) -RankOverlap else 0.dp)) {
        if (ranked) Rank(i + 1, height, lit = lit)
        PreviewCard(
          store, item, wide = wide, height = height, trailer = trailer,
          // Hold OK: this row's menu (see all of it, pin it to Home).
          Modifier.sameColumn(s, name, i).focusMemory(s.focus, k, default && i == 0).okKeys({ nav.push(Screen.Title(item)) }, { menu = true }),
          onFocus = { f -> if (f) s.focused = k else if (s.focused == k) s.focused = null },
        ) { nav.push(Screen.Title(item)) }
      }
    }
    // End of a row: the whole list (page after page, for TMDB lists).
    if (more != null || grid) {
      item("more") {
        val k = "$name/more"
        ZSurface({ nav.push(if (more != null) Screen.More(more.title, more.path, more.type) else Screen.Grid(name, all)) }, Modifier.sameColumn(s, name, items.size).focusMemory(s.focus, k)
          .onFocusChanged { f -> if (f.isFocused) s.focused = k else if (s.focused == k) s.focused = null }
          .width(height * 2 / 3).height(height), container = Z.Card) {
          Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Glyph(Icons.Filled.Add, 28.dp)
            Text("Show more", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    }
  }
  }
  if (menu) RowMenu(store, name, all, more, s.specsByTitle[name]?.pin, s, nav) { menu = false }
  // What the focused title is, under the row (the card itself stays clean artwork). The space opens with focus; the words
  // follow once the card opens, so passing through loads nothing.
  if (active) {
    val item = items.find { s.opened == "$name/${it.key}" }
    Crossfade(item, Modifier.padding(start = Z.Pad, bottom = 14.dp).widthIn(max = 640.dp).height(70.dp), animationSpec = tween(ms(180), easing = Z.EaseOut), label = "rowInfo") { shown ->
      if (shown != null) Column {
        val look = rememberLook(store, shown)
        Row(verticalAlignment = Alignment.CenterVertically) {
          MetaLine(Tmdb.meta(shown, look?.details), color = Z.Text.copy(alpha = 0.8f))
          Spacer(Modifier.width(14.dp))
          Rating(shown.rating)
        }
        Text(shown.overview, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Z.Text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

/**
 * A Top 10 rank: an outlined numeral as tall as the card's height allows, standing on the card's bottom edge. Quiet until
 * its title has focus, then full white, so the number reads as part of the focused card.
 */
@Composable
private fun Rank(n: Int, height: androidx.compose.ui.unit.Dp, lit: Boolean) {
  val alpha by animateFloatAsState(if (lit) 1f else 0.4f, tween(ms(240), easing = Z.EaseOut), label = "rank")
  Text(
    "$n",
    Modifier.graphicsLayer { this.alpha = alpha }.layout { m, c ->
      // Sit the digits' baseline on the card's bottom edge (a text box centres on ascent and descent, which looks high).
      val p = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
      val h = height.roundToPx()
      layout(p.width, h) { p.place(0, h - p[FirstBaseline]) }
    },
    color = Z.Text, maxLines = 1, softWrap = false,
    style = rankStyle(height),
  )
}

/** How far a card overlaps its rank. */
private val RankOverlap = 14.dp

@Composable
private fun rankStyle(height: androidx.compose.ui.unit.Dp): androidx.compose.ui.text.TextStyle {
  val density = LocalDensity.current
  val size = with(density) { height.toSp() }
  return MaterialTheme.typography.displayLarge.copy(fontSize = size, lineHeight = size, letterSpacing = (-0.04).em, drawStyle = Stroke(with(density) { 2.dp.toPx() }))
}

/** Most titles a row shows before Show More (for rows that load a whole list at once). */
private const val RowCap = 20

/** Card height in every row (posters 2:3, the opened one 16:9). */
private val RowCard = 200.dp

/** Up/Down to the card directly below/above on screen (rows scroll independently, so not the same index). */
private fun Modifier.sameColumn(s: RowsState, row: String, i: Int) =
  focusRequester(s.card(row, i)).onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val step = when (e.key) { Key.DirectionDown -> 1; Key.DirectionUp -> -1; else -> return@onPreviewKeyEvent false }
    val target = s.order.getOrNull(s.order.indexOf(row) + step) ?: return@onPreviewKeyEvent false // hero, Continue Watching: as before
    val here = s.rowLists[row]?.layoutInfo?.visibleItemsInfo?.find { it.index == i } ?: return@onPreviewKeyEvent false
    // By left edges: the focused card may be wide, and what's directly above or below it lines up with its left edge.
    val below = s.rowLists[target]?.layoutInfo?.visibleItemsInfo?.minByOrNull { kotlin.math.abs(it.offset - here.offset) }
      ?: return@onPreviewKeyEvent false // not laid out yet: the normal move
    runCatching { s.card(target, below.index).requestFocus() }.isSuccess // off screen (detached): the normal move
  }

/** Show More: a Home / Discover row as a grid, loading further pages as you scroll down. */
@Composable
fun MorePage(store: Store, m: Screen.More, nav: Nav) {
  val focus = remember { FocusMemory() }
  var items by remember { mutableStateOf<List<Item>?>(null) }
  var page by remember { mutableIntStateOf(1) }
  var done by remember { mutableStateOf(false) }
  var busy by remember { mutableStateOf(true) }
  val tmdb = remember { Tmdb(store.tmdb) }
  fun path(p: Int) = m.path + (if ('?' in m.path) "&" else "?") + "page=$p"
  LaunchedEffect(page) {
    val got = withContext(Dispatchers.IO) { runCatching { tmdb.list(path(page), m.type) }.getOrDefault(emptyList()) }
    if (got.isEmpty()) done = true
    items = (items.orEmpty() + got).distinctBy { it.key }
    busy = false
  }
  RestoreFocus(focus, items?.isNotEmpty() == true)
  Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
    Text(m.title, Modifier.padding(start = Z.Pad, bottom = 16.dp), style = MaterialTheme.typography.displaySmall)
    when (val list = items) {
      null -> Loading(null)
      else -> PosterGrid(store, list, focus, nav, nearEnd = { if (!done && !busy && page < 20) { busy = true; page++ } })
    }
  }
}

/** Show More on a saved list: all of it, tiled like Movies and Series. */
@Composable
fun GridPage(store: Store, g: Screen.Grid, nav: Nav) {
  val focus = remember { FocusMemory() }
  RestoreFocus(focus, g.items.isNotEmpty())
  Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
    Text(g.title, Modifier.padding(start = Z.Pad, bottom = 16.dp), style = MaterialTheme.typography.displaySmall)
    PosterGrid(store, g.items, focus, nav)
  }
}

/**
 * Netflix-style rows: the focused card always sits at the left edge, so moving along a row scrolls it by one card
 * instead of the card sliding about (that, plus collapsing instantly, is what stops the bounce between previews).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PivotRow(lead: () -> Float = { 0f }, content: @Composable () -> Unit) {
  val pad = with(LocalDensity.current) { Z.Pad.toPx() }
  val before by rememberUpdatedState(lead) // room kept left of the focused card (a Top 10's rank)
  val spec = remember(pad) { object : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - pad - before() } }
  CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * A poster in a row. [wide]: focus has rested on it, so it opens into a 16:9 still with its title logo; the muted
 * [trailer] starts there once focus has rested a little longer. OK opens the title.
 */
@Composable
fun PreviewCard(store: Store, item: Item, wide: Boolean, height: androidx.compose.ui.unit.Dp, trailer: Boolean, modifier: Modifier, onFocus: (Boolean) -> Unit, onClick: () -> Unit) {
  // Grows smoothly, shrinks at once: an animated shrink drags the next card sideways while the row scrolls.
  val target = if (wide) height * 16 / 9 else height * 2 / 3
  val width by animateDpAsState(target, if (wide) tween(ms(240), easing = Z.EaseOut) else snap(), label = "card")
  val look = rememberLook(store, item, enabled = wide)
  var playing by remember { mutableStateOf(false) }
  val overlay by animateFloatAsState(if (playing) 0f else 1f, tween(ms(220), easing = Z.EaseOut), label = "overlay")
  // No focus zoom: opening wide is the focus, and 8% of a 16:9 card overran the gap to the next title.
  ZCard(onClick, modifier.width(width).height(height).onFocusChanged { onFocus(it.isFocused) }.semantics { contentDescription = posterLabel(store, item) }, zoom = false) {
    // One copy of the card, not a crossfade between two: the poster stays underneath while the still fades in over it.
    Box(Modifier.fillMaxSize()) {
      Artwork(img(item.poster, "w342"), item.title)
      if (wide) {
        // TMDB's w780 still: sharp at this size and quick to load (fanart's originals are full HD; they stay on the hero).
        AsyncImage(img(item.backdrop ?: item.poster, "w780"), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        val clip = Tmdb.trailer(look?.details)
        if (clip != null && trailer && store.previews) Trailer(clip, Modifier.fillMaxSize(), store.trailerSound, onPlaying = { playing = it }, owner = item.key)
        // Only the title on the artwork, on a short fade; it steps aside once the trailer is playing.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = overlay }.background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
        Box(Modifier.align(Alignment.BottomStart).padding(16.dp).graphicsLayer { alpha = overlay }) {
          TitleLogo(look, item.title, MaterialTheme.typography.headlineSmall.copy(color = Z.Text), 220.dp, 64.dp)
        }
      }
      Marks(store, item)
    }
  }
}

class ContinueEntry(
  val key: String, val item: Item, val season: Int?, val episode: Int?, val meta: String, val fraction: Float?, val at: Long,
  val name: String = "", val isNew: Boolean = false,
)

@Composable
fun ContinueRow(store: Store, list: List<ContinueEntry>, s: RowsState, nav: Nav) = Column {
  Text("Continue Watching", Modifier.padding(start = Z.Pad, top = 10.dp), style = MaterialTheme.typography.titleLarge)
  PivotRow {
  LazyRow(
    state = s.rowLists.getOrPut("continue") { LazyListState() },
    contentPadding = PaddingValues(start = Z.Pad, end = 400.dp, top = 14.dp, bottom = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    items(list, key = { it.key }) { w ->
      val look = rememberLook(store, w.item)
      Column(Modifier.width(232.dp)) {
        ZCard({ nav.push(Screen.Sources(w.item, w.season, w.episode, w.name, autoplay = true)) }, Modifier.focusMemory(s.focus, "continue/${w.key}").fillMaxWidth().aspectRatio(16f / 9f)) {
          Box(Modifier.fillMaxSize()) {
            Artwork(look?.thumb ?: img(w.item.backdrop ?: w.item.poster, "w780"), w.item.title)
            if (w.fraction != null) ProgressBar(w.fraction, Modifier.align(Alignment.BottomCenter))
            if (w.isNew) Text("New episode", Modifier.align(Alignment.TopStart).padding(8.dp).background(Z.Red, Z.Small).padding(horizontal = 7.dp, vertical = 3.dp),
              style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
        Text(w.item.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        MetaLine(listOf(w.meta))
      }
    }
  }
  }
}

// --- Movies / Series / Anime ----------------------------------------------------------------------

class BrowseState(val type: String, val anime: Boolean = false) {
  var sort by mutableIntStateOf(0)
  var genre by mutableStateOf<Int?>(null)
  var items by mutableStateOf<List<Item>>(emptyList())
  var genres by mutableStateOf<List<Pair<Int, String>>>(emptyList())
  var error by mutableStateOf<String?>(null)
  private var page = 0
  private var done = false
  private var loading = false
  val grid = LazyGridState()
  val focus = FocusMemory()
  val chips = FocusRequester() // the filter row: where Down from the top bar lands

  fun reset() {
    items = emptyList()
    page = 0
    done = false
    error = null
  }

  suspend fun more(t: Tmdb) {
    if (loading || done) return
    loading = true
    try {
      val next = withContext(Dispatchers.IO) { t.list(url(page + 1), type) }
      page++
      if (next.isEmpty() || page >= 50) done = true
      items = (items + next).distinctBy { it.key }
    } catch (e: Exception) {
      if (e is kotlinx.coroutines.CancellationException) throw e
      error = e.message
      done = true
    } finally {
      loading = false
    }
  }

  private fun url(p: Int): String {
    val date = if (type == "movie") "primary_release_date" else "first_air_date"
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(Date())
    val order = when (sort) {
      1 -> "sort_by=vote_average.desc&vote_count.gte=${if (anime) 150 else 300}"
      2 -> "sort_by=$date.desc&$date.lte=$today&vote_count.gte=20"
      else -> "sort_by=popularity.desc"
    }
    val genres = listOfNotNull(if (anime) 16 else null, genre).joinToString(",")
    return "/discover/$type?$order&page=$p" + (if (genres.isNotEmpty()) "&with_genres=$genres" else "") + if (anime) "&with_origin_country=JP" else ""
  }
}

@Composable
fun BrowsePage(store: Store, b: BrowseState, nav: Nav, title: String, restore: Boolean) {
  val t = remember { Tmdb(store.tmdb) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(b.sort, b.genre) { if (b.items.isEmpty()) b.more(t) }
  LaunchedEffect(Unit) {
    if (b.genres.isEmpty()) b.genres = withContext(Dispatchers.IO) { runCatching { t.genres(b.type) }.getOrDefault(emptyList()) }.filter { !b.anime || it.first != 16 }
  }
  RestoreFocus(b.focus, b.items.isNotEmpty() && restore)
  fun pick(sort: Int, genre: Int?) {
    b.sort = sort
    b.genre = genre
    b.reset()
    b.focus.key = null
    scope.launch { b.grid.scrollToItem(0) }
  }
  Column(Modifier.fillMaxSize().padding(top = 76.dp)) {
    Text(title, Modifier.padding(horizontal = Z.Pad), style = MaterialTheme.typography.displaySmall)
    LazyRow(Modifier.focusRequester(b.chips).focusRestorer(), contentPadding = PaddingValues(horizontal = Z.Pad, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      // Can't decide? A few questions, then a pick (Quiz.kt).
      item { Chip("Help Me Choose", false) { nav.push(Screen.HelpMe(if (b.anime) "anime" else b.type)) } }
      item { Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(Z.Border)) }
      itemsIndexed(listOf("Popular", "Top Rated", "New Releases")) { i, label -> Chip(label, b.sort == i) { pick(i, b.genre) } }
      item { Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(Z.Border)) }
      item { Chip("All Genres", b.genre == null) { pick(b.sort, null) } }
      items(b.genres) { (id, name) -> Chip(name, b.genre == id) { pick(b.sort, id) } }
    }
    if (b.items.isEmpty()) {
      if (b.error != null) Text(b.error!!, Modifier.padding(Z.Pad), color = Z.Text2)
      else Row(Modifier.padding(start = Z.Pad, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) { repeat(6) { Skeleton(Modifier.width(128.dp).aspectRatio(2f / 3f)) } }
    }
    PosterGrid(store, b.items, b.focus, nav, b.grid) { scope.launch { b.more(t) } }
  }
}

@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Surface(
  onClick, modifier,
  shape = ClickableSurfaceDefaults.shape(Z.Small),
  // Selected is a quiet red tint, not an outline (an outline reads as focus) and not a fill (red marks the one key action).
  colors = ClickableSurfaceDefaults.colors(
    containerColor = if (selected) Z.Red.copy(alpha = 0.18f) else Z.Card, contentColor = if (selected) Z.Text else Z.Text2,
    focusedContainerColor = Z.Text, focusedContentColor = Z.Bg,
  ),
  scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = Z.Press),
) { Text(label, Modifier.padding(horizontal = 14.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge) }

@Composable
fun PosterGrid(store: Store, items: List<Item>, focus: FocusMemory, nav: Nav, state: LazyGridState = rememberLazyGridState(), nearEnd: (() -> Unit)? = null) =
  LazyVerticalGrid(
    GridCells.Fixed(6), state = state,
    contentPadding = PaddingValues(start = Z.Pad, end = Z.Pad, top = 8.dp, bottom = 48.dp),
    horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
      if (nearEnd != null && i >= items.size - 12) LaunchedEffect(items.size) { nearEnd() }
      PosterCard(store, item, Modifier.focusMemory(focus, item.key, i == 0)) { nav.push(Screen.Title(item)) }
    }
  }

// --- Search -----------------------------------------------------------------------------------------

@Composable
fun SearchPage(store: Store, nav: Nav, focus: FocusMemory) {
  var query by rememberSaveable { mutableStateOf("") }
  var results by remember { mutableStateOf<List<Item>?>(null) }
  var live by remember { mutableStateOf(emptyList<LiveHit>()) }
  // One search for everything: films, series and anime from TMDB, plus your live channels, guide listings and fixtures.
  val withLive = remember { store.profile.kids == null && Xtream.from(store) != null }
  if (withLive) LaunchedEffect(Unit) { withContext(Dispatchers.IO) { LiveSearch.warm(nav.ui.live) } }
  LaunchedEffect(query) {
    val q = query.trim()
    if (q.length < 2) {
      results = null
      live = emptyList()
      return@LaunchedEffect
    }
    delay(400) // wait for typing to pause
    if (withLive) launch { live = withContext(Dispatchers.Default) { runCatching { LiveSearch.find(nav.ui.live, q) }.getOrDefault(emptyList()) } }
    results = withContext(Dispatchers.IO) { runCatching { Tmdb(store.tmdb).list("/search/multi?query=${enc(q)}&include_adult=false", null) }.getOrDefault(emptyList()) }
  }
  RestoreFocus(focus, results?.isNotEmpty() == true && focus.key != null)
  Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
    Row(Modifier.padding(horizontal = Z.Pad), verticalAlignment = Alignment.CenterVertically) {
      Glyph(Icons.Filled.Search, 26.dp, Z.Text2)
      Spacer(Modifier.width(14.dp))
      SearchBox(query, { query = it }, autoFocus = focus.key == null, modifier = Modifier.width(540.dp).height(52.dp))
    }
    val r = results
    when {
      r == null -> Text(if (withLive) "Search movies, series, anime, channels, the TV guide and fixtures." else "Search movies, series and anime.", Modifier.padding(Z.Pad), color = Z.Text2)
      r.isEmpty() && live.isEmpty() -> Text("Nothing found for “${query.trim()}”.", Modifier.padding(Z.Pad), color = Z.Text2)
      else -> Column(Modifier.padding(top = 12.dp)) {
        if (live.isNotEmpty()) LiveHitRow(store, "On Live TV", live, focus, nav)
        if (r.isNotEmpty()) Box(Modifier.padding(top = 8.dp)) { PosterGrid(store, r, focus, nav) }
      }
    }
  }
}

/** A plain EditText: the TV keyboard and the Google TV phone keyboard both work with it reliably. */
@Composable
fun SearchBox(value: String, onChange: (String) -> Unit, autoFocus: Boolean, modifier: Modifier) = AndroidView(modifier = modifier, factory = { ctx ->
  EditText(ctx).apply {
    val density = resources.displayMetrics.density
    fun box(focused: Boolean) = GradientDrawable().apply {
      cornerRadius = 10 * density
      setColor(Z.Card.toArgb())
      setStroke((2 * density).toInt(), (if (focused) Z.Text else Z.Border).toArgb())
    }
    setSingleLine()
    hint = "Movies, series, anime"
    setText(value)
    setSelection(value.length)
    textSize = 17f
    setTextColor(Z.Text.toArgb())
    setHintTextColor(Z.Muted.toArgb())
    background = box(false)
    setPadding((16 * density).toInt(), 0, (16 * density).toInt(), 0)
    setOnFocusChangeListener { _, f -> background = box(f) }
    imeOptions = EditorInfo.IME_ACTION_SEARCH
    doAfterTextChanged { onChange(it?.toString().orEmpty()) }
    if (autoFocus) post { requestFocus() }
  }
})
