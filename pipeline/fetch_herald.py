"""Fetch O Heraldo ePaper page images (pages 13-14) via the public AJAX JSON endpoint."""

from __future__ import annotations

import argparse
import re
from datetime import datetime
from pathlib import Path

import requests

BASE_URL = "https://epaper.heraldgoa.in"
POSTERS_DIR = Path(__file__).resolve().parent / "posters"
HEADERS_AJAX = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
    "X-Requested-With": "XMLHttpRequest",
    "Accept": "application/json",
    "Referer": f"{BASE_URL}/",
}
HEADERS_IMG = {
    "User-Agent": HEADERS_AJAX["User-Agent"],
    "Referer": f"{BASE_URL}/",
}


def fetch_page(date_str: str, page: int) -> Path | None:
    url = f"{BASE_URL}/epaper/oheraldo/{date_str}/page/{page}"
    resp = requests.get(url, headers=HEADERS_AJAX, timeout=15)
    if resp.status_code != 200:
        print(f"[{date_str} p{page}] HTTP {resp.status_code}")
        return None

    data = resp.json()
    ajax1 = data.get("data", {}).get("result", {}).get("ajax1", "")
    m = re.search(r"/uploads/epaper/[^\"']+\.jpg", ajax1)
    if not m:
        print(f"[{date_str} p{page}] No page image found in JSON.")
        return None

    img_url = BASE_URL + m.group(0)
    img_resp = requests.get(img_url, headers=HEADERS_IMG, timeout=20)
    img_resp.raise_for_status()

    POSTERS_DIR.mkdir(parents=True, exist_ok=True)
    out_path = POSTERS_DIR / f"herald_{date_str}_p{page}.jpg"
    out_path.write_bytes(img_resp.content)
    print(f"[{date_str} p{page}] Saved {out_path.name} ({len(img_resp.content)} bytes)")
    return out_path


def main() -> None:
    parser = argparse.ArgumentParser(description="Fetch O Heraldo ePaper pages 13 & 14")
    parser.add_argument("dates", nargs="*", help="Dates in YYYY-MM-DD (default: today)")
    parser.add_argument("--pages", nargs="+", type=int, default=[13, 14], help="Page numbers")
    args = parser.parse_args()

    dates = args.dates or [datetime.now().strftime("%Y-%m-%d")]
    for d in dates:
        for p in args.pages:
            fetch_page(d, p)


if __name__ == "__main__":
    main()
