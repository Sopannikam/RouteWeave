# Engineering walkthrough

The [narrated walkthrough](RouteWeave-Engineering-Overview.mp4) depicts a fictional passenger, Sam, using the sample timetable.

1. Sam needs to travel from Sambhajinagar to Pune, but RW101 is full after Ahilyanagar.
2. RouteWeave recommends changing to RW202 at Ahilyanagar, using available seats on both legs.
3. The booking service locks seat rows and holds the entire itinerary atomically.
4. A configurable countdown, scheduler and in-app notifications support clean expiry and simulated confirmation.
5. Redis caches browsing results; PostgreSQL remains authoritative at checkout.
6. The travel assistant retrieves sample policy excerpts, streams generated answers when the AI profile is available and falls back to deterministic search otherwise.
7. The engineering overview ties together transactions, security, reliability, monitoring and RAG.

The 720p MP4 uses synthetic narration and a concept animation, not recorded live passenger data. To reproduce it, run `python scripts/render_demo.py` with Pillow, Edge TTS, FFmpeg and eSpeak NG available (Linux), or manually run the [Render engineering walkthrough workflow](../.github/workflows/demo-video.yml) and download its MP4 artifact. Python is used only to render this documentation; it is not a RouteWeave runtime dependency. The committed walkthrough remains available even when the renderer is not run.
