package de.imdblense.direct;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Matches the text read on a cover against the titles currently on HBO Max (TMDB list).
 * Tolerates OCR errors and missing or extra words; returns null when the choice is not clear.
 * Thresholds measured on 87 labelled HBO tiles (firetv/eval): 83% right, none wrong.
 */
final class Matcher {
    /** Score from which a much better known title counts as a rival of an inexact match. */
    static final double RIVAL = 0.55;
    static final double MIN = 0.68, MARGIN = 0.08;
    /** HBO labels printed on or over covers; compared with up to 2 OCR errors after normalizing. */
    static final String[] LABELS = {"hbo", "hbooriginal", "maxoriginal", "original", "top10", "endetbald", "neuhinzugefugt",
            "neuefolge", "neuestaffel", "neuefolgen", "baldverfugbar", "staffelfinale", "adultswim", "studios", "dcstudios",
            "extendedversion", "extendededition", "imdb"};
    static final Pattern NOISE = Pattern.compile("(?i)([0-9][.,][0-9]|S[0-9]+ bald online|[0-9]+-J.HRIGES JUBIL.UM|\\W*)");

    static boolean noise(String line) {
        if (NOISE.matcher(line.trim()).matches()) return true;
        String n = Lookup.normalize(line);
        for (String label : LABELS) {
            if (Math.abs(label.length() - n.length()) > 2) continue;
            if (n.length() >= 5 ? distance(n, label) <= 2 : n.equals(label)) return true;
        }
        return false;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1), Math.min(prev[j], cur[j - 1]) + 1);
            int[] x = prev; prev = cur; cur = x;
        }
        return prev[b.length()];
    }

    static final class Title {
        final String path; final int votes, year;
        Title(String path, int votes) { this(path, votes, 0); }
        Title(String path, int votes, int year) { this.path = path; this.votes = votes; this.year = year; }
    }

    static final class Line {
        final String text; final int top, left, height;
        Line(String text, int top, int left, int height) { this.text = text; this.top = top; this.left = left; this.height = height; }
    }

    static final class Result {
        final String path, reason;
        /** Release year when the title was guessed among namesakes, else 0. */
        final int year;
        Result(String path, String reason) { this(path, reason, 0); }
        Result(String path, String reason, int year) { this.path = path; this.reason = reason; this.year = year; }
    }

    private final Map<String, List<Title>> names;

    Matcher(Map<String, List<Title>> names) { this.names = names; }

    boolean isEmpty() { return names.isEmpty(); }

    /** {largest lines, all lines} normalized, noise removed; null without usable text. */
    static String[] texts(List<Line> raw) {
        List<Line> lines = new ArrayList<>();
        for (Line l : raw) if (!noise(l.text)) lines.add(l);
        if (lines.isEmpty()) return null;
        // reading order: words whose vertical centres are close form one row, read left to right
        Collections.sort(lines, (a, b) -> Integer.compare(a.top, b.top));
        List<Line> ordered = new ArrayList<>();
        for (int i = 0; i < lines.size(); ) {
            Line first = lines.get(i);
            int j = i + 1;
            while (j < lines.size() && sameRow(first, lines.get(j))) j++;
            List<Line> row = new ArrayList<>(lines.subList(i, j));
            Collections.sort(row, (a, b) -> Integer.compare(a.left, b.left));
            ordered.addAll(row);
            i = j;
        }
        lines = ordered;
        int max = 0;
        for (Line l : lines) max = Math.max(max, l.height);
        StringBuilder big = new StringBuilder(), all = new StringBuilder();
        for (Line l : lines) {
            String n = Lookup.normalize(l.text);
            all.append(n);
            if (l.height * 2 >= max) big.append(n);
        }
        if (all.length() < 3) return null;
        return new String[]{big.toString(), all.toString()};
    }

    /** Edit distance of t against the best matching substring of s. */
    static int sub(String t, String s) {
        int[] prev = new int[s.length() + 1], cur = new int[s.length() + 1];
        for (int i = 1; i <= t.length(); i++) {
            cur[0] = i;
            char tc = t.charAt(i - 1);
            for (int j = 1; j <= s.length(); j++) {
                int a = prev[j - 1] + (tc == s.charAt(j - 1) ? 0 : 1), b = prev[j] + 1, c = cur[j - 1] + 1;
                cur[j] = Math.min(a, Math.min(b, c));
            }
            int[] x = prev; prev = cur; cur = x;
        }
        int best = Integer.MAX_VALUE;
        for (int v : prev) best = Math.min(best, v);
        return best;
    }

    /** Similarity weighted by how much of the shorter string covers the longer one; 0 if too different. */
    static double score(String t, String s) {
        // three-letter titles ("Her", "Elf", "300") only when that is exactly the text: too many words contain them
        if (Math.min(t.length(), s.length()) < 4) return t.length() == 3 && t.equals(s) ? 1 : 0;
        int d; double sim, cov;
        if (t.length() <= s.length()) { d = sub(t, s); sim = 1 - d / (double) t.length(); cov = t.length() / (double) s.length(); }
        else { d = sub(s, t); sim = 1 - d / (double) s.length(); cov = s.length() / (double) t.length(); }
        if (t.length() <= 5 && d > 0) return 0;
        // a title found inside longer text has to explain most of it ("Girls" in "the girls bus")
        if (t.length() < s.length() && cov < 0.7) return 0;
        double need = Math.min(t.length(), s.length()) >= 15 ? 0.7 : 0.75;
        return sim >= need ? sim * (0.4 + 0.6 * cov) : 0;
    }

    /** The largest text on the cover has to be (roughly) part of the title or contain it. */
    /** Same text row: similar letter size and centres closer than half a letter height. */
    private static boolean sameRow(Line a, Line b) {
        int lo = Math.min(a.height, b.height), hi = Math.max(a.height, b.height);
        return hi <= lo * 1.5 && Math.abs(a.top + a.height / 2.0 - b.top - b.height / 2.0) < lo / 2.0;
    }

    static boolean explains(String t, String big) {
        if (big.length() <= t.length()) return 1 - sub(big, t) / (double) big.length() >= 0.6;
        return 1 - sub(t, big) / (double) t.length() >= 0.6;
    }

    Result match(List<Line> lines) { return match(lines, null); }

    /** kind: "movie" or "tv" when the page shows only films or only series, else null. */
    Result match(List<Line> lines, String kind) {
        String[] text = texts(lines);
        if (text == null) return new Result(null, "no text");
        String big = text[0];
        List<Object[]> res = new ArrayList<>();
        for (Map.Entry<String, List<Title>> e : names.entrySet()) {
            String t = e.getKey();
            // the largest line alone needs four letters ("WIR" under a small "THE" is not the film "Wir")
            double s = Math.max(score(t, text[1]), big.equals(text[1]) || big.length() < 4 ? 0 : score(t, big));
            if (s <= 0) continue;
            if (big.length() >= 4 && !explains(t, big)) continue;
            res.add(new Object[]{s, t, e.getValue()});
        }
        Collections.sort(res, (a, b) -> Double.compare((double) b[0], (double) a[0]));
        if (res.isEmpty() || (double) res.get(0)[0] < MIN) return new Result(null, "no title");
        double s = (double) res.get(0)[0];
        String t = (String) res.get(0)[1];
        @SuppressWarnings("unchecked") List<Title> hs = (List<Title>) res.get(0)[2];
        Set<String> paths = new HashSet<>();
        for (Title h : hs) paths.add(h.path);
        for (int i = 1; i < res.size(); i++) {
            if ((double) res.get(i)[0] < s - MARGIN) break;
            Set<String> other = new HashSet<>();
            @SuppressWarnings("unchecked") List<Title> hs2 = (List<Title>) res.get(i)[2];
            for (Title h : hs2) other.add(h.path);
            if (paths.containsAll(other)) continue;           // other spelling of the same title
            if (t.contains((String) res.get(i)[1])) continue; // shorter title inside the winner
            return new Result(null, "ambiguous");
        }
        // An obscure title read with OCR slips loses to a famous one that also fits ("wE\\/ENDETTA": V wie Vendetta,
        // not "Vendetta" with 23 votes): then nothing is shown.
        int votes = 0;
        for (Title h : hs) votes = Math.max(votes, h.votes);
        boolean inexact = sub(t, text[1]) > 0 && sub(t, big) > 0;
        for (int i = 1; i < res.size(); i++) {
                if ((double) res.get(i)[0] < RIVAL) break;
                // exact reads count too when the famous title contains the obscure one ("V wie Vendetta" / "Vendetta")
                if (!inexact && !((String) res.get(i)[1]).contains(t)) continue;
                @SuppressWarnings("unchecked") List<Title> hs2 = (List<Title>) res.get(i)[2];
                for (Title h : hs2) if (h.votes >= 20L * Math.max(votes, 1) && !paths.contains(h.path)) return new Result(null, "famous rival");
            }
        if (paths.size() > 1) {                                // namesakes, e.g. two films "Supergirl"
            List<Title> sorted = new ArrayList<>(hs);
            Collections.sort(sorted, (a, b) -> Integer.compare(b.votes, a.votes));
            for (Title h : sorted.subList(1, sorted.size()))
                if (!h.path.equals(sorted.get(0).path) && (long) h.votes * 10 > sorted.get(0).votes) return namesake(hs, kind);
            return new Result(sorted.get(0).path, "catalog");
        }
        return new Result(hs.get(0).path, "catalog");
    }

    /**
     * Catalog entry for a title named by Gemini: exact title or original title; else the part before a colon
     * ("Supergirl: Woman of Tomorrow"), then only with the same year (+-1), so "Faking It: Andrew Tate" does not
     * become the 2014 series "Faking It". Among several, the given type and the nearest year win.
     */
    Result identify(String title, String original, int year, String type) {
        Map<String, Title> found = new LinkedHashMap<>();
        for (String k : new String[]{Lookup.normalize(title), Lookup.normalize(original)})
            for (Title h : names.getOrDefault(k, Collections.emptyList())) found.put(h.path, h);
        if (found.isEmpty())
            for (String t : new String[]{title, original}) {
                String k = Lookup.normalize(t.split(":")[0]);
                for (Title h : names.getOrDefault(k, Collections.emptyList()))
                    if (Math.abs(h.year - year) <= 1) found.put(h.path, h);
            }
        if (found.isEmpty()) return new Result(null, "gemini not in catalog");
        List<Title> pool = new ArrayList<>();
        for (Title h : found.values()) if (h.path.startsWith(type + "/")) pool.add(h);
        if (pool.isEmpty()) pool.addAll(found.values());
        Title best = null;
        for (Title h : pool)
            if (best == null || Math.abs(h.year - year) < Math.abs(best.year - year)
                    || Math.abs(h.year - year) == Math.abs(best.year - year) && h.votes > best.votes) best = h;
        return new Result(best.path, "gemini");
    }

    /** The text fits several titles, e.g. two films "Supergirl": the newest of the page's kind, shown with its year. */
    private static Result namesake(List<Title> hs, String kind) {
        Title best = null;
        for (boolean strict : new boolean[]{true, false}) {
            for (Title h : hs) {
                if (strict && kind != null && !h.path.startsWith(kind + "/")) continue;
                if (best == null || h.year > best.year || h.year == best.year && h.votes > best.votes) best = h;
            }
            if (best != null) break;
        }
        if (best == null || best.year == 0) return new Result(null, "namesake");
        return new Result(best.path, "namesake guess", best.year);
    }
}
