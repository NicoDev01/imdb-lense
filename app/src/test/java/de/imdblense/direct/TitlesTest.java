package de.imdblense.direct;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class TitlesTest {
    private static List<Titles.Candidate> read(Object... pairs) {
        List<String> text = new ArrayList<>(); List<Integer> h = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) { text.add((String) pairs[i]); h.add((Integer) pairs[i + 1]); }
        return Titles.candidates(text, h);
    }
    private static List<String> run(Object... pairs) {
        List<String> out = new ArrayList<>();
        for (Titles.Candidate c : read(pairs)) out.add(c.text);
        return out;
    }
    private static boolean partial(List<Titles.Candidate> list, String text) {
        for (Titles.Candidate c : list) if (c.text.equals(text)) return c.partial;
        throw new AssertionError("missing " + text);
    }

    @Test public void bigTitleIsTriedBeforeActorNames() {
        List<String> c = run("LEONARDO DICAPRIO", 9, "INCEPTION", 30, "Ihr Verstand ist der Tatort", 7);
        assertEquals("INCEPTION", c.get(0));
    }
    @Test public void titleOverTwoLinesIsJoined() {
        List<String> c = run("HOUSE OF THE", 22, "DRAGON", 30, "HBO ORIGINAL", 8);
        assertEquals("HOUSE OF THE DRAGON", c.get(0));
        assertFalse(c.contains("HBO ORIGINAL"));
    }
    @Test public void numberAndSubtitleStayTogether() {
        List<String> c = run("2001", 25, "Odyssee im Weltraum", 14);
        assertEquals("2001 Odyssee im Weltraum", c.get(0));
    }
    @Test public void wholeTextStaysAsLastResort() {
        List<String> c = run("INCEPTION", 30, "Der Traum", 8);
        assertEquals("INCEPTION", c.get(0));
        assertEquals("INCEPTION Der Traum", c.get(c.size() - 1));
    }
    @Test public void noiseAndTooShortLinesAreDropped() {
        List<String> c = run("TOP 10", 30, "7,4", 20, "ab", 40, "SIEBEN", 28);
        assertEquals(Collections.singletonList("SIEBEN"), c);
    }
    @Test public void atMostSixCandidatesWithoutDuplicates() {
        List<String> c = run("Eins", 10, "Zwei", 11, "Drei", 12, "Vier", 13, "Fuenf", 14, "Sechs", 15, "Sieben", 16);
        assertTrue(c.size() <= 6);
        assertEquals(new HashSet<>(c).size(), c.size());
    }

    @Test public void onlyTitleBlockAndWholeTextAreComplete() {
        List<Titles.Candidate> c = read("INTERVIEW", 30, "MIT EINEM", 12, "VAMPIR", 30);
        assertEquals("INTERVIEW VAMPIR", c.get(0).text);
        assertFalse(partial(c, "INTERVIEW VAMPIR"));
        assertTrue(partial(c, "VAMPIR"));
        assertTrue(partial(c, "INTERVIEW"));
        assertFalse(partial(c, "INTERVIEW MIT EINEM VAMPIR"));
    }
}
