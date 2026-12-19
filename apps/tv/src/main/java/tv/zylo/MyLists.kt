// My Lists: one view at a time (Series, Movies, Your Lists, Featured, Anime), picked with chips at the top. Each view's rows
// load as you reach them, from copies kept on the TV that are refreshed only when Trakt says they changed. Any row here
// can be pinned to Home (hold OK on a title), so every row is described by an id that Home can rebuild it from.
package tv.zylo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ListView(val label: String) { Series("Series"), Films("Movies"), Lists("Your Lists"), Featured("Featured"), Anime("Anime") }

/** The views this profile has: Series and Films need a Trakt sign-in, Featured only the Client ID, Anime a tracker. */
fun listViews(store: Store): List<ListView> = buildList {
  if (Trakt.connected(store)) { add(ListView.Series); add(ListView.Films) }
  add(ListView.Lists)
  if (store.str("trakt_client").isNotEmpty() && store.profile.kids == null) add(ListView.Featured)
  if (store.showAnime && Anime.NAMES.keys.any { Anime.connected(store, it) }) add(ListView.Anime)
}

/** Series and Films: what's yours first, then Trakt's charts. */
private val TYPED = listOf(
  "watchlist" to "Watchlist", "library" to "Library", "history" to "Watch History", "trending" to "Trending", "popular" to "Popular",
  "watched/weekly" to "Most Watched This Week", "watched/monthly" to "Most Watched This Month", "watched/yearly" to "Most Watched This Year",
  "watched/all" to "Most Watched of All Time",
)

fun viewRows(store: Store, v: ListView): List<RowSpec> {
  Trakt.resetProgress()
  fun unique(seen: MutableSet<String>, l: TraktList) = if (seen.add(l.name)) l.name else "${l.name} · ${l.user}" // row titles are keys
  return when (v) {
    ListView.Series, ListView.Films -> {
      val kind = if (v == ListView.Series) "show" else "movie"
      TYPED.mapNotNull { (what, title) -> ListRows.spec(store, "trakt:$kind:$what", title, "${v.label} · $title") }
    }
    ListView.Lists -> {
      // Zylo's own list: what My List saves to without Trakt (Home already shows it, so it isn't offered as a pin).
      val zylo = RowSpec("My List", "", null) { store.myList }
      if (!Trakt.connected(store)) return listOf(zylo)
      val seen = mutableSetOf("My List")
      // Yours in your Trakt order, then the ones you've liked.
      listOf(zylo) + runCatching { Trakt.keptLists(store, Trakt.recentChanges(store)?.lists) }.getOrDefault(emptyList())
        .mapNotNull { l -> ListRows.spec(store, "list:${l.user}:${l.id}", unique(seen, l), stamp = l.updated) }
    }
    ListView.Featured -> {
      val seen = mutableSetOf<String>()
      runCatching { Trakt.keptLists(store, ListRows.day(), "featured") { Trakt.popularLists(store, 5..Int.MAX_VALUE, 40) to true } }.getOrDefault(emptyList())
        .mapNotNull { l -> ListRows.spec(store, "public:${l.id}", unique(seen, l)) }
    }
    ListView.Anime -> Anime.NAMES.filterKeys { Anime.connected(store, it) }.flatMap { (t, name) ->
      listOfNotNull(ListRows.spec(store, "anime:$t:watching", "$name · Watching"), ListRows.spec(store, "anime:$t:planning", "$name · Plan to Watch"))
    }
  }
}

/** A row from its id, for My Lists and for rows pinned to Home. Null for an id this version doesn't know. */
object ListRows {
  fun day(): String = SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(Date())

  /**
   * Ids: "trakt:<movie|show>:<watchlist|library|history|trending|popular|watched/…>", "list:<user>:<id>" (a Trakt
   * list), "public:<id>" (a public Trakt list), "anime:<anilist|mal>:<watching|planning>". [stamp]: when the row last
   * changed, if the caller knows it (a list's updated_at); otherwise worked out here.
   */
  fun spec(store: Store, id: String, title: String, pinTitle: String = title, stamp: String? = null): RowSpec? {
    val p = id.split(':')
    val load: (Tmdb) -> List<Item> = when {
      p[0] == "trakt" && p.size >= 3 && (p[1] == "movie" || p[1] == "show") -> { t -> typed(store, t, p[1], p.drop(2).joinToString("/")) }
      p[0] == "list" && p.size == 3 -> { t ->
        Trakt.keptItems(store, t, "list_${p[1]}_${p[2]}", stamp ?: Trakt.recentChanges(store)?.lists) { Trakt.listItems(store, TraktList("", p[1], p[2], 0)) }
      }
      p[0] == "public" && p.size == 2 -> { t -> Trakt.keptItems(store, t, "public_${p[1]}", day()) { Trakt.publicListItems(store, p[1]) } }
      p[0] == "anime" && p.size == 3 -> { _ -> Anime.items(Dom.app, store, p[1], p[2]) }
      else -> return null
    }
    return RowSpec(title, "", null, pin = HomePin(id, pinTitle), load = load)
  }

  private fun typed(store: Store, t: Tmdb, kind: String, what: String): List<Item> {
    val c = if (what == "watchlist" || what == "library" || what == "history") Trakt.recentChanges(store) else null
    // Your own rows change when Trakt says so; the charts are fetched again daily (trending every six hours).
    val stamp = when (what) {
      "watchlist" -> c?.watchlist
      "library" -> c?.library
      "history" -> if (kind == "movie") c?.watchedFilms else c?.watchedSeries
      "trending" -> day() + "|" + java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) / 6
      else -> day()
    }
    return Trakt.keptItems(store, t, "$kind-$what", stamp) {
      when (what) {
        "watchlist" -> Trakt.watchlist(store, kind)
        "library" -> Trakt.library(store, kind)
        "history" -> Trakt.watchHistory(store, kind)
        else -> Trakt.chart(store, kind, what)
      }
    }
  }
}

/** A row on Home that came from My Lists: what to rebuild it from, and what it's called there. */
class HomePin(val id: String, val title: String)

/** Rows pinned to Home, per profile, in the order they were pinned. */
object HomePins {
  fun all(store: Store): List<HomePin> = runCatching {
    JSONArray(store.str("home_pins").ifEmpty { "[]" }).objects().map { HomePin(it.getString("id"), it.getString("title")) }
  }.getOrDefault(emptyList())

  fun has(store: Store, id: String) = all(store).any { it.id == id }

  fun set(store: Store, pin: HomePin, on: Boolean) {
    if (on && has(store, pin.id)) return // already there: it keeps its place
    val rest = all(store).filter { it.id != pin.id }
    store.put("home_pins", JSONArray((if (on) rest + pin else rest).map { JSONObject().put("id", it.id).put("title", it.title) }).toString())
  }

  fun specs(store: Store): List<RowSpec> = all(store).mapNotNull { ListRows.spec(store, it.id, it.title) }
}

class MyListsState(private val store: Store) {
  var view by mutableStateOf(runCatching { ListView.valueOf(store.str("mylists_view")) }.getOrNull())
  private val states = HashMap<ListView, RowsState>()
  fun state(v: ListView) = states.getOrPut(v) { RowsState({ viewRows(store, v) }, empty = emptyText(v), lazy = true) }
  val chips = FocusRequester() // Down from the top bar lands here
  var hasChips = false
  private val chip = HashMap<ListView, FocusRequester>()
  fun chip(v: ListView) = chip.getOrPut(v) { FocusRequester() }
  var picked = false // a chip was just chosen: focus stays on it while the view changes

  private fun emptyText(v: ListView) = when (v) {
    ListView.Lists -> "Nothing saved yet. Choose My List on any movie or series to save it here."
    ListView.Anime -> "Nothing on your anime lists yet."
    else -> "Couldn't reach Trakt. Check the internet connection."
  }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MyListsPage(store: Store, m: MyListsState, nav: Nav, restore: Boolean) {
  val views = remember { listViews(store) }
  val view = m.view?.takeIf { it in views } ?: views.first()
  m.hasChips = views.size > 1
  key(view) {
    val s = m.state(view)
    remember { s.loadedFor = "" } // each visit and each switch: what's changed since shows up (unchanged rows cost nothing)
    LaunchedEffect(Unit) { if (m.picked) { m.picked = false; delay(60); runCatching { m.chip(view).requestFocus() } } }
    RowsPage(store, s, nav, restore, title = "My Lists", extras = {
      Column {
        if (views.size > 1) LazyRow(Modifier.focusRequester(m.chips).focusRestorer(), contentPadding = PaddingValues(horizontal = Z.Pad, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          items(views) { v ->
            Chip(v.label, v == view, Modifier.focusRequester(m.chip(v))) {
              if (v != view) { m.picked = true; m.view = v; store.put("mylists_view", v.name) }
            }
          }
        }
        FirstFetchLine()
      }
    })
  }
}

/** The first time a view's Trakt rows are fetched, every title is looked up once; after that they come from the TV. */
@Composable
private fun FirstFetchLine() {
  val of = Trakt.toMake.intValue
  val done = Trakt.made.intValue
  if (of == 0 || done >= of) return
  Row(Modifier.padding(start = Z.Pad, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    ProgressBar(done.toFloat() / of, Modifier.width(320.dp))
    Text("Bringing in your Trakt lists · $done of $of titles · only needed once", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.labelLarge, color = Z.Text2)
  }
}
