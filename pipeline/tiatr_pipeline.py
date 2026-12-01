"""Local Tiatr Data Pipeline (2-Month Rolling Window).

Target venue: Pai Tiatrist Hall / Ravindra Bhavan, Margao.
Runs 100% locally (no Gemini or cloud API keys required):
- Enforces the rolling 2-month window (current month + next month)
- Deduplicates shows by normalized (title, date, time)
- Sorts chronologically by date and showtime
- Optionally checks Ravindra Bhavan Margao's public upcoming events page (--fetch-rbm)
- Outputs a clean, app-ready `shows` list in pipeline/tiatr_shows_2month.json
"""

from __future__ import annotations

import argparse
import html
import json
import re
import shutil
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

import requests
from bs4 import BeautifulSoup

BASE_DIR = Path(__file__).resolve().parent
DATA_FILE = BASE_DIR / "tiatr_shows_2month.json"
POSTERS_DIR = BASE_DIR / "posters"
THUMBS_DIR = BASE_DIR / "thumbnails"
DOCS_DIR = BASE_DIR.parent / "docs"
ANDROID_ASSETS_DIR = BASE_DIR.parent / "android" / "app" / "src" / "main" / "assets"

HEADERS = {"User-Agent": "AmchoGoem-LocalPipeline/1.0"}
TIMEOUT = 15
RBM_EVENTS_URL = "https://ravindrabhavanmargao.com/events-list/"
RBM_HOME_URL = "https://ravindrabhavanmargao.com/"


def get_two_month_window(now: datetime | None = None) -> tuple[set[str], str]:
    """Return (allowed YYYY-MM set, exclusive upper bound YYYY-MM-DD) for current + next month."""
    now = now or datetime.now()
    cur_ym = now.strftime("%Y-%m")
    if now.month == 12:
        next_year, next_month = now.year + 1, 1
    else:
        next_year, next_month = now.year, now.month + 1
    if next_month == 12:
        end_year, end_month = next_year + 1, 1
    else:
        end_year, end_month = next_year, next_month + 1
    return {cur_ym, f"{next_year:04d}-{next_month:02d}"}, f"{end_year:04d}-{end_month:02d}-01"


def normalize_key(show: dict[str, Any]) -> tuple[str, str, str]:
    """Build a deduplication key from normalized title, date, and time."""
    title = re.sub(r"[^a-z0-9]+", "", str(show.get("title") or "").lower())
    date_str = str(show.get("date") or "").strip()
    time_str = re.sub(r"\s+", "", str(show.get("time") or "").upper())
    return (title, date_str, time_str)


def time_sort_key(time_str: str | None) -> tuple[int, int]:
    """Convert '03:30 PM' or '07:30 PM' to (hour24, minute) for sorting."""
    if not time_str:
        return (23, 59)
    m = re.search(r"(\d{1,2}):(\d{2})\s*([AP]M)?", time_str.upper())
    if not m:
        return (23, 59)
    hour, minute = int(m.group(1)), int(m.group(2))
    ampm = m.group(3)
    if ampm == "PM" and hour != 12:
        hour += 12
    elif ampm == "AM" and hour == 12:
        hour = 0
    return (hour, minute)


def is_south_goa_venue(show: dict[str, Any]) -> bool:
    """Return True if the show is at a supported South Goa auditorium."""
    venue = str(show.get("venue") or "").lower()
    return any(
        kw in venue
        for kw in (
            "pai hall",
            "pai tiatrist",
            "ravindra bhavan, margao",
            "ravindra bhavan margao",
            "gvn",
            "g.v.n",
            "gomantak vidya",
            "sanvordem",
            "curchorem",
            "vasco",
            "baina",
            "canacona",
        )
    )


def merge_shows(existing: dict[str, Any], incoming: dict[str, Any]) -> dict[str, Any]:
    """Merge two duplicate show records, preferring non-null fields and verified=True."""
    merged = dict(existing)
    for k, v in incoming.items():
        if v is not None and (merged.get(k) is None or merged.get(k) == ""):
            merged[k] = v
    merged["verified"] = bool(existing.get("verified") or incoming.get("verified"))
    return merged


def fetch_rbm_events(window_end: str) -> list[dict[str, Any]]:
    """Fetch upcoming events from Ravindra Bhavan Margao website within 2-month window."""
    results: list[dict[str, Any]] = []
    seen_urls: set[str] = set()
    cutoff_date = (datetime.now() - timedelta(days=5)).strftime("%Y-%m-%d")

    for url in (RBM_EVENTS_URL, RBM_HOME_URL):
        try:
            resp = requests.get(url, headers=HEADERS, timeout=TIMEOUT)
            resp.raise_for_status()
        except requests.RequestException as exc:
            print(f"[RBM] Warning: failed to fetch {url}: {exc}")
            continue

        soup = BeautifulSoup(resp.text, "lxml")
        for link_tag in soup.select('a[href*="/event/"]'):
            href = (link_tag.get("href") or "").strip()
            if not href or href in seen_urls:
                continue

            card = link_tag.find_parent(["div", "article", "li"]) or link_tag
            raw_text = " ".join(card.get_text(" ", strip=True).split())
            link_text = " ".join(link_tag.get_text(" ", strip=True).split())
            combined = f"{raw_text} {link_text}"

            m_date = re.search(r"\b(\d{2})-(\d{2})-(\d{4})\b", combined)
            if not m_date:
                continue
            day, month, year = map(int, m_date.groups())
            try:
                event_dt = datetime(year, month, day)
            except ValueError:
                continue

            iso_date = event_dt.strftime("%Y-%m-%d")
            if not (cutoff_date <= iso_date < window_end):
                continue

            seen_urls.add(href)
            title = re.sub(r"\b\d{2}-\d{2}-\d{4}.*$", "", link_text).strip() or link_text
            title = re.sub(r"^(?:\d{2}\s+[A-Za-z]{3}\s+)+", "", title).strip()
            m_time = re.search(r"@\s*(\d{1,2}:\d{2}(?:\s*[APap][Mm])?)", combined)
            is_tiatr = any(kw in combined.lower() for kw in ("tiatr", "khell", "konkani", "pai tiatrist"))

            results.append(
                {
                    "title": html.unescape(title),
                    "director": None,
                    "date": event_dt.strftime("%Y-%m-%d"),
                    "time": m_time.group(1).strip() if m_time else None,
                    "venue": "Pai Hall, Ravindra Bhavan, Margao",
                    "taluka": "Salcete",
                    "booking_phone": None,
                    "ticket_info": None,
                    "thumbnail": None,
                    "source": "Ravindra Bhavan Margao (Official)",
                    "url": href,
                    "category": "tiatr" if is_tiatr else "cultural_event",
                    "verified": True,
                }
            )
    return results


def sync_and_clean(fetch_rbm: bool = False, include_non_tiatr: bool = False) -> dict[str, Any]:
    """Load existing data, enforce 2-month window + Pai Hall filter, deduplicate, and sort."""
    POSTERS_DIR.mkdir(parents=True, exist_ok=True)
    THUMBS_DIR.mkdir(parents=True, exist_ok=True)

    allowed_ym, window_end = get_two_month_window()
    cutoff_date = (datetime.now() - timedelta(days=5)).strftime("%Y-%m-%d")
    existing_data: dict[str, Any] = {}
    if DATA_FILE.exists():
        existing_data = json.loads(DATA_FILE.read_text(encoding="utf-8"))

    candidates: list[dict[str, Any]] = []
    for key in ("shows", "poster_extracted_shows", "official_venue_events"):
        items = existing_data.get(key)
        if isinstance(items, list):
            candidates.extend(items)

    if fetch_rbm:
        candidates.extend(fetch_rbm_events(window_end))

    deduped: dict[tuple[str, str, str], dict[str, Any]] = {}
    skipped_window = 0
    skipped_venue = 0
    duplicates_merged = 0

    for show in candidates:
        if not isinstance(show, dict):
            continue
        if not is_south_goa_venue(show):
            skipped_venue += 1
            continue
        if not include_non_tiatr and show.get("category") != "tiatr":
            continue

        date_str = str(show.get("date") or "").strip()
        if len(date_str) < 10 or not (cutoff_date <= date_str < window_end):
            skipped_window += 1
            continue

        k = normalize_key(show)
        if k in deduped:
            deduped[k] = merge_shows(deduped[k], show)
            duplicates_merged += 1
        else:
            deduped[k] = show

    sorted_shows = sorted(
        deduped.values(),
        key=lambda s: (str(s.get("date") or ""), time_sort_key(s.get("time"))),
    )

    payload = {
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "target_venue": "South Goa Auditoriums",
        "window_months": sorted(allowed_ym),
        "total_shows": len(sorted_shows),
        "shows": sorted_shows,
    }

    DATA_FILE.write_text(json.dumps(payload, indent=2, ensure_ascii=False), encoding="utf-8")

    # Remove unused thumbnails from pipeline/thumbnails/ so docs/ & assets/ stay clean
    active_thumb_names = {
        Path(str(s.get("thumbnail"))).name
        for s in sorted_shows
        if s.get("thumbnail")
    }
    removed_thumbs = 0
    if THUMBS_DIR.exists():
        for thumb_file in THUMBS_DIR.iterdir():
            if thumb_file.is_file() and thumb_file.name not in active_thumb_names:
                thumb_file.unlink()
                removed_thumbs += 1

    # Sync JSON & active thumbnails into GitHub Pages (docs/) and Android assets
    for target_dir, json_name in (
        (ANDROID_ASSETS_DIR, "tiatr_shows.json"),
        (DOCS_DIR, "tiatr_shows_2month.json"),
    ):
        target_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(DATA_FILE, target_dir / json_name)
        thumbs_target = target_dir / "thumbnails"
        if thumbs_target.exists():
            shutil.rmtree(thumbs_target)
        if THUMBS_DIR.exists():
            shutil.copytree(THUMBS_DIR, thumbs_target)

    print(f"Window months      : {sorted(allowed_ym)} (cutoff >= {cutoff_date})")
    print(f"Active Pai Hall    : {len(sorted_shows)} shows")
    print(f"Pruned (out window): {skipped_window}")
    print(f"Removed old thumbs : {removed_thumbs}")
    print(f"Duplicates merged  : {duplicates_merged}")
    print(f"Skipped (other)    : {skipped_venue}")
    print(f"Saved              : {DATA_FILE}")
    print(f"Synced GitHub Pages: {DOCS_DIR}")
    print(f"Synced Android     : {ANDROID_ASSETS_DIR}")
    return payload


def main() -> None:
    parser = argparse.ArgumentParser(description="Local 2-month Pai Hall Tiatr pipeline")
    parser.add_argument("--fetch-rbm", action="store_true", help="Also poll Ravindra Bhavan Margao site")
    parser.add_argument("--include-cultural", action="store_true", help="Include non-tiatr cultural events")
    args = parser.parse_args()
    sync_and_clean(fetch_rbm=args.fetch_rbm, include_non_tiatr=args.include_cultural)


if __name__ == "__main__":
    main()
