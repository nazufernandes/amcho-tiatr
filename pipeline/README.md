# Amcho Tiatr — Automated Local Pipeline (Zero AI)

A single command fetches O Heraldo pages, downloads high-res pre-cropped ads, extracts South Goa *tiatr* shows via local Windows OCR + regex, updates `tiatr_shows_2month.json` + thumbnails, syncs `docs/` & Android `assets/`, and asks before pushing to GitHub.

---

## Daily Commands

- **Today (auto-detects Sunday `drama` vs Weekday `sports`):**
  ```powershell
  py pipeline/fetch_herald.py
  ```
- **Specific date (e.g., `2026-12-06`):**
  ```powershell
  py pipeline/fetch_herald.py 2026-12-06
  ```
- *(Optional override: pass `--section drama` or `--section sports` manually.)*

At the end, it will prompt:
`Push updated JSON and thumbnails to GitHub? [y/N]:`
Type `y` to commit and push `docs/` live to all users, or press `Enter` to keep changes local.

*(Pass `--no-push` if you want to skip the Git prompt, or `--no-crops` to skip downloading ad crops.)*

---

## What Happens Automatically
1. **`fetch_herald.py`** finds the `drama` or `sports` pages (pages 10–20) and saves high-res pre-cropped ads to `pipeline/posters/crops_<YYYY-MM-DD>/`.
2. **`extract_crops.py`** scans each crop with local Windows OCR (`ocr_header.ps1`), matches supported South Goa venues (**Pai Hall**, **G.V.N. Margao**, **Sanvordem**, **Vasco**, **Canacona**), extracts date/time/phone, and saves trimmed `600px` thumbnails in `pipeline/thumbnails/`.
3. **`tiatr_pipeline.py`** deduplicates shows, enforces the **5-day past / 2-month window**, deletes unused thumbnails, and syncs everything to `docs/` and `android/app/src/main/assets/`.
