package dev.creativequickpick.search;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PinyinTest {
    private final Pinyin pinyin = new Pinyin();

    @ParameterizedTest
    @ValueSource(strings = {"钻石", "ZUANSHIGAO", "zsg", "zuansg", "zsgao", "zuanshig", "石gao", "钻s镐",
            "z 石 g", "shi gao", "zUànShíGǎo", "zuanshiga", "钻石g", "zsgA"})
    void acceptsMixedSyllablesAndPartialLastSyllable(String word) {
        assertTrue(pinyin.matcher(word, true).test("钻石镐"));
    }

    @Test
    void requiresConsecutiveMatchingCharacters() {
        for (String input : List.of("zg", "zuangao", "zssg", "zsgx", "gz", "石头", "zz")) {
            assertFalse(pinyin.matcher(input, true).test("钻石镐"), input);
        }
    }

    @Test
    void handlesUmlautsAndCharactersAroundLatinWords() {
        for (String input : List.of("lvbaoshi", "lübs", "LÜ宝石", "lǜ bǎo shí", "lu\u0308bs")) {
            assertTrue(pinyin.matcher(input, true).test("绿宝石"), input);
        }
        assertTrue(pinyin.matcher("hvdlx2", true).test("HV 电缆 x2"));
        assertTrue(pinyin.matcher("PIstON", true).test("Sticky Piston"));
    }

    @Test
    void supportsSeveralReadingsWithoutCombiningUnrelatedWords() {
        assertTrue(pinyin.matcher("yinyuecp", true).test("音乐唱片"));
        assertTrue(pinyin.matcher("kuaile", true).test("快乐"));
        assertTrue(pinyin.matcher("chongshengmao", true).test("重生锚"));
        assertTrue(pinyin.matcher("zhongchui", true).test("重锤"));
        assertTrue(pinyin.matcher("changjian", true).test("长剑"));
        assertTrue(pinyin.matcher("chongchangyue", true).test("重长乐"));
    }

    @Test
    void resetAndSettingChangesDoNotLeakResults() {
        Predicate<String> matcher = pinyin.matcher("zsg", true);
        assertTrue(matcher.test("钻石镐"));
        assertFalse(matcher.test("铁镐"));
        assertFalse(pinyin.matcher("zsg", false).test("钻石镐"));
        assertTrue(pinyin.matcher("钻石", false).test("钻石镐"));
        assertTrue(pinyin.matcher("ZSG", false).test("mod Zsg item"));
        pinyin.clear();
        assertFalse(matcher.test("铁镐"));
        assertTrue(matcher.test("钻石镐"));
    }
}
