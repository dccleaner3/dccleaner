package com.dccleaner.app.ranking

/**
 * 글 제목에서 키워드를 뽑는다. 한국어 형태소 분석기가 없어 띄어쓰기로 자르고 끝의 조사만 떼어 낸다.
 * 그래서 "갤창은"과 "갤창"은 합치지만 "갤창이"·"갤창도"·"갤창들"은 따로 센다. 한 제목에 같은 말이 여러 번 나와도 한 번만 센다.
 */
internal object RankingKeywords {
    /**
     * 길게 붙은 조사부터 본다. 한 글자는 명사 끝에 거의 오지 않는 것만 넣었다.
     * '이·가·도·로·의·와·과'는 고양이·전문가·가속도·마이크로·민주주의·결과처럼 명사를 깎아 먹어 뺐다.
     */
    private val particles = listOf(
        "에서는", "으로는", "에서", "으로", "에게", "한테", "까지", "부터", "보다", "처럼", "이랑",
        "은", "는", "을", "를", "에"
    )

    /** 제목에 흔히 붙지만 갤 이야기는 아닌 말. */
    private val stopWords = setOf(
        "이거", "저거", "그거", "이게", "저게", "그게", "이건", "그건", "진짜", "근데", "그냥", "너무", "오늘", "지금",
        "혹시", "다들", "이제", "아니", "무슨", "어떻게", "어케", "내가", "니가", "우리", "이번", "그럼", "그래서",
        "하는", "하고", "있는", "없는", "있음", "없음", "같은", "같음", "뭐임", "뭐냐", "ㅇㅇ", "the"
    )

    /** ㅋㅋ·ㅠㅠ·ㄹㅇ 같은 낱자 덩어리. */
    private val jamo = Regex("[ㄱ-ㅣ]+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    fun words(title: String): Set<String> =
        title.lowercase().replace(jamo, " ").split(separators).mapNotNullTo(LinkedHashSet(), ::normalize)

    internal fun normalize(raw: String): String? {
        if (raw.length < 2 || raw.all(Char::isDigit)) return null
        val word = particles.firstOrNull { raw.endsWith(it) && raw.length - it.length >= 2 }?.let { raw.dropLast(it.length) } ?: raw
        return word.takeIf { it.length >= 2 && it !in stopWords }
    }
}
