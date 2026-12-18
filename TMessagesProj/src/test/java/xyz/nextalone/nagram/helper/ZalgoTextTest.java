package xyz.nextalone.nagram.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure JVM tests of the Zalgo filter core (no Android classes involved). */
public class ZalgoTextTest {

    // normal text that must never change, Persian/Arabic with harakat and ZWNJ included
    private static final String[] UNTOUCHED = {
            "سلام دنیا",
            "می\u200Cخواهم به خانه\u200Cام بروم",                         // ZWNJ
            "کِتابِ مَن",                                                    // kasra, fatha
            "مُحَمَّدٌ",                                                     // damma, fatha, shadda+fatha, tanwin
            "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ",                    // Quran: shadda+fatha+superscript alef
            "إِنَّ ٱللَّهَ",
            "\u0628\u0651\u064E\u0670\u0653",                              // 4 Arabic marks on one letter: the kept maximum
            "اَللّٰهُمَّ صَلِّ عَلىٰ مُحَمَّدٍ وَآلِ مُحَمَّدٍ",
            "Cafe\u0301 na\u0308ive",                                       // decomposed accents
            "Vie\u0323\u0302t Nam",                                         // Vietnamese: 2 marks on one letter
            "1\uFE0F\u20E3 #\uFE0F\u20E3",                                  // keycaps
            "👍🏽 ❤️ 👨‍👩‍👧",                                                    // emoji, VS16, ZWJ
            "Hello, world!\nline two",
            // every Persian/Arabic haraka on its own letter: fathatan, dammatan, kasratan, fatha, damma, kasra, shadda, sukun
            "\u0628\u064B \u0628\u064C \u0628\u064D \u0628\u064E \u0628\u064F \u0628\u0650 \u0628\u0651 \u0628\u0652",
            "عِلمٌ نورٌ، کتاباً، مِنْ، شُدّ، اِنَّ",                        // tanwin, sukun, shadda+damma
            "\u0628\u0651\u064B \u0628\u0651\u064C \u0628\u0651\u064D \u0628\u0651\u0652", // shadda + tanwin/sukun
            "ذٰلِكَ ٱلْكِتَٰبُ لَا رَيْبَ ۛ فِيهِ ۛ هُدًى لِّلْمُتَّقِينَ", // Quran text with pause marks
            "پ\u200Dژ گ\u200Cچ",                                             // ZWJ / ZWNJ between Persian letters
            "۱۲۳۴ ٤٥٦ ؟ ، ؛",                                              // Persian/Arabic digits and punctuation
            "👨\u200D👩\u200D👧\u200D👦 🏳\uFE0F\u200D🌈 👩🏽\u200D💻 🧑🏿\u200D🤝\u200D🧑🏻", // ZWJ sequences
            "🇮🇷 🇺🇸 ✌\uFE0F ☺\uFE0E",                                       // flags, VS15/VS16
            "नमस्ते दुनिया क्षत्रिय श्रीमान्",                                   // Hindi: virama, matras, nukta-free conjuncts
            "स्त्र्य ह्रृ",                                                     // stacked Devanagari conjuncts
            "สวัสดีครับ น้ำ ปี่ กี๊",                                          // Thai: vowel + tone marks stacked
            "שָׁלוֹם בְּרֵאשִׁית",                                              // Hebrew niqqud

            "ab",
            "",
    };

    @Test
    public void normalTextIsNeverChanged() {
        for (String s : UNTOUCHED) {
            assertFalse(s, ZalgoText.needsFilter(s));
            assertSame(s, ZalgoText.strip(s));
            assertNull(s, ZalgoText.fill(s));
        }
    }

    @Test
    public void latinZalgoKeepsTwoMarksPerLetter() {
        String zalgo = "Z\u0337\u034D\u034Ca\u0304\u0338\u031Cl\u0338\u031E\u0302g\u0337\u031D\u0358o\u0336\u0329\u0313";
        assertTrue(ZalgoText.needsFilter(zalgo));
        assertEquals("Z\u0337\u034Da\u0304\u0338l\u0338\u031Eg\u0337\u031Do\u0336\u0329", ZalgoText.strip(zalgo));
    }

    @Test
    public void heavyZalgoIsCut() {
        StringBuilder sb = new StringBuilder("H");
        for (int i = 0; i < 40; i++) sb.append((char) (0x0300 + i));
        sb.append("i");
        assertEquals("H\u0300\u0301i", ZalgoText.strip(sb.toString()));
    }

    @Test
    public void fillKeepsLengthAndPositions() {
        String zalgo = "ab\u0300\u0301\u0302\u0303cd";
        char[] filled = ZalgoText.fill(zalgo);
        assertNotNull(filled);
        assertEquals(zalgo.length(), filled.length);
        assertEquals("ab\u0300\u0301\u2060\u2060cd", new String(filled));
    }

    @Test
    public void multiLineTextIsFiltered() {
        // the old regex filter used ".*" and never matched text with a line break
        String s = "first line\nZ\u0300\u0301\u0302\u0303\u0304 second";
        assertEquals("first line\nZ\u0300\u0301 second", ZalgoText.strip(s));
    }

    @Test
    public void persianHarakatSurvivesNextToZalgo() {
        // the old filter removed EVERY non-spacing mark of the text once 4 marks were stacked anywhere
        String persian = "مُحَمَّدٌ کِتاب";
        String s = persian + " Z\u0300\u0301\u0302\u0303\u0304\u0305";
        assertEquals(persian + " Z\u0300\u0301", ZalgoText.strip(s));
    }

    @Test
    public void arabicZalgoIsTrimmedToFourMarks() {
        StringBuilder sb = new StringBuilder("\u0628");
        for (int i = 0; i < 12; i++) sb.append('\u064E');
        sb.append("\u0627");
        assertEquals("\u0628\u064E\u064E\u064E\u064E\u0627", ZalgoText.strip(sb.toString()));
    }

    @Test
    public void latinMarksOnPersianLettersAreTrimmedButHarakatKept() {
        String s = "\u0633\u064E\u0300\u0301\u0302\u0303\u0644\u0627\u0645";
        assertEquals("\u0633\u064E\u0300\u0301\u0644\u0627\u0645", ZalgoText.strip(s));
    }

    @Test
    public void cyrillicMillionsSignStacksAreTrimmed() {
        String s = "x\u0489\u0489\u0489\u0489y";
        assertEquals("x\u0489\u0489y", ZalgoText.strip(s));
    }

    @Test
    public void arabicZalgoFillKeepsLettersJoinable() {
        // excess Arabic marks become U+2060 (Cf, joining type transparent), never ZWNJ which would break joining
        StringBuilder sb = new StringBuilder("\u0633");
        for (int i = 0; i < 9; i++) sb.append('\u0651');
        sb.append("\u0644\u0627\u0645");
        char[] filled = ZalgoText.fill(sb.toString());
        assertNotNull(filled);
        String out = new String(filled);
        assertEquals(sb.length(), out.length());
        assertFalse(out.contains("\u200C"));
        assertEquals(Character.FORMAT, Character.getType(ZalgoText.FILLER));
        assertEquals("\u0633\u0651\u0651\u0651\u0651\u2060\u2060\u2060\u2060\u2060\u0644\u0627\u0645", out);
    }

    @Test
    public void emojiNextToZalgoIsKept() {
        String family = "👨\u200D👩\u200D👧";
        String s = family + " Z\u0300\u0301\u0302\u0303 1\uFE0F\u20E3";
        assertEquals(family + " Z\u0300\u0301 1\uFE0F\u20E3", ZalgoText.strip(s));
        char[] filled = ZalgoText.fill(s);
        assertNotNull(filled);
        assertTrue(new String(filled).startsWith(family + " Z\u0300\u0301"));
        assertTrue(new String(filled).endsWith(" 1\uFE0F\u20E3"));
    }

    @Test
    public void persianSentenceWithZalgoNameKeepsEveryHaraka() {
        String persian = "سَلامٌ عَلَیکُم، مُحَمَّدْ جان! کِتابِ مَن رسید ً ٌ ٍ َ ُ ِ ّ ْ";
        String s = persian + " — Z\u0337\u034D\u034C\u0300\u0301a";
        String out = ZalgoText.strip(s);
        assertTrue(out.startsWith(persian));
        assertEquals(persian + " — Z\u0337\u034Da", out);
    }

    @Test
    public void zwnjIsNeverRemoved() {
        String s = "خانه\u200Cها Z\u0300\u0301\u0302\u0303";
        String out = ZalgoText.strip(s);
        assertTrue(out.contains("\u200C"));
        assertEquals("خانه\u200Cها Z\u0300\u0301", out);
    }
}
