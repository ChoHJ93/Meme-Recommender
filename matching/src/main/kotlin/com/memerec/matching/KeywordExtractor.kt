package com.memerec.matching

/**
 * Turns OCR text (or a file name) into candidate keyword tags without a morphological analyser:
 * split into words, drop noise, strip a trailing particle, drop stop words.
 */
object KeywordExtractor {

    private val particles = listOf(
        "에서는", "으로는", "에게서", "이라고", "이라는", "한테서", "입니다", "이에요", "이야",
        "에서", "에게", "한테", "으로", "까지", "부터", "처럼", "보다", "이랑", "하고", "이나", "라고", "라는",
        "은", "는", "이", "가", "을", "를", "의", "에", "도", "만", "와", "과", "로", "랑", "나", "야", "요",
    ).sortedByDescending { it.length }

    private val safeParticles = setOf("을", "를", "은", "는")

    private val stopWords = setOf(
        "그리고", "그래서", "하지만", "그런데", "근데", "그러나", "이거", "저거", "그거", "이것", "저것", "그것",
        "진짜", "정말", "너무", "그냥", "아주", "매우", "완전", "약간", "조금", "많이", "우리", "내가", "나는",
        "니가", "너는", "네가", "저는", "제가", "이제", "지금", "오늘", "내일", "어제", "여기", "저기", "거기",
        "있다", "없다", "한다", "했다", "있는", "없는", "하는", "이런", "저런", "그런", "어떤", "무슨", "이렇게",
        "그렇게", "저렇게", "때문", "경우", "정도", "사람", "생각", "하나", "아니", "그게", "이게", "저게",
        "입니다", "합니다", "습니다", "있습니다", "없습니다", "출처", "제공", "자막", "구독", "좋아요",
        "하고", "해서", "하면", "하지", "하는데", "했는데", "하다", "해요", "했어", "싶다", "싶어", "싶은",
        "같다", "같아", "같은", "된다", "되는", "한번", "이다", "아니다", "이건", "저건", "그건", "뭔가",
    )

    private val noiseMarkers = listOf("http", "www", ".com", ".net", ".kr", ".co", "@", "#")

    fun extract(text: String, limit: Int = 8): List<String> {
        val out = LinkedHashSet<String>()
        for (rawToken in text.split(Regex("\\s+"))) {
            if (rawToken.isEmpty()) continue
            val lower = rawToken.lowercase()
            if (noiseMarkers.any { lower.contains(it) }) continue
            // Split on anything that is not a letter or digit, so "퇴근!!" and "(퇴근)" both give "퇴근".
            for (piece in TextNormalizer.normalize(rawToken).split(Regex("[^\\p{L}\\p{N}]+"))) {
                keyword(piece)?.let { out.add(it) }
                if (out.size >= limit) return out.toList()
            }
        }
        return out.toList()
    }

    private fun keyword(piece: String): String? {
        if (piece.length < 2 || piece.length > 10) return null
        if (piece.any { it.isDigit() }) return null
        val allHangul = piece.all { classify(it) == CharClass.HANGUL }
        val allLatin = piece.all { classify(it) == CharClass.LATIN }
        if (!allHangul && !allLatin) return null
        if (allLatin) return if (piece.length >= 3 && piece !in latinStopWords) piece else null
        var word = piece
        if (word in stopWords) return null
        // "오늘도", "진짜로": a stop word with a particle attached is still a stop word.
        if (particles.any { word.endsWith(it) && word.dropLast(it.length) in stopWords }) return null
        for (p in particles) {
            // Many nouns end in a syllable that is also a particle (고양이, 바나나), so a one-syllable
            // particle other than 을/를/은/는 is only removed when a 3+ syllable word remains.
            val minRest = if (p.length == 1 && p !in safeParticles) 3 else 2
            if (word.length - p.length >= minRest && word.endsWith(p)) {
                word = word.dropLast(p.length)
                break
            }
        }
        if (word.length < 2 || word in stopWords) return null
        return word
    }

    private val latinStopWords = setOf(
        "the", "and", "for", "you", "are", "not", "this", "that", "with", "have", "from", "jpg", "png", "gif",
        "webp", "jpeg", "img", "image", "screenshot", "kakaotalk", "photo", "download",
    )
}
