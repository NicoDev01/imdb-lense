package de.imdblense.direct;

import android.content.Context;
import android.graphics.Bitmap;
import com.benjaminwan.ocrlibrary.OcrEngine;
import com.benjaminwan.ocrlibrary.OcrResult;

/**
 * One RapidOCR engine per process. A second OcrEngine in the same process returned garbage
 * (Chinese characters) on the stick, so service and EvalActivity share this one.
 */
final class Rapid {
    private static OcrEngine engine;

    static synchronized OcrEngine get(Context ctx) {
        if (engine == null) {
            OcrEngine e = new OcrEngine(ctx.getApplicationContext());
            e.setDoAngle(false);
            engine = e;
        }
        return engine;
    }

    static synchronized OcrResult detect(Context ctx, Bitmap crop) {
        Bitmap boxes = crop.copy(Bitmap.Config.ARGB_8888, true);
        try {
            return get(ctx).detect(crop, boxes, Math.max(crop.getWidth(), crop.getHeight()));
        } finally {
            boxes.recycle();
        }
    }
}
