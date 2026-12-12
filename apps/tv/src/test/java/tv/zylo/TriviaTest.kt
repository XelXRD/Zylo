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

  @Test fun writesQuestionsFromTitles() {
    val pool = (0 until 12).map { Item(if (it % 2 == 0) "movie" else "tv", it, "Title $it", "/p", null, "A long enough overview of Title $it that runs past sixty characters easily.", "${1990 + it}") }
    val qs = TriviaSource.written(pool, 6, Random(1))
    assertEquals(6, qs.size)
    qs.forEach { assertEquals(4, it.answers.size); assertTrue(it.correct in 0..3); assertTrue(it.about.isNotEmpty()) }
    assertFalse(qs.any { q -> q.text.startsWith("Which film") && q.about[0].title in q.text })
  }
}
