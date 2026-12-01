package app.marmalade.tts.data

import app.marmalade.tts.data.db.VoiceBlend
import app.marmalade.tts.data.db.VoiceMeta

/**
 * Static catalog of the Kokoro v1.0 voices, served by the direct-ORT
 * `KokoroDirectEngine`: the 53 speakers of the bundle's `voices.bin`, of
 * which the app offers all but [retiredVoices].
 *
 * Voice naming convention (upstream `hexgrad/Kokoro-82M` v1.0):
 *   First letter (region/language):
 *     a = American English   b = British English   e = Spanish
 *     f = French             h = Hindi              i = Italian
 *     j = Japanese           p = Brazilian Portuguese  z = Mandarin
 *   Second letter (gender): f = female, m = male
 *   Trailing tag: upstream speaker handle (e.g. `af_bella`, `jm_kumo`)
 */
object KokoroDirectVoiceCatalog {

    const val ENGINE = "kokoro-direct-v1_0"
    const val SAMPLE_RATE = 24000

    /**
     * Voice ID used when the system requests "any voice" for en-US.
     * `af_bella` is the highest-rated American-English voice upstream.
     */
    const val DEFAULT_VOICE_ID = "kokoro-direct-v1_0:af_bella"

    fun voiceId(voiceKey: String): String = "$ENGINE:$voiceKey"

    /**
     * Voices the app no longer offers (retired id → replacement id), applied
     * on every start by [migrateRetiredVoices] and by system TTS to a request
     * that names one. `af_sky` went in 1.2 (issue #2) for `af_heart`, another
     * American English female voice. Its `voices.bin` row stays (the bundle
     * is unchanged); [liveVoiceKey] keeps the engine from ever speaking it.
     */
    val retiredVoices: Map<String, String> = mapOf(voiceId("af_sky") to voiceId("af_heart"))

    // ------------------------------------------------------------------
    // Blend tables — declared BEFORE `speakerVoices` on purpose.
    //
    // `speakerVoices` initializes by calling `seed()`, which asks
    // `languageFor`/`genderFor` for each voice. Those resolve a voice's
    // language through `speakerKeyFor` → `blendStatsParent` → `partsOf`,
    // which reads the maps below. Declared after `speakerVoices`, they
    // would still be null while it initializes, and the object's
    // initializer would throw ExceptionInInitializerError — taking every
    // voice lookup in the app down with it.
    // ------------------------------------------------------------------
    /**
     * Blended voices: weights over existing speaker keys, normalised when used.
     * `af_mynicole` is Kokoro's own `0.3 * af_nicole + 0.7 * af_bella`, the same
     * arithmetic the desktop tooling allows with `.pt` files — applied here to
     * the `voices.bin` style rows instead of to tensors on disk.
     */
    val blends: Map<String, Map<String, Float>> = mapOf(
        "af_mynicole" to mapOf("af_nicole" to 0.3f, "af_bella" to 0.7f),
        "af_nicole_strong" to mapOf("af_nicole" to 0.7f, "af_bella" to 0.3f),
        "af_nicole_medium" to mapOf("af_nicole" to 0.5f, "af_bella" to 0.5f),
        "bf_ember" to mapOf("bf_emma" to 0.5f, "bf_alice" to 0.5f),
        // Diagnostic: one parent at full weight, so it must sound exactly like
        // `af_bella`. If it does, the blend path works; if it is static too, the
        // path itself is wrong and mixing at runtime is not the way.
        "af_bellaclone" to mapOf("af_bella" to 1.0f),
    )

    /**
     * Blends the user created in the app, keyed like [blends] and resolved the
     * same way. Kept separate from [blends] because that one is a `val`
     * built at class-load time and this one changes at runtime: the
     * application-scoped collector in [app.marmalade.tts.MarmaladeTtsApplication]
     * replaces it whenever the `voice_blend` table changes.
     *
     * `@Volatile` because synthesis reads it on the service thread while the
     * collector writes it on IO — the reference swap is atomic, so a reader
     * sees either the whole old map or the whole new one.
     */
    @Volatile
    private var userBlends: Map<String, Map<String, Float>> = emptyMap()

    /**
     * The one blend the editor is auditioning, not saved yet. Separate from
     * [userBlends] so the collector's next emission can't wipe a draft the
     * user is still adjusting.
     */
    @Volatile
    private var draftBlend: Pair<String, Map<String, Float>>? = null

    /**
     * All 53 Kokoro v1.0 voices, in the exact order Sherpa-ONNX's
     * `voices.bin` packs them (see `scripts/kokoro/v1.0/generate_voices_bin.py`
     * in the sherpa-onnx repo). The list index is the speaker ID passed
     * into `voices.bin` row lookup, so this must stay in lockstep with
     * the bundled binary: a retired voice stays here. `sortOrder` is the
     * speaker index.
     */
    private val speakerVoices: List<VoiceMeta> = listOf(
        // 0–10  American female
        seed("af_alloy"),
        seed("af_aoede"),
        seed("af_bella"),
        seed("af_heart"),
        seed("af_jessica"),
        seed("af_kore"),
        seed("af_nicole"),
        seed("af_nova"),
        seed("af_river"),
        seed("af_sarah"),
        seed("af_sky"),
        // 11–19  American male
        seed("am_adam"),
        seed("am_echo"),
        seed("am_eric"),
        seed("am_fenrir"),
        seed("am_liam"),
        seed("am_michael"),
        seed("am_onyx"),
        seed("am_puck"),
        seed("am_santa"),
        // 20–23  British female
        seed("bf_alice"),
        seed("bf_emma"),
        seed("bf_isabella"),
        seed("bf_lily"),
        // 24–27  British male
        seed("bm_daniel"),
        seed("bm_fable"),
        seed("bm_george"),
        seed("bm_lewis"),
        // 28–29  Spanish (f + m)
        seed("ef_dora"),
        seed("em_alex"),
        // 30  French female
        seed("ff_siwis"),
        // 31–34  Hindi (f + m)
        seed("hf_alpha"),
        seed("hf_beta"),
        seed("hm_omega"),
        seed("hm_psi"),
        // 35–36  Italian (f + m)
        seed("if_sara"),
        seed("im_nicola"),
        // 37–41  Japanese (f + m)
        seed("jf_alpha"),
        seed("jf_gongitsune"),
        seed("jf_nezumi"),
        seed("jf_tebukuro"),
        seed("jm_kumo"),
        // 42–44  Brazilian Portuguese (f + m)
        seed("pf_dora"),
        seed("pm_alex"),
        seed("pm_santa"),
        // 45–48  Mandarin female
        seed("zf_xiaobei"),
        seed("zf_xiaoni"),
        seed("zf_xiaoxiao"),
        seed("zf_xiaoyi"),
        // 49–52  Mandarin male
        seed("zm_yunjian"),
        seed("zm_yunxi"),
        seed("zm_yunxia"),
        seed("zm_yunyang"),
    ).mapIndexed { i, v -> v.copy(sortOrder = i) }

    /** Replace the user-created blend set. Called by the `voice_blend` collector. */
    fun setUserBlends(blends: Map<String, Map<String, Float>>) {
        userBlends = blends
    }

    /** Keys of the user-created blends currently known. */
    fun userBlendKeys(): Set<String> = userBlends.keys

    /** Register [parts] under [voiceKey] for an audition; see [clearDraftBlend]. */
    fun setDraftBlend(voiceKey: String, parts: List<Pair<String, Float>>) {
        draftBlend = voiceKey to parts.toMap()
    }

    /** Drop the auditioned blend. Never touches saved ones. */
    fun clearDraftBlend() {
        draftBlend = null
    }

    /**
     * A blend's weights, whichever kind it is: a shipped preset, a user blend,
     * or the editor's unsaved draft. Null for a plain speaker — the engine uses
     * that to tell the two paths apart.
     */
    private fun partsOf(voiceKey: String): Map<String, Float>? =
        blends[voiceKey] ?: userBlends[voiceKey]
            ?: draftBlend?.takeIf { it.first == voiceKey }?.second

    /** Whether [voiceKey] is a blend rather than a speaker in `voices.bin`. */
    fun isBlend(voiceKey: String): Boolean = partsOf(voiceKey) != null

    /** Parent keys of a blend with their weights, or null when it is not one. */
    fun blendParts(voiceKey: String): List<Pair<String, Float>>? =
        partsOf(voiceKey)?.map { (key, weight) -> key to weight }

    /**
     * The parent a blend borrows its generator statistics from: the heaviest one.
     *
     * Those tables are fitted coefficients, not averages — `var` is a linear model
     * over pause fraction and length and the gain is `scale / sqrt(var + eps)`.
     * Mixing two voices' coefficients can cancel `var` towards zero, which blows
     * the gain up and renders full-scale static, so a blend takes one parent's
     * table whole.
     */
    fun blendStatsParent(voiceKey: String): String? =
        partsOf(voiceKey)?.maxByOrNull { it.value }?.key

    /**
     * The speaker a voice's language, espeak voice and gender come from: a
     * blend's heaviest parent (the same one it takes generator statistics
     * from, so a blend never mixes "sounds like Nicole" with "phonemized as
     * Hindi"), or the voice itself when it is a plain speaker.
     */
    private fun speakerKeyFor(voiceKey: String): String =
        blendStatsParent(voiceKey) ?: voiceKey

    /**
     * Where a user blend's `sortOrder` starts: after every speaker and every
     * shipped preset, so the picker lists blends last. [existingCount] keeps
     * two blends created in the same session from sharing a position.
     */
    fun nextUserBlendSortOrder(existingCount: Int): Int =
        speakerVoices.size + blends.size + existingCount

    /**
     * The picker row for a user-created blend, built from its stored definition.
     *
     * [VoiceBlend.name] becomes the display name verbatim (no flag emoji — the
     * user named it), while language and gender come from the dominant parent
     * through [languageFor] / [genderFor], so a `af_bella` + `hf_alpha` blend
     * declared as 70/30 is an English voice phonemized as English.
     */
    fun voiceMetaFor(blend: VoiceBlend): VoiceMeta = VoiceMeta(
        id = voiceId(blend.voiceKey),
        engine = ENGINE,
        displayName = blend.name,
        languageCode = languageFor(blend.voiceKey) ?: "en-US",
        sampleRate = SAMPLE_RATE,
        gender = genderFor(blend.voiceKey),
        isInstalled = false,
        sortOrder = blend.sortOrder,
    )

    /**
     * Blend entries for the picker. Deliberately NOT part of [voices]: that list
     * is the speaker table, and the app's contracts depend on "every offered
     * voice has a `voices.bin` row whose index is its sortOrder". The seeder
     * upserts both lists.
     */
    val blendVoices: List<VoiceMeta> = blends.map { (key, parts) ->
        val first = parts.keys.first()
        val mix = parts.values.joinToString("/") { "${(it * 100).toInt()}" }
        VoiceMeta(
            id = voiceId(key),
            engine = ENGINE,
            displayName = "${prettyName(key)} ($mix)",
            languageCode = languageFor(first) ?: "en-US",
            sampleRate = SAMPLE_RATE,
            gender = genderFor(first),
            isInstalled = false,
            sortOrder = speakerVoices.size + blends.keys.indexOf(key),
        )
    }

    /** The voices the app offers: every speaker but [retiredVoices]. */
    val voices: List<VoiceMeta> = speakerVoices.filter { it.id !in retiredVoices }

    /**
     * Map a raw voice key (the `af_bella` part of the voice id — NOT the
     * flagged displayName) to its speaker index in `voices.bin`.
     * O(1) HashMap lookup — the previous linear `indexOfFirst` paid
     * O(53) per `runInference` call. Returns -1 for unknown keys.
     */
    fun speakerIdFor(voiceKey: String): Int =
        SPEAKER_INDEX[voiceKey] ?: -1

    /** Pre-built key→index map; built once at class-load time. */
    private val SPEAKER_INDEX: Map<String, Int> =
        speakerVoices.mapIndexed { i, v -> v.id.substringAfter(':') to i }.toMap()

    /**
     * The raw key the engine speaks a request for [voiceKey] with: its
     * replacement when it is retired ([retiredVoices]), else itself.
     */
    fun liveVoiceKey(voiceKey: String): String =
        retiredVoices[voiceId(voiceKey)]?.substringAfter(':') ?: voiceKey

    /**
     * UI label for a raw voice key: flag + capitalized speaker handle,
     * `"af_bella"` → `"🇺🇸 Bella"`, `"jm_kumo"` → `"🇯🇵 Kumo"`. The raw
     * key stays in the voice id and everywhere machinery-facing
     * ([speakerIdFor], espeak/lang routing, `voices.bin` indexing).
     */
    fun prettyName(voiceKey: String): String {
        val flag = when (voiceKey.firstOrNull()) {
            'a' -> "🇺🇸"
            'b' -> "🇬🇧"
            'e' -> "🇪🇸"
            'f' -> "🇫🇷"
            'h' -> "🇮🇳"
            'i' -> "🇮🇹"
            'j' -> "🇯🇵"
            'p' -> "🇧🇷"
            'z' -> "🇨🇳"
            else -> return voiceKey
        }
        return "$flag ${bareName(voiceKey)}"
    }

    /**
     * The speaker handle alone, `"am_adam"` → `"Adam"` — for surfaces like
     * the alias card subtitle where the flag would be noise.
     */
    fun bareName(voiceKey: String): String =
        voiceKey.substringAfter('_', voiceKey)
            .replaceFirstChar { it.uppercase() }

    /** Gender derivation from Kokoro voice-key second character (`f` / `m`). */
    fun genderFor(voiceKey: String): String? {
        val key = speakerKeyFor(voiceKey)
        return when {
            key.length < 2 -> null
            key[1] == 'f' -> "female"
            key[1] == 'm' -> "male"
            else -> null
        }
    }

    /** Natural BCP-47 language from Kokoro voice-key first character. */
    fun languageFor(voiceKey: String): String? {
        val key = speakerKeyFor(voiceKey)
        if (key.isEmpty()) return null
        return when (key[0]) {
            'a' -> "en-US"
            'b' -> "en-GB"
            'e' -> "es-ES"
            'f' -> "fr-FR"
            'h' -> "hi-IN"
            'i' -> "it-IT"
            'j' -> "ja-JP"
            'p' -> "pt-BR"
            'z' -> "zh-CN"
            else -> null
        }
    }

    /**
     * Per-voice espeak language code. American/British map to upstream
     * `en-us`/`en-gb`; non-English voices use their language's espeak
     * code, including Hindi — espeak-ng 1.52 ships a working `hi` voice
     * and `hi_dict`, both of which are in the bundle. Codes whose espeak
     * voice FILE is named differently (`fr-fr`, `en-gb`) are mapped by
     * `EspeakPhonemizer.normalizeVoice` before reaching `SetVoiceByName`.
     *
     * Mandarin (`z*`) maps to `en-us`, NOT `cmn`: KokoroDirect phonemizes
     * Han characters through `lexicon-zh.txt` (misaki+pypinyin pre-baked),
     * not espeak — espeak-cmn produces broken IPA for the model. The espeak
     * voice is only used for the non-CJK fragments in mixed text (Latin
     * loanwords, numbers), where en-us is the right reading.
     */
    fun espeakVoiceFor(voiceKey: String): String {
        val key = speakerKeyFor(voiceKey)
        if (key.isEmpty()) return "en-us"
        return when (key[0]) {
            'a' -> "en-us"
            'b' -> "en-gb"
            'e' -> "es"
            'f' -> "fr-fr"
            'h' -> "hi"
            'i' -> "it"
            'j' -> "ja"
            'p' -> "pt-br"
            'z' -> "en-us"  // see kdoc — zh goes through lexicon-zh, not espeak
            else -> "en-us"
        }
    }

    private fun seed(name: String): VoiceMeta = VoiceMeta(
        id = voiceId(name),
        engine = ENGINE,
        displayName = prettyName(name),
        languageCode = languageFor(name)
            ?: error("Unsupported voice key prefix in catalog: '$name'"),
        sampleRate = SAMPLE_RATE,
        gender = genderFor(name),
        isInstalled = false,
    )
}
