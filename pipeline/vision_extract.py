"""Optional Gemini Vision poster extractor for South Goa tiatr ads.

Used when GEMINI_API_KEY is set (e.g. in GitHub Actions); falls back cleanly
to local OCR + regex in extract_crops.py if no key is configured or on error.
"""

from __future__ import annotations

import base64
import json
import os
import re
from datetime import datetime
from pathlib import Path
from typing import Any

import requests

GEMINI_MODELS = [
    os.environ.get("GEMINI_VISION_MODEL", "").strip() or "gemini-2.0-flash",
    "gemini-2.5-flash",
    "gemini-1.5-flash",
]
_WORKING_MODEL: str | None = None

CANONICAL_VENUES: dict[str, str] = {
    "Pai Hall, Ravindra Bhavan, Margao": "Salcete",
    "G.V.N. Hall, Margao": "Salcete",
    "Ravindra Bhavan, Sanvordem": "Sanguem",
    "Ravindra Bhavan, Vasco": "Mormugao",
    "Ravindra Bhavan, Canacona": "Canacona",
}

PROMPT_TEMPLATE = """You are reading an O Heraldo newspaper advertisement crop from edition date {date_str}.
Extract ONLY upcoming Konkani tiatr shows at these 5 South Goa auditoriums:
- "Pai Hall, Ravindra Bhavan, Margao" (Salcete)
- "G.V.N. Hall, Margao" (Salcete)
- "Ravindra Bhavan, Sanvordem" (Sanguem) [also covers RB Curchorem]
- "Ravindra Bhavan, Vasco" (Mormugao)
- "Ravindra Bhavan, Canacona" (Canacona)

Rules:
1. Ignore non-tiatr ads (sports, obituaries, classifieds, concerts) and ignore North Goa halls (Mapusa, Panjim, Candolim, Agassaim) or village-only church/grounds dates.
2. Read the actual tiatr title from the poster artwork/logo (not taglines like "Marching Towards Silver", "A Family Blockbuster", or director names like "Roseferns").
3. Return a JSON array of objects. If no South Goa auditorium tiatr show is found, return [].
4. Each object must have exact keys:
   - "title": string
   - "director": string or null
   - "date": "YYYY-MM-DD" (resolve relative dates like "Today" using edition date {date_str}; if Dec edition advertises Jan, use next year)
   - "time": "HH:MM AM" or "HH:MM PM" (zero-padded hour, e.g. "03:30 PM")
   - "venue": one of the 5 canonical venue strings above
   - "taluka": matching taluka string above
   - "booking_phone": 10-digit Indian mobile numbers separated by " / ", or null
   - "ticket_info": short concise note (e.g. "Tickets at counter; Online: Peter 8390828673"), or null
"""


def _normalize_time(raw_time: str | None) -> str | None:
    if not raw_time:
        return None
    m = re.match(r"^\s*(\d{1,2})[:.](\d{2})\s*([ap]\.?m\.?)\s*$", raw_time, re.IGNORECASE)
    if not m:
        return None
    hh, mm = int(m.group(1)), int(m.group(2))
    ampm = m.group(3).replace(".", "").upper()
    if not (1 <= hh <= 12 and 0 <= mm <= 59):
        return None
    return f"{hh:02d}:{mm:02d} {ampm}"


def extract_shows_with_gemini(image_path: Path, date_str: str) -> list[dict[str, Any]] | None:
    """Return validated South Goa shows from Gemini Vision, or None on unavailable/error."""
    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        return None

    b64_img = base64.b64encode(image_path.read_bytes()).decode("ascii")
    payload = {
        "contents": [
            {
                "parts": [
                    {"text": PROMPT_TEMPLATE.format(date_str=date_str)},
                    {"inline_data": {"mime_type": "image/jpeg", "data": b64_img}},
                ]
            }
        ],
        "generationConfig": {
            "temperature": 0.1,
            "responseMimeType": "application/json",
        },
    }

    global _WORKING_MODEL
    models_to_try = [_WORKING_MODEL] if _WORKING_MODEL else list(dict.fromkeys(GEMINI_MODELS))
    data = None
    last_exc: Exception | None = None
    for model_name in models_to_try:
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:generateContent"
        try:
            resp = requests.post(url, params={"key": api_key}, json=payload, timeout=30)
            if resp.status_code == 404:
                continue
            resp.raise_for_status()
            data = resp.json()
            _WORKING_MODEL = model_name
            break
        except Exception as exc:
            last_exc = exc
            break

    if data is None:
        print(f"  [Vision fallback] {image_path.name}: {last_exc or 'No supported Gemini model found'}")
        return None

    try:
        raw_text = (
            data.get("candidates", [{}])[0]
            .get("content", {})
            .get("parts", [{}])[0]
            .get("text", "")
            .strip()
        )
        items = json.loads(raw_text)
        if not isinstance(items, list):
            return None
    except Exception as exc:
        print(f"  [Vision fallback] {image_path.name}: {exc}")
        return None

    validated: list[dict[str, Any]] = []
    for item in items:
        if not isinstance(item, dict):
            continue
        venue = str(item.get("venue") or "").strip()
        if venue not in CANONICAL_VENUES:
            continue
        show_date = str(item.get("date") or "").strip()
        try:
            datetime.strptime(show_date, "%Y-%m-%d")
        except ValueError:
            continue
        show_time = _normalize_time(item.get("time"))
        if not show_time:
            continue
        title = str(item.get("title") or "").strip()
        if not title:
            continue

        validated.append(
            {
                "title": title,
                "director": (str(item["director"]).strip() or None) if item.get("director") else None,
                "date": show_date,
                "time": show_time,
                "venue": venue,
                "taluka": CANONICAL_VENUES[venue],
                "booking_phone": (str(item["booking_phone"]).strip() or None) if item.get("booking_phone") else None,
                "ticket_info": (str(item["ticket_info"]).strip() or None) if item.get("ticket_info") else None,
            }
        )
    return validated
