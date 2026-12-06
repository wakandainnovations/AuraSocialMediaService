package com.lit.fire.flame;

import junit.framework.TestCase;

import java.util.List;

public class RedditApifyServiceTest extends TestCase {

    public void testMultiWordKeywordsBecomePhraseQueries() {
        assertEquals("\"Many Many Happy Returns Movie\"", RedditApifyService.toRedditQuery("Many Many Happy Returns Movie"));
        assertEquals("\"Mr. Jack Movie\"", RedditApifyService.toRedditQuery("  Mr. Jack Movie "));
        assertEquals("ManyManyHappyReturnsMovie", RedditApifyService.toRedditQuery("ManyManyHappyReturnsMovie"));
        assertEquals("\"Makkal Kaavalan\"", RedditApifyService.toRedditQuery("\"Makkal Kaavalan\""));
    }

    public void testKeepsPostsThatNameTheFilm() {
        List<String> marriage = List.of("Marriage Party Movie", "MarriagePartyMovie");
        assertTrue(RedditApifyService.mentionsAnyKeyword(
                "#Friday Kannada movie releases - 04/12/2026",
                "Jaga Mecchida Maga DevivMahathme Marriage Party MrJack Which one are you going to watch?", marriage));
        assertTrue(RedditApifyService.mentionsAnyKeyword("Loved #MarriagePartyMovie!", null, marriage));
        List<String> jack = List.of("Mr. Jack Movie", "MrJackMovie");
        assertTrue(RedditApifyService.mentionsAnyKeyword("Mr Jack review", "", jack));
        assertTrue(RedditApifyService.mentionsAnyKeyword("Kannada releases", "Devi Mahathme, MrJack", jack));
        assertTrue(RedditApifyService.mentionsAnyKeyword("Bitcoin of Kollywood ah? | Makkal Kaavalan", null,
                List.of("Makkal Kaavalan", "MakkalKaavalan")));
        assertTrue("transliteration spelled with single vowels", RedditApifyService.mentionsAnyKeyword(
                "Was really hoping to watch a show of makkal kavalan tomorrow", null, List.of("Makkal Kaavalan", "MakkalKaavalan")));
    }

    public void testDropsPostsThatOnlyShareCommonWords() {
        List<String> happy = List.of("Many Many Happy Returns Movie", "ManyManyHappyReturnsMovie");
        assertFalse(RedditApifyService.mentionsAnyKeyword("Passed first time in Tallaght!",
                "3 different instructors, many many lessons, so happy", happy));
        assertFalse(RedditApifyService.mentionsAnyKeyword("how fast did you guys lose weight with Omad?", "", happy));
        List<String> marriage = List.of("Marriage Party Movie", "MarriagePartyMovie");
        assertFalse(RedditApifyService.mentionsAnyKeyword("Separation because of no contact",
                "we got married at 23 and threw a party", marriage));
        List<String> jack = List.of("Mr. Jack Movie", "MrJackMovie");
        assertFalse(RedditApifyService.mentionsAnyKeyword("Movies with lush mid-century European glamour",
                "(Talented Mr Ripley is the inspo for this!) Jackie Brown too", jack));
        assertFalse(RedditApifyService.mentionsAnyKeyword("Mr. Jackson's class", null, jack));
    }
}
