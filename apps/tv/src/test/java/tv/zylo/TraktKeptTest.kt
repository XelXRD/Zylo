package tv.zylo

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** My Lists' saved Trakt rows: reused while unchanged, fetched again when changed, and a partial fetch is carried on next time. */
class TraktKeptTest {
  @Test fun keptRows() {
    val dir = kotlin.io.path.createTempDirectory("kept").toFile()
    Trakt.keptRoot = { dir }
    val store = HashMap<String, Mem>().let { files -> Store { files.getOrPut(it) { Mem() } } }
    var fetches = 0
    var passedOld: JSONArray? = null
    fun get(stamp: String?, complete: Boolean = true) = Trakt.kept(store, "row", stamp) { old -> fetches++; passedOld = old; JSONArray().put(fetches) to complete }.getInt(0)

    assertEquals(1, get("a", complete = false)) // partly failed: saved, but without its stamp
    assertEquals(2, get("a"))                   // so the same stamp fetches again...
    assertEquals(1, passedOld!!.getInt(0))      // ...carrying on from what was saved
    assertEquals(2, get("a"))                   // complete: reused, no fetch
    assertEquals(2, get(null))                  // Trakt unreachable: the saved row
    assertEquals(3, get("b"))                   // Trakt says it changed: fetched again
    assertEquals(3, fetches)
    dir.deleteRecursively()
  }
}
