package app.marmalade.tts.preprocessing

import app.marmalade.tts.preprocessing.UserPronunciations.Entry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reading a pronunciation list out of a file the user picked.
 *
 * Two shapes, both accepted, because people keep these lists by hand and in
 * other tools:
 *
 * ```json
 * { "Hermione": "Her-my-oh-nee", "Worcester": "Wuster", "Chapter": "" }
 * ```
 * ```json
 * [ {"word": "Hermione", "replacement": "Her-my-oh-nee"},
 *   {"word": "Chapter",    "replacement": ""} ]
 * ```
 *
 * and a plain text list, one `word => replacement` per line — the same form the
 * app stores, so a saved list can be edited in a text editor and imported back.
 *
 * Tolerant on purpose: a malformed entry is skipped, never thrown, and an empty
 * replacement is kept — that is the "remove this word" case, not a mistake.
 * org.json rather than a new dependency, matching the project's precedent
 * ([app.marmalade.tts.audio.EffectBlockJson]).
 */
object PronunciationFile {

    /** Parse [raw] as JSON, falling back to the line format. Never throws. */
    fun parse(raw: String): List<Entry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val fromJson = runCatching { parseJson(trimmed) }.getOrNull()
        if (fromJson != null && fromJson.isNotEmpty()) return fromJson
        return UserPronunciations.parse(raw)
    }

    private fun parseJson(raw: String): List<Entry> = when (raw.first()) {
        '{' -> fromObject(JSONObject(raw))
        '[' -> fromArray(JSONArray(raw))
        else -> emptyList()
    }

    /** `{"word": "say as", …}` */
    private fun fromObject(obj: JSONObject): List<Entry> =
        obj.keys().asSequence()
            .mapNotNull { key ->
                val word = key.trim()
                if (word.isEmpty()) null else Entry(word, obj.optString(key, "").trim())
            }
            .toList()

    /** `[{"word": …, "replacement": …}, …]`, also accepting `["word", "say as"]` pairs. */
    private fun fromArray(arr: JSONArray): List<Entry> {
        val out = ArrayList<Entry>(arr.length())
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is JSONObject -> {
                    val word = (item.optString("word", item.optString("term", ""))).trim()
                    if (word.isNotEmpty()) {
                        out += Entry(word, item.optString("replacement", item.optString("sayAs", "")).trim())
                    }
                }
                is JSONArray -> {
                    if (item.length() >= 1) {
                        val word = item.optString(0, "").trim()
                        if (word.isNotEmpty()) {
                            out += Entry(word, item.optString(1, "").trim())
                        }
                    }
                }
                else -> Unit
            }
        }
        return out
    }
}
