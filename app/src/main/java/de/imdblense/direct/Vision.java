package de.imdblense.direct;

import android.util.Base64;
import org.json.*;

/**
 * Request and answer for Gemini (generateContent with structured output): which film or series a cover shows.
 * Used only for covers whose text OCR cannot read or that fit several catalog titles. Measured on 62 HBO tiles
 * (2026-12-18, gemini-3.1-flash-lite): 18 of 19 unreadable covers and 7 of 7 namesakes right, none wrong.
 */
final class Vision {
    static final String MODEL = "gemini-3.1-flash-lite";

    static JSONObject body(byte[] jpeg, String kind) throws JSONException {
        String page = "movie".equals(kind) ? " The page lists films only." : "tv".equals(kind) ? " The page lists series only." : "";
        String prompt = "This is one cover tile from the HBO Max app in Germany." + page
                + " Which film or series is it? Give the title as written on the cover (German titles are common),"
                + " the original title, the release year of exactly this version, movie or tv, and certain=false if you are guessing.";
        JSONObject schema = new JSONObject().put("type", "OBJECT")
                .put("properties", new JSONObject()
                        .put("title", new JSONObject().put("type", "STRING"))
                        .put("original_title", new JSONObject().put("type", "STRING"))
                        .put("year", new JSONObject().put("type", "INTEGER"))
                        .put("type", new JSONObject().put("type", "STRING").put("enum", new JSONArray().put("movie").put("tv")))
                        .put("certain", new JSONObject().put("type", "BOOLEAN")))
                .put("required", new JSONArray().put("title").put("original_title").put("year").put("type").put("certain"));
        JSONObject image = new JSONObject().put("inline_data", new JSONObject()
                .put("mime_type", "image/jpeg").put("data", encode(jpeg)));
        return new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("parts",
                        new JSONArray().put(image).put(new JSONObject().put("text", prompt)))))
                .put("generationConfig", new JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema));
    }

    private static String encode(byte[] data) {
        try { return Base64.encodeToString(data, Base64.NO_WRAP); }
        catch (RuntimeException notOnAndroid) { return java.util.Base64.getEncoder().encodeToString(data); }   // unit tests
    }

    /** The structured answer, or null when Gemini gave none (blocked, cut off, not JSON). */
    static JSONObject answer(JSONObject reply) {
        JSONArray candidates = reply.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) return null;
        JSONObject content = candidates.optJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null || parts.length() == 0) return null;
        try {
            JSONObject a = new JSONObject(parts.optJSONObject(0).optString("text"));
            return a.has("title") && a.has("year") ? a : null;
        } catch (JSONException e) {
            return null;
        }
    }
}
