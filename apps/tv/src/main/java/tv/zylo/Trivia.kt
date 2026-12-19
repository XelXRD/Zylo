// Trivia Night: everyone scans the code on the TV and answers on their phone. The question and its four answers are on the
// TV; A, B, C and D are on each phone. The first person in is the host and picks the rounds. At the end, the titles the
// quiz was about and ones like them, to watch next. Runs over the home Wi-Fi, like Movie Night Match.
//
// Questions come live from Open Trivia DB (opentdb.com, free, CC BY-SA, community-written) and, for "Now Showing", are
// written on the spot from this week's TMDB trending titles, so there's always something new. The rounds with music and
// trailers are in TriviaClips.kt.
package tv.zylo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.random.Random

class TriviaQ(val text: String, val answers: List<String>, val correct: Int, val category: String, val about: List<Item> = emptyList(), val clip: Clip? = null)

class TriviaPlayer(@Volatile var name: String, val joined: Long) { @Volatile var score = 0; @Volatile var right = 0 }

class Pick(val choice: Int, val ms: Long)

/** Cue: the question's clip is loading; its clock hasn't started. */
enum class Phase { Lobby, Loading, Cue, Question, Reveal, Scores, Final }

/** The game. Pure, so it can be tested without a network; the TV page drives the clock. */
class TriviaGame {
  val players = ConcurrentHashMap<String, TriviaPlayer>()
  val picks = ConcurrentHashMap<String, Pick>()
  val asked: MutableList<TriviaQ> = java.util.Collections.synchronizedList(mutableListOf())
  @Volatile var host: String? = null
  @Volatile var perRound = 5
  @Volatile var cats: List<String> = listOf("Now Showing", "Trailers", "Name That Tune")
  @Volatile var music = "A mix"
  /** Whether the cued clip is playing (true) or won't (false); null while it loads. */
  @Volatile var clip: Boolean? = null
  @Volatile var startRequested = false
  @Volatile var phase = Phase.Lobby
  @Volatile var round = 0
  @Volatile var rounds = 0
  @Volatile var number = 0
  @Volatile var of = 0
  @Volatile var question: TriviaQ? = null
  @Volatile var askedAt = 0L
  @Volatile var note = ""
  @Volatile var recs: List<Item> = emptyList()
  @Volatile var quizTitles: List<Item> = emptyList()

  /** Play Again: the same people and host, scores back to zero. */
  fun again() = TriviaGame().also { n ->
    standings().forEach { (id, p) -> n.players[id] = TriviaPlayer(p.name, p.joined) }
    n.host = host; n.perRound = perRound; n.cats = cats; n.music = music
  }

  @Synchronized fun join(id: String, name: String) {
    players.getOrPut(id) { TriviaPlayer(name, System.nanoTime()) }.name = name
    if (host == null) host = id
  }

  fun setup(id: String, per: Int, chosen: List<String>, tunes: String = music) {
    if (id != host || phase != Phase.Lobby) return
    perRound = per.coerceIn(3, 15)
    chosen.filter { it in CATEGORIES }.distinct().takeIf { it.isNotEmpty() }?.let { cats = it }
    if (tunes in TriviaClips.MUSIC) music = tunes
  }

  fun cue(q: TriviaQ) { picks.clear(); clip = null; question = q; phase = Phase.Cue }

  /** A clip reports in. Ignored unless it's the one being waited for. */
  fun clipIs(q: TriviaQ, playing: Boolean) { if (question === q && phase == Phase.Cue) clip = playing }

  fun ask(q: TriviaQ, now: Long) { picks.clear(); question = q; askedAt = now; asked += q; phase = Phase.Question }

  fun answer(id: String, choice: Int, now: Long): Boolean =
    phase == Phase.Question && players.containsKey(id) && choice in 0..3 && picks.putIfAbsent(id, Pick(choice, now - askedAt)) == null

  fun allAnswered() = players.isNotEmpty() && players.keys.all { picks.containsKey(it) }

  /** Right answers score 500, plus up to 500 more for speed. */
  fun reveal() {
    val q = question ?: return
    phase = Phase.Reveal
    picks.forEach { (id, p) -> if (p.choice == q.correct) players[id]?.let { it.score += points(p.ms); it.right++ } }
  }

  fun points(ms: Long) = 500 + (500 * (1 - ms.toDouble() / ANSWER_MS)).toInt().coerceIn(0, 500)

  fun standings() = players.entries.sortedWith(compareByDescending<Map.Entry<String, TriviaPlayer>> { it.value.score }.thenBy { it.value.joined })

  companion object {
    const val ANSWER_MS = 20_000L
    const val REVEAL_MS = 6_000L
    const val SCORES_MS = 7_000L
    /** Name → Open Trivia DB category (0: written from TMDB trending; below 0: the rounds with clips, TriviaClips). */
    val CATEGORIES = linkedMapOf("Now Showing" to 0, "Trailers" to -1, "Name That Tune" to -2, "Soundtracks" to -3, "Movie" to 11, "Television" to 14, "Anime & Manga" to 31, "Cartoons" to 32,
      "Music" to 12, "Video Games" to 15, "General Knowledge" to 9)
    /** Categories whose answers are often films or series, so we look them up on TMDB for the recommendations. */
    val SCREEN = setOf(11, 14, 31, 32)
  }
}

object TriviaSource {
  /** "Title", “Title”, `Title` or 'Title' (but not an apostrophe). */
  val TITLE_QUOTES = Regex("[\"“]([^\"”]{2,60})[\"”]|`([^`]{2,60})`|(?<!\\w)'([^']{2,60})'(?!\\w)")
  private var lastOpenTdb = 0L

  fun round(store: Store, cat: String, n: Int, music: String): List<TriviaQ> {
    val id = TriviaGame.CATEGORIES[cat] ?: return emptyList()
    if (id == 0) return nowShowing(store, n)
    if (id < 0) return TriviaClips.round(store, cat, n, music)
    val qs = openTdb(id, n, cat)
    if (id !in TriviaGame.SCREEN || store.tmdb.isEmpty()) return qs
    val t = Tmdb(store.tmdb)
    return qs.map { q -> TriviaQ(q.text, q.answers, q.correct, q.category, link(t, q)) }
  }

  /** Open Trivia DB allows one request every five seconds from a household, so rounds are fetched one after another. */
  @Synchronized private fun openTdb(category: Int, n: Int, name: String): List<TriviaQ> {
    val wait = lastOpenTdb + 5_200 - System.currentTimeMillis()
    if (wait > 0) Thread.sleep(wait)
    lastOpenTdb = System.currentTimeMillis()
    val o = JSONObject(http("https://opentdb.com/api.php?amount=$n&category=$category&type=multiple&encode=url3986"))
    return o.optJSONArray("results")?.objects()?.map { parseOpenTdb(it, name) }.orEmpty().shuffled()
  }

  fun parseOpenTdb(o: JSONObject, cat: String): TriviaQ {
    fun d(s: String) = URLDecoder.decode(s, "UTF-8")
    val right = d(o.getString("correct_answer"))
    val wrong = o.getJSONArray("incorrect_answers").let { a -> (0 until a.length()).map { d(a.getString(it)) } }
    val all = (wrong + right).shuffled()
    return TriviaQ(d(o.getString("question")), all, all.indexOf(right), cat)
  }

  /** The films or series a question names: its quoted titles and its answer, when TMDB has one by exactly that name. */
  private fun link(t: Tmdb, q: TriviaQ): List<Item> =
    (TITLE_QUOTES.findAll(q.text).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } } + q.answers[q.correct]).distinct().mapNotNull { name ->
      runCatching { t.list("/search/multi?query=${enc(name)}&include_adult=false", null) }.getOrNull()
        ?.firstOrNull { it.title.equals(name.trim(), true) }
    }.distinctBy { it.key }.toList()

  private fun nowShowing(store: Store, n: Int): List<TriviaQ> {
    val t = Tmdb(store.tmdb)
    val pool = listOf("movie", "tv").flatMap { type -> (1..2).flatMap { p -> runCatching { t.list("/trending/$type/week?page=$p", type) }.getOrDefault(emptyList()) } }
    return written(pool, n)
  }

  /** Questions about these titles: which one a plot describes, what year one came out, which came first. */
  fun written(titles: List<Item>, n: Int, rnd: Random = Random): List<TriviaQ> {
    val pool = titles.filter { it.year.length == 4 && it.overview.length > 60 }.distinctBy { it.key }.shuffled(rnd)
    val now = Calendar.getInstance().get(Calendar.YEAR)
    val out = mutableListOf<TriviaQ>()
    for ((i, item) in pool.withIndex()) {
      if (out.size >= n) break
      val others = pool.filter { it.key != item.key }.shuffled(rnd)
      val q = when (i % 3) {
        0 -> others.filter { it.type == item.type }.take(3).takeIf { it.size == 3 }?.let { wrong ->
          val all = (wrong + item).shuffled(rnd)
          TriviaQ("Which ${if (item.type == "movie") "movie" else "series"} is this? “${redact(item.overview, item.title)}”", all.map { it.title }, all.indexOf(item), "Now Showing", listOf(item))
        }
        1 -> {
          val y = item.year.toInt()
          val years = (listOf(y) + ((y - 8)..minOf(now, y + 8)).filter { it != y }.shuffled(rnd).take(3)).shuffled(rnd)
          TriviaQ("When did ${item.title} first come out?", years.map { "$it" }, years.indexOf(y), "Now Showing", listOf(item)).takeIf { years.size == 4 }
        }
        else -> (listOf(item) + others).distinctBy { it.year }.take(4).takeIf { it.size == 4 }?.shuffled(rnd)?.let { four ->
          TriviaQ("Which of these came out first?", four.map { it.title }, four.indexOf(four.minBy { it.year }), "Now Showing", four)
        }
      }
      if (q != null) out += q
    }
    return out
  }

  fun redact(text: String, title: String) = text.replace(Regex(Regex.escape(title), RegexOption.IGNORE_CASE), "…").take(260)

  /** What to watch next: the quiz's own titles, then TMDB's recommendations for them, minus what you've seen or turned down. */
  fun recommend(store: Store, quiz: List<Item>): List<Item> {
    val t = Tmdb(store.tmdb)
    val no = Thumbs.disliked(store) + quiz.map { it.key }
    return quiz.take(5).flatMap { i -> runCatching { t.list("/${i.type}/${i.id}/recommendations", i.type).take(5) }.getOrDefault(emptyList()) }
      .distinctBy { it.key }.filter { it.key !in no && !seenBefore(store, it) }.take(14)
  }
}

class TriviaServer(@Volatile var game: TriviaGame) {
  private val token = UUID.randomUUID().toString().take(8)
  private val server = ServerSocket(0)
  val url = "http://${PhoneDrop.lanAddress()}:${server.localPort}/?k=$token"

  init {
    thread(isDaemon = true) {
      while (!server.isClosed) runCatching { server.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { s.use { serve(it) } } }
    }
  }

  private fun serve(s: java.net.Socket) = runCatching {
    val input = s.getInputStream().bufferedReader()
    val target = input.readLine().split(" ").getOrElse(1) { "/" }
    generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.toList()
    val path = target.substringBefore('?')
    val q = target.substringAfter('?', "").split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to URLDecoder.decode(it[1], "UTF-8") } }.toMap()
    val v = q["v"].orEmpty().take(40)
    val g = game
    val (status, type, reply) = when {
      q["k"] != token -> Triple("403 Forbidden", "text/plain", "Scan the code on the TV again.")
      path == "/" -> Triple("200 OK", "text/html", PAGE)
      v.isEmpty() -> Triple("400 Bad Request", "text/plain", "")
      else -> {
        when (path) {
          "/join" -> g.join(v, q["n"].orEmpty().trim().take(20).ifEmpty { "Player ${g.players.size + 1}" })
          "/setup" -> g.setup(v, q["per"]?.toIntOrNull() ?: g.perRound, q["cats"].orEmpty().split('|'), q["music"].orEmpty())
          "/start" -> if (v == g.host && g.phase == Phase.Lobby) g.startRequested = true
          "/answer" -> g.answer(v, q["a"]?.toIntOrNull() ?: -1, System.currentTimeMillis())
        }
        Triple("200 OK", "application/json", state(v).toString())
      }
    }
    val bytes = reply.toByteArray()
    s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
  }

  /** What one phone needs to draw itself. */
  private fun state(v: String): JSONObject {
    val g = game
    val me = g.players[v]
    val q = g.question
    val standings = g.standings()
    return JSONObject().put("phase", g.phase.name).put("joined", me != null).put("host", v == g.host)
      .put("hostName", g.host?.let { g.players[it]?.name } ?: "").put("per", g.perRound).put("cats", JSONArray(g.cats))
      .put("all", JSONArray(TriviaGame.CATEGORIES.keys.toList())).put("music", g.music).put("tunes", JSONArray(TriviaClips.MUSIC.keys.toList())).put("players", JSONArray(standings.map { it.value.name }))
      .put("round", g.round + 1).put("rounds", g.rounds).put("number", g.number + 1).put("of", g.of).put("note", g.note)
      .put("score", me?.score ?: 0).put("place", standings.indexOfFirst { it.key == v } + 1)
      .apply {
        if (q != null && g.phase == Phase.Cue) put("category", q.category).put("watch", q.clip?.youtube != null)
        if (q != null && (g.phase == Phase.Question || g.phase == Phase.Reveal)) {
          put("id", g.asked.size).put("category", q.category).put("question", q.text).put("answers", JSONArray(q.answers)).put("picked", g.picks[v]?.choice ?: -1)
          if (g.phase == Phase.Reveal) put("correct", q.correct)
        }
        if (g.phase == Phase.Final) put("recs", JSONArray((g.quizTitles + g.recs).take(16).map { JSONObject().put("title", it.title).put("year", it.year).put("poster", img(it.poster, "w185") ?: "") }))
      }
  }

  fun stop() = runCatching { server.close() }

  private companion object {
    val PAGE = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no"><title>Zylo Trivia Night</title>
<style>*{box-sizing:border-box}button{font:inherit;cursor:pointer}::selection{background:#BD1422;color:#fff}body{background:#101114;color:#F5F5F5;font:16px system-ui,sans-serif;margin:0;padding:20px 18px 32px;-webkit-tap-highlight-color:transparent}
h1{font-size:18px;margin:0 0 18px;font-weight:700}h1 b{color:#BD1422}h2{font-size:22px;margin:0 0 8px;line-height:1.25}p{color:#A4A5AB;margin:0 0 16px;line-height:1.45}
input{background:#191A1E;color:#fff;border:1px solid #34353D;border-radius:10px;padding:14px;font-size:17px;width:100%;caret-color:#BD1422}input:focus{outline:2px solid #F5F5F5;outline-offset:1px}
.go{margin-top:14px;width:100%;padding:16px;border:0;border-radius:10px;background:#BD1422;color:#fff;font-size:17px;font-weight:700}.go:active{transform:scale(.97)}
.lab{font-size:13px;color:#A4A5AB;margin:20px 0 8px;font-weight:600}.row{display:flex;flex-wrap:wrap;gap:8px}
.opt{padding:11px 15px;border-radius:10px;border:1px solid #34353D;background:#191A1E;color:#F5F5F5;font-size:15px}.opt.on{background:#F5F5F5;color:#101114;border-color:#F5F5F5;font-weight:600}
.meta{display:flex;justify-content:space-between;font-size:13px;color:#A4A5AB;margin-bottom:12px;font-variant-numeric:tabular-nums}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:14px}
.a{min-height:max(118px,24vh);border-radius:14px;border:2px solid #34353D;background:#222329;color:#F5F5F5;padding:12px;text-align:left;display:flex;flex-direction:column;gap:6px;font-size:15px;line-height:1.3}
.a i{font-style:normal;font-size:30px;font-weight:800}.a:active{transform:scale(.97)}.a.me{border-color:#F5F5F5;background:#3A3B45}
.a.dim{opacity:.35}.a.ok{border-color:#36B37E;background:#1B2A24}.a.ok i{color:#36B37E}
.big{font-size:44px;font-weight:800;font-variant-numeric:tabular-nums;margin:6px 0}.res{font-size:20px;font-weight:700;margin:16px 0 4px}
.recs{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:10px}.recs img{width:100%;aspect-ratio:2/3;object-fit:cover;border-radius:6px;background:#222329}.recs div{font-size:12px;color:#A4A5AB;margin-top:4px;line-height:1.3}
</style></head><body><h1><b>Z</b> Trivia Night</h1><div id="app"><p>Connecting to the TV…</p></div>
<script>const k=location.search;let v=localStorage.getItem('zt');if(!v){v=Math.random().toString(36).slice(2);localStorage.setItem('zt',v)}
const L='ABCD',app=document.getElementById('app');let s=null,last='',sel=null,per=null,mus=null;
const e=t=>String(t).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
async function call(p,x=''){try{s=await (await fetch(p+k+'&v='+v+x)).json();draw()}catch(_){app.innerHTML='<p>Can\'t reach the TV. Is your phone on the same Wi-Fi?</p>'}}
function join(){const n=document.getElementById('n').value;localStorage.setItem('zn',n);call('/join','&n='+encodeURIComponent(n))}
function tog(c){sel=sel.includes(c)?sel.filter(x=>x!==c):[...sel,c];if(!sel.length)sel=[c];send()}
function setPer(n){per=n;send()}
function setMus(i){mus=s.tunes[i];send()}
function send(){call('/setup','&per='+per+'&music='+encodeURIComponent(mus)+'&cats='+encodeURIComponent(sel.join('|')))}
function draw(){if(!s.joined&&document.getElementById('n'))return;const key=JSON.stringify(s);if(key===last)return;last=key;app.innerHTML=view()}
function view(){
if(!s.joined)return '<p>Your name, so the TV knows who\'s playing.</p><input id="n" maxlength="20" autocomplete="nickname" value="'+e(localStorage.getItem('zn')||'')+'"><button class="go" onclick="join()">Join</button>';
const ph=s.phase;
if(ph==='Lobby'){
 if(!s.host)return '<h2>You\'re in.</h2><p>'+e(s.hostName)+' is choosing the rounds. The questions will appear on the TV.</p><div class="lab">Playing</div><p>'+s.players.map(e).join(', ')+'</p>';
 if(sel===null){sel=s.cats;per=s.per;mus=s.music}
 return '<h2>You\'re the host.</h2><p>Pick the rounds, then start when everyone\'s in.</p><div class="lab">Questions per round</div><div class="row">'+[5,10,15].map(n=>'<button class="opt'+(per===n?' on':'')+'" onclick="setPer('+n+')">'+n+'</button>').join('')+
 '</div><div class="lab">Rounds, in this order</div><div class="row">'+s.all.map(c=>'<button class="opt'+(sel.includes(c)?' on':'')+'" onclick="tog(\''+e(c)+'\')">'+e(c)+'</button>').join('')+
 (sel.includes('Name That Tune')?'</div><div class="lab">Music for Name That Tune</div><div class="row">'+s.tunes.map((m,i)=>'<button class="opt'+(mus===m?' on':'')+'" onclick="setMus('+i+')">'+e(m)+'</button>').join(''):'')+
 '</div><div class="lab">Playing</div><p>'+s.players.map(e).join(', ')+'</p><button class="go" onclick="call(\'/start\')">Start Trivia Night</button>'}
if(ph==='Loading')return '<h2>Getting the questions…</h2><p>Eyes on the TV.</p>';
if(ph==='Cue')return '<h2>'+(s.watch?'Watch the TV.':'Listen.')+'</h2><p>Your answers appear as soon as it starts. The quicker you are, the more you score.</p>';
if(ph==='Question'||ph==='Reveal'){const r=ph==='Reveal';
 let h='<div class="meta"><span>Round '+s.round+' of '+s.rounds+' · '+e(s.category)+'</span><span>'+s.number+' / '+s.of+'</span></div>';
 if(r){const ok=s.picked===s.correct;h+='<div class="res">'+(s.picked<0?'Out of time.':ok?'Right!':'Not this time.')+'</div><p>'+(ok?'':'It was '+L[s.correct]+': '+e(s.answers[s.correct])+'. ')+s.score+' points, '+place(s.place)+'.</p>'}
 else h+='<p>'+(s.picked<0?'Pick your answer.':'Locked in. Waiting for everyone.')+'</p>';
 return h+'<div class="grid">'+s.answers.map((a,i)=>{let c='a';if(r){if(i===s.correct)c+=' ok';else c+=' dim'}if(i===s.picked)c+=' me';else if(!r&&s.picked>=0)c+=' dim';
  return '<button class="'+c+'" '+(r||s.picked>=0?'disabled':'')+' onclick="call(\'/answer\',\'&a='+i+'\')"><i>'+L[i]+'</i>'+e(a)+'</button>'}).join('')+'</div>'}
if(ph==='Scores')return '<p>End of round '+s.round+'.</p><div class="big">'+s.score+'</div><p>points, '+place(s.place)+' of '+s.players.length+'.</p>';
if(ph==='Final')return '<h2>'+(s.place===1?'You won Trivia Night.':'That\'s a wrap.')+'</h2><div class="big">'+s.score+'</div><p>points, '+place(s.place)+' of '+s.players.length+'.</p>'+
 (s.recs&&s.recs.length?'<div class="lab">Worth a watch after tonight</div><div class="recs">'+s.recs.map(r=>'<div>'+(r.poster?'<img src="'+e(r.poster)+'" alt="">':'<img alt="">')+'<div>'+e(r.title)+(r.year?' ('+e(r.year)+')':'')+'</div></div>').join('')+'</div>':'');
return '';}
function place(n){return n+(n%100>10&&n%100<14?'th':['th','st','nd','rd'][n%10]||'th')}
call('/state');setInterval(()=>call('/state'),800);</script></body></html>"""
  }
}

/** Runs one night: waits for the host's Start, then rounds of questions, each round's scores, and the final picks. */
private suspend fun runTrivia(store: Store, g: TriviaGame, scope: kotlinx.coroutines.CoroutineScope) {
  while (!g.startRequested) delay(250)
  g.phase = Phase.Loading
  val cats = g.cats.toList()
  val per = g.perRound
  val music = g.music
  g.rounds = cats.size
  val fetched = cats.map { CompletableDeferred<List<TriviaQ>>() }
  scope.launch(Dispatchers.IO) { cats.forEachIndexed { i, c -> fetched[i].complete(runCatching { TriviaSource.round(store, c, per, music) }.getOrDefault(emptyList())) } }
  for ((i, cat) in cats.withIndex()) {
    g.round = i
    if (!fetched[i].isCompleted) g.phase = Phase.Loading
    val qs = fetched[i].await()
    if (qs.isEmpty()) { g.note = "Couldn't get $cat questions, so that round's skipped."; continue }
    var n = 0
    for ((k, q) in qs.withIndex()) {
      if (n == per) break
      g.number = n
      g.of = minOf(per, n + qs.size - k)
      // ponytail: each clip loads when it's its turn (a trailer takes a few seconds); load the next one during the reveal if that drags.
      if (q.clip != null) {
        g.cue(q)
        if (withTimeoutOrNull(20_000) { while (g.clip == null) delay(100); g.clip } != true) continue // won't play: on to a spare
      }
      n++
      g.ask(q, System.currentTimeMillis())
      val end = g.askedAt + TriviaGame.ANSWER_MS
      while (System.currentTimeMillis() < end && !g.allAnswered()) delay(200)
      g.reveal()
      delay(TriviaGame.REVEAL_MS)
    }
    if (n == 0) g.note = "None of the $cat clips would play, so that round was skipped."
    if (i < cats.lastIndex) { g.phase = Phase.Scores; delay(TriviaGame.SCORES_MS) }
  }
  val quiz = g.asked.toList().flatMap { it.about }.distinctBy { it.key }
  g.quizTitles = quiz.take(14)
  g.recs = withContext(Dispatchers.IO) { runCatching { TriviaSource.recommend(store, quiz) }.getOrDefault(emptyList()) }
  g.phase = Phase.Final
}

@Composable
fun TriviaPage(store: Store, nav: Nav) {
  var game by remember { mutableStateOf(TriviaGame()) }
  var server by remember { mutableStateOf<TriviaServer?>(null) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(Unit) { server = withContext(Dispatchers.IO) { TriviaServer(game) } }
  LaunchedEffect(game) { server?.game = game; runTrivia(store, game, scope) }
  DisposableEffect(Unit) { onDispose { server?.stop() } }
  // Nobody touches the remote during a game, so without this the TV's screensaver comes on over the questions.
  val view = androidx.compose.ui.platform.LocalView.current
  DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
  var tick by remember { mutableIntStateOf(0) }
  LaunchedEffect(Unit) { while (true) { delay(200); tick++ } }
  val g = game
  val phase = remember(tick) { g.phase }
  Box(Modifier.fillMaxSize().padding(horizontal = Z.Pad, vertical = 36.dp)) {
    when (phase) {
      Phase.Lobby -> TriviaLobby(g, server?.url, tick)
      Phase.Loading -> Column {
        Text("Trivia Night", style = MaterialTheme.typography.displaySmall)
        Text("Getting the ${g.cats.getOrNull(g.round) ?: ""} questions…", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge, color = Z.Text2)
      }
      Phase.Cue, Phase.Question, Phase.Reveal -> TriviaQuestion(g, phase, tick)
      Phase.Scores -> Column {
        Text("End of round ${g.round + 1}", style = MaterialTheme.typography.displaySmall)
        Text("Next: ${g.cats.getOrNull(g.round + 1) ?: ""}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = Z.Text2)
        Standings(g, Modifier.padding(top = 26.dp))
      }
      Phase.Final -> TriviaFinal(store, g, nav) { game = g.again() }
    }
  }
}

@Composable
private fun TriviaLobby(g: TriviaGame, url: String?, tick: Int) = Row(Modifier.fillMaxSize()) {
  Column(Modifier.weight(1f)) {
    Text("Trivia Night", style = MaterialTheme.typography.displaySmall)
    Text("Everyone scans the code to play. Questions appear here; you answer A, B, C or D on your phone. The first one in picks the rounds.",
      Modifier.padding(top = 8.dp).fillMaxWidth(0.9f), style = MaterialTheme.typography.bodyLarge, color = Z.Text2)
    val players = remember(tick) { g.standings().map { it.key to it.value.name } }
    Text("Who's in", Modifier.padding(top = 26.dp), style = MaterialTheme.typography.titleMedium)
    if (players.isEmpty()) Text("Nobody yet. Phones need to be on the same Wi-Fi as the TV.", Modifier.padding(top = 6.dp), color = Z.Text2)
    players.forEach { (id, name) ->
      Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        if (id == g.host) Text("  Host", style = MaterialTheme.typography.labelMedium, color = Z.Text2)
      }
    }
    if (players.isNotEmpty()) {
      Text("Rounds", Modifier.padding(top = 26.dp), style = MaterialTheme.typography.titleMedium)
      Text("${g.cats.joinToString(", ") { if (it == "Name That Tune") "$it (${g.music})" else it }}  ·  ${g.perRound} questions each", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = Z.Text2)
      Text("Waiting for ${g.host?.let { g.players[it]?.name } ?: "the host"} to start.", Modifier.padding(top = 18.dp), color = Z.Muted)
    }
    Text("Questions from Open Trivia DB (opentdb.com, CC BY-SA 4.0) and TMDB. Song clips from Deezer, trailers from YouTube.", Modifier.padding(top = 26.dp).fillMaxWidth(0.9f), style = MaterialTheme.typography.labelSmall, color = Z.Muted)
  }
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    if (url == null) Text("Setting up…", color = Z.Text2)
    else {
      Box(Modifier.background(Color.White, Z.Medium).padding(10.dp)) { Qr(url, 260.dp) }
      Text(url.substringBefore("?"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium, color = Z.Muted)
    }
  }
}

@Composable
private fun TriviaQuestion(g: TriviaGame, phase: Phase, tick: Int) {
  val q = g.question ?: return
  val cue = phase == Phase.Cue
  val reveal = phase == Phase.Reveal
  val picks = remember(tick) { g.picks.toMap() }
  val names = remember(tick) { g.players.mapValues { it.value.name } }
  val trailer = q.clip?.youtube != null
  @Composable fun answer(i: Int, modifier: Modifier) = TriviaAnswer(i, q.answers[i], reveal, i == q.correct,
    if (reveal) picks.filterValues { it.choice == i }.keys.mapNotNull { names[it] } else emptyList(), compact = trailer, modifier.alpha(if (cue) 0f else 1f))
  Row(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f)) {
      Row {
        Text("Round ${g.round + 1} of ${g.rounds}  ·  ${q.category}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Z.Text2)
        Text("${g.number + 1} / ${g.of}", style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = Z.Text2)
      }
      val left = if (cue) 1f else if (reveal) 0f else (1f - (System.currentTimeMillis() - g.askedAt).toFloat() / TriviaGame.ANSWER_MS)
      ProgressBar(left, Modifier.padding(top = 10.dp))
      Text(q.text, Modifier.padding(top = if (trailer) 18.dp else 26.dp).fillMaxWidth(0.95f), style = MaterialTheme.typography.headlineSmall.copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading),
        maxLines = 4, overflow = TextOverflow.Ellipsis)
      if (trailer) {
        // The picture first, with the answers stacked beside it at the same height.
        Row(Modifier.padding(top = 18.dp).height(298.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
          Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(Z.Medium).background(Z.Surface), contentAlignment = Alignment.Center) {
            if (cue) Text("Loading the trailer…", color = Z.Text2)
            ClipPlayer(g, q, reveal, Modifier.fillMaxSize())
          }
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) { q.answers.indices.forEach { answer(it, Modifier.fillMaxWidth().weight(1f)) } }
        }
      } else {
        if (q.clip != null) {
          Text(if (cue) "Loading the clip…" else if (reveal) "" else "Playing now. Turn it up if you can't hear it.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge, color = Z.Text2)
          ClipPlayer(g, q, reveal)
        }
        Spacer(Modifier.weight(1f))
        q.answers.indices.chunked(2).forEach { pair ->
          Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { pair.forEach { answer(it, Modifier.weight(1f).height(96.dp)) } }
        }
      }
      Text(if (phase == Phase.Question) "${picks.size} of ${names.size} answered" else "", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelLarge, color = Z.Text2)
    }
    // On the reveal, the title or song the question was about. Its column is kept from the start, so nothing moves when it lands.
    val about = q.about.firstOrNull()
    val song = q.clip?.takeIf { it.track != 0L }
    if (!trailer && (about != null || song != null)) Column(Modifier.padding(start = 32.dp).width(200.dp)) {
      if (reveal) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (about != null) 2f / 3f else 1f).clip(Z.Medium)) { Artwork(if (about != null) img(about.poster, "w342") else song?.art, about?.title ?: song?.title.orEmpty()) }
        Text(about?.title ?: song?.title.orEmpty(), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val under = if (about == null) song?.by.orEmpty() else if (song != null) "“${song.title}”, ${song.by}" else about.year
        if (under.isNotEmpty()) Text(under, style = MaterialTheme.typography.bodySmall, color = Z.Text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

/** One lettered answer. [compact]: the shorter, stacked ones beside a trailer. */
@Composable
private fun TriviaAnswer(i: Int, text: String, reveal: Boolean, correct: Boolean, who: List<String>, compact: Boolean, modifier: Modifier) {
  val right = reveal && correct
  Row(modifier.alpha(if (reveal && !right) 0.4f else 1f).background(if (right) Z.Success.copy(alpha = 0.16f) else Z.Card, Z.Large)
    .then(if (right) Modifier.border(2.dp, Z.Success, Z.Large) else Modifier).padding(horizontal = if (compact) 16.dp else 20.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Text("ABCD"[i].toString(), Modifier.width(if (compact) 36.dp else 44.dp), style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall, color = if (right) Z.Success else Z.Text2)
    Column(Modifier.weight(1f)) {
      Text(text, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
      if (who.isNotEmpty()) Text(who.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Z.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
private fun Standings(g: TriviaGame, modifier: Modifier = Modifier) = Column(modifier) {
  g.standings().take(8).forEachIndexed { i, (_, p) ->
    Row(Modifier.padding(top = 10.dp).width(520.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("${i + 1}", Modifier.width(40.dp), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = Z.Text2)
      Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text("${p.right} right", Modifier.width(100.dp), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = Z.Text2)
      Text("${p.score}", Modifier.width(90.dp), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
  }
}

@Composable
private fun TriviaFinal(store: Store, g: TriviaGame, nav: Nav, again: () -> Unit) {
  val first = remember { FocusRequester() }
  LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
  val winner = g.standings().firstOrNull()?.value
  androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
    item {
      Text(winner?.let { "${it.name} wins Trivia Night" } ?: "Trivia Night", style = MaterialTheme.typography.displaySmall)
      if (g.note.isNotEmpty()) Text(g.note, Modifier.padding(top = 6.dp), color = Z.Text2)
      Standings(g, Modifier.padding(top = 14.dp))
      Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ZButton("Play Again", again, Modifier.focusRequester(first), primary = true)
        ZButton("Done", { nav.back() })
      }
    }
    listOf("From tonight's quiz" to g.quizTitles, "If you liked those" to g.recs).filter { it.second.isNotEmpty() }.forEach { (name, items) ->
      item {
        Text(name, Modifier.padding(top = 30.dp, bottom = 12.dp), style = MaterialTheme.typography.titleMedium)
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
          items(items.size) { i -> PosterCard(store, items[i], Modifier.width(130.dp)) { nav.push(Screen.Title(items[i])) } }
        }
      }
    }
  }
}
