# RouteWeave engineering walkthrough

The video is a concept animation, not a live production booking. The featured demo passenger is Sam. All routes, policies and payments are fictional.


 ("Sam wants to reach Pune", "A direct seat isn't always available for the whole journey.",
  "Meet Sam. He needs to travel from Sambhajinagar to Pune. The first bus has a seat up to Ahilyanagar, but that seat is booked for the remaining journey."),
 ("A better way to travel", "RW101 to Ahilyanagar, then RW202 to Pune.",
  "RouteWeave looks at available seats on each segment. Sam changes buses at Ahilyanagar and continues to Pune. It can also combine two seats on the same bus."),
 ("One reservation, every leg", "Both seats are held together, or neither is.",
  "When Sam chooses the itinerary, the backend locks the selected seats and reserves both legs in a single database transaction. Conflicting requests receive a clean booking error."),
 ("A hold that never gets stuck", "Five-minute hold • scheduled expiry • confirmation inbox",
  "Sam has five minutes to confirm a simulated payment. If he leaves the page, the hold expires and the seats become available again. Confirmation and expiry notifications run asynchronously."),
 ("Fast browsing, safe booking", "Redis for search. PostgreSQL decides every reservation.",
  "Redis caches route search briefly. Confirmed, held and expired reservations invalidate the cache. During checkout, the database always checks the real seat inventory under a lock."),
 ("Ask a travel question", "Grounded travel policies with source references.",
  "Sam can ask about luggage or travel options in plain English. Spring AI retrieves matching sample policies and streams the answer. If the model is unavailable, the system still returns matching routes and policy excerpts."),
 ("Built with backend reliability in mind", "Java 21  |  Spring Boot  |  PostgreSQL  |  Redis  |  Spring AI",
  "RouteWeave brings together transactional booking, Java concurrency, secure APIs, monitoring and AI. The demonstration uses fictional routes and simulated payments. Explore the source code and tests on GitHub.")

Render it with `python scripts/render_demo.py` from the repository root after installing Pillow, Edge TTS, FFmpeg and eSpeak NG (fallback narration). Narration is synthetic and visuals are generated from the project scenario; no passenger data or real operator branding is used.
