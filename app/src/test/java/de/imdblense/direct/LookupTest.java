package de.imdblense.direct;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class LookupTest {
    private static List<Lookup.Match> list(Object... pairs) {
        List<Lookup.Match> out = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) out.add(new Lookup.Match((String) pairs[i], (Integer) pairs[i + 1]));
        return out;
    }
    private static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    @Test public void singleWellKnownMatch() {
        assertEquals("movie/807", Lookup.pick(list("movie/807", 21000), set(), false));
    }
    // Measured on TMDB 2026-12-18: Magnolia 1999 (4302 votes, HBO DE) vs 1972 (2) vs 2019 (1)
    @Test public void hboEntryWinsAmongNamesakes() {
        assertEquals("movie/334", Lookup.pick(list("movie/334", 4302, "movie/1", 2, "movie/2", 1), set("movie/334"), false));
    }
    // Dune 2021 (16316, HBO) vs Dune 1984 (3680, not HBO)
    @Test public void hboBeatsStrongRemake() {
        assertEquals("movie/438631", Lookup.pick(list("movie/841", 3680, "movie/438631", 16316), set("movie/438631"), false));
    }
    // Oppenheimer 2023 (13176) vs 1980 (13) vs 2024 (0), none on HBO DE
    @Test public void clearlyDominantWithoutHbo() {
        assertEquals("movie/872585", Lookup.pick(list("movie/872585", 13176, "tv/1", 13, "movie/3", 0), set(), false));
    }
    @Test public void closeRemakesStayAmbiguous() {
        assertNull(Lookup.pick(list("movie/1", 5000, "movie/2", 3000), set(), false));
    }
    @Test public void bothOnHboStillNeedsDominance() {
        assertNull(Lookup.pick(list("movie/1", 5000, "movie/2", 3000), set("movie/1", "movie/2"), false));
        assertEquals("movie/1", Lookup.pick(list("movie/1", 5000, "movie/2", 300), set("movie/1", "movie/2"), false));
    }
    @Test public void obscureSingleMatchNotOnHboIsRejected() {
        assertNull(Lookup.pick(list("movie/9", 3), set(), false));
    }
    @Test public void obscureSingleMatchOnHboIsAccepted() {
        assertEquals("tv/9", Lookup.pick(list("tv/9", 3), set("tv/9"), false));
    }
    @Test public void normalizeKeepsGermanTitlesComparable() {
        assertEquals("2001odysseeimweltraum", Lookup.normalize("2001: Odyssee im Weltraum"));
        assertEquals("diegrossestille", Lookup.normalize("Die große Stille"));
    }

    // Device test 2026-12-18: the line "INTERVIEW" of "Interview mit einem Vampir" matched "Interview" (2007, not on HBO)
    @Test public void partialLineNeedsHbo() {
        assertNull(Lookup.pick(list("movie/14325", 300), set(), true));
        assertEquals("movie/628", Lookup.pick(list("movie/628", 3000), set("movie/628"), true));
    }
}
