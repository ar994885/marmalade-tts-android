package app.marmalade.tts.data

/**
 * Encoding, validation and naming for user-created blends.
 *
 * Pure Kotlin on purpose: no Room, no org.json, no Android — so the codec and
 * the rules can be unit-tested on a plain JVM (`BlendSpecTest`), which is the
 * only place a mistake in them would be caught before an APK is built.
 *
 * A blend's parent weights do not need to sum to 1: the engine divides by the
 * total when it mixes (`KokoroDirectEngine.fillBlendStyleScratch`), so
 * `0.7 / 0.3` and `7 / 3` speak identically. Weights are only ever positive;
 * a zero or negative parent would be silently dropped by that division and the
 * user would hear something other than what the sliders showed.
 */
object BlendSpec {

    /** Fewest parents a blend may have — a one-parent blend is just a voice. */
    const val MIN_PARENTS = 2

    /** Most parents a blend may have. Each extra parent is another slider. */
    const val MAX_PARENTS = 4

    /**
     * Prefix of every user-created blend key.
     *
     * `my_` is deliberate: no Kokoro speaker key starts with `m` followed by
     * `y`, so a user blend can never collide with a `voices.bin` row, and
     * [KokoroDirectVoiceCatalog.prettyName]'s region lookup doesn't mistake
     * it for a real language prefix.
     */
    const val KEY_PREFIX = "my_"

    /**
     * Key used by the editor for the not-yet-saved blend it previews.
     *
     * The double underscore is deliberate: [keyFor] builds `my_` + a slug that
     * never contains `__`, so no blend a user can name will ever collide with
     * this. With a single underscore, a blend called "Preview" would mint
     * `my_preview` and the saved blend would shadow every audition.
     */
    const val PREVIEW_KEY = "my__preview"

    private const val PAIR_SEP = '|'
    private const val KEY_SEP = ':'
    private const val MAX_SLUG = 24

    /** Why a draft blend can't be saved. The editor maps each to a string. */
    enum class Error {
        NameBlank,
        TooFewParents,
        TooManyParents,
        DuplicateParent,
        NotASpeaker,
        BlendParent,
        BadWeight,
    }

    /** `[("af_bella", 0.7f)]` → `"af_bella:0.7"`. Inverse of [decode]. */
    fun encode(parts: List<Pair<String, Float>>): String =
        parts.joinToString(PAIR_SEP.toString()) { (key, weight) -> "$key$KEY_SEP$weight" }

    /**
     * Parse a stored spec. Returns an empty list — never throws — for a
     * missing, empty or corrupt one: a bad row is a system boundary (an
     * interrupted write, a hand-edited database), and it must degrade to
     * "this blend has no parents" rather than crash the engine mid-synthesis.
     *
     * Speaker keys never contain `:` or `|`, which is what makes this
     * unambiguous; [splitKey] below is the guard that keeps it true.
     */
    fun decode(spec: String): List<Pair<String, Float>> {
        if (spec.isBlank()) return emptyList()
        val out = ArrayList<Pair<String, Float>>(MAX_PARENTS)
        for (chunk in spec.split(PAIR_SEP)) {
            if (chunk.isBlank()) continue
            val at = chunk.lastIndexOf(KEY_SEP)
            if (at <= 0 || at == chunk.lastIndex) return emptyList()
            val key = chunk.substring(0, at)
            val weight = chunk.substring(at + 1).toFloatOrNull() ?: return emptyList()
            if (!weight.isFinite() || weight <= 0f) return emptyList()
            out += key to weight
        }
        return out
    }

    /** Sum of the weights; 0 when there are none. */
    fun total(parts: List<Pair<String, Float>>): Float =
        parts.sumOf { it.second.toDouble() }.toFloat()

    /**
     * [parts] as percentages of their total, in the same order — what the
     * picker's subtitle and the editor's sliders show. Falls back to an even
     * split when the total is not positive, so a display can never divide by
     * zero.
     */
    fun percentages(parts: List<Pair<String, Float>>): List<Int> {
        if (parts.isEmpty()) return emptyList()
        val total = total(parts)
        if (total <= 0f || !total.isFinite()) {
            return parts.map { 100 / parts.size }
        }
        return parts.map { (it.second / total * 100f).toInt() }
    }

    /**
     * The heaviest parent — the one whose generator statistics, language,
     * espeak voice and gender the blend borrows.
     *
     * Ties go to the earlier parent, matching `Map.maxByOrNull`'s behaviour in
     * the catalog so a blend behaves the same before and after it is saved.
     */
    fun dominant(parts: List<Pair<String, Float>>): String? =
        parts.maxByOrNull { it.second }?.first

    /** Whether [voiceKey] is the shape of a user-created blend key. */
    fun isUserBlendKey(voiceKey: String): Boolean = voiceKey.startsWith(KEY_PREFIX)

    /**
     * `"Warm Narrator"` → `"warm_narrator"`: lowercase ASCII letters and
     * digits, everything else collapsed to a single `_`, trimmed of leading
     * and trailing underscores, capped at [MAX_SLUG] characters. A name with
     * nothing usable in it (e.g. `"हिंदी"`) slugs to `"blend"`, and
     * [keyFor] disambiguates.
     */
    fun slug(name: String): String {
        val sb = StringBuilder()
        for (c in name.lowercase()) {
            when {
                c in 'a'..'z' || c in '0'..'9' -> sb.append(c)
                else -> if (sb.isNotEmpty() && sb.last() != '_') sb.append('_')
            }
        }
        val trimmed = sb.toString().trim('_').take(MAX_SLUG).trim('_')
        return trimmed.ifEmpty { "blend" }
    }

    /**
     * A free blend key for [name], avoiding every key in [taken] (speakers,
     * built-in presets and other blends) by appending `_2`, `_3`, … — so two
     * blends called "Warm Narrator" can coexist and neither shadows a speaker.
     */
    fun keyFor(name: String, taken: Collection<String>): String {
        val base = KEY_PREFIX + slug(name)
        if (base !in taken) return base
        var n = 2
        while ("${base}_$n" in taken) n++
        return "${base}_$n"
    }

    /**
     * The reason [parts] can't be saved under [name], or null when they can.
     *
     * [isSpeaker] and [isBlend] are injected rather than read from the catalog
     * so this stays pure Kotlin — the repository passes the catalog's
     * `speakerIdFor(..) >= 0` and `isBlend(..)`.
     */
    fun validate(
        name: String,
        parts: List<Pair<String, Float>>,
        isSpeaker: (String) -> Boolean,
        isBlend: (String) -> Boolean,
    ): Error? {
        if (name.isBlank()) return Error.NameBlank
        if (parts.size < MIN_PARENTS) return Error.TooFewParents
        if (parts.size > MAX_PARENTS) return Error.TooManyParents
        if (parts.map { it.first }.toSet().size != parts.size) return Error.DuplicateParent
        for ((key, weight) in parts) {
            if (!weight.isFinite() || weight <= 0f) return Error.BadWeight
            // A blend of a blend would recurse through the registry with no
            // cycle check, so the parents must be plain speakers.
            if (isBlend(key)) return Error.BlendParent
            if (!isSpeaker(key)) return Error.NotASpeaker
        }
        return null
    }
}
