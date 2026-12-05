# TV Touch

Turns a Google TV into a "touch screen" using an iPad camera.
Touch the TV and hold your finger still for 2 seconds to tap there.

- **TV app** (`app/`): runs as an Accessibility service. Shows a cursor, performs taps, and serves the iPad page at `https://<tv-ip>:8443`.
- **iPad page** (`app/src/main/assets/index.html`): tracks your index fingertip with MediaPipe, calibrates with 4 targets, sends cursor and taps to the TV.

Download the TV app: https://github.com/vishal22s/tvtouch/releases/download/latest/tvtouch.apk

Note: anyone on your Wi-Fi who opens the address can move the cursor and tap. Turn the service off when you're not using it.
