# Amcho Tiatr — Automated Schedule Pipeline

Fetches O Heraldo ePaper pages, pre-filters *tiatr* poster crops, extracts South Goa shows (via Gemini Vision in cloud automation, local `RapidOCR`/Windows OCR fallback, or chat-assisted review), crops `600px` thumbnails, and syncs `docs/` & Android `assets/`.

---

## Automated Daily Cloud Run (GitHub Actions)

- Workflow: [`.github/workflows/daily-update.yml`](../.github/workflows/daily-update.yml)
- Runs automatically every day at **8:30 AM IST** (`cron: '0 3 * * *'`) or manually via **Run workflow**.
- Uses `GEMINI_API_KEY` (stored in GitHub Secrets) to read pre-filtered *tiatr* poster crops cleanly, validates the JSON and thumbnails, and pushes updates directly to `main` (updating GitHub Pages automatically).
- Dependencies for Linux runners are listed in [`pipeline/requirements.txt`](./requirements.txt).

---

## Local Commands (Optional / Manual)

- **Download crops only (for chat-assisted `"update tiatr list"` review):**
  ```powershell
  py pipeline/fetch_herald.py --download-only
  ```
- **Full local run (auto-detects Sunday `drama` vs Weekday `sports`):**
  ```powershell
  py pipeline/fetch_herald.py
  ```
- **Specific date(s) (e.g., `2026-12-06`):**
  ```powershell
  py pipeline/fetch_herald.py 2026-12-06
  ```
- **Sync JSON & thumbnails only (after manual edits):**
  ```powershell
  py pipeline/tiatr_pipeline.py
  ```

*(Useful flags: `--section drama|sports`, `--no-push`, `--no-crops`, `--download-only`.)*

---

## How Each Script Works
1. **`fetch_herald.py`** scans O Heraldo pages (10–20) with `429` retry + polite `0.4s` pacing, detects `drama`/`sports` headers cross-platform (`run_fast_ocr`: Windows OCR on Windows, `RapidOCR` on Linux), saves crops to `pipeline/posters/crops_<YYYY-MM-DD>/`, and prunes raw `pipeline/posters/` older than **3 days**.
2. **`extract_crops.py` + `vision_extract.py`** pre-filters crops for *tiatr*/hall keywords, calls Gemini Vision (`<=1024px` JPEG with automatic multi-model fallback on `503`/timeout) when `GEMINI_API_KEY` is set, falls back to local `RapidOCR` + regex if unavailable, and saves trimmed `600px` thumbnails in `pipeline/thumbnails/`.
3. **`tiatr_pipeline.py`** deduplicates shows, enforces the **5-day past / 2-month window** across South Goa venues (**Pai Hall**, **G.V.N. Margao**, **Sanvordem**, **Vasco**, **Canacona**), deletes unused thumbnails, and syncs everything to `docs/` and `android/app/src/main/assets/`.
