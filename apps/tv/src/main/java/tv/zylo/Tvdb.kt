// TheTVDB v4, for a series' other episode orders (DVD, absolute…). Uses the key built into the app; without one it's hidden.
// Spec: https://github.com/thetvdb/v4-api. Episodes still play by TMDB's numbering: each TVDB episode is matched to
// TMDB's by air date, which is what addons and Trakt understand.
package tv.zylo

import org.json.JSONObject

object Tvdb {
  private const val API = "https://api4.thetvdb.com/v4"
  val available get() = BuildConfig.TVDB_KEY.isNotEmpty()

  private var token: Pair<String, Long>? = null // tokens last a month; renewed after 25 days
  @Synchronized private fun token(): String = token?.takeIf { it.second > System.currentTimeMillis() }?.first
    ?: JSONObject(http("$API/login", "POST", body = JSONObject().put("apikey", BuildConfig.TVDB_KEY).toString().toByteArray(), type = "application/json"))
      .getJSONObject("data").getString("token").also { token = it to System.currentTimeMillis() + 25 * 86_400_000L }

  private fun get(path: String) = getJson(API + path, mapOf("Authorization" to "Bearer ${token()}"))

  /** A series' orders other than aired, as (type, name): ("dvd", "DVD Order")… TVDB's aired order is TMDB's in all but name. */
  class Order(val type: String, val name: String)
  private val orders = HashMap<Int, List<Order>>()
  fun orders(series: Int): List<Order> = orders.getOrPut(series) {
    get("/series/$series/extended?short=true").getJSONObject("data").optJSONArray("seasonTypes")?.objects().orEmpty()
      .map { Order(it.optString("type"), it.optString("name")) }.filter { it.type.isNotEmpty() && it.type != "official" && it.type != "default" }
  }

  private val episodes = HashMap<String, List<JSONObject>>()
  fun episodes(series: Int, order: String): List<JSONObject> = episodes.getOrPut("$series/$order") {
    // ponytail: sequential pages, capped at 20 (500 episodes a page)
    val all = mutableListOf<JSONObject>()
    for (page in 0 until 20) {
      val r = get("/series/$series/episodes/$order?page=$page")
      val batch = r.optJSONObject("data")?.optJSONArray("episodes")?.objects().orEmpty()
      all += batch
      if (batch.isEmpty() || r.optJSONObject("links")?.str("next") == null) break
    }
    all
  }

  /**
   * TVDB's episodes as seasons of TMDB-shaped episodes (what the Episodes row draws), each with play_season and
   * play_episode: the TMDB episode it is, matched by air date. Unmatched ones have neither and can't be played.
   * [tmdb]: every TMDB episode, as (season, episode).
   */
  fun arrange(tvdb: List<JSONObject>, tmdb: List<Pair<Int, JSONObject>>): Map<Int, List<JSONObject>> {
    // ponytail: two episodes aired the same day are matched in order; a double bill split differently by TVDB can swap them
    val byDate = tmdb.filter { it.second.str("air_date") != null }.groupBy { it.second.optString("air_date") }.mapValues { ArrayDeque(it.value) }
    return tvdb.sortedWith(compareBy({ it.optInt("seasonNumber") }, { it.optInt("number") })).map { e ->
      val match = e.str("aired")?.let { byDate[it]?.removeFirstOrNull() }
      val m = match?.second
      JSONObject()
        .put("id", e.optInt("id"))
        .put("season", e.optInt("seasonNumber"))
        .put("episode_number", e.optInt("number"))
        .put("name", e.str("name") ?: m?.str("name") ?: "Episode ${e.optInt("number")}")
        .put("overview", e.str("overview") ?: m?.str("overview") ?: "")
        .put("air_date", e.str("aired"))
        .put("runtime", e.optInt("runtime").takeIf { it > 0 } ?: m?.optInt("runtime") ?: 0)
        .put("still_path", m?.str("still_path"))
        .apply { if (match != null) put("play_season", match.first).put("play_episode", m!!.optInt("episode_number")) }
    }.groupBy { it.optInt("season") }
  }
}
