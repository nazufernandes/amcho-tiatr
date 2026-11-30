# Pai Hall Tiatr 2-Month Local Pipeline

100% local pipeline targeting **Pai Tiatrist Hall, Ravindra Bhavan, Margao** for the **current month + next month** (no Gemini or cloud API keys required).

## Daily Morning Workflow
1. Save the morning ePaper page (e.g. O Heraldo drama/news page) into `pipeline/posters/`.
2. Extract & crop any new Pai Hall / Ravindra Bhavan Margao *tiatr* ads into `pipeline/thumbnails/` and `pipeline/tiatr_shows_2month.json`.
3. Run the local sync script to prune expired months, filter to Pai Hall Margao, merge duplicates, and sort chronologically:
```powershell
py pipeline/tiatr_pipeline.py
```

Optional: also check Ravindra Bhavan Margao's public site:
```powershell
py pipeline/tiatr_pipeline.py --fetch-rbm
```
