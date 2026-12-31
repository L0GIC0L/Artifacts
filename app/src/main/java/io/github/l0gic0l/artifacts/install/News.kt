package io.github.l0gic0l.artifacts.install

private val LINK = Regex("""\[([^\]]+)]\([^)]*\)""")
private val ITEM = Regex("""^\s*[-*•]\s+""")

/**
 * What is new, out of the text of a release: its paragraphs and "• " points without Markdown, up to where it goes on
 * about how to install the APK, which this app does by itself.
 */
fun whatIsNew(body: String?): List<String> {
    val out = mutableListOf<String>()
    // Lines are often wrapped, so one goes on with the last unless something new starts.
    var fresh = true
    for (line in body.orEmpty().lines().takeWhile { !it.trimStart().startsWith("**To install", ignoreCase = true) }) {
        val point = ITEM.containsMatchIn(line)
        val title = line.startsWith("#")
        val text = line.replace(ITEM, "").trim().trimStart('#').replace(LINK, "$1").replace("**", "").replace("`", "").trim()
        when {
            text.isEmpty() -> fresh = true
            fresh || point || title -> { out += if (point) "• $text" else text; fresh = title }
            else -> out[out.lastIndex] += " $text"
        }
    }
    return out
}
