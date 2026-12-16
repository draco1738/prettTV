package fi.jommi.rivi

import org.json.JSONObject
import java.io.InterruptedIOException

/** A syntactically valid HTTP 200 error page must not replace a usable offline response. */
internal object CatalogPayload {
    fun show(body: String, expectedId: Int): JSONObject = JSONObject(body).also { show ->
        require(show.optInt("id") == expectedId && !(show.opt("name") as? String).isNullOrBlank())
    }

    fun cinemeta(body: String): JSONObject = JSONObject(body).also { catalog ->
        val rows = requireNotNull(catalog.optJSONArray("metas"))
        // An explicitly empty result is valid. A nonempty but entirely unusable feed is not.
        require(rows.length() == 0 || (0 until minOf(rows.length(), 100)).any { index ->
            val row = rows.optJSONObject(index) ?: return@any false
            imdb.matches(row.optString("id")) && !(row.opt("name") as? String).isNullOrBlank()
        })
    }

    private val imdb = Regex("tt[0-9]{5,12}")
}

/** Old and newly created Home repositories share cache paths. Only their workers take this lock. */
internal object CatalogWriteGate {
    @Synchronized fun <T> commit(current: () -> Boolean, write: () -> T): T {
        if (!current()) throw InterruptedIOException("Catalog refresh superseded")
        return write()
    }
}
