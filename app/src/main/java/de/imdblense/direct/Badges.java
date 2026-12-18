package de.imdblense.direct;

import android.graphics.*;
import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/**
 * Overlay with one IMDb badge per tile. Badges fade in and out and glide to new positions instead of
 * jumping; tiles still being read show a shimmering placeholder of the same size.
 */
final class Badges extends View {
    /** Score value for a tile that is still being read. */
    static final int LOADING = -1;
    static final long FADE_IN = 160, FADE_OUT = 120, GLIDE = 90, SHIMMER = 1100;
    /** Pill size in 1080p px; a guessed namesake adds the year on a dark tab of width YEAR. */
    static final int W = 66, H = 44, YEAR = 70;

    /** Value shown for a tile: rating 1..100, plus year*1000 when the title was guessed among namesakes. */
    static int value(int rating, int year) { return rating <= 0 ? 0 : rating + (year > 0 ? year * 1000 : 0); }
    static int rating(int value) { return value % 1000; }
    static int year(int value) { return value / 1000; }

    private static final class Shown {
        float x, y, alpha;
        int tx, ty, score;
        boolean leaving;
    }

    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Shown> shown = new ArrayList<>();
    private long drawn;

    Badges(Context ctx) {
        super(ctx);
        brush.setTypeface(Typeface.DEFAULT_BOLD);
        shine.setShader(new LinearGradient(0, 0, 80, 0, new int[]{0x00ffffff, 0x30ffffff, 0x00ffffff}, null,
                Shader.TileMode.CLAMP));
    }

    /** Triples x, y, score (value(), or LOADING) in 1920x1080 coordinates. */
    void update(int[] values) {
        for (Shown s : shown) s.leaving = true;
        for (int i = 0; i + 2 < values.length; i += 3) {
            int x = values[i], y = values[i + 1], score = values[i + 2];
            if (score != LOADING && (score < 1 || rating(score) < 1 || rating(score) > 100)) continue;
            Shown best = null;
            float bestDistance = 260;   // a badge follows its tile; farther away it is a different tile
            for (Shown s : shown) {
                if (!s.leaving || s.score != score) continue;
                float d = Math.abs(s.tx - x) + Math.abs(s.ty - y);
                if (d < bestDistance) { best = s; bestDistance = d; }
            }
            if (best == null) {
                best = new Shown();
                best.x = x; best.y = y; best.score = score;
                shown.add(best);
            }
            best.tx = x; best.ty = y; best.leaving = false;
        }
        postInvalidateOnAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        long dt = drawn == 0 ? 16 : Math.min(50, now - drawn);
        drawn = now;
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        canvas.scale(getWidth() / 1920f, getHeight() / 1080f);
        boolean moving = false;
        for (int i = shown.size() - 1; i >= 0; i--) {
            Shown s = shown.get(i);
            s.alpha = s.leaving ? Math.max(0, s.alpha - dt / (float) FADE_OUT) : Math.min(1, s.alpha + dt / (float) FADE_IN);
            float k = Math.min(1, dt / (float) GLIDE);
            s.x += (s.tx - s.x) * k;
            s.y += (s.ty - s.y) * k;
            if (Math.abs(s.tx - s.x) < 0.5f) s.x = s.tx;
            if (Math.abs(s.ty - s.y) < 0.5f) s.y = s.ty;
            if (s.leaving && s.alpha == 0) { shown.remove(i); continue; }
            moving |= s.alpha != (s.leaving ? 0 : 1) || s.x != s.tx || s.y != s.ty || s.score == LOADING;
            if (s.score == LOADING) skeleton(canvas, s.x, s.y, s.alpha, now); else badge(canvas, s.x, s.y, s.score, s.alpha);
        }
        if (moving) postInvalidateOnAnimation(); else drawn = 0;
    }

    /** Rating only: green from 7.0, light grey below, dark rim for bright covers; a guessed namesake adds its year. */
    private void badge(Canvas canvas, float x, float y, int value, float alpha) {
        int score = rating(value), year = year(value);
        float w = W + (year > 0 ? YEAR : 0);
        brush.setColor(0xe0101218); brush.setAlpha(Math.round(alpha * 0xe0));
        canvas.drawRoundRect(x - 3, y - 3, x + w + 3, y + H + 3, 12, 12, brush);
        brush.setColor(score >= 70 ? 0xff55ef99 : 0xffe6e8ed); brush.setAlpha(Math.round(alpha * 255));
        canvas.drawRoundRect(x, y, x + W, y + H, 9, 9, brush);
        brush.setTextSize(31);
        brush.setColor(0xff0a1215); brush.setAlpha(Math.round(alpha * 255));
        String label = score == 100 ? "10" : score / 10 + "," + score % 10;
        canvas.drawText(label, x + W / 2f - brush.measureText(label) / 2, y + 33, brush);
        if (year > 0) {
            brush.setTextSize(25);
            brush.setColor(0xffc4c8d0); brush.setAlpha(Math.round(alpha * 255));
            String text = String.valueOf(year);
            canvas.drawText(text, x + W + YEAR / 2f - brush.measureText(text) / 2, y + 31, brush);
        }
    }

    private void skeleton(Canvas canvas, float x, float y, float alpha, long now) {
        brush.setColor(0xb0101218); brush.setAlpha(Math.round(alpha * 0xb0));
        canvas.drawRoundRect(x - 3, y - 3, x + W + 3, y + H + 3, 12, 12, brush);
        brush.setColor(0xff3a3f4a); brush.setAlpha(Math.round(alpha * 255));
        canvas.drawRoundRect(x, y, x + W, y + H, 9, 9, brush);
        // light band sweeping left to right
        float phase = (now % SHIMMER) / (float) SHIMMER;
        canvas.save();
        canvas.clipRect(x - 3, y - 3, x + W + 3, y + H + 3);
        canvas.translate(x - 80 + phase * (W + 160), y);
        shine.setAlpha(Math.round(alpha * 255));
        canvas.drawRect(0, -3, 80, H + 3, shine);
        canvas.restore();
    }
}
