package fi.jommi.rivi

/** Split keeps the newest item in the feature. Browsing the other four never reorders them. */
internal object SplitModel {
    const val ROWS = 4
    data class Details(val source: String, val code: String, val remaining: String, val progress: Float) {
        fun facts(finish: String): String = listOf(code, remaining, finish).filter(String::isNotBlank).joinToString("  ·  ")
    }

    fun details(program: Program?): Details {
        if (program == null) return Details("", "", "", 0f)
        val text = ProgramPresentation.from(program)
        val code = AfterHoursModel.episodeLabel(program).ifBlank {
            program.releaseYear.takeIf { it in 1900..2200 }?.toString().orEmpty()
        }
        return Details(text.source.trim().replace('\n', ' ').replace('\r', ' '), code,
            text.remaining.takeIf { program.resume }.orEmpty(), if (program.resume) program.progress else 0f)
    }

    // Map the eight visible app positions to the nearest of three shortcut centers.
    fun pinAbove(app: Int, wide: Int?): Int {
        val unit = 1f / if (wide == null) 3f else 3.42f
        val x = (app.coerceIn(0, 7) + .5f) / 8f
        return when {
            x < unit * (if (wide == 0) 1.42f else 1f) -> 0
            x < unit * (if (wide == 0 || wide == 1) 2.42f else 2f) -> 1
            else -> 2
        }
    }
}
