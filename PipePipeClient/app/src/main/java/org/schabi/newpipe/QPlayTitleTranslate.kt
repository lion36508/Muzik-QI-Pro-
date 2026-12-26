package org.schabi.newpipe

/**
 * Offline, dictionary-only title helper for Chinese / Japanese video titles.
 *
 * No network, no model, no allocation-heavy work: a small fixed word list of
 * common video-title terms (anime / movie / music / game / ...) is matched
 * longest-first, known terms are replaced with English, and everything else
 * is kept exactly as-is. A title with no known term is returned unchanged,
 * so callers can safely fall back to the original.
 *
 * This is intentionally not a translator: names, sentences and unknown words
 * stay in the original script. It only makes the *kind* of video readable
 * (e.g. "【官方】新番动画主题曲" -> "【Official】 New anime Anime Theme song").
 */
object QPlayTitleTranslate {

    /** True if [text] contains Han, Hiragana or Katakana characters. */
    fun hasCjk(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        for (ch in text) {
            if (isCjk(ch)) return true
        }
        return false
    }

    /** True only when [translateTitle] would actually change [title]. */
    fun canTranslate(title: String?): Boolean {
        if (title.isNullOrBlank() || !hasCjk(title)) return false
        if (EPISODE_PATTERN.containsMatchIn(title) ||
            SEASON_PATTERN.containsMatchIn(title)
        ) {
            return true
        }
        for (i in title.indices) {
            val candidates = BY_FIRST_CHAR[title[i]] ?: continue
            for ((term, _) in candidates) {
                if (title.startsWith(term, i)) return true
            }
        }
        return false
    }

    /**
     * Returns [title] with known Chinese/Japanese terms replaced by English.
     * Unknown text is preserved; a null/blank/non-CJK/unknown title is
     * returned unchanged (null becomes "").
     */
    fun translateTitle(title: String?): String {
        if (title.isNullOrBlank() || !hasCjk(title)) return title.orEmpty()
        // Numbered parts first, so 第12集 / 第3話 read as "Episode 12" etc.
        var working = SEASON_PATTERN.replace(title) { " Season ${it.groupValues[1]} " }
        working = EPISODE_PATTERN.replace(working) {
            " Episode ${it.groupValues[1].ifEmpty { it.groupValues[2] }} "
        }
        val out = StringBuilder(working.length + 16)
        var replaced = working != title
        var i = 0
        while (i < working.length) {
            val candidates = BY_FIRST_CHAR[working[i]]
            var matched = false
            if (candidates != null) {
                // Candidates are longest-first, so 动画电影 wins over 动画.
                for ((term, english) in candidates) {
                    if (working.startsWith(term, i)) {
                        out.append(' ').append(english).append(' ')
                        i += term.length
                        replaced = true
                        matched = true
                        break
                    }
                }
            }
            if (!matched) {
                out.append(working[i])
                i++
            }
        }
        if (!replaced) return title
        return tidy(out.toString()).ifBlank { title }
    }

    /**
     * Cross-language search expansion (offline dictionary only).
     *
     * For Chinese sources (Bilibili=5, AcFun=11) known English / Hindi /
     * Hinglish keywords gain their Chinese equivalents; for NicoNico (=6)
     * they gain Japanese equivalents. The original query is always kept
     * first, so names and unknown words still search exactly as typed.
     * Other sources and already-CJK queries are returned unchanged.
     * This is keyword expansion, not sentence translation.
     */
    fun expandSearchQuery(query: String, serviceId: Int): String {
        val term = query.trim()
        if (term.isEmpty() || hasCjk(term)) return term
        val dictionary = when (serviceId) {
            SERVICE_BILIBILI, SERVICE_ACFUN -> SEARCH_ZH
            SERVICE_NICONICO -> SEARCH_JA
            else -> return term
        }
        val lower = " " + term.lowercase() + " "
        val additions = LinkedHashSet<String>()
        // Longest phrases first so "horror movie" wins over "movie".
        for ((keyword, translated) in dictionary) {
            if (containsKeyword(lower, keyword) || term.contains(keyword)) {
                additions.add(translated)
                if (additions.size >= MAX_EXPANSIONS) break
            }
        }
        if (additions.isEmpty()) return term
        return term + " " + additions.joinToString(" ")
    }

    /** True when [expandSearchQuery] would add anything for this source. */
    fun canExpandSearch(query: String, serviceId: Int): Boolean =
        expandSearchQuery(query, serviceId) != query.trim()

    /** Latin keywords match on word boundaries ("new" must not hit "news"
     *  twice / "renew"); non-Latin keywords match as substrings. */
    private fun containsKeyword(paddedLower: String, keyword: String): Boolean {
        if (keyword.any { it.code > 127 }) return paddedLower.contains(keyword)
        var from = 0
        while (true) {
            val at = paddedLower.indexOf(keyword, from)
            if (at < 0) return false
            val beforeOk = at == 0 || !paddedLower[at - 1].isLetter()
            val end = at + keyword.length
            val afterOk = end >= paddedLower.length || !paddedLower[end].isLetter()
            if (beforeOk && afterOk) return true
            from = at + 1
        }
    }

    private const val SERVICE_BILIBILI = 5
    private const val SERVICE_NICONICO = 6
    private const val SERVICE_ACFUN = 11
    private const val MAX_EXPANSIONS = 4

    // Keyword -> Chinese. English, Hinglish and Devanagari Hindi spellings
    // share entries where practical; matching is substring on the padded
    // lower-cased query (Devanagari is matched on the original text).
    private val SEARCH_ZH: List<Pair<String, String>> = listOf(
        "horror movie" to "恐怖电影", "chinese horror" to "中国恐怖",
        "anime fight" to "动漫战斗", "anime song" to "动漫歌曲",
        "theme song" to "主题曲", "dance cover" to "舞蹈翻唱",
        "music video" to "音乐视频", "short video" to "短视频",
        "live stream" to "直播", "gameplay" to "游戏实况",
        "horror" to "恐怖", "डरावनी" to "恐怖", "darawni" to "恐怖",
        "anime" to "动漫", "एनीमे" to "动漫",
        "movie" to "电影", "film" to "电影", "फिल्म" to "电影",
        "cartoon" to "动画", "कार्टून" to "动画",
        "song" to "歌曲", "gaana" to "歌曲", "गाना" to "歌曲",
        "music" to "音乐", "sangeet" to "音乐", "संगीत" to "音乐",
        "dance" to "舞蹈", "naach" to "舞蹈", "नाच" to "舞蹈",
        "game" to "游戏", "khel" to "游戏", "खेल" to "游戏",
        "fight" to "战斗", "ladai" to "战斗", "लड़ाई" to "战斗",
        "funny" to "搞笑", "comedy" to "喜剧", "हंसी" to "搞笑",
        "cat" to "猫", "billi" to "猫", "बिल्ली" to "猫",
        "dog" to "狗", "kutta" to "狗", "कुत्ता" to "狗",
        "food" to "美食", "khana" to "美食", "खाना" to "美食",
        "cooking" to "做饭", "recipe" to "食谱",
        "travel" to "旅行", "yatra" to "旅行", "यात्रा" to "旅行",
        "love" to "爱情", "romance" to "爱情", "प्यार" to "爱情",
        "action" to "动作", "adventure" to "冒险",
        "magic" to "魔法", "jaadu" to "魔法", "जादू" to "魔法",
        "story" to "故事", "kahani" to "故事", "कहानी" to "故事",
        "kids" to "儿童", "children" to "儿童", "बच्चे" to "儿童",
        "tutorial" to "教程", "trailer" to "预告片",
        "concert" to "演唱会", "piano" to "钢琴", "guitar" to "吉他",
        "singer" to "歌手", "cover" to "翻唱",
        "review" to "评测", "unboxing" to "开箱",
        "football" to "足球", "cricket" to "板球", "sports" to "体育",
        "news" to "新闻", "khabar" to "新闻", "खबर" to "新闻",
        "china" to "中国", "chinese" to "中文",
        "japan" to "日本", "japanese" to "日语",
        "official" to "官方", "latest" to "最新", "new" to "新",
        "best" to "精选", "popular" to "热门", "live" to "直播"
    )

    // Keyword -> Japanese, same matching rules as SEARCH_ZH.
    private val SEARCH_JA: List<Pair<String, String>> = listOf(
        "horror movie" to "ホラー映画", "anime fight" to "アニメバトル",
        "anime song" to "アニメ主題歌", "theme song" to "主題歌",
        "dance cover" to "踊ってみた", "music video" to "ミュージックビデオ",
        "live stream" to "ライブ配信", "gameplay" to "ゲーム実況",
        "horror" to "ホラー", "डरावनी" to "ホラー",
        "anime" to "アニメ", "एनीमे" to "アニメ",
        "movie" to "映画", "film" to "映画", "फिल्म" to "映画",
        "cartoon" to "アニメ", "song" to "歌", "gaana" to "歌", "गाना" to "歌",
        "music" to "音楽", "संगीत" to "音楽",
        "dance" to "ダンス", "नाच" to "ダンス",
        "game" to "ゲーム", "खेल" to "ゲーム",
        "fight" to "バトル", "लड़ाई" to "バトル",
        "funny" to "面白い", "comedy" to "コメディ",
        "cat" to "猫", "बिल्ली" to "猫", "dog" to "犬", "कुत्ता" to "犬",
        "food" to "グルメ", "खाना" to "グルメ", "cooking" to "料理",
        "travel" to "旅行", "यात्रा" to "旅行",
        "love" to "恋愛", "romance" to "恋愛", "प्यार" to "恋愛",
        "action" to "アクション", "adventure" to "冒険",
        "magic" to "魔法", "जादू" to "魔法",
        "story" to "物語", "कहानी" to "物語",
        "kids" to "子供", "बच्चे" to "子供",
        "tutorial" to "解説", "trailer" to "予告",
        "concert" to "コンサート", "piano" to "ピアノ", "guitar" to "ギター",
        "singer" to "歌手", "cover" to "歌ってみた",
        "review" to "レビュー", "unboxing" to "開封",
        "football" to "サッカー", "sports" to "スポーツ",
        "news" to "ニュース", "खबर" to "ニュース",
        "japan" to "日本", "japanese" to "日本語",
        "official" to "公式", "latest" to "最新", "new" to "新曲",
        "best" to "ベスト", "popular" to "人気", "live" to "ライブ"
    )

    private fun isCjk(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3400..0x4DBF || // CJK Extension A
            c in 0x4E00..0x9FFF || // CJK Unified Ideographs (Han / Kanji)
            c in 0x3040..0x309F || // Hiragana
            c in 0x30A0..0x30FF // Katakana
    }

    /** Collapse the padding added around replacements; keep punctuation tight. */

    private fun tidy(text: String): String {
        var result = text.replace(Regex("\\s+"), " ").trim()
        result = result.replace("【 ", "【").replace(" 】", "】")
        result = result.replace("[ ", "[").replace(" ]", "]")
        result = result.replace("( ", "(").replace(" )", ")")
        result = result.replace(Regex(" ([,.:;!?%])"), "$1")
        return result
    }

    private val EPISODE_PATTERN = Regex("""第\s*(\d+)\s*[集话話期回]|(\d+)\s*[话話集]""")

    private val SEASON_PATTERN = Regex("""第\s*(\d+)\s*季""")

    private val TERMS: List<Pair<String, String>> = listOf(
        // --- Chinese (simplified + traditional) ---
        "动画电影" to "Animated movie", "動畫電影" to "Animated movie",
        "动画" to "Anime", "動畫" to "Anime", "动漫" to "Anime", "動漫" to "Anime",
        "番剧" to "Anime series", "新番" to "New anime",
        "电影" to "Movie", "電影" to "Movie", "影片" to "Video",
        "短视频" to "Short video", "视频" to "Video", "視頻" to "Video",
        "直播" to "Live stream", "音乐" to "Music", "音樂" to "Music",
        "主题曲" to "Theme song", "主題曲" to "Theme song",
        "歌曲" to "Song",
        "演唱会" to "Concert", "演唱會" to "Concert",
        "现场" to "Live", "現場" to "Live",
        "游戏" to "Game", "遊戲" to "Game",
        "实况" to "Gameplay", "實況" to "Gameplay",
        "攻略" to "Walkthrough", "教程" to "Tutorial",
        "教学" to "Tutorial", "教學" to "Tutorial",
        "预告片" to "Trailer", "预告" to "Trailer", "預告" to "Trailer",
        "官方" to "Official",
        "完整版" to "Full version", "中文字幕" to "Chinese subtitles", "中字" to "Chinese subtitles",
        "无字幕" to "No subtitles", "字幕" to "Subtitles",
        "配音" to "Dubbed",
        "原声" to "Original audio", "原聲" to "Original audio",
        "翻唱" to "Cover", "钢琴" to "Piano", "鋼琴" to "Piano",
        "吉他" to "Guitar", "舞蹈" to "Dance", "歌手" to "Singer",
        "新歌" to "New song",
        "全集" to "Complete series", "合集" to "Compilation",
        "精选" to "Best of", "精選" to "Best of",
        "热门" to "Popular", "熱門" to "Popular", "最新" to "Latest", "更新" to "Update",
        "少女" to "Girl", "少年" to "Youth",
        "幕后" to "Behind the scenes", "幕後" to "Behind the scenes",
        "比赛" to "Match", "比賽" to "Match",
        "旅行" to "Travel", "搞笑" to "Funny", "喜剧" to "Comedy", "喜劇" to "Comedy",
        "恐怖" to "Horror", "爱情" to "Romance", "愛情" to "Romance",
        "动作" to "Action", "動作" to "Action",
        "冒险" to "Adventure", "冒險" to "Adventure",
        "故事" to "Story",
        "世界" to "World", "中国" to "China", "中國" to "China",
        "魔法" to "Magic", "战斗" to "Battle", "戰鬥" to "Battle",
        "评测" to "Review", "評測" to "Review",
        "开箱" to "Unboxing", "開箱" to "Unboxing",
        "宇宙" to "Universe",
        "日本" to "Japan",
        // --- Japanese (kanji + kana) ---
        "アニメ" to "Anime", "映画" to "Movie", "劇場版" to "Movie",
        "動画" to "Video", "音楽" to "Music", "主題歌" to "Theme song",
        "ライブ" to "Live", "コンサート" to "Concert",
        "ゲーム" to "Game", "実況" to "Gameplay",
        "予告" to "Trailer", "公式" to "Official",
        "完全版" to "Full version", "吹き替え" to "Dubbed",
        "ピアノ" to "Piano", "ギター" to "Guitar", "ダンス" to "Dance",
        "新曲" to "New song", "アルバム" to "Album",
        "全話" to "All episodes", "まとめ" to "Compilation",
        "人気" to "Popular", "レビュー" to "Review", "歌ってみた" to "Cover", "踊ってみた" to "Dance cover",
        "弾いてみた" to "Cover", "やってみた" to "Tried it",
        "初見" to "First look", "解説" to "Explanation",
        "紹介" to "Introduction", "比較" to "Comparison",
        "ランキング" to "Ranking", "ベスト" to "Best",
        "おすすめ" to "Recommended", "神回" to "Legendary episode",
        "最終回" to "Final episode", "次回" to "Next episode",
        "前編" to "Part 1", "後編" to "Part 2",
        "前半" to "First half", "後半" to "Second half",
        "歌" to "Song", "猫" to "Cat"
    )

    /** Terms grouped by first character, longest first within each group. */

    private val BY_FIRST_CHAR: Map<Char, List<Pair<String, String>>> =
        TERMS.groupBy { it.first.first() }
            .mapValues { (_, terms) -> terms.sortedByDescending { it.first.length } }
}
