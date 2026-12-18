package xyz.nextalone.nagram.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** Pure JVM tests of the proxy list TXT import parsing and de-duplication. */
public class ProxyListLogicTest {

    @Test
    public void extractsLinksFromLinesSpacesAndCrlf() {
        String text = "\uFEFFtg://proxy?server=1.2.3.4&port=443&secret=ee00\r\n"
                + "garbage line\r\n"
                + "https://t.me/socks?server=a.b&port=1080&user=u&pass=p  https://t.me/proxy?server=x&port=1&secret=dd\r\n"
                + "\thttp://telegram.me/proxy?server=y&port=2&secret=aa\n"
                + "https://t.me/webproxy?server=example.com&secret=abc\n"
                + "https://example.com/proxy?server=z&port=3\n"
                + "tg://proxy?server=1.2.3.4&port=443&secret=ee00\n";
        List<String> links = ProxyListLogic.extractLinks(text);
        assertEquals(Arrays.asList(
                "tg://proxy?server=1.2.3.4&port=443&secret=ee00",
                "https://t.me/socks?server=a.b&port=1080&user=u&pass=p",
                "https://t.me/proxy?server=x&port=1&secret=dd",
                "http://telegram.me/proxy?server=y&port=2&secret=aa",
                "https://t.me/webproxy?server=example.com&secret=abc"), links);
        for (String l : links) assertTrue(l, !l.endsWith("\r"));
    }

    @Test
    public void extractHandlesEmpty() {
        assertTrue(ProxyListLogic.extractLinks(null).isEmpty());
        assertTrue(ProxyListLogic.extractLinks("").isEmpty());
        assertTrue(ProxyListLogic.extractLinks("hello\nworld").isEmpty());
    }

    @Test
    public void dedupeSkipsRepeatsAndExisting() {
        List<String> items = Arrays.asList("a", "b", "a", "c", "B", "d", "c");
        List<String> out = ProxyListLogic.dedupe(items, Arrays.asList("d"), s -> s.toLowerCase());
        assertEquals(Arrays.asList("a", "b", "c"), out);
    }

    @Test
    public void persianTextAroundLinksIsIgnored() {
        String text = "لیست پروکسی‌ها:\ntg://proxy?server=5.6.7.8&port=443&secret=ee11 سرور ایران\u200C\n";
        assertEquals(Arrays.asList("tg://proxy?server=5.6.7.8&port=443&secret=ee11"), ProxyListLogic.extractLinks(text));
    }
}
