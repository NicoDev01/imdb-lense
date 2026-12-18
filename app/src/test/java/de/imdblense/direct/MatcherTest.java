package de.imdblense.direct;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.junit.Test;

/** Replays OCR results recorded on the Fire TV (EvalActivity) against labelled HBO tiles. */
public class MatcherTest {
    static String read(String name) throws IOException {
        try (InputStream in = MatcherTest.class.getClassLoader().getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static Matcher catalog() throws Exception {
        return new Matcher(Catalog.index(new JSONArray(read("hbo_list.json"))));
    }

    static List<Matcher.Line> lines(JSONArray a) throws JSONException {
        List<Matcher.Line> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject l = a.getJSONObject(i);
            out.add(new Matcher.Line(l.getString("t"), l.getInt("top"), l.getInt("left"), l.getInt("h")));
        }
        return out;
    }

    /** Returns {right, wrong, missed} and prints every miss. */
    static int[] replay(String ocr, String truth, Set<String> skip) throws Exception {
        Matcher m = catalog();
        JSONArray tiles = new JSONArray(read(ocr));
        JSONObject labels = new JSONObject(read(truth));
        int right = 0, wrong = 0, missed = 0, guessRight = 0, guessWrong = 0;
        for (int i = 0; i < tiles.length(); i++) {
            JSONObject t = tiles.getJSONObject(i);
            if (skip.contains(t.getString("file")) || !labels.has(t.getString("file"))) continue;
            JSONArray row = labels.getJSONArray(t.getString("file"));
            int k = t.getInt("index");
            String expected = k < row.length() && !row.isNull(k) ? row.getString(k) : null;
            // the page kind as the stick reads it from the left menu (checked on all screenshots)
            String kind = t.getString("file").startsWith("filme") ? "movie" : t.getString("file").startsWith("serien") ? "tv" : null;
            Matcher.Result r = m.match(lines(t.getJSONArray("x1")), kind);
            System.out.println("res\t" + ocr + "\t" + t.getString("file") + "\t" + k + "\t" + r.path + (r.year > 0 ? "\tguess " + r.year : "\t" + r.reason));
            if (r.year > 0) {                                  // shown with its year: a marked guess, counted apart
                if (r.path.equals(expected)) guessRight++; else guessWrong++;
                System.out.println("guess " + t.getString("file") + " " + k + " " + r.path + " " + r.year + " truth " + expected);
                continue;
            }
            if (expected == null) { if (r.path != null) { wrong++; System.out.println("extra " + t.getString("file") + " " + k + " " + r.path); } continue; }
            if (expected.equals(r.path)) right++;
            else if (r.path == null) { missed++; System.out.println("miss  " + t.getString("file") + " " + k + " " + expected + " (" + r.reason + ")"); }
            else { wrong++; System.out.println("WRONG " + t.getString("file") + " " + k + " " + expected + " -> " + r.path); }
        }
        System.out.println("right " + right + ", wrong " + wrong + ", missed " + missed + ", guesses right " + guessRight + ", guesses wrong " + guessWrong);
        return new int[]{right, wrong, missed};
    }

    @Test public void filmePageFromTheTuningSet() throws Exception {
        int[] r = replay("ocr_filme.json", "truth_filme.json", new HashSet<>(Arrays.asList("filme_13.png", "filme_15.png")));
        assertEquals("wrong ratings", 0, r[1]);
        assertTrue("right " + r[0] + " of " + (r[0] + r[2]), r[0] >= 72);
    }

    /** Serien page and the wide/landscape rows: not used to choose any threshold. */
    @Test public void holdoutSet() throws Exception {
        int[] r = replay("ocr_holdout.json", "truth_holdout.json", Collections.emptySet());
        assertEquals("wrong ratings", 0, r[1]);
    }

    @Test public void compareRapidOcr() throws Exception {
        replay("rapid_filme.json", "truth_filme.json", new HashSet<>(Arrays.asList("filme_13.png", "filme_15.png")));
        replay("rapid_holdout.json", "truth_holdout.json", Collections.emptySet());
    }

    /** Live on the stick: "V wie Vendetta" read badly must not become the obscure "Vendetta" (23 votes). */
    @Test public void slipDoesNotPickObscureTitleOverFamousOne() throws Exception {
        Matcher.Result r = catalog().match(Arrays.asList(new Matcher.Line("wE\\/ENDETTA", 200, 10, 44)));
        assertNotEquals("movie/105462", r.path);
        // RapidOCR read only the big word
        assertNotEquals("movie/105462", catalog().match(Arrays.asList(new Matcher.Line("VENDETTA", 200, 10, 44),
                new Matcher.Line("WIE", 200, 60, 20))).path);
        List<Matcher.Line> rapid = Arrays.asList(new Matcher.Line("WIE", 197, 30, 30), new Matcher.Line("ENDETTA", 196, 70, 29));
        assertNotEquals("movie/105462", catalog().match(rapid).path);
    }

    @Test public void ocrSlipsStillMatch() throws Exception {
        Matcher m = catalog();
        assertEquals("movie/9340", m.match(Arrays.asList(new Matcher.Line("Goonies", 0, 0, 40))).path);
        assertEquals("movie/672", m.match(Arrays.asList(new Matcher.Line("2", 0, 200, 90),
                new Matcher.Line("UND DIE", 60, 0, 10), new Matcher.Line("KAMMER DES SCHRECKENS", 72, 0, 14))).path);
        assertNull(m.match(Arrays.asList(new Matcher.Line("Endet bald", 0, 0, 20))).path);
    }

    static Matcher.Result read(String text, String kind) throws Exception {
        return catalog().match(Arrays.asList(new Matcher.Line(text, 0, 0, 30)), kind);
    }

    /** Gemini names the title; only catalog titles count (answers measured on 62 HBO tiles, 2026-12-18). */
    @Test public void geminiAnswerResolvesAgainstCatalog() throws Exception {
        Matcher m = catalog();
        assertEquals("movie/438631", m.identify("Dune", "Dune", 2021, "movie").path);
        assertEquals("movie/268", m.identify("Batman", "Batman", 1989, "movie").path);
        assertEquals("movie/9651", m.identify("Supergirl", "Supergirl", 1984, "movie").path);
        // full title of the 2026 film; the catalog has "Supergirl": the part before the colon, same year
        assertEquals("movie/1081003", m.identify("Supergirl: Woman of Tomorrow", "Supergirl: Woman of Tomorrow", 2026, "movie").path);
        // a documentary "Faking It: Andrew Tate" is not the 2014 series "Faking It"
        assertNull(m.identify("Faking It: Andrew Tate", "Faking It: Andrew Tate", 2023, "tv").path);
        assertNull(m.identify("Love Life", "Love Life", 2020, "tv").path);   // not on HBO
        assertEquals(0, m.identify("Dune", "Dune", 2021, "movie").year);   // a named title is shown without year
    }

    /** Short titles read cleanly (live on the stick: "her", 54 px high, nothing else on the cover). */
    @Test public void shortTitleReadAloneMatches() throws Exception {
        Matcher.Result her = catalog().match(Arrays.asList(new Matcher.Line("her", 34, 92, 54)), "movie");
        assertEquals(her.reason, "movie/152601", her.path);
    }

    /** Namesakes: the newest one of the page's kind, marked with its year (it may be the wrong one). */
    @Test public void namesakesGiveNewestOfThePageKindWithYear() throws Exception {
        Matcher.Result supergirl = read("SUPERGIRL", "movie");
        assertEquals("movie/1081003", supergirl.path);
        assertEquals(2026, supergirl.year);
        Matcher.Result batman = read("BATMAN", "movie");          // the 1992 cartoon series is newer, but this is the film page
        assertEquals("movie/268", batman.path);
        assertEquals(1989, batman.year);
        assertEquals("tv/95249", read("GOSSIP GIRL", "tv").path);
        assertEquals("tv/2098", read("BATMAN", null).path);       // page unknown: newest of all
        Matcher.Result sure = read("INTERSTELLAR", "movie");
        assertEquals("movie/157336", sure.path);
        assertEquals(0, sure.year);                               // no namesake: no year shown
    }
}
