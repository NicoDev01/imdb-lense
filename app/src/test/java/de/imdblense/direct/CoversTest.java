package de.imdblense.direct;

import static org.junit.Assert.*;
import java.io.*;
import java.util.List;
import org.junit.Test;

public class CoversTest {
    @Test public void storesAndLoadsCovers() throws Exception {
        File f = File.createTempFile("covers", ".bin");
        f.delete();
        Covers c = new Covers(f);
        assertTrue(c.load().isEmpty());
        byte[] a = new byte[Covers.SIZE], b = new byte[Covers.SIZE];
        a[0] = 1; b[Covers.SIZE - 1] = (byte) 200;
        c.add(a, 81);
        c.add(b, 64);
        List<Object[]> back = new Covers(f).load();
        assertEquals(2, back.size());
        assertArrayEquals(a, (byte[]) back.get(0)[0]);
        assertEquals(81, back.get(0)[1]);
        assertArrayEquals(b, (byte[]) back.get(1)[0]);
        assertEquals(64, back.get(1)[1]);
        assertEquals(2L * (Covers.SIZE + 4), c.bytes());
    }

    @Test public void ignoresTornLastRecord() throws Exception {
        File f = File.createTempFile("covers", ".bin");
        f.delete();
        Covers c = new Covers(f);
        c.add(new byte[Covers.SIZE], 70);
        try (FileOutputStream out = new FileOutputStream(f, true)) { out.write(new byte[100]); }   // power cut mid-write
        assertEquals(1, c.load().size());
    }
}
