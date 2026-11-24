package com.memerec.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingTest {

    /** Builds a matcher the way the app does: every tag gets its dictionary surfaces. */
    private fun matcher(vararg tags: String): Pair<TagMatcher, List<String>> {
        val names = tags.toList()
        val surfaces = ArrayList<Surface>()
        names.forEachIndexed { i, name ->
            SituationDictionary.surfacesFor(name).forEach { surfaces.add(Surface(it, i.toLong())) }
        }
        return TagMatcher(surfaces) to names
    }

    private fun hits(text: String, vararg tags: String): List<String> {
        val (m, names) = matcher(*tags)
        return m.match(text).map { names[it.tagId.toInt()] }
    }

    @Test fun normalizeCollapsesRepeatsAndCase() {
        assertEquals("ㅋㅋ", TextNormalizer.normalize("ㅋㅋㅋㅋㅋㅋ"))
        assertEquals("ㅠㅠ", TextNormalizer.normalize("ㅜㅜㅜ"))
        assertEquals("lol", TextNormalizer.normalize("ＬＯＬ"))
        assertEquals("퇴근하고싶다", TextNormalizer.surface("퇴근 하고 싶다!!"))
    }

    @Test fun substringMatchInsideWord() {
        assertEquals(listOf("배고파"), hits("아 배고파서 죽겠네", "배고파"))
    }

    @Test fun conjugatedFormsMatchThroughDictionary() {
        for (typed in listOf("배고픈데 뭐 먹지", "아 배고프다", "어제 배고팠어", "배고파")) {
            assertTrue(typed, hits(typed, "배고픔").contains("배고픔"))
        }
        // A user tag that is itself a dictionary surface gets the whole group.
        assertTrue(hits("배고픈데", "배고파").contains("배고파"))
    }

    @Test fun latestMatchComesFirst() {
        assertEquals(listOf("퇴근", "피곤"), hits("오늘 피곤한데 퇴근하고 싶다", "피곤", "퇴근"))
        assertEquals(listOf("피곤", "퇴근"), hits("퇴근하고 싶다 너무 피곤해", "피곤", "퇴근"))
    }

    @Test fun twoCharTagNeedsWordStart() {
        assertTrue(hits("나가자마자 비 옴", "가자").isEmpty())
        assertEquals(listOf("가자"), hits("빨리 가자", "가자"))
    }

    @Test fun oneCharTagNeedsWholeWord() {
        assertEquals(listOf("놀람"), hits("헐", "놀람"))
        assertEquals(listOf("놀람"), hits("와 헐 진짜", "놀람"))
        assertTrue(hits("헐렁한 바지", "놀람").isEmpty())
        assertTrue(hits("술래잡기 하자", "술").isEmpty())
    }

    @Test fun scriptChangeIsWordBoundary() {
        assertEquals(listOf("웃음"), hits("아 진짜웃겨ㅋㅋㅋㅋㅋ", "웃음").distinct())
        assertEquals(listOf("슬픔"), hits("시험 망함ㅜㅜㅜ", "슬픔"))
    }

    @Test fun symbolOnlyTags() {
        assertEquals("?", TextNormalizer.surface("?"))
        assertEquals("?", TextNormalizer.surface("???"))
        assertEquals("?!", TextNormalizer.surface("?!"))
        assertEquals(".", TextNormalizer.surface("..."))
        assertEquals("", TextNormalizer.surface("   "))
        // A tag with letters keeps only the letters, as before.
        assertEquals("헐", TextNormalizer.surface("헐?"))

        assertEquals(listOf("?"), hits("뭐라고?", "?"))
        assertEquals(listOf("?"), hits("진짜???", "?"))
        assertEquals(listOf("?"), hits("뭐?!", "?"))
        assertEquals(listOf("..."), hits("음....", "..."))
        assertTrue(hits("안녕하세요", "?").isEmpty())
        assertTrue(hits("그래!", "?").isEmpty())
        // Ordered by position together with word tags: the one nearest the cursor first.
        assertEquals(listOf("배고파", "?"), hits("퇴근? 아 배고파", "?", "배고파"))
        assertEquals(listOf("?", "배고파"), hits("아 배고파?", "?", "배고파"))
    }

    @Test fun spacingDoesNotMatter() {
        assertEquals(listOf("집에가고싶다"), hits("아 집에 가고 싶다", "집에가고싶다"))
    }

    @Test fun neutralSentencesDoNotTrigger() {
        val tags = SituationDictionary.groups.map { it.name }.toTypedArray()
        val neutral = listOf(
            "내일 세 시에 회의실 예약해 둘게요",
            "택배 문 앞에 놓고 가주세요",
            "파일 첨부해서 다시 보냈습니다",
            "버스 정류장 앞에서 내리면 돼",
            "비밀번호 바꿨으니까 다시 로그인해",
            "다음 주 화요일로 일정 옮겼어요",
            "주소 다시 한 번 알려줄래",
            "프린터 토너 새로 주문했음",
        )
        for (s in neutral) assertTrue("$s -> ${hits(s, *tags)}", hits(s, *tags).isEmpty())
    }

    @Test fun onlyLastWindowIsRead() {
        val long = "퇴근 " + "가".repeat(80) + " 끝"
        assertTrue(hits(long, "퇴근").isEmpty())
    }

    @Test fun keywordExtraction() {
        assertEquals(listOf("퇴근"), KeywordExtractor.extract("퇴근을 하고"))
        assertEquals(listOf("월급", "통장"), KeywordExtractor.extract("월급은 통장을 그냥"))
        assertTrue(KeywordExtractor.extract("출처 www.example.com @meme_bot 2024").isEmpty())
        assertEquals(listOf("고양이"), KeywordExtractor.extract("(고양이)!!"))
        assertTrue(KeywordExtractor.extract("오늘도 진짜로").isEmpty())
        assertEquals(listOf("분노"), SituationDictionary.findGroups("진짜 화난다."))
    }

    @Test fun dictionaryFindsGroupsInCaption() {
        assertEquals(listOf("퇴근"), SituationDictionary.findGroups("퇴근하고싶다"))
        assertTrue(SituationDictionary.findGroups("아 진짜 화난다 ㅋㅋㅋ").containsAll(listOf("분노", "웃음")))
    }
}
