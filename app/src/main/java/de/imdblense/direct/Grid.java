package de.imdblense.direct;

import android.graphics.Bitmap;
import java.nio.IntBuffer;


/**
 * Finds the HBO focus frame and the tiles of its row.
 * Input: the frame scaled to 1280x720 (RGBA ints). Output: image boxes {left, top, right, bottom}
 * in 1920x1080 coordinates, left to right.
 * The focus frame is a 3px white line with a 6-7px dark gap inside it, on every tile size
 * (portrait posters, wide images, small landscape tiles). Tiles of a row have the same size and
 * a 40px gap, measured on HBO Max 22.2.0.77 at 1920x1080.
 */
final class Grid {
    static final int W = 1280, H = 720, GAP = 40;

    static boolean white(int color) {
        return (color & 255) > 204 && ((color>>8)&255)>204 && ((color>>16)&255)>204;
    }

    static boolean dark(int color) {
        return (color & 255) < 45 && ((color>>8)&255) < 45 && ((color>>16)&255) < 45;
    }

    /** Share of pixels in row y between x0 (incl.) and x1 (excl.) that are white (or dark). */
    private static float share(int[] px, int y, int x0, int x1, boolean wantWhite) {
        if (x1 <= x0) return 0;
        int hit = 0;
        for (int x = x0, o = y * W; x < x1; x++) if (wantWhite ? white(px[o + x]) : dark(px[o + x])) hit++;
        return hit / (float) (x1 - x0);
    }

    static int[][] locate(int[] px) {
        for (int y = 20; y < H - 60; y++) {
            int o = y * W;
            for (int x = 60; x < W - 80; x++) {
                if (!white(px[o + x])) continue;
                int s = x;
                while (x < W && white(px[o + x])) x++;
                if (x - s < 80 || share(px, y + 3, s, x, false) < 0.8f) continue;
                int[][] boxes = row(px, y, s, x);
                if (boxes != null) return boxes;
            }
        }
        return new int[0][];
    }

    /** Top line candidate at row y from s to e: find bottom line and side edges, then the row of tiles. */
    private static int[][] row(int[] px, int y, int s, int e) {
        int yb = -1;
        for (int y2 = y + 40; y2 < Math.min(H - 2, y + 520); y2++) {
            if (share(px, y2, s + 4, e - 4, true) > 0.9f && share(px, y2 - 3, s + 4, e - 4, false) > 0.8f) { yb = y2; break; }
        }
        if (yb < 0) return null;
        int ym = (y + yb) / 2, xl = -1, xr = -1;
        for (int c = Math.max(3, s - 10); c < s + 5; c++) if (white(px[ym * W + c]) && dark(px[ym * W + c + 3])) { xl = c; break; }
        for (int c = Math.min(W - 1, e + 10); c > e - 5; c--) if (white(px[ym * W + c]) && dark(px[ym * W + c - 3])) { xr = c; break; }
        if (xl < 0 || xr < 0) return null;
        double left = xl * 1.5 + 9, right = (xr + 1) * 1.5 - 10, top = y * 1.5 + 9, bottom = (yb + 1) * 1.5 - 10;
        double w = right - left;
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int k = -1; k >= -6; k--) {
            double l = left + k * (w + GAP), r = l + w;
            if (l < 115) break;
            if (!gap(px, r, top, bottom) || (l - GAP > 115 && !gap(px, l - GAP, top, bottom))) break;
            out.add(0, new int[]{(int) Math.round(l), (int) Math.round(top), (int) Math.round(r), (int) Math.round(bottom)});
        }
        for (int k = 0; k < 8; k++) {
            double l = left + k * (w + GAP), r = l + w;
            if (r > 1915) break;
            // the 40px gaps on both sides of a neighbour tile must be background
            // (Top 10 rows put big numbers there and have other spacing: only the focused tile counts)
            if (k != 0 && (!gap(px, l - GAP, top, bottom) || (r + GAP < 1920 && !gap(px, r, top, bottom)))) break;
            out.add(new int[]{(int) Math.round(l), (int) Math.round(top), (int) Math.round(r), (int) Math.round(bottom)});
        }
        return out.toArray(new int[0][]);
    }

    /** True if the 40px strip starting at x (1080p) is dark from 10% to 90% of the tile height. */
    /** Distance in px (1080p) between the images of two stacked rows (the row title sits in between), measured. */
    static final int GAP_BELOW = 92, GAP_ABOVE = 94;

    /**
     * Tiles of the partly visible row below (side 1) or above (side -1) the focused row, assuming the same
     * columns. Full (unclipped) boxes in 1080p, or null when that row has another layout or too little shows.
     */
    static int[][] neighbours(int[] px, int[][] cards, int side) {
        if (cards.length < 2) return null;
        int h = cards[0][3] - cards[0][1];
        int top = side > 0 ? cards[0][3] + GAP_BELOW : cards[0][1] - GAP_ABOVE - h;
        int y0 = Math.max(0, top), y1 = Math.min(1080, top + h);
        if (y1 - y0 < 120) return null;
        for (int i = 0; i + 1 < cards.length; i++) if (!gapBand(px, cards[i][2], y0, y1)) return null;
        // the image starts right after a dark band (the row title area is dark except the text on the left)
        int edge = side > 0 ? y0 - 6 : y1 + 5, darkEdge = 0;
        for (int[] c : cards) if (dark(px[(edge * 2 / 3) * W + (c[0] + c[2]) / 3])) darkEdge++;
        if (darkEdge * 2 < cards.length) return null;
        int[][] out = new int[cards.length][];
        for (int i = 0; i < cards.length; i++) out[i] = new int[]{cards[i][0], top, cards[i][2], top + h};
        return out;
    }

    /** Visible part of a tile as fractions of its height, with a small margin. */
    static float[] visibleRange(int[] box) {
        float h = box[3] - box[1];
        return new float[]{Math.max(0.03f, -box[1] / h + 0.03f), Math.min(0.97f, (1080 - box[1]) / h - 0.03f)};
    }

    /** Box clipped to the screen. */
    static int[] clip(int[] box) {
        return new int[]{box[0], Math.max(0, box[1]), box[2], Math.min(1080, box[3])};
    }

    /** Signature of the band f0..f1 of a tile (12x8 points), comparable between a half-visible and a full tile. */
    static byte[] region(int[] pixels, int stride, int[] box, float f0, float f1) {
        int left = box[0] * 2 / 3, width = (box[2] - box[0]) * 2 / 3, top = box[1] * 2 / 3, height = (box[3] - box[1]) * 2 / 3;
        byte[] value = new byte[12 * 8 * 3];
        int i = 0;
        for (int y = 0; y < 8; y++) for (int x = 0; x < 12; x++) {
            float f = f0 + (f1 - f0) * (1 + 2 * y) / 16f;
            int py = Math.max(2, Math.min(H - 3, top + Math.round(height * f)));
            int pxx = left + width * (1 + 2 * x) / 24;
            if ((pxx - left) * 3 / 2 < 160 && f * (box[3] - box[1]) < 72) { i += 3; continue; }   // badge corner
            int r = 0, g = 0, b = 0;
            for (int j = -2; j <= 2; j++) for (int k = -2; k <= 2; k++) {
                int c = pixels[(py + j) * stride + pxx + k];
                r += c & 255; g += (c >> 8) & 255; b += (c >> 16) & 255;
            }
            value[i++] = (byte) (r / 25); value[i++] = (byte) (g / 25); value[i++] = (byte) (b / 25);
        }
        return value;
    }

    /**
     * Which HBO page is open, from the highlighted icon in the left menu (white, the others grey):
     * "movie" (Filme), "tv" (Serien) or null (home, search, menu hidden). Checked on 54 screenshots.
     */
    static String page(int[] px) {
        boolean tv = icon(px, 475), film = icon(px, 540);
        return tv == film ? null : film ? "movie" : "tv";
    }

    private static boolean icon(int[] px, int y1080) {
        int bright = 0;
        for (int y = (y1080 - 14) * 2 / 3; y <= (y1080 + 14) * 2 / 3; y++)
            for (int x = 55 * 2 / 3; x <= 83 * 2 / 3; x++) {
                int c = px[y * W + x];
                if ((c & 255) > 230 && ((c >> 8) & 255) > 230 && ((c >> 16) & 255) > 230) bright++;
            }
        return bright >= 6;
    }

    /** True if a signature is nearly one colour (black band, plain background): useless as a key. */
    static boolean flat(byte[] sig) {
        long sum = 0;
        for (byte b : sig) sum += b & 255;
        double mean = sum / (double) sig.length, dev = 0;
        for (byte b : sig) dev += Math.abs((b & 255) - mean);
        return dev / sig.length < 12;
    }

    /** Like gap(), over the band y0..y1 only. */
    private static boolean gapBand(int[] px, double x, int y0, int y1) {
        int hit = 0, all = 0;
        for (int c = 6; c <= 34; c += 7)
            for (int k = 1; k <= 8; k++) {
                all++;
                int y = y0 + (y1 - y0) * k / 9;
                if (dark(px[(y * 2 / 3) * W + (int) ((x + c) / 1.5)])) hit++;
            }
        return hit >= all * 0.9;
    }

    private static boolean gap(int[] px, double x, double top, double bottom) {
        int hit = 0, all = 0;
        for (int c = 6; c <= 34; c += 7)
            for (double f = 0.1; f < 0.95; f += 0.1) {
                all++;
                if (dark(px[(int) ((top + (bottom - top) * f) / 1.5) * W + (int) ((x + c) / 1.5)])) hit++;
            }
        return hit >= all * 0.9;
    }

    /**
     * Colour key of a tile: 12x16 averaged points on the 1280x720 frame inside the 1080p box.
     * Points under our own badge (top-left 160x72 at 1080p) are left at 0, so a drawn badge
     * never changes the key.
     */
    static byte[] signature(int[] pixels, int stride, int[] box) {
        int left=box[0]*2/3, top=box[1]*2/3, width=(box[2]-box[0])*2/3, height=(box[3]-box[1])*2/3;
        byte[] value = new byte[12*16*3];
        int i=0;
        for(int y=0;y<16;y++) for(int x=0;x<12;x++) {
            int py=top+height*(1+2*y)/32;
            int px=left+width*(1+2*x)/24;
            if ((px-left)*3/2 < 160 && (py-top)*3/2 < 72) { i+=3; continue; }
            int r=0,g=0,b=0;
            for(int j=-2;j<=2;j++) for(int k=-2;k<=2;k++) {
                int c=pixels[(py+j)*stride+px+k];
                r+=c&255; g+=(c>>8)&255; b+=(c>>16)&255;
            }
            value[i++]=(byte)(r/25);
            value[i++]=(byte)(g/25);
            value[i++]=(byte)(b/25);
        }
        return value;
    }

    static boolean same(byte[] a, byte[] b) {
        if (a==null || b==null || a.length!=b.length) return false;
        int diff=0;
        for(int i=0;i<a.length;i++) {
            diff+=Math.abs((a[i]&255)-(b[i]&255));
            if(diff>6*a.length) return false;
        }
        return true;
    }

    /** Nearest-neighbour 1920x1080 to 1280x720, the resolution the layouts are measured in. */
    static int[] downsample(IntBuffer frame, int stride) {
        return downsample(frame, stride, new int[1280*720], new int[1920]);
    }

    static int[] downsample(IntBuffer frame, int stride, int[] small, int[] row) {
        for (int y=0;y<720;y++) {
            frame.position(y*3/2*stride);
            frame.get(row,0,1920);
            for (int x=0,o=y*1280;x<1280;x++) small[o+x]=row[x*3/2];
        }
        return small;
    }

    /** Copies a rectangle of the full-resolution RGBA frame into an ARGB bitmap. */
    static Bitmap crop(IntBuffer frame, int stride, int[] box) {
        int w=box[2]-box[0], h=box[3]-box[1];
        int[] colors = new int[w*h];
        for (int y=0;y<h;y++) {
            frame.position((box[1]+y)*stride+box[0]);
            frame.get(colors,y*w,w);
        }
        for (int i=0;i<colors.length;i++){
            int c=colors[i];
            colors[i]=0xff000000|((c&255)<<16)|(c&0xff00)|((c>>16)&255);
        }
        return Bitmap.createBitmap(colors,w,h,Bitmap.Config.ARGB_8888);
    }
}
