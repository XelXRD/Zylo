package tv.zylo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows are rebuilt from their ids (pinned to Home), and pins are kept per profile. */
class MyListsTest {
  private fun store() = HashMap<String, Mem>().let { files -> Store { files.getOrPut(it) { Mem() } } }

  @Test fun rowIds() {
    val s = store()
    listOf("trakt:show:watchlist", "trakt:movie:watched/weekly", "list:me:123", "public:456", "anime:anilist:watching").forEach {
      assertNotNull(it, ListRows.spec(s, it, "Row"))
      assertEquals(it, ListRows.spec(s, it, "Row")!!.pin!!.id)
    }
    listOf("trakt:people:x", "list:me", "nonsense", "").forEach { assertNull(it, ListRows.spec(s, it, "Row")) }
  }

  @Test fun pins() {
    val s = store()
    val a = HomePin("list:me:1", "Horror")
    val b = HomePin("trakt:show:trending", "Series · Trending")
    HomePins.set(s, a, true)
    HomePins.set(s, b, true)
    HomePins.set(s, a, true) // pinning again doesn't duplicate
    assertEquals(listOf("list:me:1", "trakt:show:trending"), HomePins.all(s).map { it.id })
    assertEquals(listOf("Horror", "Series · Trending"), HomePins.specs(s).map { it.title })
    HomePins.set(s, a, false)
    assertFalse(HomePins.has(s, a.id))
    assertTrue(HomePins.has(s, b.id))
  }
}
