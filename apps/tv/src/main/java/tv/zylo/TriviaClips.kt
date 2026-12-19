// Trivia Night's rounds with something to hear or watch: Name That Tune (30-second song previews), Soundtracks (which
// film is this music from?) and Trailers (which film is this?). Songs come from Deezer's public API, which needs no
// key; trailers are the YouTube ones Zylo already plays. The clock only starts once the clip is really playing.
package tv.zylo

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs
import kotlin.random.Random

/** What a question plays: a Deezer track, or a YouTube trailer. [title], [by] and [art] are shown with the answer. */
class Clip(val track: Long = 0, val youtube: String? = null, val title: String = "", val by: String = "", val art: String? = null)

data class Song(val id: Long, val title: String, val artist: String, val art: String?)

object TriviaClips {
  /** Name That Tune's music → Deezer's own editors' playlists, kept up to date by them. */
  val MUSIC = linkedMapOf(
    "A mix" to listOf(1470022445, 867825522, 878989033, 248297032, 14917741483), "60s" to listOf(620264073), "70s" to listOf(1470022445),
    "80s" to listOf(867825522), "90s" to listOf(878989033), "2000s" to listOf(248297032), "2010s" to listOf(14917741483),
    "Today's hits" to listOf(3155776842), "Rock" to listOf(1306931615), "Movie songs" to listOf(5095989844, 754776991), "Disney" to listOf(1962379246, 11817251201),
  )
  /** A few more than asked for, so one that won't play is replaced rather than missed. */
  private const val SPARE = 3
  private const val DEEZER = "https://api.deezer.com"

  fun round(store: Store, cat: String, n: Int, music: String): List<TriviaQ> = when (cat) {
    "Name That Tune" -> tunes(MUSIC.getValue(music).shuffled().take(3).flatMap { p -> runCatching { songs(getJson("$DEEZER/playlist/$p/tracks?limit=100")) }.getOrDefault(emptyList()) }, n + SPARE)
    "Soundtracks" -> soundtracks(films(store), n + SPARE)
    else -> trailers(store, films(store), n + SPARE)
  }

  /** Deezer's previews have links that expire in 15 minutes, shorter than a game: ask for a fresh one when it's needed. */
  fun preview(track: Long): String? = getJson("$DEEZER/track/$track").str("preview")

  /** The tracks with a preview to play; no explicit ones on a kids profile. */
  fun songs(o: JSONObject, kids: Boolean = Ratings.max != null): List<Song> = o.optJSONArray("data")?.objects().orEmpty()
    .filter { it.str("preview") != null && !(kids && it.optBoolean("explicit_lyrics")) }
    .sortedByDescending { it.optLong("rank") }
    .map { Song(it.optLong("id"), cleanTitle(it.str("title_short") ?: it.optString("title")), it.optJSONObject("artist")?.optString("name").orEmpty(), it.optJSONObject("album")?.str("cover_medium")) }

  /** "Africa (2005 Remaster)" → "Africa", but "(I've Had) The Time of My Life" stays as it is. */
  fun cleanTitle(s: String) = s.replace(Regex("""\s*[(\[][^)\]]*\b(remaster(ed)?|from|feat\.?|version|live|edit|mix|soundtrack)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "").trim().ifEmpty { s }

  fun tunes(songs: List<Song>, n: Int, rnd: Random = Random): List<TriviaQ> {
    val pool = songs.distinctBy { it.title.lowercase() }.shuffled(rnd)
    return pool.take(n).mapNotNull { s ->
      val wrong = pool.filter { it.artist != s.artist }.distinctBy { it.artist }.shuffled(rnd).take(3)
      if (wrong.size < 3) return@mapNotNull null
      val all = (wrong + s).shuffled(rnd)
      TriviaQ("Which song is this?", all.map { "${it.title} by ${it.artist}" }, all.indexOf(s), "Name That Tune", clip = Clip(track = s.id, title = s.title, by = s.artist, art = s.art))
    }
  }

  /** Well-known films: four pages picked at random from the 200 with the most votes on TMDB. */
  private fun films(store: Store): List<Item> {
    val t = Tmdb(store.tmdb)
    return (1..10).shuffled().take(4).flatMap { p -> runCatching { t.list("/discover/movie?sort_by=vote_count.desc&page=$p", "movie") }.getOrDefault(emptyList()) }
      .distinctBy { it.key }.shuffled()
  }

  /** "Which film…", with three wrong answers from around the same years, so the picture's age doesn't give it away. */
  fun which(ask: String, film: Item, pool: List<Item>, cat: String, clip: Clip, rnd: Random = Random): TriviaQ? {
    fun year(i: Item) = i.year.toIntOrNull() ?: 0
    val wrong = pool.filter { it.key != film.key && it.title != film.title }.sortedBy { abs(year(it) - year(film)) }.take(10).shuffled(rnd).take(3)
    if (wrong.size < 3) return null
    val all = (wrong + film).shuffled(rnd)
    return TriviaQ(ask, all.map { it.title }, all.indexOf(film), cat, listOf(film), clip)
  }

  private fun trailers(store: Store, films: List<Item>, n: Int): List<TriviaQ> {
    val t = Tmdb(store.tmdb)
    return films.asSequence().mapNotNull { f -> Tmdb.trailer(t.preview(f))?.let { which("Which movie is this trailer for?", f, films, "Trailers", Clip(youtube = it)) } }.take(n).toList()
  }

  /** Each film's best-known track from its soundtrack album; films without one on Deezer are passed over. */
  private fun soundtracks(films: List<Item>, n: Int): List<TriviaQ> = films.asSequence().take(n * 4).mapNotNull { f ->
    runCatching {
      val album = getJson("$DEEZER/search/album?limit=15&q=" + enc("${f.title} soundtrack")).optJSONArray("data")?.objects()
        ?.firstOrNull { it.optInt("nb_tracks") >= 5 && isSoundtrackOf(it.optString("title"), f.title) } ?: return@runCatching null
      val s = songs(getJson("$DEEZER/album/${album.optLong("id")}/tracks?limit=100")).firstOrNull() ?: return@runCatching null
      which("Which movie is this music from?", f, films, "Soundtracks", Clip(track = s.id, title = s.title, by = s.artist))
    }.getOrNull()
  }.take(n).toList()

  /** "Alien (Original Motion Picture Soundtrack)" is Alien's; "Alien: Covenant (Original…" and "Aliens (Music from…" aren't. */
  fun isSoundtrackOf(album: String, film: String): Boolean {
    fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val a = words(album)
    val f = words(film)
    val rest = a.drop(f.size)
    return f.isNotEmpty() && a.take(f.size) == f && rest.firstOrNull() in setOf("original", "music", "soundtrack", "motion", "score", "ost", "the") &&
      rest.any { it in setOf("soundtrack", "score", "ost", "picture", "film", "movie") }
  }
}

/** Plays the question's clip and tells the game when it has started, or that it won't. A trailer also fills [modifier]'s box. */
@Composable
fun ClipPlayer(g: TriviaGame, q: TriviaQ, reveal: Boolean, modifier: Modifier = Modifier) {
  val clip = q.clip ?: return
  key(q) {
    if (clip.youtube != null) Trailer(clip.youtube, modifier, sound = true, onPlaying = { if (it) g.clipIs(q, true) }, onFailed = { g.clipIs(q, false) }, start = CLIP_START)
    else Tune(g, q, clip.track, reveal)
  }
}

/** Past the studio logos, and well before the title card that ends most trailers. */
private const val CLIP_START = 25

@Composable
private fun Tune(g: TriviaGame, q: TriviaQ, track: Long, reveal: Boolean) {
  val ctx = LocalContext.current
  val player = remember {
    ExoPlayer.Builder(ctx).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true).build().apply {
      addListener(object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) g.clipIs(q, true) }
        override fun onPlayerError(error: PlaybackException) = g.clipIs(q, false)
      })
    }
  }
  DisposableEffect(Unit) { onDispose { player.release() } }
  LaunchedEffect(Unit) {
    val url = withContext(Dispatchers.IO) { runCatching { TriviaClips.preview(track) }.getOrNull() } ?: return@LaunchedEffect g.clipIs(q, false)
    player.setMediaItem(MediaItem.fromUri(url))
    player.prepare()
  }
  val foreground = rememberForeground()
  LaunchedEffect(foreground) { player.playWhenReady = foreground }
  // It plays on under the answer, then fades rather than cutting off.
  LaunchedEffect(reveal) {
    if (!reveal) return@LaunchedEffect
    delay(TriviaGame.REVEAL_MS - 1_000)
    for (v in 9 downTo 0) { player.volume = v / 10f; delay(90) }
  }
}
