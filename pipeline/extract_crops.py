"""Local (Zero-AI) Windows OCR + Regex extractor for O Heraldo pre-cropped tiatr ads."""

from __future__ import annotations

import json
import os
import re
import subprocess
from datetime import datetime
from pathlib import Path
from typing import Any

from PIL import Image

BASE_DIR = Path(__file__).resolve().parent
OCR_SCRIPT = BASE_DIR / "ocr_header.ps1"
THUMBS_DIR = BASE_DIR / "thumbnails"
DATA_FILE = BASE_DIR / "tiatr_shows_2month.json"

MONTH_MAP = {
    "jan": 1, "january": 1,
    "feb": 2, "february": 2,
    "mar": 3, "march": 3,
    "apr": 4, "april": 4,
    "may": 5,
    "jun": 6, "june": 6,
    "jul": 7, "july": 7,
    "aug": 8, "august": 8,
    "sep": 9, "sept": 9, "september": 9,
    "oct": 10, "october": 10,
    "nov": 11, "november": 11,
    "dec": 12, "december": 12,
}

VENUE_RULES = [
    (("pai hall", "paihall", "pai tiatrist", "paitiatrist", "p.t. margao", "pt margao", "ravindra bhavan margao", "ravindra bhavan, margao", "ravindrabhavanmargao"), "Pai Hall, Ravindra Bhavan, Margao", "Salcete"),
    (("g.v.n", "gvn", "gvnhall", "gomantak vidya"), "G.V.N. Hall, Margao", "Salcete"),
    (("sanvordem", "curchorem"), "Ravindra Bhavan, Sanvordem", "Sanguem"),
    (("vasco", "baina", "rb vasco", "rbvasco"), "Ravindra Bhavan, Vasco", "Mormugao"),
    (("canacona", "r.b. canacona"), "Ravindra Bhavan, Canacona", "Canacona"),
]

NOISE_PREFIXES = (
    "o heraldo", "oheraldo", "voice of goa", "voiceofgoa", "booking started", "bookingstarted",
    "tickets available", "ticketsavailable", "for online", "foronline", "for village", "forvillage",
    "shows cont", "showscont", "whatsapp", "contact", "thanks to", "thanksto",
    "today", "tomorrow", "sunday", "monday", "tuesday", "wednesday",
    "thursday", "friday", "saturday", "last show", "lastshow", "last & final",
    "thank you audience", "it's a", "its a", "marching towards",
    "now coming", "repeat show", "tiatr", "presents", "with the blessings",
    "all india", "music", "lights", "stage",
)

_RAPID_OCR = None


def _get_rapid_ocr():
    global _RAPID_OCR
    if _RAPID_OCR is None:
        from rapidocr_onnxruntime import RapidOCR
        _RAPID_OCR = RapidOCR()
    return _RAPID_OCR


def _run_windows_ocr(image_path: Path) -> str:
    """Run fast local Windows OCR on an image file (Windows only)."""
    if os.name != "nt" or not OCR_SCRIPT.exists():
        return ""
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(OCR_SCRIPT), str(image_path)],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=20,
    )
    return (proc.stdout or "").strip()


def _run_rapid_ocr(image_path: Path) -> str:
    """Run high-accuracy local RapidOCR (capped at 960px) on an image file."""
    import numpy as np

    ocr = _get_rapid_ocr()
    with Image.open(image_path) as im:
        rgb = im.convert("RGB")
        rgb.thumbnail((960, 960), Image.LANCZOS)
        result, _ = ocr(np.asarray(rgb))
    if result:
        return "\n".join(str(item[1]) for item in result if len(item) >= 2 and item[1]).strip()
    return ""


def run_fast_ocr(image_path: Path) -> str:
    """Cross-platform OCR: fast Windows OCR on Windows, RapidOCR on Linux/macOS."""
    win_text = _run_windows_ocr(image_path)
    if win_text:
        return win_text
    try:
        return _run_rapid_ocr(image_path)
    except Exception:
        return ""


def run_ocr(image_path: Path) -> str:
    """Use fast Windows OCR to pre-filter, then RapidOCR only on tiatr/hall posters."""
    win_text = _run_windows_ocr(image_path)
    low = win_text.lower()
    hints = (
        "tiatr", "pai hall", "pai tiatrist", "ravindra bhavan",
        "g.v.n", "gvn", "gomantak vidya",
    )
    if win_text and not any(h in low for h in hints):
        return win_text

    try:
        rapid_text = _run_rapid_ocr(image_path)
        if rapid_text:
            return rapid_text
    except ImportError:
        pass
    except Exception:
        pass
    return win_text


def detect_venue(text_lower: str) -> tuple[str, str] | None:
    """Match supported South Goa venues."""
    for keywords, canonical_venue, taluka in VENUE_RULES:
        if any(kw in text_lower for kw in keywords):
            return canonical_venue, taluka
    return None


def extract_phones(text: str) -> str | None:
    """Extract unique 10-digit Indian mobile numbers."""
    digits_candidates = re.findall(r"(?<!\d)([6-9]\d{9})(?!\d)", re.sub(r"[-\s]", "", text))
    # Also check raw text for space-separated 10-digit numbers
    raw_nums = re.findall(r"\b([6-9]\d{9})\b", text)
    seen: list[str] = []
    for n in raw_nums + digits_candidates:
        if n not in seen:
            seen.append(n)
    return " / ".join(seen[:3]) if seen else None


def extract_date_time_pairs(text: str, ref_year: int, ref_month: int) -> list[tuple[str, str]]:
    """Extract (YYYY-MM-DD, HH:MM AM/PM) pairs from OCR text."""
    date_part = (
        r"\b(\d{1,2})(?:st|nd|rd|th)?\s*"
        r"(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|"
        r"jul(?:y)?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
        r"(?:\s*,?\s*(\d{4}))?"
    )
    time_part = r"(\d{1,2}[:.]\d{2})\s*([ap]\.?m\.?)"

    def _build_pair(m: re.Match[str]) -> tuple[str, str] | None:
        day = int(m.group(1))
        month = MONTH_MAP[m.group(2).lower()]
        year = int(m.group(3)) if m.group(3) else ref_year
        if not m.group(3) and ref_month == 12 and month == 1:
            year += 1

        raw_time = m.group(4).replace(".", ":")
        ampm = m.group(5).replace(".", "").upper()
        hh, mm = map(int, raw_time.split(":"))
        if not (1 <= hh <= 12 and 0 <= mm <= 59):
            return None
        try:
            dt = datetime(year, month, day)
        except ValueError:
            return None
        return dt.strftime("%Y-%m-%d"), f"{hh:02d}:{mm:02d} {ampm}"

    matches: list[tuple[str, str]] = []
    # First pass: adjacent date + time
    strict_pat = re.compile(date_part + r"[\s.\-:@]{1,12}" + time_part, re.IGNORECASE)
    for m in strict_pat.finditer(text):
        pair = _build_pair(m)
        if pair and pair not in matches:
            matches.append(pair)

    # Fallback pass: multi-column posters where OCR reads other text between date and time
    if not matches:
        loose_pat = re.compile(date_part + r"[\s\S]{1,100}?" + time_part, re.IGNORECASE)
        for m in loose_pat.finditer(text):
            pair = _build_pair(m)
            if pair and pair not in matches:
                matches.append(pair)
    return matches


def guess_title(ocr_text: str) -> str:
    """Pick the most likely tiatr title line from OCR text."""
    lines = [" ".join(line.split()) for line in ocr_text.splitlines()]
    candidates: list[str] = []
    for line in lines:
        low = line.lower()
        if len(line) < 3 or len(line) > 45:
            continue
        if any(low.startswith(p) for p in NOISE_PREFIXES):
            continue
        if re.search(r"\d{5,}", line):
            continue
        if re.search(r"(?:\b|\d(?:st|nd|rd|th)?)(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\b", low):
            continue
        if re.search(r"\d{1,2}[:.]\d{2}\s*[ap]\.?m", low):
            continue
        if re.search(r"^\d+\s*tiatr\b", low) or detect_venue(low) or low in {"margao", "panjim", "vasco", "sanvordem", "canacona", "presents"}:
            continue
        if sum(c.isalpha() for c in line) < 3:
            continue
        candidates.append(line.title() if line.isupper() else line)
    return candidates[0] if candidates else "Konkani Tiatr"


def slugify(text: str) -> str:
    slug = re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-")
    return slug or "tiatr-show"


def save_clean_thumbnail(src_path: Path, slug: str) -> str:
    """Trim O Heraldo masthead/footer and save crisp 600px thumbnail."""
    THUMBS_DIR.mkdir(parents=True, exist_ok=True)
    out_path = THUMBS_DIR / f"{slug}.jpg"
    im = Image.open(src_path).convert("RGB")
    w, h = im.size
    im = im.crop((0, int(h * 0.11), w, int(h * 0.96)))
    im.thumbnail((600, 600), Image.LANCZOS)
    im.save(out_path, quality=92)
    return f"pipeline/thumbnails/{slug}.jpg"


def process_crops_folder(crops_dir: Path, date_str: str) -> int:
    """OCR each crop in crops_dir, extract South Goa tiatr shows, and append to JSON."""
    if not crops_dir.exists():
        return 0

    ref_dt = datetime.strptime(date_str, "%Y-%m-%d")
    existing_data: dict[str, Any] = {}
    if DATA_FILE.exists():
        existing_data = json.loads(DATA_FILE.read_text(encoding="utf-8"))
    shows: list[dict[str, Any]] = list(existing_data.get("shows", []))

    existing_by_slot: dict[tuple[str, str, str], dict[str, Any]] = {
        (str(s.get("date")), re.sub(r"\s+", "", str(s.get("time") or "").upper()), str(s.get("venue")).lower()): s
        for s in shows
    }

    added = 0
    updated = 0
    candidate_hints = (
        "tiatr", "pai hall", "pai tiatrist", "ravindra bhavan",
        "g.v.n", "gvn", "gomantak vidya",
    )
    from vision_extract import extract_shows_with_gemini

    for crop_path in sorted(crops_dir.glob("*.jpg")):
        fast_text = run_fast_ocr(crop_path)
        fast_low = fast_text.lower()
        if fast_text and not any(h in fast_low for h in candidate_hints):
            continue

        vision_items = extract_shows_with_gemini(crop_path, date_str)
        if vision_items is not None:
            for item in vision_items:
                slot = (
                    item["date"],
                    re.sub(r"\s+", "", item["time"].upper()),
                    item["venue"].lower(),
                )
                existing = existing_by_slot.get(slot)
                if existing is not None:
                    thumb_slug = (
                        Path(str(existing["thumbnail"])).stem
                        if existing.get("thumbnail")
                        else slugify(str(existing.get("title") or item["title"]))
                    )
                    existing["thumbnail"] = save_clean_thumbnail(crop_path, thumb_slug)
                    existing["source"] = f"O Heraldo ePaper {date_str} ({crop_path.name})"
                    if item.get("director"):
                        existing["director"] = item["director"]
                    if item.get("booking_phone"):
                        existing["booking_phone"] = item["booking_phone"]
                    if item.get("ticket_info"):
                        existing["ticket_info"] = item["ticket_info"]
                    updated += 1
                    print(f"  ~ Refreshed poster (Vision): {existing.get('title')} | {item['date']} {item['time']}")
                    continue

                thumb_rel = save_clean_thumbnail(crop_path, slugify(item["title"]))
                new_show = {
                    **item,
                    "thumbnail": thumb_rel,
                    "source": f"O Heraldo ePaper {date_str} ({crop_path.name})",
                    "category": "tiatr",
                    "verified": True,
                }
                existing_by_slot[slot] = new_show
                shows.append(new_show)
                added += 1
                print(f"  + Added (Vision): {item['title']} | {item['date']} {item['time']} | {item['venue']}")
            continue

        ocr_text = run_ocr(crop_path)
        low = ocr_text.lower()
        if not ocr_text or "tiatr" not in low and "show" not in low:
            continue

        venue_info = detect_venue(low)
        if not venue_info:
            continue
        venue_name, taluka = venue_info

        dt_pairs = extract_date_time_pairs(ocr_text, ref_dt.year, ref_dt.month)
        if not dt_pairs:
            continue

        title = guess_title(ocr_text)
        phones = extract_phones(ocr_text)
        thumb_rel = save_clean_thumbnail(crop_path, slugify(title))

        for show_date, show_time in dt_pairs:
            slot = (show_date, re.sub(r"\s+", "", show_time.upper()), venue_name.lower())
            existing = existing_by_slot.get(slot)
            if existing is not None:
                thumb_slug = (
                    Path(str(existing["thumbnail"])).stem
                    if existing.get("thumbnail")
                    else slugify(str(existing.get("title") or title))
                )
                existing["thumbnail"] = save_clean_thumbnail(crop_path, thumb_slug)
                existing["source"] = f"O Heraldo ePaper {date_str} ({crop_path.name})"
                updated += 1
                print(f"  ~ Refreshed poster: {existing.get('title')} | {show_date} {show_time}")
                continue
            new_show = {
                "title": title,
                "director": None,
                "date": show_date,
                "time": show_time,
                "venue": venue_name,
                "taluka": taluka,
                "booking_phone": phones,
                "ticket_info": "Tickets available at the counter",
                "thumbnail": thumb_rel,
                "source": f"O Heraldo ePaper {date_str} ({crop_path.name})",
                "category": "tiatr",
                "verified": True,
            }
            existing_by_slot[slot] = new_show
            shows.append(new_show)
            added += 1
            print(f"  + Added: {title} | {show_date} {show_time} | {venue_name}")

    if added > 0 or updated > 0:
        existing_data["shows"] = shows
        DATA_FILE.write_text(json.dumps(existing_data, indent=2, ensure_ascii=False), encoding="utf-8")

    return added
