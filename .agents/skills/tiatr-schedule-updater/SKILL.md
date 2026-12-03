---
name: tiatr-schedule-updater
description: >-
  Chat-assisted workflow to update the Amcho Tiatr South Goa schedule JSON and
  thumbnails from O Heraldo ePaper crops or WhatsApp/Facebook poster images.
  Use when the user asks to "update tiatr list", check today's crops, scan dates,
  or add/update tiatr shows from poster images.
---

# Amcho Tiatr Schedule Updater

Use this skill whenever the user asks to *"update tiatr list"*, check O Heraldo crops for a date/range (e.g., *"Check today's crops and update the schedule"*), or pastes a *tiatr* poster image in chat.

## Step 1: Gather Poster Images
- **From O Heraldo ePaper:** If `pipeline/posters/crops_YYYY-MM-DD/` is not yet downloaded for the requested date(s), run:
  ```powershell
  py pipeline/fetch_herald.py --download-only YYYY-MM-DD
  ```
  (Omit the date to download today's edition.)
- **From Chat:** If the user pasted WhatsApp/Facebook poster images, inspect those uploaded images directly.

## Step 2: Pre-Filter O Heraldo Crops (Fast Scan)
When scanning a `crops_YYYY-MM-DD` folder with many ads, run a quick Windows OCR pass using `_run_windows_ocr` from `pipeline/extract_crops.py` to find crops containing any South Goa / *tiatr* hint (`tiatr`, `pai`, `g.v.n`, `gvn`, `ravindra`, `margao`, `sanvordem`, `vasco`, `canacona`, `curchorem`).

## Step 3: Visually Read Each Candidate Poster
Open each candidate image with `read_file` and read it visually (do **not** rely on regex `guess_title` for stylized poster logos).

Extract only **South Goa** auditorium shows within the active 2-month window (`cutoff >= today - 5 days`):
- Supported venues & talukas:
  - `Pai Hall, Ravindra Bhavan, Margao` (`Salcete`)
  - `G.V.N. Hall, Margao` (`Salcete`)
  - `Ravindra Bhavan, Sanvordem` (`Sanguem`) — includes `RB Curchorem`
  - `Ravindra Bhavan, Vasco` (`Mormugao`)
  - `Ravindra Bhavan, Canacona` (`Canacona`)
- Ignore North Goa halls (`Mapusa`, `Panjim`, `Candolim`, `Agassaim`, etc.) and village-only shows unless the user explicitly asks to include them.
- Verify `title`, `director`, `date` (`YYYY-MM-DD`), `time` (`HH:MM AM/PM`), `booking_phone` (slash-separated), `ticket_info`, and `source`.
- Also check if existing upcoming shows in `pipeline/tiatr_shows_2month.json` have updated phone numbers, directors, or ticket notes on the newer poster.

## Step 4: Save Clean Thumbnails & Update JSON
1. For any new show without a thumbnail in `pipeline/thumbnails/<slug>.jpg`:
   - For O Heraldo crops, call `save_clean_thumbnail(Path(...), "<slug>")` from `pipeline/extract_crops.py` (automatically trims masthead/footer and saves a 600px JPEG).
   - For WhatsApp/Facebook posters, save a clean 600px JPEG directly to `pipeline/thumbnails/<slug>.jpg`.
2. Add or update the show entries in `pipeline/tiatr_shows_2month.json`.

## Step 5: Sync, Prune & Report
1. Run `py pipeline/tiatr_pipeline.py` to deduplicate, prune expired shows, and sync to:
   - `docs/tiatr_shows_2month.json` & `docs/thumbnails/` (live GitHub Pages feed)
   - `android/app/src/main/assets/tiatr_shows.json` & `android/app/src/main/assets/thumbnails/`
2. Run `prune_old_posters(3)` from `pipeline/fetch_herald.py` to remove raw `pipeline/posters/` older than 3 days.
3. Summarize the added/updated shows for the user. **Do not commit or push** until the user confirms (no APK rebuild is required for JSON/thumbnail updates).
