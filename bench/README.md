# OCR bench (live)

`make_frames.py` draws synthetic subtitle crops shaped like real hard-subbed frames (1230×201, white Arabic
in an opaque black box, Latin crew credits on the same rows). Nothing copyrighted is stored here.

`make_frames_anime.py` (3.0.13) adds anime fansub-style areas (1230×216, outlined letters straight on a bright
cartoon scene): the community's first reports — short lines Lens missed («وجدته», «حقا»), «!» glued to a word,
«؟» set apart, a translator's typo, a teal name in a two-line cream subtitle, a shaded calligraphic style —
and areas with no subtitle at all, where nothing may be read.

`Bench.kt` reads them with the app's own Lens/Vision code on GitHub Actions (`ocr-bench.yml`) and writes the
report to the branch `ocr-bench-results` (`latest.md`). Google Cloud Vision runs only when the repository has
a `VISION_API_KEY` secret; the key is never printed.

Gemini / OpenRouter run when the commit message contains `[bench-ai]` and the repository has a
`GEMINI_API_KEY` / `OPENROUTER_API_KEY` secret (never printed); `[ai-only]` reads only the AI engines'
hard frames (01–09, 25, the video-mode areas 26–31). The model is the one of the user's reports
(Gemini 3.5 Flash-Lite); each variant reads each frame three times, and the report ends with the faults
per variant (a line left out, «خوليا», letters wrong), the cross-check's decisions and the run's cost.

Each frame also shows "Lens letters alone": what Lens reads from the app's last look (3.0.13,
`ClassicViews.isolate` — the light patches the subtitle's dark outline closes in, black on white), on every
frame, not only where the app needs it.

Run: push a change under `bench/` (or the app's `core/`) to `ocr-bench`.
