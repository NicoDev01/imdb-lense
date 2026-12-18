package de.imdblense.direct;

import android.app.Activity;
import android.graphics.*;
import android.os.Bundle;
import android.util.Log;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.*;
import java.nio.IntBuffer;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;

/**
 * Measurement tool: runs the same tile detection and OCR as ScanService on screenshots in
 * external files/eval/*.png and writes eval.json next to them. Start with
 * adb shell am start -n de.imdblense.direct/.EvalActivity
 */
public final class EvalActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        new Thread(this::run).start();
    }

    private void run() {
        File dir = new File(getExternalFilesDir(null), "eval");
        TextRecognizer ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        long t0 = System.currentTimeMillis();
        Rapid.get(this);
        Log.i("LenseEval", "rapid init ms " + (System.currentTimeMillis() - t0));
        JSONArray out = new JSONArray();
        try {
            File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
            Arrays.sort(files);
            for (File f : files) {
                Bitmap shot = BitmapFactory.decodeFile(f.getPath());
                int[] argb = new int[1920 * 1080];
                shot.getPixels(argb, 0, 1920, 0, 0, 1920, 1080);
                shot.recycle();
                // Same memory layout as ImageReader RGBA_8888 read as little-endian ints.
                for (int i = 0; i < argb.length; i++) {
                    int c = argb[i];
                    argb[i] = (c & 0xff00ff00) | ((c >> 16) & 255) | ((c & 255) << 16);
                }
                int[] small = Grid.downsample(IntBuffer.wrap(argb), 1920);
                int[][] cards = Grid.locate(small);
                for (int i = 0; i < cards.length; i++) {
                    int[] full = cards[i];
                    JSONObject tile = new JSONObject().put("file", f.getName()).put("index", i)
                            .put("box", new JSONArray(full));
                    for (int scale : new int[]{1}) {
                        Bitmap crop = Grid.crop(IntBuffer.wrap(argb), 1920, full);
                        if (scale > 1) {
                            Bitmap big = Bitmap.createScaledBitmap(crop, crop.getWidth() * scale, crop.getHeight() * scale, true);
                            crop.recycle();
                            crop = big;
                        }
                        long t = System.currentTimeMillis();
                        Text text = Tasks.await(ocr.process(InputImage.fromBitmap(crop, 0)), 30, TimeUnit.SECONDS);
                        JSONArray lines = new JSONArray();
                        for (Text.TextBlock b : text.getTextBlocks()) for (Text.Line l : b.getLines()) {
                            Rect box = l.getBoundingBox();
                            if (box == null) continue;
                            lines.put(new JSONObject().put("t", l.getText()).put("top", box.top / scale)
                                    .put("h", box.height() / scale).put("left", box.left / scale).put("w", box.width() / scale)
                                    .put("conf", l.getConfidence()));
                        }
                        tile.put("x" + scale, lines).put("ms" + scale, System.currentTimeMillis() - t);
                        t = System.currentTimeMillis();
                        com.benjaminwan.ocrlibrary.OcrResult res = Rapid.detect(this, crop);
                        JSONArray rl = new JSONArray();
                        for (com.benjaminwan.ocrlibrary.TextBlock b : res.getTextBlocks()) {
                            int x0 = 9999, y0 = 9999, x1 = 0, y1 = 0;
                            for (com.benjaminwan.ocrlibrary.Point p : b.getBoxPoint()) {
                                x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY());
                            }
                            rl.put(new JSONObject().put("t", b.getText()).put("top", y0).put("h", y1 - y0).put("left", x0).put("w", x1 - x0));
                        }
                        tile.put("r", rl).put("msr", System.currentTimeMillis() - t);
                        crop.recycle();
                    }
                    out.put(tile);
                }
                Log.i("LenseEval", f.getName() + " tiles " + cards.length);
            }
            try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir, "eval.json")), "UTF-8")) {
                w.write(out.toString(1));
            }
            Log.i("LenseEval", "done " + out.length());
        } catch (Exception e) {
            Log.e("LenseEval", "failed", e);
        }
        ocr.close();
        finish();
    }
}
