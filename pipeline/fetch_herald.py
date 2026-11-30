"""Fetch O Heraldo ePaper pages via the public AJAX JSON endpoint.

Supports --drama-only (default) to scan candidate pages (16, 14, 15, 13, 17, 18)
and save ONLY the page whose top header says 'drama / news'.
"""

from __future__ import annotations

import argparse
import io
import re
import subprocess
from datetime import datetime
from pathlib import Path

import requests
from PIL import Image

BASE_URL = "https://epaper.heraldgoa.in"
BASE_DIR = Path(__file__).resolve().parent
POSTERS_DIR = BASE_DIR / "posters"
OCR_SCRIPT = BASE_DIR / "ocr_header.ps1"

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

DEFAULT_CANDIDATE_PAGES = [14, 16, 13, 15, 12, 17, 11, 18, 10, 19, 20]


def is_drama_page(img_bytes: bytes) -> bool:
    """Crop the top header strip and check via Windows OCR if it says 'drama'."""
    img = Image.open(io.BytesIO(img_bytes))
    w, h = img.size
    header_crop = img.crop((int(w * 0.28), 10, int(w * 0.72), int(h * 0.075)))
    header_crop = header_crop.resize((header_crop.width * 2, header_crop.height * 2), Image.LANCZOS)

    tmp_path = POSTERS_DIR / "_tmp_header.png"
    POSTERS_DIR.mkdir(parents=True, exist_ok=True)
    header_crop.save(tmp_path)

    try:
        proc = subprocess.run(
            ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(OCR_SCRIPT), str(tmp_path)],
            capture_output=True,
            text=True,
            timeout=15,
        )
        text = proc.stdout.strip().lower()
        return "drama" in text
    finally:
        tmp_path.unlink(missing_ok=True)


def fetch_page_bytes(date_str: str, page: int) -> bytes | None:
    url = f"{BASE_URL}/epaper/oheraldo/{date_str}/page/{page}"
    resp = requests.get(url, headers=HEADERS_AJAX, timeout=15)
    if resp.status_code != 200:
        return None

    data = resp.json()
    ajax1 = data.get("data", {}).get("result", {}).get("ajax1", "")
    m = re.search(r"/uploads/epaper/[^\"']+\.jpg", ajax1)
    if not m:
        return None

    img_resp = requests.get(BASE_URL + m.group(0), headers=HEADERS_IMG, timeout=20)
    img_resp.raise_for_status()
    return img_resp.content


def fetch_drama_page(date_str: str, candidate_pages: list[int]) -> Path | None:
    for page in candidate_pages:
        img_bytes = fetch_page_bytes(date_str, page)
        if not img_bytes:
            continue
        if is_drama_page(img_bytes):
            POSTERS_DIR.mkdir(parents=True, exist_ok=True)
            out_path = POSTERS_DIR / f"herald_{date_str}_p{page}_drama.jpg"
            out_path.write_bytes(img_bytes)
            print(f"[{date_str}] Found drama/news on page {page} -> {out_path.name}")
            return out_path
        print(f"[{date_str}] Page {page} is not drama/news, skipping.")
    print(f"[{date_str}] No drama/news page found in {candidate_pages}.")
    return None


def main() -> None:
    parser = argparse.ArgumentParser(description="Fetch O Heraldo drama/news ePaper page")
    parser.add_argument("dates", nargs="*", help="Dates in YYYY-MM-DD (default: today)")
    parser.add_argument(
        "--pages",
        nargs="+",
        type=int,
        default=DEFAULT_CANDIDATE_PAGES,
        help="Candidate pages to check (default: pages 10-20, most likely first)",
    )
    parser.add_argument(
        "--all",
        action="store_true",
        help="Download all specified pages without filtering for drama/news",
    )
    args = parser.parse_args()

    dates = args.dates or [datetime.now().strftime("%Y-%m-%d")]
    for d in dates:
        if args.all:
            for p in args.pages:
                img_bytes = fetch_page_bytes(d, p)
                if img_bytes:
                    POSTERS_DIR.mkdir(parents=True, exist_ok=True)
                    out_path = POSTERS_DIR / f"herald_{d}_p{p}.jpg"
                    out_path.write_bytes(img_bytes)
                    print(f"[{d} p{p}] Saved {out_path.name}")
        else:
            fetch_drama_page(d, args.pages)


if __name__ == "__main__":
    main()
