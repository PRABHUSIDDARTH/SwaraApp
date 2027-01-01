# Phone link: screen-off reliability with less battery

Why: the PC loses the phone when its screen is off; holding it awake all the time costs battery.

Approaches: (A) poll less, keep the phone awake only while it has work; (B) one persistent
connection with push updates; (C) always awake, poll less. Chosen: A. B rewrites the protocol and
still meets Wi-Fi power saving; C saves the least battery.

Goals: phone songs do not stop with the screen off; no requests and no wake lock when idle.
Non-goals: instant response after an idle spell.

- PC polls every 5 s while the phone plays, 15 s when paused, not at all when minimised or idle.
- Phone holds a timed wake lock for the length of each request (streams: until done).
- PC buffers whole songs and resumes a broken stream from the last byte.
- Phone asks once to be exempt from battery optimisation.
- The newer work in swara-launch moves into this checkout.
