package de.imdblense.direct;

import java.util.*;
import org.json.*;

/**
 * Titles on HBO Max Germany from TMDB discover (providers 1899 and 1825, JustWatch data).
 * Stored as [{"p":"movie/603","t":"Matrix","o":"The Matrix","v":27000,"y":1999}, ...].
 */
final class Catalog {
    static final int[] PROVIDERS = {1899, 1825};
    static final long MAX_AGE = 7L * 86400000L;

    static Map<String, List<Matcher.Title>> index(JSONArray list) throws JSONException {
        Map<String, List<Matcher.Title>> names = new HashMap<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.getJSONObject(i);
            Matcher.Title title = new Matcher.Title(e.getString("p"), e.optInt("v"), e.optInt("y"));
            Set<String> keys = new HashSet<>();
            keys.add(Lookup.normalize(e.optString("t")));
            keys.add(Lookup.normalize(e.optString("o")));
            for (String k : keys) if (k.length() >= 3) names.computeIfAbsent(k, x -> new ArrayList<>()).add(title);
        }
        return names;
    }

    /** Converts one TMDB discover result into a catalog entry. */
    static JSONObject entry(String kind, JSONObject r) throws JSONException {
        boolean movie = kind.equals("movie");
        return new JSONObject().put("p", kind + "/" + r.getInt("id"))
                .put("t", r.optString(movie ? "title" : "name")).put("o", r.optString(movie ? "original_title" : "original_name"))
                .put("v", r.optInt("vote_count")).put("y", year(r.optString(movie ? "release_date" : "first_air_date")));
    }

    static int year(String date) {
        return date.length() >= 4 && date.substring(0, 4).matches("[0-9]{4}") ? Integer.parseInt(date.substring(0, 4)) : 0;
    }
}
