"""Fetch O Heraldo ePaper pages via the public AJAX JSON endpoint.

Supports --drama-only (default) to scan candidate pages (16, 14, 15, 13, 17, 18)
and save ONLY the page whose top header says 'drama / news'.
"""

from __future__ import annotations

import argparse
import io
import re
import subprocess
import tempfile
from datetime import datetime
from pathlib import Path

import requests
from PIL import Image
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

from extract_crops import process_crops_folder
from tiatr_pipeline import sync_and_clean


def _build_session() -> requests.Session:
    session = requests.Session()
    retry = Retry(
        total=4,
        connect=4,
        read=4,
        backoff_factor=0.8,
        status_forcelist=[500, 502, 503, 504],
    )
    adapter = HTTPAdapter(max_retries=retry)
    session.mount("https://", adapter)
    session.mount("http://", adapter)
    return session


SESSION = _build_session()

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


def detect_header_section(img_bytes: bytes) -> str:
    """Crop the top header strip and return lowercase OCR text."""
    img = Image.open(io.BytesIO(img_bytes))
    w, h = img.size
    header_crop = img.crop((int(w * 0.28), 10, int(w * 0.72), int(h * 0.075)))
    header_crop = header_crop.resize((header_crop.width * 2, header_crop.height * 2), Image.LANCZOS)

    POSTERS_DIR.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=POSTERS_DIR, suffix=".png", delete=False) as tf:
        tmp_path = Path(tf.name)
    header_crop.save(tmp_path)

    try:
        proc = subprocess.run(
            ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(OCR_SCRIPT), str(tmp_path)],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=15,
        )
        return (proc.stdout or "").strip().lower()
    finally:
        tmp_path.unlink(missing_ok=True)


def is_drama_page(img_bytes: bytes) -> bool:
    """Return True if the top header says 'drama'."""
    return "drama" in detect_header_section(img_bytes)


def fetch_page_payload(date_str: str, page: int) -> tuple[bytes, str] | None:
    url = f"{BASE_URL}/epaper/oheraldo/{date_str}/page/{page}"
    try:
        resp = SESSION.get(url, headers=HEADERS_AJAX, timeout=20)
        if resp.status_code != 200:
            return None
        data = resp.json()
        ajax1 = data.get("data", {}).get("result", {}).get("ajax1", "")
        m = re.search(r"/uploads/epaper/[^\"']+\.jpg", ajax1)
        if not m:
            return None
        img_resp = SESSION.get(BASE_URL + m.group(0), headers=HEADERS_IMG, timeout=25)
        img_resp.raise_for_status()
        return img_resp.content, ajax1
    except requests.RequestException as exc:
        print(f"[{date_str}] Warning: page {page} request failed: {exc}")
        return None


def download_map_crops(date_str: str, ajax1: str) -> list[Path]:
    """Download O Heraldo's high-res pre-cropped /uploads/map/... images for this page."""
    crop_urls = sorted(set(re.findall(r"/uploads/map/[^\"']+\.jpg", ajax1)))
    if not crop_urls:
        return []

    crops_dir = POSTERS_DIR / f"crops_{date_str}"
    crops_dir.mkdir(parents=True, exist_ok=True)
    saved: list[Path] = []
    for rel_url in crop_urls:
        filename = rel_url.rsplit("/", 1)[-1]
        out_path = crops_dir / filename
        if out_path.exists() and out_path.stat().st_size > 0:
            saved.append(out_path)
            continue
        try:
            resp = SESSION.get(BASE_URL + rel_url, headers=HEADERS_IMG, timeout=25)
            if resp.status_code == 200:
                out_path.write_bytes(resp.content)
                saved.append(out_path)
        except requests.RequestException as exc:
            print(f"[{date_str}] Warning: skipped crop {filename}: {exc}")
    print(f"[{date_str}] Downloaded {len(saved)} high-res pre-cropped ads -> {crops_dir}")
    return saved


def fetch_section_page(
    date_str: str,
    candidate_pages: list[int],
    section: str = "drama",
    download_crops: bool = True,
) -> list[Path]:
    keyword = section.lower().strip()
    saved: list[Path] = []
    for page in candidate_pages:
        payload = fetch_page_payload(date_str, page)
        if not payload:
            continue
        img_bytes, ajax1 = payload
        header_text = detect_header_section(img_bytes)
        if keyword in header_text:
            POSTERS_DIR.mkdir(parents=True, exist_ok=True)
            out_path = POSTERS_DIR / f"herald_{date_str}_p{page}_{keyword}.jpg"
            out_path.write_bytes(img_bytes)
            print(f"[{date_str}] Found '{keyword}' on page {page} -> {out_path.name}")
            if download_crops:
                download_map_crops(date_str, ajax1)
            saved.append(out_path)
            if keyword == "drama":
                return saved
        else:
            print(f"[{date_str}] Page {page} ({header_text or 'unknown'}) is not '{keyword}', skipping.")
    if not saved:
        print(f"[{date_str}] No '{keyword}' page found in {candidate_pages}.")
    return saved


def prune_old_posters(keep_days: int = 3) -> int:
    """Remove raw crops_* folders and herald_* pages older than keep_days."""
    if not POSTERS_DIR.exists():
        return 0
    import shutil
    from datetime import timedelta

    cutoff = (datetime.now() - timedelta(days=keep_days)).strftime("%Y-%m-%d")
    removed = 0
    for item in POSTERS_DIR.iterdir():
        m = re.search(r"(\d{4}-\d{2}-\d{2})", item.name)
        if not m:
            continue
        if m.group(1) < cutoff:
            if item.is_dir():
                shutil.rmtree(item, ignore_errors=True)
            else:
                item.unlink(missing_ok=True)
            removed += 1
    if removed:
        print(f"Pruned {removed} old poster item(s) before {cutoff} from {POSTERS_DIR.name}/")
    return removed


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
    parser.add_argument(
        "--section",
        default="auto",
        help="Header keyword to match ('auto' picks 'drama' on Sundays and 'sports' on Mon-Sat)",
    )
    parser.add_argument(
        "--no-crops",
        action="store_true",
        help="Skip downloading O Heraldo's high-res pre-cropped /uploads/map/ images",
    )
    parser.add_argument(
        "--no-push",
        action="store_true",
        help="Skip asking to commit & push updates to GitHub",
    )
    parser.add_argument(
        "--download-only",
        action="store_true",
        help="Download pages and crops only (skip OCR, sync, and push for chat-assisted extraction)",
    )
    args = parser.parse_args()
    download_crops = not args.no_crops

    dates = args.dates or [datetime.now().strftime("%Y-%m-%d")]
    total_added = 0
    for d in dates:
        section = args.section
        if section == "auto":
            is_sunday = datetime.strptime(d, "%Y-%m-%d").weekday() == 6
            section = "drama" if is_sunday else "sports"
            print(f"[{d}] Auto-detected {'Sunday' if is_sunday else 'Weekday'} -> --section {section}")

        if args.all:
            for p in args.pages:
                payload = fetch_page_payload(d, p)
                if payload:
                    img_bytes, ajax1 = payload
                    POSTERS_DIR.mkdir(parents=True, exist_ok=True)
                    out_path = POSTERS_DIR / f"herald_{d}_p{p}.jpg"
                    out_path.write_bytes(img_bytes)
                    print(f"[{d} p{p}] Saved {out_path.name}")
                    if download_crops:
                        download_map_crops(d, ajax1)
        else:
            fetch_section_page(d, args.pages, section=section, download_crops=download_crops)

        if download_crops and not args.download_only:
            total_added += process_crops_folder(POSTERS_DIR / f"crops_{d}", d)

    if args.download_only:
        print("\nDownload-only mode complete. Ready for chat-assisted poster review.")
        return

    print(f"\nOCR extracted {total_added} new show(s). Running pipeline sync...")
    sync_and_clean()
    prune_old_posters(keep_days=3)

    if not args.no_push:
        ans = input("\nPush updated JSON and thumbnails to GitHub? [y/N]: ").strip().lower()
        if ans == "y":
            repo_root = BASE_DIR.parent
            subprocess.run(
                [
                    "git", "add",
                    "docs/", "pipeline/tiatr_shows_2month.json",
                    "pipeline/thumbnails/", "android/app/src/main/assets/",
                ],
                cwd=repo_root,
                check=True,
            )
            subprocess.run(
                ["git", "commit", "-m", f"Update tiatr schedule ({', '.join(dates)})"],
                cwd=repo_root,
                check=True,
            )
            subprocess.run(["git", "push", "origin", "main"], cwd=repo_root, check=True)
            print("Pushed live to GitHub!")
        else:
            print("Skipped Git push.")


if __name__ == "__main__":
    main()
