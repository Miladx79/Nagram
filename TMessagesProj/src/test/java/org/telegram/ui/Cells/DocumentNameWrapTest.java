package org.telegram.ui.Cells;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DocumentNameWrapTest {

    private static String strip(String s) {
        return s.replace("\u200B", "");
    }

    @Test
    public void shortAndSpacedNamesAreUntouched() {
        String a = "report.pdf";
        assertSame(a, DocumentNameWrap.insertBreakOpportunities(a));
        String b = "my yearly report for the office final version.pdf";
        assertSame(b, DocumentNameWrap.insertBreakOpportunities(b));
        assertNull(DocumentNameWrap.insertBreakOpportunities(null));
        assertEquals("", DocumentNameWrap.insertBreakOpportunities(""));
    }

    @Test
    public void exactly16CharsNeedNoBreak() {
        String s = "abcdefghijklmnop"; // 16, nothing follows
        assertSame(s, DocumentNameWrap.insertBreakOpportunities(s));
    }

    @Test
    public void longSpacelessNameGetsBreaksEvery16() {
        String s = "Very_long_report_file_name_final_v3.pdf";
        String r = DocumentNameWrap.insertBreakOpportunities(s);
        assertEquals(s, strip(r));
        assertEquals("Very_long_report\u200B_file_name_final\u200B_v3.pdf", r);
    }

    @Test
    public void textIsPreservedForPersianAndEmoji() {
        String s = "گزارش_سالانه_شرکت_نهایی_نسخه_سوم_👨‍👩‍👧_🇮🇷🇮🇷_تست.pdf";
        String r = DocumentNameWrap.insertBreakOpportunities(s);
        assertEquals(s, strip(r));
        // a break never sits right before a ZWJ, flag half or combining mark, nor right after a ZWJ
        for (int i = 0; i < r.length(); i++) {
            if (r.charAt(i) != '\u200B') continue;
            assertTrue(i > 0 && i < r.length() - 1);
            int before = r.codePointBefore(i);
            int after = r.codePointAt(i + 1);
            assertTrue(DocumentNameWrap.canBreakBetween(before, after));
        }
    }

    @Test
    public void neverSplitsJoinersFlagsMarks() {
        assertFalse(DocumentNameWrap.canBreakBetween('a', 0x200D));
        assertFalse(DocumentNameWrap.canBreakBetween(0x200D, 'a'));
        assertFalse(DocumentNameWrap.canBreakBetween(0x1F1EE, 0x1F1F7));
        assertFalse(DocumentNameWrap.canBreakBetween(0x1F44D, 0x1F3FD));
        assertFalse(DocumentNameWrap.canBreakBetween('e', 0x0301));
        assertFalse(DocumentNameWrap.canBreakBetween(0x0628, 0x064E)); // Arabic fatha
        assertTrue(DocumentNameWrap.canBreakBetween('a', 'b'));
    }

    @Test
    public void whitespaceResetsCounter() {
        String s = "abcdefghijklmno pqrstuvwxyzabcd.txt"; // 15 + space + 15 + ".txt"
        String r = DocumentNameWrap.insertBreakOpportunities(s);
        assertEquals(s, strip(r));
        assertEquals(1, r.length() - s.length());
    }
}
