package tv.zylo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TriviaTest {
  @Test fun scoresRightAnswersFasterHigherAndOnlyOnce() {
    val g = TriviaGame()
    g.join("a", "Ann"); g.join("b", "Ben")
    assertEquals("a", g.host)
    g.setup("b", 10, listOf("Film")) // not the host: ignored
    assertEquals(5, g.perRound)
    g.ask(TriviaQ("Q", listOf("w", "r", "w", "w"), 1, "Film"), 0)
    assertTrue(g.answer("a", 1, 0))
    assertFalse(g.answer("a", 2, 1_000)) // locked in
    assertTrue(g.answer("b", 1, TriviaGame.ANSWER_MS))
    assertTrue(g.allAnswered())
    g.reveal()
    assertEquals(1000, g.players["a"]!!.score)
    assertEquals(500, g.players["b"]!!.score)
    assertFalse(g.answer("b", 1, 0)) // too late
    val again = g.again()
    assertEquals(0, again.players["a"]!!.score)
    assertEquals("a", again.host)
  }

  @Test fun readsOpenTriviaDb() {
    val q = TriviaSource.parseOpenTdb(JSONObject("""{"question":"Who%20directed%20%22Jaws%22%3F","correct_answer":"Steven%20Spielberg","incorrect_answers":["A","B","C"]}"""), "Film")
    assertEquals("Who directed \"Jaws\"?", q.text)
    assertEquals("Steven Spielberg", q.answers[q.correct])
    val names = { x: String -> TriviaSource.TITLE_QUOTES.findAll(x).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toList() }
    assertEquals(listOf("Cast Away"), names("What name did Tom Hanks give his volleyball in the film `Cast Away`?"))
    assertEquals(listOf("Alien"), names("Who's the android in 'Alien'?"))
  }

  @Test fun namesThatTune() {
    val o = JSONObject("""{"data":[{"id":1,"title":"Africa (2005 Remaster)","preview":"u","rank":1,"artist":{"name":"Toto"}},{"id":2,"title":"No preview","preview":"","artist":{"name":"X"}},
      {"id":3,"title":"Rude","preview":"u","explicit_lyrics":true,"rank":9,"artist":{"name":"Y"}}]}""")
    assertEquals(listOf("Rude", "Africa"), TriviaClips.songs(o, kids = false).map { it.title })
    assertEquals(listOf("Africa"), TriviaClips.songs(o, kids = true).map { it.title })
    assertEquals("(I've Had) The Time of My Life", TriviaClips.cleanTitle("(I've Had) The Time of My Life"))
    val songs = (1L..12L).map { Song(it, "Song $it", "Artist ${it / 2}", null) }
    val qs = TriviaClips.tunes(songs, 5, Random(1))
    assertEquals(5, qs.size)
    qs.forEach { q -> assertEquals(4, q.answers.map { it.substringAfter(" by ") }.toSet().size); assertTrue(q.answers[q.correct].startsWith(q.clip!!.title + " by")) }
  }

  @Test fun tellsAFilmsSoundtrackFromItsSequels() {
    assertTrue(TriviaClips.isSoundtrackOf("Inception (Music from the Motion Picture)", "Inception"))
    assertTrue(TriviaClips.isSoundtrackOf("Interstellar (Original Motion Picture Soundtrack) [Deluxe Digital Version]", "Interstellar"))
    assertFalse(TriviaClips.isSoundtrackOf("Alien: Covenant (Original Motion Picture Soundtrack)", "Alien"))
    assertFalse(TriviaClips.isSoundtrackOf("Aliens (Original Motion Picture Soundtrack)", "Alien"))
    assertFalse(TriviaClips.isSoundtrackOf("Conscience - Inception (Original Motion Picture Soundtrack)", "Inception"))
  }

  @Test fun theClockWaitsForTheClip() {
    val g = TriviaGame()
    g.join("a", "Ann")
    val old = TriviaQ("Q", listOf("w", "r", "w", "w"), 1, "Trailers", clip = Clip(youtube = "x"))
    val q = TriviaQ("Q", listOf("w", "r", "w", "w"), 1, "Trailers", clip = Clip(youtube = "y"))
    g.cue(old); g.cue(q)
    g.clipIs(old, false) // the last one, late: ignored
    assertEquals(null, g.clip)
    assertFalse(g.answer("a", 1, 0)) // nothing to answer yet
    g.clipIs(q, true)
    assertEquals(true, g.clip)
    g.ask(q, 5_000)
    assertTrue(g.answer("a", 1, 5_000))
    g.reveal()
    assertEquals(1000, g.players["a"]!!.score)
  }

  @Test fun writesQuestionsFromTitles() {
    val pool = (0 until 12).map { Item(if (it % 2 == 0) "movie" else "tv", it, "Title $it", "/p", null, "A long enough overview of Title $it that runs past sixty characters easily.", "${1990 + it}") }
    val qs = TriviaSource.written(pool, 6, Random(1))
    assertEquals(6, qs.size)
    qs.forEach { assertEquals(4, it.answers.size); assertTrue(it.correct in 0..3); assertTrue(it.about.isNotEmpty()) }
    assertFalse(qs.any { q -> q.text.startsWith("Which movie") && q.about[0].title in q.text })
  }
}
