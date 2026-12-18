package de.imdblense.direct;

import java.io.*;
import java.nio.file.Files;
import java.util.zip.Inflater;

/** Minimal PNG reader for 8-bit RGB/RGBA screenshots (javax.imageio is not on Android's test classpath). */
final class Png {
    /** Pixels as RGBA ints in little-endian order (0xAABBGGRR), like ImageReader RGBA_8888. */
    static int[] read(File f, int[] size) throws Exception {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(f.toPath())));
        in.skipBytes(8);
        int w = 0, h = 0, type = 0;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (true) {
            int len = in.readInt();
            byte[] kind = new byte[4]; in.readFully(kind);
            byte[] data = new byte[len]; in.readFully(data); in.skipBytes(4);
            String k = new String(kind, "ASCII");
            if (k.equals("IHDR")) {
                DataInputStream d = new DataInputStream(new ByteArrayInputStream(data));
                w = d.readInt(); h = d.readInt(); int depth = d.read(); type = d.read();
                if (depth != 8 || (type != 2 && type != 6) || data[12] != 0) throw new IOException("unsupported png");
            } else if (k.equals("IDAT")) idat.write(data);
            else if (k.equals("IEND")) break;
        }
        int bpp = type == 6 ? 4 : 3, stride = w * bpp;
        byte[] raw = new byte[(stride + 1) * h];
        Inflater inf = new Inflater();
        inf.setInput(idat.toByteArray());
        int n = 0;
        while (n < raw.length && !inf.finished()) n += inf.inflate(raw, n, raw.length - n);
        byte[] prev = new byte[stride], cur = new byte[stride];
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int filter = raw[y * (stride + 1)];
            System.arraycopy(raw, y * (stride + 1) + 1, cur, 0, stride);
            for (int i = 0; i < stride; i++) {
                int a = i >= bpp ? cur[i - bpp] & 255 : 0, b = prev[i] & 255, c = i >= bpp ? prev[i - bpp] & 255 : 0, x = cur[i] & 255;
                switch (filter) {
                    case 1: x += a; break;
                    case 2: x += b; break;
                    case 3: x += (a + b) / 2; break;
                    case 4: { int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
                              x += pa <= pb && pa <= pc ? a : pb <= pc ? b : c; break; }
                }
                cur[i] = (byte) x;
            }
            for (int xx = 0; xx < w; xx++) {
                int o = xx * bpp;
                out[y * w + xx] = 0xff000000 | ((cur[o + 2] & 255) << 16) | ((cur[o + 1] & 255) << 8) | (cur[o] & 255);
            }
            byte[] t = prev; prev = cur; cur = t;
        }
        size[0] = w; size[1] = h;
        return out;
    }
}
