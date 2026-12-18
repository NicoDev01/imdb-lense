package de.imdblense.direct;

import java.io.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Learned covers on disk: fixed-size records (signature, rating) appended to one file.
 * Replaces SharedPreferences, which rewrote the whole XML (about 800 bytes per cover) on every new cover.
 */
final class Covers {
    static final int SIZE = 12 * 16 * 3;
    private final File file;

    Covers(File file) { this.file = file; }

    /** Pairs of signature and rating; a damaged tail record is ignored. */
    List<Object[]> load() throws IOException {
        List<Object[]> out = new ArrayList<>();
        if (!file.exists()) return out;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            byte[] sig = new byte[SIZE];
            while (true) {
                try { in.readFully(sig); out.add(new Object[]{sig.clone(), in.readInt()}); }
                catch (EOFException end) { return out; }
            }
        }
    }

    void add(byte[] signature, int rating) throws IOException {
        if (signature.length != SIZE) throw new IllegalArgumentException("signature size " + signature.length);
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file, true))) {
            out.write(signature);
            out.writeInt(rating);
        }
    }

    long bytes() { return file.length(); }
}
