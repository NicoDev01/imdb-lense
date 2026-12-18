"""Write the titles on HBO Max Germany to catalog.json: the same TMDB request and format as the app (Lookup, Catalog)."""
import json
import urllib.request

from common import CATALOG, key

TMDB = key("TMDB_API_KEY")


def get(path):
    url = f"https://api.themoviedb.org/3/{path}&language=de-DE"
    headers = {}
    if len(TMDB) > 40:  # v4 read access token; the short v3 key goes into the URL
        headers["Authorization"] = f"Bearer {TMDB}"
    else:
        url += f"&api_key={TMDB}"
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=20) as reply:
        return json.load(reply)


def main():
    titles = []
    for kind, title, date in (("movie", "title", "release_date"), ("tv", "name", "first_air_date")):
        page = pages = 1
        while page <= pages:
            reply = get(f"discover/{kind}?watch_region=DE&with_watch_providers=1899%7C1825"
                        f"&with_watch_monetization_types=flatrate%7Cads%7Cfree&include_adult=false"
                        f"&sort_by=popularity.desc&page={page}")
            pages = min(reply["total_pages"], 500)
            for r in reply["results"]:
                titles.append({"p": f"{kind}/{r['id']}", "t": r.get(title), "o": r.get(f"original_{title}"),
                               "v": r.get("vote_count", 0), "y": int((r.get(date) or "0")[:4])})
            page += 1
    CATALOG.write_text(json.dumps(titles, ensure_ascii=False), encoding="utf-8")
    print(len(titles), "titles ->", CATALOG)


if __name__ == "__main__":
    main()
