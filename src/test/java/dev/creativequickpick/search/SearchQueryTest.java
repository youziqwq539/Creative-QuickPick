package dev.creativequickpick.search;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SearchQueryTest {
    private final Pinyin pinyin = new Pinyin();

    @Test
    void itemQueriesCanRestrictBothNamesAndPathsByNamespace() {
        SearchQuery query = SearchQuery.parse(" MINECRAFT : Diamond ", pinyin, true);
        assertEquals(SearchQuery.Mode.ITEM, query.mode());
        assertTrue(query.matchesId("minecraft", "diamond_sword"));
        assertFalse(query.matchesId("example", "diamond_sword"));
        assertFalse(query.matchesId("minecraft", "stone"));
        assertTrue(SearchQuery.parse("minecraft:zsj", pinyin, true).matchesName().test("钻石剑"));
        assertTrue(SearchQuery.parse("example:", pinyin, true).matchesId("example", "gear"));
    }

    @Test
    void tagsUsePathAndOptionalNamespace() {
        SearchQuery query = SearchQuery.parse(" #C:Ores ", pinyin, true);
        assertEquals(SearchQuery.Mode.TAG, query.mode());
        assertEquals("c:ores", query.text());
        assertTrue(query.matchesId("c", "ores/diamond"));
        assertFalse(query.matchesId("example", "ores/diamond"));
        assertTrue(SearchQuery.parse("#ores", pinyin, true).matchesId("example", "ores/tin"));
        assertTrue(SearchQuery.parse("#", pinyin, true).matchesId("example", "ores/tin"));
    }

    @Test
    void sourceNamesHonorThePinyinSwitch() {
        SearchQuery query = SearchQuery.parse("@ JXDl ", pinyin, true);
        assertEquals(SearchQuery.Mode.SOURCE, query.mode());
        assertEquals("jxdl", query.text());
        assertTrue(query.matchesName().test("机械动力"));
        assertFalse(SearchQuery.parse("@jxdl", pinyin, false).matchesName().test("机械动力"));
    }
}
