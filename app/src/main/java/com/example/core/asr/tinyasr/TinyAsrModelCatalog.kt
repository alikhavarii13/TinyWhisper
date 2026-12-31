package com.example.core.asr.tinyasr

/**
 * Official downloadable INT4 Zipformer language packs from Telegram's TinyASR repository
 * (`https://huggingface.co/TelegramMessenger/TinyASR`).
 *
 * Byte sizes match the official Hugging Face repository metadata. All packs are Apache 2.0
 * data files (`.tzf.gz`) — zero executable code is ever downloaded at runtime.
 */
object TinyAsrModelCatalog {
    const val REPO_BASE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models"

    val allPacks: List<TinyAsrPackInfo> = listOf(
        TinyAsrPackInfo(
            id = "en-ru-uk",
            fileName = "en-ru-uk.tzf.gz",
            title = "English · Russian · Ukrainian",
            languages = "EN, RU, UK",
            langCodes = listOf("en", "ru", "uk"),
            compressedBytes = 33_400_935L,
            isBuiltInDefault = true
        ),
        TinyAsrPackInfo(
            id = "en-es-it-pt",
            fileName = "en-es-it-pt.tzf.gz",
            title = "Spanish · Italian · Portuguese",
            languages = "ES, IT, PT",
            langCodes = listOf("es", "it", "pt"),
            compressedBytes = 32_201_841L
        ),
        TinyAsrPackInfo(
            id = "fr-de",
            fileName = "fr-de.tzf.gz",
            title = "French · German",
            languages = "FR, DE",
            langCodes = listOf("fr", "de"),
            compressedBytes = 32_274_593L
        ),
        TinyAsrPackInfo(
            id = "en-fa",
            fileName = "en-fa.tzf.gz",
            title = "English · Persian (Farsi)",
            languages = "EN, FA",
            langCodes = listOf("en", "fa"),
            compressedBytes = 30_111_631L
        ),
        TinyAsrPackInfo(
            id = "fa",
            fileName = "fa.tzf.gz",
            title = "Persian (Farsi)",
            languages = "FA",
            langCodes = listOf("fa"),
            compressedBytes = 35_815_690L
        ),
        TinyAsrPackInfo(
            id = "ar",
            fileName = "ar.tzf.gz",
            title = "Arabic (MSA + Dialects)",
            languages = "AR",
            langCodes = listOf("ar"),
            compressedBytes = 31_288_180L
        ),
        TinyAsrPackInfo(
            id = "tr-az",
            fileName = "tr-az.tzf.gz",
            title = "Turkish · Azerbaijani",
            languages = "TR, AZ",
            langCodes = listOf("tr", "az"),
            compressedBytes = 31_313_496L
        ),
        TinyAsrPackInfo(
            id = "ku",
            fileName = "ku.tzf.gz",
            title = "Kurdish (Kurmanji · Sorani)",
            languages = "KU",
            langCodes = listOf("ku-Kurmanji", "ku-Sorani"),
            compressedBytes = 36_787_158L
        ),
        TinyAsrPackInfo(
            id = "hi-mr-ur",
            fileName = "hi-mr-ur.tzf.gz",
            title = "Hindi · Marathi · Urdu",
            languages = "HI, MR, UR",
            langCodes = listOf("hi", "mr", "ur"),
            compressedBytes = 31_845_582L
        ),
        TinyAsrPackInfo(
            id = "ja",
            fileName = "ja.tzf.gz",
            title = "Japanese",
            languages = "JA",
            langCodes = listOf("ja"),
            compressedBytes = 38_764_152L
        ),
        TinyAsrPackInfo(
            id = "ko",
            fileName = "ko.tzf.gz",
            title = "Korean",
            languages = "KO",
            langCodes = listOf("ko"),
            compressedBytes = 37_771_646L
        ),
        TinyAsrPackInfo(
            id = "zh",
            fileName = "zh.tzf.gz",
            title = "Chinese (Mandarin)",
            languages = "ZH",
            langCodes = listOf("zh-Hans", "zh-Hant"),
            compressedBytes = 37_248_428L
        ),
        TinyAsrPackInfo(
            id = "yue",
            fileName = "yue.tzf.gz",
            title = "Cantonese",
            languages = "YUE",
            langCodes = listOf("yue"),
            compressedBytes = 39_728_127L
        ),
        TinyAsrPackInfo(
            id = "pl-cs-sk",
            fileName = "pl-cs-sk.tzf.gz",
            title = "Polish · Czech · Slovak",
            languages = "PL, CS, SK",
            langCodes = listOf("pl", "cs", "sk"),
            compressedBytes = 31_813_763L
        ),
        TinyAsrPackInfo(
            id = "nl-sv-no-da-is-af",
            fileName = "nl-sv-no-da-is-af.tzf.gz",
            title = "Dutch · Nordic · Afrikaans",
            languages = "NL, SV, NO, DA, IS, AF",
            langCodes = listOf("nl", "sv", "no", "da", "is", "af"),
            compressedBytes = 38_278_216L
        ),
        TinyAsrPackInfo(
            id = "bg-sr-hr-bs-sl-mk",
            fileName = "bg-sr-hr-bs-sl-mk.tzf.gz",
            title = "South Slavic",
            languages = "BG, SR, HR, BS, SL, MK",
            langCodes = listOf("bg", "sr", "hr", "bs", "sl", "mk"),
            compressedBytes = 36_792_910L
        ),
        TinyAsrPackInfo(
            id = "ro-sq",
            fileName = "ro-sq.tzf.gz",
            title = "Romanian · Albanian",
            languages = "RO, SQ",
            langCodes = listOf("ro", "sq"),
            compressedBytes = 36_809_390L
        ),
        TinyAsrPackInfo(
            id = "hu-fi-et",
            fileName = "hu-fi-et.tzf.gz",
            title = "Hungarian · Finnish · Estonian",
            languages = "HU, FI, ET",
            langCodes = listOf("hu", "fi", "et"),
            compressedBytes = 37_774_766L
        ),
        TinyAsrPackInfo(
            id = "el",
            fileName = "el.tzf.gz",
            title = "Greek",
            languages = "EL",
            langCodes = listOf("el"),
            compressedBytes = 35_845_004L
        ),
        TinyAsrPackInfo(
            id = "he",
            fileName = "he.tzf.gz",
            title = "Hebrew",
            languages = "HE",
            langCodes = listOf("he"),
            compressedBytes = 37_799_563L
        ),
        TinyAsrPackInfo(
            id = "vi",
            fileName = "vi.tzf.gz",
            title = "Vietnamese",
            languages = "VI",
            langCodes = listOf("vi"),
            compressedBytes = 36_794_068L
        ),
        TinyAsrPackInfo(
            id = "id-ms",
            fileName = "id-ms.tzf.gz",
            title = "Indonesian · Malay",
            languages = "ID, MS",
            langCodes = listOf("id", "ms"),
            compressedBytes = 31_307_736L
        ),
        TinyAsrPackInfo(
            id = "th-lo",
            fileName = "th-lo.tzf.gz",
            title = "Thai · Lao",
            languages = "TH, LO",
            langCodes = listOf("th", "lo"),
            compressedBytes = 36_804_870L
        ),
        TinyAsrPackInfo(
            id = "uz",
            fileName = "uz.tzf.gz",
            title = "Uzbek",
            languages = "UZ",
            langCodes = listOf("uz-Latn", "uz-Cyrl"),
            compressedBytes = 34_192_838L
        ),
        TinyAsrPackInfo(
            id = "kk-ky",
            fileName = "kk-ky.tzf.gz",
            title = "Kazakh · Kyrgyz",
            languages = "KK, KY",
            langCodes = listOf("kk", "ky"),
            compressedBytes = 37_766_858L
        ),
        TinyAsrPackInfo(
            id = "ka-hy",
            fileName = "ka-hy.tzf.gz",
            title = "Georgian · Armenian",
            languages = "KA, HY",
            langCodes = listOf("ka", "hy"),
            compressedBytes = 36_813_389L
        ),
        TinyAsrPackInfo(
            id = "bn",
            fileName = "bn.tzf.gz",
            title = "Bengali",
            languages = "BN",
            langCodes = listOf("bn"),
            compressedBytes = 35_834_382L
        ),
        TinyAsrPackInfo(
            id = "ta-te-kn-ml",
            fileName = "ta-te-kn-ml.tzf.gz",
            title = "Tamil · Telugu · Kannada · Malayalam",
            languages = "TA, TE, KN, ML",
            langCodes = listOf("ta", "te", "kn", "ml"),
            compressedBytes = 38_749_394L
        ),
        TinyAsrPackInfo(
            id = "gu-bn-pa-si-or-as",
            fileName = "gu-bn-pa-si-or-as.tzf.gz",
            title = "Gujarati · Punjabi · Sinhala · Odia · Assamese",
            languages = "GU, BN, PA, SI, OR, AS",
            langCodes = listOf("gu", "bn", "pa", "si", "or", "as"),
            compressedBytes = 38_290_793L
        ),
        TinyAsrPackInfo(
            id = "be",
            fileName = "be.tzf.gz",
            title = "Belarusian",
            languages = "BE",
            langCodes = listOf("be"),
            compressedBytes = 36_771_925L
        ),
        TinyAsrPackInfo(
            id = "lt-lv",
            fileName = "lt-lv.tzf.gz",
            title = "Lithuanian · Latvian",
            languages = "LT, LV",
            langCodes = listOf("lt", "lv"),
            compressedBytes = 36_807_639L
        ),
        TinyAsrPackInfo(
            id = "am",
            fileName = "am.tzf.gz",
            title = "Amharic",
            languages = "AM",
            langCodes = listOf("am"),
            compressedBytes = 36_730_123L
        ),
        TinyAsrPackInfo(
            id = "en-km",
            fileName = "en-km.tzf.gz",
            title = "English · Khmer",
            languages = "EN, KM",
            langCodes = listOf("en", "km"),
            compressedBytes = 30_127_841L
        ),
        TinyAsrPackInfo(
            id = "mn",
            fileName = "mn.tzf.gz",
            title = "Mongolian",
            languages = "MN",
            langCodes = listOf("mn"),
            compressedBytes = 36_715_471L
        ),
        TinyAsrPackInfo(
            id = "my",
            fileName = "my.tzf.gz",
            title = "Burmese",
            languages = "MY",
            langCodes = listOf("my"),
            compressedBytes = 35_838_550L
        ),
        TinyAsrPackInfo(
            id = "tg",
            fileName = "tg.tzf.gz",
            title = "Tajik",
            languages = "TG",
            langCodes = listOf("tg"),
            compressedBytes = 36_742_394L
        ),
        TinyAsrPackInfo(
            id = "tk",
            fileName = "tk.tzf.gz",
            title = "Turkmen",
            languages = "TK",
            langCodes = listOf("tk"),
            compressedBytes = 36_778_359L
        ),
        TinyAsrPackInfo(
            id = "tt-ba",
            fileName = "tt-ba.tzf.gz",
            title = "Tatar · Bashkir",
            languages = "TT, BA",
            langCodes = listOf("tt", "ba"),
            compressedBytes = 37_754_681L
        )
    )

    fun byId(id: String): TinyAsrPackInfo? =
        allPacks.firstOrNull { it.id.equals(id, ignoreCase = true) }

    fun byLanguageTag(bcp47Tag: String): TinyAsrPackInfo? {
        val short = bcp47Tag.substringBefore('-').lowercase()
        return allPacks.firstOrNull { pack ->
            pack.langCodes.any { code ->
                code.equals(bcp47Tag, ignoreCase = true) ||
                    code.substringBefore('-').equals(short, ignoreCase = true)
            }
        }
    }
}
