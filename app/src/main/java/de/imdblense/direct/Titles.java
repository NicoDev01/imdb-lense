package de.imdblense.direct;

import java.util.*;

/** Turns the text lines read on a cover into title queries, most likely first. */
final class Titles {
    static final String NOISE = "(?i)(HBO|HBO ORIGINAL|ORIGINAL|TOP ?10|Endet bald|Bald verfügbar|IMDb|[0-9][.,][0-9])";
    static final int MAX = 6;

    static final class Candidate {
        final String text;
        /** Built from only some of the large lines, so a namesake is more likely. */
        final boolean partial;
        Candidate(String text, boolean partial) { this.text = text; this.partial = partial; }
        @Override public String toString() { return text; }
    }

    /**
     * lines in reading order, heights = pixel height of each line.
     * Order: all large lines together (the title block), neighbouring large lines,
     * single large lines by size, and finally all text as before.
     */
    static List<Candidate> candidates(List<String> lines, List<Integer> heights) {
        List<String> text = new ArrayList<>();
        List<Integer> size = new ArrayList<>();
        int max = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim().replaceAll("\\s+", " ");
            if (line.matches(NOISE) || Lookup.normalize(line).length() < 3) continue;
            text.add(line);
            size.add(heights.get(i));
            max = Math.max(max, heights.get(i));
        }
        List<Integer> big = new ArrayList<>();
        for (int i = 0; i < text.size(); i++) if (size.get(i) * 2 >= max) big.add(i);

        LinkedHashMap<String, Candidate> out = new LinkedHashMap<>();
        add(out, join(text, big), false);
        for (int i = 0; i + 1 < big.size(); i++)
            if (big.get(i + 1) == big.get(i) + 1) add(out, text.get(big.get(i)) + " " + text.get(big.get(i + 1)), true);
        List<Integer> bySize = new ArrayList<>(big);
        Collections.sort(bySize, (a, b) -> Integer.compare(size.get(b), size.get(a)));
        for (int i : bySize) add(out, text.get(i), true);
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < text.size(); i++) all.add(i);
        String whole = join(text, all);

        List<Candidate> result = new ArrayList<>(out.values());
        if (result.size() >= MAX) result = new ArrayList<>(result.subList(0, MAX - 1));
        String key = Lookup.normalize(whole);
        if (key.length() >= 3 && key.length() <= 85 && !out.containsKey(key)) result.add(new Candidate(whole, false));
        return result;
    }

    private static String join(List<String> text, List<Integer> pick) {
        StringBuilder b = new StringBuilder();
        for (int i : pick) { if (b.length() > 0) b.append(' '); b.append(text.get(i)); }
        return b.toString();
    }

    private static void add(Map<String, Candidate> out, String title, boolean partial) {
        String key = Lookup.normalize(title);
        if (key.length() >= 3 && key.length() <= 85 && !out.containsKey(key)) out.put(key, new Candidate(title, partial));
    }
}
