# Manual Test Checklist: Transcript & Summary Buttons

Build target: YouTube `20.05.46` patched with YouTube Ultra (`feature/transcript-summary-buttons`).
Before running UI tests on a physical phone, sign `build/out/YouTube_Ultra-transcript-unsigned.apk` (or build with `scripts/build.sh <stock_youtube_20.05.46.apk>` and your release keystore) so `Guard.java` certificate verification succeeds.

---

## 1. Action Bar Layout, Ordering, and Regression
1. **Button order (portrait watch page):**
   - Open any video in portrait mode.
   - Scroll the action bar horizontally to the end.
   - **Expected:** Existing buttons stay in their order *without* Dislike (`Like`, `Share`, `Remix`/`Thanks`/`Hype`/`Download`/`Save`...), followed by **Transcript**, **Summary**, and **Dislike** as the very last button.
2. **Small phone vs. large phone spacing:**
   - Test on a compact screen (e.g., 360dp width) and a large screen (e.g., 411dp+ width).
   - **Expected:** `Transcript`, `Summary`, and `Dislike` match neighbouring pills in height (`32dp` pill inside `48dp` row), horizontal padding, rounded corners, outline icon size (`18dp`), `12sp` label, and `~8dp` spacing between items.
3. **Return YouTube Dislike (RYD) & Dislike voting:**
   - Verify Dislike shows the RYD count (e.g., `46` or `1.2K`) when RYD is enabled, and Like shows only the like count (`2.7K`).
   - Tap the moved **Dislike** button -> verify thumbs-down toggles active/filled and Like clears if previously active; tap again to un-dislike.
4. **Hide action button compatibility:**
   - Enable `Settings -> RVX / Player -> Hide Dislike button` (and toggle another button like Share/Download). Reload a video.
   - **Expected:** Hidden buttons stay hidden; Dislike does not reappear at the end when hidden.
5. **YouTube Ultra button visibility switches:**
   - Open `Settings -> YouTube Ultra -> Player`.
   - Verify **Show Transcript button** and **Show Summary button** both default **ON**.
   - Turn **Show Transcript button** OFF and open a new video -> only `Summary` and `Dislike` appear at the end.
   - Turn **Show Summary button** OFF -> only `Dislike` appears at the end; restore both ON.
6. **Fullscreen, landscape, and Shorts isolation:**
   - Rotate into fullscreen playback and check fullscreen quick actions -> unchanged (no Transcript/Summary pills injected there).
   - Open **Shorts** and scroll through 2–3 Shorts -> Shorts overlay buttons and swipe/download behavior are completely unchanged.
7. **Core regression pass:**
   - Confirm normal video playback, scrubbing, **Like**, **Share** (system sheet), **Download** (`DownloadActivity`), **SponsorBlock** auto-skip/segments, and **Shorts** all still work normally.

---

## 2. Visual Themes, Insets, Rotation & Accessibility
8. **Dark and Light YouTube / system themes:**
   - Switch between Dark theme and Light theme in YouTube settings / Android system display settings.
   - **Expected:** Action bar pills (`Transcript`, `Summary`, `Dislike`) match YouTube's dark (`#272727` pill, `#F1F1F1` text/icon) and light (`#F2F2F2` pill, `#0F0F0F` text/icon) theme with white/black ripples (**no blue**).
   - Opening **Transcript** always renders in pure AMOLED black (`#000000` background, white/near-white text, thin dividers, subtle white-alpha active pill, **zero blue** and **zero grey card surfaces**) regardless of light/dark system theme.
9. **Largest Android font scale:**
   - Set `Android Settings -> Display -> Font size` to **Largest**.
   - Verify action bar pill labels (`Transcript`, `Summary`, `Dislike`) expand without clipping or truncation.
   - Open **Transcript** -> verify pill toggle (`With timestamps` / `Without timestamps`), timestamps (`1:02:09`), and caption lines scale cleanly without overlapping or clipping.
10. **Edge-to-edge system & gesture insets:**
    - Inspect top bar and bottom of a long scrollable transcript with Android gesture navigation enabled (and notch/cutout portrait/landscape).
    - **Expected:** Back arrow/title clear the status bar & cutout; scrolling to the very bottom leaves the final line above the navigation/gesture bar.
11. **Device rotation:**
    - Open a video's **Transcript**, switch to **Without timestamps**, scroll partway down, then rotate from portrait -> landscape -> portrait.
    - **Expected:** Activity does not crash or relaunch empty; selected **Without timestamps** mode is preserved.

---

## 3. Transcript Viewer Behavior & Edge Cases
12. **First open vs. remembered timestamp mode (across app kill):**
    - On a clean install/fresh `revanced` preference state, open **Transcript** -> verify **With timestamps** is selected by default.
    - Tap **Without timestamps** -> view updates immediately into flowing merged paragraphs.
    - Close Transcript, force-stop/kill **YouTube Ultra** from Android Recents/App Info, reopen the app, and open any video's **Transcript**.
    - **Expected:** Opens straight into **Without timestamps**.
    - Switch back to **With timestamps**, kill/reopen -> opens straight into **With timestamps**.
13. **Back navigation & transition:**
    - Verify subtle fade transition on open/close.
    - Close via (a) top-left **back arrow**, (b) Android **3-button back**, and (c) Android **edge swipe back gesture** -> all three return directly to the watch page.
14. **Caption formats, timestamps (> 1 hour), & languages:**
    - **Manual captions:** Verify clean text without HTML entities (`&amp;`, `&#39;`) or broken newlines; no `"Auto-generated"` badge.
    - **Auto-generated captions only:** Verify transcript loads and shows the subtle `"Auto-generated"` note.
    - **Long video (> 1 hour):** Open a 1h+ video (podcast/talk) -> verify timestamps under 1h use `m:ss` (e.g. `0:05`, `59:42`) and >= 1h use `h:mm:ss` (e.g. `1:02:09`), and scrolling stays smooth.
    - **Hindi or Kannada video:** Open a Hindi (`hi`) or Kannada (`kn`) video -> verify original language track is preferred over translated English (manual first, ASR second), Devanagari/Kannada script renders properly, and language chip lets you switch tracks when multiple exist.
    - **No captions:** Open a video without any captions (e.g., silent/music upload with captions disabled) -> verify loading spinner transitions cleanly to `"No transcript available for this video"` (never blank, no crash).
    - **Offline / Error + Retry:** Turn Airplane Mode ON (for an uncached video), open **Transcript** -> verify `"Couldn't load transcript"` with outlined **Retry** button; disable Airplane Mode and tap **Retry** -> loads transcript cleanly.
    - **Scroll reset + tap-to-seek + copy:** Verify switching videos resets scroll to top, tapping a timestamped line seeks the video to that time, and tapping top-right **Copy** copies the active mode (timestamped lines vs merged paragraphs).

---

## 4. Summary Button & Gemini Handoff
15. **Gemini installed (`com.google.android.apps.bard`):**
    - Ensure Google **Gemini** app is installed.
    - Play a video whose title/channel is loaded, tap **Summary**.
    - **Expected:** Gemini opens directly with the prompt prefilled (`Summarize this YouTube video: https://www.youtube.com/watch?v=<id>`, `Title: ...`, `Channel: ...`, numbered points 1–4, fallback line).
    - (If a Gemini update drops `ACTION_SEND` support) **Expected:** App copies prompt to clipboard, shows toast `"Prompt copied, paste it into Gemini"`, and launches Gemini.
16. **Gemini not installed:**
    - Uninstall or disable Gemini (`com.google.android.apps.bard`), then tap **Summary**.
    - **Expected:** Prompt is copied to clipboard, toast `"Prompt copied, paste it into Gemini"` is shown, and default browser opens `https://gemini.google.com/app`.
