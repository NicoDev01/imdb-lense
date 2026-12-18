"""Does Gemini name the title on covers that OCR cannot read?

    python eval/gemini_eval.py            score the stored answers in gemini_results.json
    python eval/gemini_eval.py --ask      ask Gemini again (needs GEMINI_API_KEY and the covers in eval/crops)

Both need catalog.json from dump_catalog.py. The covers are HBO artwork and not in the repository.
"""
import argparse
import base64
import json
import statistics
import time
import urllib.error
import urllib.request

from common import CATALOG, HERE, key, normalize

RESULTS = HERE / "gemini_results.json"
SCHEMA = {
    "type": "OBJECT",
    "properties": {
        "title": {"type": "STRING"},
        "original_title": {"type": "STRING"},
        "year": {"type": "INTEGER"},
        "type": {"type": "STRING", "enum": ["movie", "tv"]},
        "certain": {"type": "BOOLEAN"},
    },
    "required": ["title", "original_title", "year", "type", "certain"],
}


def ask(image, kind, model, secret):
    """Same request as Vision.body in the app."""
    page = {"movie": " The page lists films only.", "tv": " The page lists series only."}.get(kind, "")
    prompt = (f"This is one cover tile from the HBO Max app in Germany.{page}"
              " Which film or series is it? Give the title as written on the cover (German titles are common),"
              " the original title, the release year of exactly this version, movie or tv,"
              " and certain=false if you are guessing.")
    data = base64.b64encode(image.read_bytes()).decode()
    body = {"contents": [{"parts": [{"inline_data": {"mime_type": "image/jpeg", "data": data}}, {"text": prompt}]}],
            "generationConfig": {"responseMimeType": "application/json", "responseSchema": SCHEMA}}
    request = urllib.request.Request(
        f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
        data=json.dumps(body).encode(), headers={"x-goog-api-key": secret, "Content-Type": "application/json"})
    for attempt in range(4):
        start = time.time()
        try:
            with urllib.request.urlopen(request, timeout=30) as reply:
                answer = json.load(reply)
            return (json.loads(answer["candidates"][0]["content"]["parts"][0]["text"]),
                    int((time.time() - start) * 1000))
        except urllib.error.HTTPError as error:
            if error.code != 429 or attempt == 3:
                raise
            time.sleep(20)


def resolve(answer, names):
    """Same rule as Matcher.identify in the app."""
    year = answer["year"]
    both = (answer["title"], answer["original_title"])
    found = {h["p"]: h for t in both for h in names.get(normalize(t), [])}
    if not found:
        found = {h["p"]: h for t in both for h in names.get(normalize(t.split(":")[0]), [])
                 if abs(h.get("y", 0) - year) <= 1}
    if not found:
        return None
    typed = [h for h in found.values() if h["p"].startswith(answer["type"] + "/")] or list(found.values())
    return min(typed, key=lambda h: (abs(h.get("y", 0) - year), -h["v"]))["p"]


def group(item):
    if item["truth"] is None:
        return "not an HBO title"
    if item["guess"]:
        return "namesake"
    return "OCR found nothing" if item["pipeline"] is None else "control (OCR was right)"


def score(results):
    table = {}
    for r in results:
        row = table.setdefault(group(r), {"right": 0, "wrong": 0, "empty": 0})
        row["empty" if r["gemini"] is None else "right" if r["gemini"] == r["truth"] else "wrong"] += 1
    print(f"{'group':26}{'tiles':>6}{'right':>6}{'wrong':>6}{'empty':>6}")
    for name, row in table.items():
        print(f"{name:26}{sum(row.values()):6}{row['right']:6}{row['wrong']:6}{row['empty']:6}")
    times = sorted(r["ms"] for r in results)
    print(f"answer time: median {statistics.median(times):.0f} ms, p90 {times[int(len(times) * .9)]} ms, max {times[-1]} ms")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ask", action="store_true")
    parser.add_argument("--model", default="gemini-3.1-flash-lite")
    args = parser.parse_args()

    names = {}
    for title in json.loads(CATALOG.read_text(encoding="utf-8")):
        for name in {normalize(title["t"]), normalize(title["o"])}:
            if len(name) >= 3:
                names.setdefault(name, []).append(title)

    if args.ask:
        secret, results = key("GEMINI_API_KEY"), []
        for item in json.loads((HERE / "gemini_items.json").read_text(encoding="utf-8")):
            answer, ms = ask(HERE / item["img"], item["kind"], args.model, secret)
            results.append({**item, "answer": answer, "ms": ms})
            print(f"{ms:5} ms  {item['img']:28} {answer['title']!r} {answer['year']}", flush=True)
            time.sleep(4.2)  # free tier: about 15 requests a minute
    else:
        results = json.loads(RESULTS.read_text(encoding="utf-8"))
    for r in results:
        r["gemini"] = resolve(r["answer"], names)
    if args.ask:
        RESULTS.write_text(json.dumps(results, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    score(results)


if __name__ == "__main__":
    main()
