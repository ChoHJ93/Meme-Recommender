package com.memerec.matching

/**
 * Built-in emotion / situation groups. Each group has a tag name and the ways people
 * actually type it in chat, including common conjugated forms.
 * A tag whose name is the group name or any of its surfaces is suggested for all of them.
 */
object SituationDictionary {

    class Group(val name: String, val surfaces: List<String>)

    private fun g(name: String, vararg surfaces: String) = Group(name, surfaces.toList())

    val groups: List<Group> = listOf(
        g("웃음", "ㅋㅋ", "ㅎㅎ", "웃겨", "웃기", "웃긴", "웃김", "웃었", "빵터", "터졌", "개웃", "존웃", "푸하", "lol", "ㅋㅎ"),
        g("슬픔", "ㅠㅠ", "슬퍼", "슬프", "슬픈", "슬펐", "눈물", "울고", "울었", "우는", "울어", "흑흑", "엉엉", "서러", "서럽"),
        g("분노", "화나", "화난", "화났", "화남", "빡쳐", "빡치", "빡친", "빡쳤", "열받", "짜증", "킹받", "분노", "어이없"),
        g("배고픔", "배고파", "배고프", "배고픈", "배고팠", "배고픔", "굶었", "허기", "출출"),
        g("퇴근", "퇴근", "칼퇴", "집가고", "집에가고", "집가자"),
        g("출근", "출근", "회사가", "일하기싫"),
        g("피곤", "피곤", "졸려", "졸리", "졸린", "졸렸", "잠와", "잠온", "자고싶", "피로"),
        g("지침", "힘들", "힘든", "힘드", "지쳤", "지친", "지쳐", "죽겠", "녹초", "번아웃"),
        g("감사", "고마워", "고맙", "고마운", "감사", "땡큐", "ㄱㅅ", "thanks", "thx"),
        g("사과", "미안", "죄송", "ㅈㅅ", "쏘리", "sorry", "잘못했"),
        g("축하", "축하", "ㅊㅋ", "추카", "경축"),
        g("인사", "안녕", "하이", "ㅎㅇ", "반가", "hello"),
        g("작별", "잘가", "바이", "ㅂㅂ", "ㅂㅇ", "빠이", "들어가"),
        g("놀람", "헐", "대박", "충격", "깜짝", "ㄷㄷ", "놀랐", "놀라", "놀람", "세상에", "미쳤"),
        g("당황", "당황", "뭐지", "엥", "읭", "띠용", "어리둥절", "뭐라고"),
        g("사랑", "사랑해", "사랑한", "좋아해", "하트", "러브", "love", "보고싶"),
        g("좋아", "좋아", "좋다", "좋네", "좋은", "좋았", "굿", "최고", "짱", "나이스", "개꿀", "good", "nice"),
        g("싫어", "싫어", "싫다", "싫은", "싫음", "극혐", "별로", "혐오"),
        g("무서움", "무서워", "무섭", "무서운", "소름", "공포", "오싹"),
        g("귀여움", "귀여워", "귀엽", "귀여운", "커여", "큐트", "졸귀"),
        g("응원", "화이팅", "파이팅", "힘내", "응원", "할수있", "가보자"),
        g("동의", "인정", "ㅇㅈ", "맞아", "맞네", "그니까", "그러게", "ㅇㅇ", "동의", "ㄹㅇ"),
        g("거절", "안돼", "안해", "노노", "ㄴㄴ", "거절", "됐어", "사양"),
        g("확인", "오키", "ㅇㅋ", "알겠", "넵", "네넵", "넹", "okay", "ok"),
        g("궁금", "궁금", "뭐야", "왜", "어째서", "뭔데"),
        g("한숨", "하아", "에휴", "휴", "한숨", "후우"),
        g("심심", "심심", "노잼", "지루"),
        g("월요일", "월요일", "월요병"),
        g("주말", "주말", "불금", "금요일", "토요일", "일요일"),
        g("술", "술", "맥주", "소주", "한잔", "치맥", "마시자", "취했", "취한"),
        g("밥", "밥", "점심", "저녁", "먹자", "뭐먹", "맛있", "먹고싶", "야식", "맛집"),
        g("커피", "커피", "카페", "아아", "아메리카노"),
        g("돈", "돈", "월급", "통장", "텅장", "거지", "부자", "지갑"),
        g("공부", "공부", "시험", "과제", "숙제", "벼락치기"),
        g("잘자", "잘자", "굿나잇", "꿀잠", "자러", "굿밤"),
        g("아침", "굿모닝", "좋은아침", "일어났", "기상"),
        g("기다림", "기다려", "기다리", "기다릴", "언제와", "어디야"),
        g("도망", "도망", "튀어", "튀자", "탈출", "런"),
        g("포기", "포기", "망했", "망함", "망한", "글렀", "끝났"),
        g("부끄", "부끄", "민망", "쑥스", "창피"),
        g("아픔", "아파", "아프", "아픈", "아팠", "감기", "두통", "몸살"),
        g("추위", "추워", "춥다", "추운", "추웠", "얼어"),
        g("더위", "더워", "덥다", "더운", "더웠", "폭염"),
        g("지각", "지각", "늦었", "늦을", "늦잠", "늦는"),
        g("칭찬", "잘했", "멋져", "멋있", "멋진", "대단", "훌륭", "천재"),
        g("의심", "의심", "수상", "레알", "구라", "거짓말"),
        g("억울", "억울", "너무해", "서운", "섭섭"),
        g("신남", "신나", "신난", "신남", "야호", "아싸", "예에", "기대돼", "기대된"),
        g("멍", "멍때", "멍하", "아무생각", "현타"),
        g("부탁", "부탁", "제발", "플리즈", "please", "해줘"),
    )

    private val groupBySurface: Map<String, Group> = HashMap<String, Group>().also { map ->
        for (group in groups) {
            map.putIfAbsent(TextNormalizer.surface(group.name), group)
            for (s in group.surfaces) map.putIfAbsent(TextNormalizer.surface(s), group)
        }
    }

    fun groupOf(tagName: String): Group? = groupBySurface[TextNormalizer.surface(tagName)]

    /** Every normalised way of typing [tagName], always including the name itself. */
    fun surfacesFor(tagName: String): Set<String> {
        val out = LinkedHashSet<String>()
        val own = TextNormalizer.surface(tagName)
        if (own.isNotEmpty()) out.add(own)
        groupOf(tagName)?.let { group ->
            out.add(TextNormalizer.surface(group.name))
            group.surfaces.mapTo(out) { TextNormalizer.surface(it) }
        }
        out.remove("")
        return out
    }

    private val groupMatcher: TagMatcher by lazy {
        val surfaces = ArrayList<Surface>()
        groups.forEachIndexed { index, group ->
            surfaces.add(Surface(TextNormalizer.surface(group.name), index.toLong()))
            group.surfaces.forEach { surfaces.add(Surface(TextNormalizer.surface(it), index.toLong())) }
        }
        TagMatcher(surfaces)
    }

    /** Group names found anywhere in [text] (used on OCR text, so the whole text is scanned). */
    fun findGroups(text: String): List<String> {
        val found = LinkedHashSet<String>()
        var rest = text
        while (rest.isNotEmpty()) {
            val chunk = rest.take(TagMatcher.WINDOW)
            groupMatcher.match(chunk).forEach { found.add(groups[it.tagId.toInt()].name) }
            if (rest.length <= TagMatcher.WINDOW) break
            rest = rest.drop(TagMatcher.WINDOW - 10)
        }
        return found.toList()
    }
}
