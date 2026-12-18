package de.imdblense.direct;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;
import java.io.File;
import java.nio.IntBuffer;
import java.util.*;
import org.junit.Test;

/**
 * Tile finder on real HBO screenshots (eval/screens, not versioned: HBO artwork).
 * Skipped when the screenshots are missing.
 */
public class GridTest {
    static final File DIR = new File("../eval/screens");

    static int[][] locate(String name) throws Exception {
        File f = new File(DIR, name);
        assumeTrue("screenshot missing: " + f, f.exists());
        int[] argb = Png.read(f, new int[2]);
        return Grid.locate(Grid.downsample(IntBuffer.wrap(argb), 1920));
    }

    static int[] small(String name) throws Exception {
        File f = new File(DIR, name);
        assumeTrue("screenshot missing: " + f, f.exists());
        return Grid.downsample(IntBuffer.wrap(Png.read(f, new int[2])), 1920);
    }

    /** serien_09 is serien_08 one row further down: the half-visible row of 08 is the focused row of 09. */
    @Test public void halfVisibleRowMatchesItLaterWhenFocused() throws Exception {
        int[] a = small("serien_08.png"), b = small("serien_09.png");
        int[][] ca = Grid.locate(a), cb = Grid.locate(b);
        int[][] below = Grid.neighbours(a, ca, 1), above = Grid.neighbours(b, cb, -1);
        assertNotNull(below);
        assertNotNull(above);
        int hits = 0, false_hits = 0;
        for (int i = 0; i < 5; i++) {
            float[] f = Grid.visibleRange(below[i]);
            byte[] early = Grid.region(a, 1280, below[i], f[0], f[1]);
            for (int j = 0; j < 5; j++) {
                boolean same = Grid.same(early, Grid.region(b, 1280, cb[j], f[0], f[1]));
                if (same && i == j) hits++;
                if (same && i != j) false_hits++;
            }
            float[] g = Grid.visibleRange(above[i]);
            if (Grid.same(Grid.region(b, 1280, above[i], g[0], g[1]), Grid.region(a, 1280, ca[i], g[0], g[1]))) hits++;
        }
        assertEquals(0, false_hits);
        assertEquals(10, hits);
    }

    @Test public void pageKindFromTheLeftMenu() throws Exception {
        int films = 0, series = 0;
        assumeTrue(DIR.isDirectory());
        for (File f : DIR.listFiles()) {
            String n = f.getName();
            if (!n.endsWith(".png")) continue;
            String kind = Grid.page(small(n));
            if (n.startsWith("filme")) { assertEquals(n, "movie", kind); films++; }
            if (n.startsWith("serien")) { assertEquals(n, "tv", kind); series++; }
        }
        assertTrue(films > 20 && series > 20);
    }

    @Test public void wideRowBelowIsNotTakenForPosters() throws Exception {
        int[] a = small("serien_04.png");
        assertNull(Grid.neighbours(a, Grid.locate(a), 1));
    }

    @Test public void tileCountsPerLayout() throws Exception {
        Map<String, Integer> expected = new LinkedHashMap<>();
        for (int i = 0; i <= 19; i++) expected.put(String.format("filme_%02d.png", i), i == 13 || i == 15 ? 2 : 5);
        expected.put("filme_20.png", 4);      // small landscape tiles
        expected.put("serien_00.png", 0);     // hero banner, no tile focused
        expected.put("serien_02.png", 1);     // Top 10 row: numbers between tiles, only the focused one
        expected.put("serien_05.png", 2);     // wide tiles
        for (int i = 6; i <= 22; i++) expected.put(String.format("serien_%02d.png", i), 5);
        StringBuilder wrong = new StringBuilder();
        for (Map.Entry<String, Integer> e : expected.entrySet()) {
            int n = locate(e.getKey()).length;
            if (n != e.getValue()) wrong.append(e.getKey()).append(": ").append(n).append(" statt ").append(e.getValue()).append('\n');
        }
        assertEquals("", wrong.toString());
    }

    @Test public void posterBoxesMatchTheImages() throws Exception {
        int[][] boxes = locate("filme_03.png");
        // measured on the screenshot: first poster image 131..430 x 344..792, pitch 340
        assertTrue(Arrays.toString(boxes[0]), Math.abs(boxes[0][0] - 131) <= 2 && Math.abs(boxes[0][2] - 430) <= 2);
        assertTrue(Arrays.toString(boxes[1]), Math.abs(boxes[1][0] - 471) <= 2);
        assertTrue(Arrays.toString(boxes[4]), boxes[4][2] < 1800);
    }
}
