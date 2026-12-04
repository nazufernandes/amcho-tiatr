"""Optional Gemini Vision poster extractor for South Goa tiatr ads.

Used when GEMINI_API_KEY is set (e.g. in GitHub Actions); falls back cleanly
to local OCR + regex in extract_crops.py if no key is configured or on error.
"""

from __future__ import annotations

import base64
import io
import json
import os
import re
import time
from datetime import datetime
from pathlib import Path
from typing import Any

import requests
from PIL import Image

PREFERRED_MODELS = [
    os.environ.get("GEMINI_VISION_MODEL", "").strip(),
    "gemini-2.5-flash",
    "gemini-2.0-flash",
    "gemini-2.0-flash-lite",
    "gemini-1.5-flash",
    "gemini-1.5-flash-latest",
]
_WORKING_MODEL: str | None = None


def _discover_gemini_models(api_key: str) -> list[str]:
    """Query /v1beta/models to find generateContent-capable Flash models for this key."""
    candidates = [m for m in PREFERRED_MODELS if m]
    try:
        resp = requests.get(
            "https://generativelanguage.googleapis.com/v1beta/models",
            params={"key": api_key},
            timeout=15,
        )
        if not resp.ok:
            print(f"  [Vision models list] HTTP {resp.status_code}: {resp.text[:160]}")
            return list(dict.fromkeys(candidates))
        models = resp.json().get("models", [])
        supported = [
            m["name"].removeprefix("models/")
            for m in models
            if "generateContent" in m.get("supportedGenerationMethods", [])
        ]
        flash_models = [m for m in supported if "flash" in m.lower() and "tts" not in m.lower() and "image" not in m.lower()]
        ordered = [m for m in candidates if m in supported] + [m for m in flash_models if m not in candidates]
        if ordered:
            return ordered
        if supported:
            return supported[:3]
    except Exception as exc:
        print(f"  [Vision models list] {exc}")
    return list(dict.fromkeys(candidates))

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


def _encode_poster_jpeg(image_path: Path, max_dim: int = 1024) -> str:
    """Downscale large newspaper crops to <=1024px JPEG for fast, reliable Vision upload."""
    with Image.open(image_path) as im:
        rgb = im.convert("RGB")
        rgb.thumbnail((max_dim, max_dim), Image.LANCZOS)
        buf = io.BytesIO()
        rgb.save(buf, format="JPEG", quality=85)
        return base64.b64encode(buf.getvalue()).decode("ascii")


def extract_shows_with_gemini(image_path: Path, date_str: str) -> list[dict[str, Any]] | None:
    """Return validated South Goa shows from Gemini Vision, or None on unavailable/error."""
    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        return None

    b64_img = _encode_poster_jpeg(image_path)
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
    models_to_try = [_WORKING_MODEL] if _WORKING_MODEL else _discover_gemini_models(api_key)
    data = None
    last_err: str | None = None
    for idx, model_name in enumerate(models_to_try):
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:generateContent"
        try:
            resp = requests.post(url, params={"key": api_key}, json=payload, timeout=45)
            if resp.status_code in (404, 429, 500, 502, 503, 504):
                last_err = f"HTTP {resp.status_code} on {model_name}"
                if idx + 1 < len(models_to_try):
                    time.sleep(1.5)
                    continue
                break
            if not resp.ok:
                last_err = f"HTTP {resp.status_code} on {model_name}: {resp.text[:180]}"
                break
            data = resp.json()
            _WORKING_MODEL = model_name
            break
        except requests.Timeout as exc:
            last_err = str(exc)
            if idx + 1 < len(models_to_try):
                time.sleep(1.5)
                continue
            break
        except Exception as exc:
            last_err = str(exc)
            break

    if data is None:
        print(f"  [Vision fallback] {image_path.name}: {last_err or 'No supported Gemini model found'}")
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
