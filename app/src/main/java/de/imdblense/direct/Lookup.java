package de.imdblense.direct;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import org.json.*;
import java.io.*;
import java.net.*;
import java.text.Normalizer;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Called by one serial worker. No network request is performed on the frame thread. */
final class Lookup {
    private static final long DAY = 86400000L;
    private static final int LIMIT = 900;
    private final SharedPreferences db;
    private final String tmdb, omdb, gemini;
    /** Own cap for Gemini requests per 24 h (free tier: about 500 a day, user reports, not official). */
    private static final int GEMINI_LIMIT = 400;
    private final java.io.File catalogFile;
    private volatile Matcher matcher = new Matcher(Collections.emptyMap());

    Lookup(Context context) throws IOException {
        db = context.getSharedPreferences("lookups", 0);
        catalogFile = new java.io.File(context.getFilesDir(), "hbo.json");
        try (BufferedReader input = new BufferedReader(new InputStreamReader(context.openFileInput("keys"), "UTF-8"))) {
            tmdb = input.readLine();
            omdb = input.readLine();
            String third = input.readLine();                 // optional: Gemini key for covers OCR cannot read
            gemini = third == null ? "" : third.trim();
            if (tmdb == null || omdb == null || tmdb.isEmpty() || omdb.isEmpty())
                throw new IOException("Missing keys");
        }
        // Format 1 skipped every title with namesakes, format 2 accepted single lines without
        // HBO check (wrong "Interview" for "Interview mit einem Vampir"). Drop title decisions and
        // learned covers; IMDb ratings per ID stay, so no OMDb request is repeated.
        if (db.getInt("format", 1) < 3) {
            SharedPreferences.Editor edit = db.edit();
            for (String key : db.getAll().keySet())
                if (key.startsWith("skip/") || key.startsWith("id/")) edit.remove(key);
            context.getSharedPreferences("covers", 0).edit().clear().commit();
            edit.putInt("format", 3).commit();
        }
    }

    static String normalize(String title) {
        return Normalizer.normalize(title.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "").replace("ß","ss").replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    static final class Match {
        final String path; final int votes;
        Match(String path, int votes) { this.path = path; this.votes = votes; }
    }

    /**
     * Chooses one TMDB entry among exact title matches; null if it stays ambiguous.
     * Entries offered on HBO Max in Germany come first. Without one, an entry needs
     * at least 50 votes, and a partial candidate gets no match at all. Several remaining entries need a leader with five times the votes.
     */
    static String pick(List<Match> exact, Set<String> onHbo, boolean partial) {
        List<Match> pool = new ArrayList<>();
        for (Match m : exact) if (onHbo.contains(m.path)) pool.add(m);
        boolean hbo = !pool.isEmpty();
        if (!hbo && partial) return null;
        if (!hbo) pool.addAll(exact);
        Collections.sort(pool, (a, b) -> Integer.compare(b.votes, a.votes));
        if (pool.isEmpty()) return null;
        Match top = pool.get(0);
        if (!hbo && top.votes < 50) return null;
        for (int i = 1; i < pool.size(); i++)
            if (!pool.get(i).path.equals(top.path) && (long) pool.get(i).votes * 5 > top.votes) return null;
        return top.path;
    }

    private JSONObject get(String url, boolean useTmdb) throws IOException, JSONException {
        HttpsURLConnection http = (HttpsURLConnection) new URL(url).openConnection();
        http.setInstanceFollowRedirects(false);
        http.setConnectTimeout(5000);
        http.setReadTimeout(6000);
        if (useTmdb && tmdb.length() > 40) http.setRequestProperty("Authorization","Bearer " + tmdb);
        try {
            int code = http.getResponseCode();
            if (code != 200) {
                if (code == 429 || code == 401 || code == 403)
                    db.edit().putLong("pause", System.currentTimeMillis() + 3600000L).apply();
                throw new IOException("API status " + code);
            }
            StringBuilder buffer = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(http.getInputStream(),"UTF-8"))) {
                String line;
                while ((line = in.readLine()) != null) buffer.append(line);
            }
            return new JSONObject(buffer.toString());
        } finally { http.disconnect(); }
    }

    private JSONObject tmdb(String path) throws IOException, JSONException {
        String url = "https://api.themoviedb.org/3/" + path + (path.contains("?") ? "&" : "?") + "language=de-DE";
        if (tmdb.length() <= 40) url += "&api_key=" + URLEncoder.encode(tmdb, "UTF-8");
        return get(url,true);
    }

    /** TMDB/JustWatch provider ids: HBO Max (1899) and HBO Max Amazon Channel (1825, e.g. Whistle). */
    private static final Set<Integer> HBO_MAX = new HashSet<>(Arrays.asList(1899, 1825));

    private boolean onHbo(String path) throws IOException, JSONException {
        JSONObject de = tmdb(path + "/watch/providers").optJSONObject("results");
        de = de == null ? null : de.optJSONObject("DE");
        if (de == null) return false;
        for (String kind : new String[]{"flatrate", "ads", "free"}) {
            JSONArray list = de.optJSONArray(kind);
            if (list != null) for (int i = 0; i < list.length(); i++)
                if (HBO_MAX.contains(list.getJSONObject(i).optInt("provider_id"))) return true;
        }
        return false;
    }

    private String identify(String title, String query, boolean partial) throws IOException, JSONException {
        JSONArray list = tmdb("search/multi?include_adult=false&query=" + URLEncoder.encode(title, "UTF-8")).getJSONArray("results");
        List<Match> exact = new ArrayList<>();
        for (int i=0; i<list.length(); i++) {
            JSONObject item = list.getJSONObject(i);
            String type = item.optString("media_type");
            if (!type.equals("movie") && !type.equals("tv")) continue;
            String field = type.equals("movie") ? "title" : "name";
            if (!normalize(item.optString(field)).equals(query)
                    && !normalize(item.optString("original_" + field)).equals(query)) continue;
            exact.add(new Match(type + "/" + item.getInt("id"), item.optInt("vote_count")));
        }
        Collections.sort(exact, (a, b) -> Integer.compare(b.votes, a.votes));
        Set<String> hbo = new HashSet<>();
        for (int i = 0; i < Math.min(3, exact.size()); i++)
            if (onHbo(exact.get(i).path)) hbo.add(exact.get(i).path);
        String path = pick(exact, hbo, partial);
        if (path == null) return null;
        String id = db.getString(path, null);
        if (id == null) id = tmdb(path + "/external_ids").optString("imdb_id");
        if (!id.matches("tt[0-9]+")) return null;
        db.edit().putString("id/" + query,id).putString(path,id).commit();
        return id;
    }

    /**
     * Loads the HBO title list and downloads it again when it is older than a week
     * (about 80 TMDB requests, 1.5 MB). Runs on the lookup worker.
     */
    void refreshCatalog() {
        try {
            if (matcher.isEmpty() && catalogFile.exists()) matcher = new Matcher(Catalog.index(new JSONArray(readFile(catalogFile))));
            // catalogs saved before release years were stored get replaced at once
            if (catalogFile.exists() && System.currentTimeMillis() - catalogFile.lastModified() < Catalog.MAX_AGE
                    && readFile(catalogFile).contains("\"y\":")) return;
            if (db.getLong("pause",0) > System.currentTimeMillis()) return;
            JSONArray all = new JSONArray();
            StringBuilder providers = new StringBuilder();
            for (int p : Catalog.PROVIDERS) providers.append(providers.length() > 0 ? "|" : "").append(p);
            for (String kind : new String[]{"movie", "tv"}) {
                for (int page = 1, pages = 1; page <= pages && page <= 500; page++) {
                    JSONObject reply = tmdb("discover/" + kind + "?watch_region=DE&include_adult=false&sort_by=popularity.desc"
                            + "&with_watch_monetization_types=" + URLEncoder.encode("flatrate|ads|free", "UTF-8")
                            + "&with_watch_providers=" + URLEncoder.encode(providers.toString(), "UTF-8") + "&page=" + page);
                    pages = reply.optInt("total_pages", 1);
                    JSONArray results = reply.getJSONArray("results");
                    for (int i = 0; i < results.length(); i++) all.put(Catalog.entry(kind, results.getJSONObject(i)));
                }
            }
            java.io.File tmp = new java.io.File(catalogFile.getPath() + ".tmp");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8")) { w.write(all.toString()); }
            if (!tmp.renameTo(catalogFile)) throw new IOException("rename");
            matcher = new Matcher(Catalog.index(all));
            Log.i("LenseDirect", "HBO catalog: " + all.length() + " titles");
        } catch (IOException | JSONException e) {
            Log.w("LenseDirect", "Catalog unavailable: " + e.getClass().getSimpleName());
        }
    }

    private static String readFile(java.io.File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    /**
     * Rating for the text lines read on one cover: first the HBO title list (no request until the
     * IMDb ID is needed), then an exact TMDB search for titles missing from the list. 0 if unknown.
     */
    boolean hasCatalog() { return !matcher.isEmpty(); }

    /** Finds the title in the HBO catalog; no network. */
    Matcher.Result match(List<Matcher.Line> lines, String kind) {
        Matcher.Result found = matcher.match(lines, kind);
        Log.i("LenseDirect", "Catalog " + (found.path == null ? found.reason : found.year > 0 ? "guess " + found.year : "hit"));
        return found;
    }

    boolean hasVision() { return !gemini.isEmpty() && !matcher.isEmpty(); }

    /**
     * Asks Gemini which title a cover shows; the catalog entry, or null (no key, limit, no answer, not on HBO).
     * One request per call; the caller stores the result per cover.
     */
    Matcher.Result vision(byte[] jpeg, String kind) {
        if (!hasVision()) return null;
        long now = System.currentTimeMillis();
        if (db.getLong("gpause",0) > now) return null;
        synchronized (this) {
            int slot = db.getInt("gnext",0);
            if (db.getLong("gslot/" + slot,0) > now - DAY) { Log.i("LenseDirect","Gemini daily cap reached"); return null; }
            if (!db.edit().putLong("gslot/" + slot,now).putInt("gnext",(slot+1)%GEMINI_LIMIT).commit()) return null;
        }
        HttpsURLConnection http = null;
        try {
            http = (HttpsURLConnection) new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                    + Vision.MODEL + ":generateContent").openConnection();
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(5000);
            http.setReadTimeout(15000);
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type","application/json");
            http.setRequestProperty("x-goog-api-key", gemini);
            byte[] body = Vision.body(jpeg, kind).toString().getBytes("UTF-8");
            try (java.io.OutputStream out = http.getOutputStream()) { out.write(body); }
            int code = http.getResponseCode();
            if (code != 200) {
                if (code == 429 || code == 401 || code == 403) db.edit().putLong("gpause", now + 3600000L).apply();
                Log.w("LenseDirect","Gemini status " + code);
                return null;
            }
            StringBuilder buffer = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(http.getInputStream(),"UTF-8"))) {
                String line;
                while ((line = in.readLine()) != null) buffer.append(line);
            }
            JSONObject a = Vision.answer(new JSONObject(buffer.toString()));
            if (a == null) { Log.i("LenseDirect","Gemini no answer"); return new Matcher.Result(null, "gemini no answer"); }
            Matcher.Result found = matcher.identify(a.optString("title"), a.optString("original_title"),
                    a.optInt("year"), a.optString("type"));
            Log.i("LenseDirect","Gemini \"" + a.optString("title") + "\" " + a.optInt("year") + " -> " + found.path
                    + " in " + (System.currentTimeMillis() - now) + " ms");
            return found;
        } catch (IOException | JSONException e) {
            Log.w("LenseDirect","Gemini unavailable: " + e.getClass().getSimpleName());
            return null;
        } finally {
            if (http != null) http.disconnect();
        }
    }

    /** IMDb rating for a TMDB path like movie/603, 0 if unknown. */
    int rate(String path) {
        String id = db.getString(path, null);
        try {
            if (id == null && db.getLong("pause",0) > System.currentTimeMillis()) return 0;
            if (id == null) id = tmdb(path + "/external_ids").optString("imdb_id");
        } catch (IOException | JSONException e) {
            Log.w("LenseDirect","Lookup unavailable: " + e.getClass().getSimpleName());
            return 0;
        }
        if (!id.matches("tt[0-9]+")) return 0;
        db.edit().putString(path, id).apply();
        return rating(id);
    }

    /** Without a catalog (first start offline): TMDB search over the title candidates. */
    int guess(List<Matcher.Line> lines) {
        List<String> words = new ArrayList<>();
        List<Integer> heights = new ArrayList<>();
        for (Matcher.Line l : lines) { words.add(l.text); heights.add(l.height); }
        List<Titles.Candidate> c = Titles.candidates(words, heights);
        return search(c.subList(0, Math.min(2, c.size())));
    }

    /** Tries the title candidates in order and returns the first rating found, 0 if none. */
    int search(List<Titles.Candidate> titles) {
        long now = System.currentTimeMillis();
        for (Titles.Candidate candidate : titles) {
            String title = candidate.text;
            String query = normalize(title);
            if (query.length() < 3 || query.length() > 85) continue;
            if (db.getLong("skip/" + query,0) > now) continue;
            String id = db.getString("id/" + query, null);
            if (id == null) {
                if (db.getLong("pause",0) > now) return 0;
                try {
                    id = identify(title, query, candidate.partial);
                } catch (IOException | JSONException e) {
                    db.edit().putLong("skip/" + query,now+900000L).apply();
                    Log.w("LenseDirect","Lookup unavailable: " + e.getClass().getSimpleName());
                    return 0;
                }
                if (id == null) {
                    db.edit().putLong("skip/" + query,now+DAY).apply();
                    continue;
                }
            }
            return rating(id);
        }
        return 0;
    }

    private int rating(String id) {
        // a preload and a focused read may ask for the same film at once: the second waits for the first answer
        synchronized (("rating/" + id).intern()) { return fetchRating(id); }
    }

    private int fetchRating(String id) {
        long now = System.currentTimeMillis();
        try {
            if (db.contains(id)) return db.getInt(id,0);
            if (db.getLong("pause",0) > now || db.getLong("wait/" + id,0) > now) return 0;
            // Reserve a slot before sending, including timeouts and process restarts.
            synchronized (this) {                       // several lookups run in parallel
                if (db.contains(id) || db.getLong("wait/" + id,0) > now) return db.getInt(id,0);
                int slot = db.getInt("next",0);
                if (db.getLong("slot/" + slot,0) > now - DAY) return 0;
                if (!db.edit().putLong("slot/" + slot,now).putInt("next",(slot+1)%LIMIT)
                        .putLong("wait/" + id,now+3600000L).commit()) return 0;
            }
            JSONObject reply = get("https://www.omdbapi.com/?i=" + id + "&apikey=" + URLEncoder.encode(omdb,"UTF-8"),false);
            if (!id.equals(reply.optString("imdbID"))) {
                if (reply.optString("Error").toLowerCase(Locale.ROOT).contains("limit"))
                    db.edit().putLong("pause",now+DAY).commit();
                return 0;
            }
            int value = (int)Math.round(reply.optDouble("imdbRating",0)*10);
            if (value < 1 || value > 100) {
                db.edit().putLong("wait/" + id,now+7*DAY).apply();   // no IMDb rating yet: ask again in a week
                return 0;
            }
            db.edit().putInt(id,value).remove("wait/" + id).commit();
            Log.i("LenseDirect","New IMDb rating stored");
            return value;
        } catch (IOException | JSONException e) {
            Log.w("LenseDirect","Rating unavailable: " + e.getClass().getSimpleName());
            return 0;
        }
    }
}
