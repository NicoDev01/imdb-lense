package de.imdblense.direct;

import static org.junit.Assert.*;
import org.json.*;
import org.junit.Test;

public class VisionTest {
    @Test public void requestCarriesImageSchemaAndPageKind() throws Exception {
        JSONObject body = Vision.body(new byte[]{1, 2, 3}, "movie");
        JSONArray parts = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts");
        assertEquals("AQID", parts.getJSONObject(0).getJSONObject("inline_data").getString("data"));
        assertEquals("image/jpeg", parts.getJSONObject(0).getJSONObject("inline_data").getString("mime_type"));
        assertTrue(parts.getJSONObject(1).getString("text").contains("films only"));
        JSONObject config = body.getJSONObject("generationConfig");
        assertEquals("application/json", config.getString("responseMimeType"));
        assertTrue(config.getJSONObject("responseSchema").getJSONObject("properties").has("year"));
        assertFalse(Vision.body(new byte[]{1}, null).toString().contains("only"));
    }

    @Test public void answerIsReadFromTheFirstCandidate() throws Exception {
        JSONObject reply = new JSONObject("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                + "\"{\\\"title\\\": \\\"Dune\\\", \\\"original_title\\\": \\\"Dune\\\", \\\"year\\\": 2021, \\\"type\\\": \\\"movie\\\", \\\"certain\\\": true}\"}]}}]}");
        JSONObject a = Vision.answer(reply);
        assertEquals("Dune", a.getString("title"));
        assertEquals(2021, a.getInt("year"));
    }

    @Test public void blockedOrEmptyReplyGivesNoAnswer() throws Exception {
        assertNull(Vision.answer(new JSONObject("{\"promptFeedback\":{\"blockReason\":\"OTHER\"}}")));
        assertNull(Vision.answer(new JSONObject("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}")));
        assertNull(Vision.answer(new JSONObject("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"kein json\"}]}}]}")));
    }
}
