"""Keys from .env in the repository root (or the environment) and title normalisation as in Lookup.normalize."""
import os
import pathlib
import re
import unicodedata

HERE = pathlib.Path(__file__).resolve().parent
CATALOG = HERE / "catalog.json"


def key(name):
    if os.environ.get(name):
        return os.environ[name]
    env = HERE.parent / ".env"
    for line in env.read_text(encoding="utf-8").splitlines() if env.exists() else []:
        found = re.match(rf"\s*(?:VITE_)?{name}\s*=\s*[\"']?([^\"'\s]+)", line)
        if found:
            return found[1]
    raise SystemExit(f"{name} is missing: copy .env.example to .env and fill it in")


def normalize(title):
    text = unicodedata.normalize("NFKD", (title or "").lower())
    text = "".join(c for c in text if not unicodedata.combining(c)).replace("ß", "ss")
    return re.sub(r"[^\w]|_", "", text)
