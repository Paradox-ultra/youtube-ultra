# Phase 1 Findings: Portrait Watch Page Action Bar, Metadata, and Captions

Target base verified in this repo:
- **Repo branch:** `feature/transcript-summary-buttons` (branched from `fix/review-bugs-ui` at `2e60e64`, v10.21; `Guard.java` untouched).
- **Target APK:** Stock YouTube `20.05.46` (`versionCode 1552692672`), patched with `anddea/revanced-patches v4.4.0-dev.3` via Morphe CLI `1.19.1`, plus YouTube Ultra's `patches/smali/*.diff`, `patches/apply_resources.py`, and `module/` (`classes13.dex`).
- **Build & verification sources inspected:** `scripts/build.sh`, `scripts/build-module.sh`, `scripts/fetch-deps.sh`, `scripts/deps.txt`, `patches/README.md`, `patches/smali/*.diff`, `patches/apply_resources.py`, `module/src/paradox/dl/*.java`, `module/libs/extractor.jar`, `build/out/YouTube_Ultra_v10.21.apk` (`classes*.dex` + `AndroidManifest.xml`), and `anddea/revanced-patches` (`v4.4.0-dev.3`).

---

## 1. How the Portrait Action Bar is Built on YouTube 20.05.46

The portrait watch page action bar (Like, Dislike, Share, Remix, Download, Save, etc.) is rendered by **Facebook Litho + YouTube Elements**, not by a static XML `LinearLayout`.

1. **WatchNext protobuf (`/youtubei/v1/next`):**
   - `WatchNextResponseParserFingerprint` (`classes8.dex` at `168f38`) parses `SingleColumnWatchNextResults` (`Latxt;`) -> `primaryResults` -> `secondaryResults` -> `SlimVideoMetadataSectionRenderer` -> `tertiaryContents` -> `ElementRenderer` -> `NewElement`.
   - The action bar element's identifier starts with **`video_action_bar.`** or **`compactify_video_action_bar.`** (on YouTube `< 20.22`, `IS_20_22_OR_GREATER` is `false`, so both prefixes are active).
   - Inside `ComponentType.model` (`next_response.proto`), buttons come from `VideoActionBarModel.videoActionBarData.actionButtons` or `YoutubeModel.viewModel.compactifyVideoActionBarViewModel.actionButtons`. Each item holds a `PrimaryButtonViewModel` oneof:
     - Either a **combined** `segmentedLikeDislikeButtonViewModel` (`ActionButton.LIKE_DISLIKE`, component path prefix `segmented_like_dislike_button.`) **or** separate `likeButtonViewModel` (`ActionButton.LIKE`) + `dislikeButtonViewModel` (`ActionButton.DISLIKE`),
     - Plus `downloadButtonViewModel`, `addToPlaylistButtonViewModel`, `clipButtonViewModel`, `overflowMenuButtonViewModel`, `accountLinkButtonViewModel`, `compactChannelBarViewModel`, and `secondaryButtonViewModel` (Share, Remix, Thanks, Hype, Comments, Shop, Report, Promote, Ask, Rewards, Stop Ads).

2. **Litho element list conversion (`Lraa;.g`):**
   - On YouTube `20.05.46` (`is_21_04_or_greater == false`), `ComponentListFingerprint` (`classes8.dex` at `2c5624`, method `Lraa;.g(Lezx;Lshf;Lrub;Lsic;Ljava/util/List;ZLcom/google/android/libraries/elements/interfaces/TreeNodeResult;)Ljava/util/List;`) iterates the Elements children (`Lrub;.g()` / `Lrub;.h(i)`), converts each child via `Lraa;.e(...)` into a Litho `Component` (`Lezt;` in `classes.dex`), collects non-null items into `ArrayList v0`, and calls `LazilyConvertedElementPatch.hookElements(v0, Lshf;.o, Lshf;.m)` at `2c57f2` right before returning `v0`.

3. **Mounted Android View hierarchy:**
   - Litho mounts the resulting component list inside a horizontally scrollable `LithoView` / `ComponentHost` container (`HorizontalScrollView` / `RecyclerView` in `classes4.dex`/`classes8.dex`).
   - Individual action buttons carry their Elements accessibility tag on `R.id.elements_accessibility_view_tag_id` (for example `"id.video.like"`, `"id.video.dislike"`, `"id.video.share"`, `"id.video.add_to.button"`).

4. **Portrait-only isolation:**
   - Fullscreen/landscape overlay controls use player overlay views (`QuickActionFilter` / `PlayerControlButton`).
   - Shorts use `ShortsButtonFilter` / `ShortsActionButtonsPatch` and `ShortsPlayerState.getCurrent().isOpen()`.
   - Portrait watch page is uniquely identified by `PlayerType.getCurrent() == PlayerType.WATCH_WHILE_MAXIMIZED` (with `!ShortsPlayerState.getCurrent().isOpen()`), and `video_action_bar.` / `compactify_video_action_bar.` identifiers only appear in the watch-next metadata row.

---

## 2. How Existing `anddea` / YouTube Ultra Patches Hook the Action Bar

1. **`LazilyConvertedElementPatch` (`classes10.dex` at `124210`):**
   - `hookElements(list, identifier, pathBuilder)` checks `LAZILY_CONVERTED_ELEMENT.equals(list.get(0).toString())` and invokes `hookElementList(list, identifier)`.
   - In `YouTube_Ultra_v10.21.apk`, `hookElementList` calls four hooks in order:
     1. `ReturnYouTubeDislikePatch.onLazilyConvertedElementLoaded(list, identifier)`
     2. `PlayerPatch.sanitizeCommentsCategoryBar(list, identifier)`
     3. `ActionButtonsPatch.hideActionButtonByIndex(list, identifier)`
     4. `ActionButtonsFilter.onLazilyConvertedElementLoaded(list, identifier)`

2. **`ActionButtonsFilter` (`classes12.dex`):**
   - `onSingleColumnWatchNextResultsLoaded(MessageLite)` parses `SingleColumnWatchNextResults` whenever `HIDE_ACTION_BUTTON || RYD_ENABLED` (`RYD_ENABLED` is enabled in YouTube Ultra) and caches `videoId -> List<ActionButton>` in `actionButtonLookup`.
   - `onLazilyConvertedElementLoaded(treeNodeResultList, identifier)` checks `HIDE_ACTION_BUTTON` (currently `false` in v10.21 unless a hide-button switch is enabled by the user). When enabled, it removes hidden indices from `treeNodeResultList` in reverse order using the 1-to-1 index correspondence with `actionButtonLookup.get(videoId)`.
   - `ActionButtonsFilter.isFiltered(...)` also filters individual subcomponents by `elements_accessibility_view_tag_id` (`id.video.dislike`, `id.video.like`, `id.video.share`, `id.video.add_to.button`), path (`overflow_menu_button.e`), or proto buffer (`PAyouchat`, `yt_outline_star_shooting`).

3. **`ReturnYouTubeDislikePatch` (`classes12.dex`):**
   - **Segmented layout (`ActionButton.LIKE_DISLIKE`):** rewrites the text span inside `segmented_like_dislike_button.` via `onLithoTextLoaded` / `onRollingNumberLoaded`.
   - **Separate buttons (`ActionButton.LIKE` + `ActionButton.DISLIKE`):** `onLazilyConvertedElementLoaded` posts to the main thread (`scheduleRegularActionButtonCountOverlayUpdates`), finds the mounted `likeButton` and `dislikeButton` views via `R.id.elements_accessibility_view_tag_id` (`"id.video.like"` / `"id.video.dislike"`), attaches floating `TextView` count labels to `overlayHost.getOverlay()`, and continuously repositions them with a `ViewTreeObserver.OnPreDrawListener`.
   - Because `ReturnYouTubeDislikePatch` tracks `dislikeButton`'s screen bounds on every pre-draw, moving the Dislike button keeps the RYD count aligned automatically as long as `dislikeButton` remains visible with its `elements_accessibility_view_tag_id` tag intact (or, if segmented, continues using the `segmented_like_dislike_button.` / `id.video.dislike` tag).

4. **`DownloadActionsPatch` (`classes10.dex` / `classes12.dex` + `patches/smali/classes10.diff`):**
   - Does not inject buttons into the Litho bar; instead hooks `offlineVideoEndpointFingerprint` and `IntentUtils` so YouTube's Download button opens `paradox.dl.DownloadActivity`.

---

## 3. Candidate Approaches, Chosen Strategy, and Risks

### Candidate 1: Hook `LazilyConvertedElementPatch.hookElementList` + View-Augmented Hybrid (Chosen)

Instead of trying to hand-construct obfuscated `com.facebook.litho.Component` (`Lezt;`) subclasses in smali (which implements 6 obfuscated interfaces `Lfpn; Lfbw; Lfbm; Lfbq; Lfbj;` in `classes.dex` and tightly couples to Litho's Yoga measure/mount lifecycle), we can use a **two-part hook rooted at `LazilyConvertedElementPatch.hookElementList`**:

1. **Litho list hook (after `ActionButtonsFilter.onLazilyConvertedElementLoaded`):**
   - Add a tiny smali call at the end of `LazilyConvertedElementPatch.hookElementList(List, String)` into a new Java method in `module/` (e.g. `paradox.dl.ActionBarHook.onActionBarElements(list, identifier)`).
   - Running **after** `ActionButtonsFilter.onLazilyConvertedElementLoaded` guarantees all existing "Hide action buttons" settings remove their target indices cleanly first without index drift.
   - When `identifier` starts with `video_action_bar.` or `compactify_video_action_bar.` (and only when `PlayerType.getCurrent() == WATCH_WHILE_MAXIMIZED && !Probe.shortsOpen()`):
     - If `ActionButton.DISLIKE` is a separate element in `treeNodeResultList` (detected via `ActionButtonsFilter`'s `actionButtonLookup` or `SegmentedLikeDislike` absence), move its entry to the end of `treeNodeResultList` right here.
     - Schedule a main-thread view pass (matching `ReturnYouTubeDislikePatch`'s pattern) to locate the mounted action-bar scrollable container (`HorizontalScrollView` / `RecyclerView` / `ComponentHost` parent of `id.video.like` / `id.video.share`).
2. **Mounted action-bar augmentation (main thread):**
   - Locate the mounted action-bar button row via `R.id.elements_accessibility_view_tag_id` (`"id.video.like"`, `"id.video.dislike"`, `"id.video.share"`).
   - **Important case — Segmented `LIKE_DISLIKE` vs. Separate `LIKE` & `DISLIKE`:**
     - If YouTube serves separate `LIKE` and `DISLIKE` buttons, reordering in `treeNodeResultList` (or inside the non-virtualized `ViewGroup`) places `Dislike` at the end cleanly, and **Transcript** + **Summary** are inserted immediately before `Dislike`.
     - If YouTube serves the combined **`segmentedLikeDislikeButtonViewModel`** (`segmented_like_dislike_button.`), Like and Dislike are children inside a single `Lezt` pill at index 0. Moving index 0 in `treeNodeResultList` would move Like+Dislike together. At the View level, we can either hide the right-hand Dislike sub-view inside the segmented pill and place a mirrored standalone Dislike pill at the end (forwarding clicks and mirroring RYD count), **or** inspect during Phase 2 testing whether 20.05.46 serves separate or segmented pills and verify the exact container (`HorizontalScrollView` vs `RecyclerView`).
   - Clone visual metrics (height, pill background/radius/border, horizontal spacing, icon size, text size/visibility) directly from a visible sibling action pill so Transcript and Summary match neighbouring buttons automatically (including icon-only vs icon+label).

**Risks of Candidate 1:**
- **Container type (`RecyclerView` vs `HorizontalScrollView`):** If Litho mounts the action bar inside a `RecyclerView` (`Collection` with view recycling) rather than a `HorizontalScrollView` + `ComponentHost`, appending custom `View`s directly to a `RecyclerView` or `ComponentHost` will fight Litho's layout/recycling on scroll. (If testing in Phase 2 reveals a `RecyclerView` adapter, we would fall back to wrapping/replacing the `Lezt` list or adding a Litho `EmptyComponent`/`View` host.)
- **Segmented `LIKE_DISLIKE` pill:** Separating Dislike from a combined `segmented_like_dislike_button.` pill without breaking Like+Dislike divider spacing or RYD's `onLithoTextLoaded` span requires careful View-level handling (or checking `ActionButtonsFilter.hasCurrentVideoActionButton(ActionButton.LIKE_DISLIKE)`).
- **Theme / Light-vs-Dark & Font Scale:** Styling must match YouTube's current action-bar pill colors (`ThemeUtils` / sibling pill colors) and respect `sp` font scaling without clipping.

### Candidate 2: Reuse/Clone an Existing `Lezt` Button Component in `treeNodeResultList`

- **Why not chosen:** Each `Lezt` item in `treeNodeResultList` is an already-converted Litho component whose icon (`yt_outline_*`), localized label, and Elements tap `Command` are baked into obfuscated Elements models (`Lrub;`) before `Lraa;.g` runs. Duplicating a `Lezt` instance in `treeNodeResultList` would render an identical Share/Download button and fire its original command unless we also hook YouTube's Elements image, text, and command-dispatch classes—and the template button may be absent if hidden by the user (`HIDE_DOWNLOAD_BUTTON` / `HIDE_SHARE_BUTTON`) or unavailable on that video (e.g., Download on restricted/live videos).
- **Main risk:** High fragility across obfuscated Elements internals, broken click routing, and dependency on a template button that the user may have hidden.

### Candidate 3: Replace the Portrait Litho Action Bar with a Native View Row (Last Resort Only)

- **Why not chosen:** Replacing the whole Litho action bar discards YouTube's server-driven buttons (Remix, Hype, Thanks, Clip, Ask, Shop), animated Like state, RYD segmented spans, and existing Hide Action Buttons settings. Retained strictly as a last resort if both Litho hooking and mounted-container augmentation fail on device.

---

## 4. Where Video ID, Title, and Channel Name Can Be Read

1. **Primary (in-memory, instant, already used by `module/src/paradox/dl/Probe.java`):**
   `app.morphe.extension.youtube.shared.VideoInformation` (`classes10.dex` / `classes12.dex`), accessed via reflection:
   - `VideoInformation.getVideoId()` -> `String`
   - `VideoInformation.getVideoTitle()` -> `String`
   - `VideoInformation.getChannelName()` -> `String`
   - `VideoInformation.getChannelId()` -> `String`
   - `VideoInformation.getVideoLength()` -> `long` (ms, for `h:mm:ss` vs `m:ss` and seek clamping)
   - `VideoInformation.seekTo(long seekTime)` -> `boolean` (main thread; supports regular player + MDX)
   - `PlayerType.getCurrent()` (`WATCH_WHILE_MAXIMIZED` = portrait watch page) and `Probe.shortsOpen()` / `VideoInformation.lastVideoIdIsShort()` (to exclude Shorts and fullscreen).
2. **Fallback (if title or channel is not yet populated):**
   - `Resolve.meta.titleAndAuthor(videoId)` (YouTube oEmbed JSON, already in `module/src/paradox/dl/Resolve.java`), or `PlayerProto` / `Innertube` videoDetails.

---

## 5. Which Caption Data is Reachable (No Paid API / No Third-Party Scraping)

1. **Already-bundled NewPipe Extractor (`module/libs/extractor.jar`, shaded into `classes13.dex`):**
   - Verified in `classes13.dex`: `YoutubeStreamExtractor.getSubtitles(MediaFormat)` and `StreamInfo.getSubtitles()` exist and return `List<SubtitlesStream>`.
   - `SubtitlesStream` exposes `getContent()` (track URL), `getLanguageTag()`, `getDisplayLanguageName()`, `getLocale()`, `isAutoGenerated()` (`vssId.startsWith("a.")`), and `getExtension()`.
   - **Caveat:** `StreamInfo.getInfo(ServiceList.YouTube, url)` uses anonymous public extraction, which `Resolve.java` notes can hit *"YouTube blocked anonymous access"* on busy networks and cannot access signed-in/members-only videos.
2. **Existing Player Response (`Account.playerData`) + Direct YouTube Innertube (`/youtubei/v1/player`):**
   - `Account.playerData(videoId, waitMs)` holds the raw `PlayerResponse` protobuf bytes for the active video. Currently `PlayerProto.java` parses fields `2` (`playabilityStatus`), `4` (`streamingData`), and `11` (`videoDetails`), not field `10` (`captions`). Extending `PlayerProto.java` to read field `10` (`playerCaptionsTracklistRenderer.captionTracks`) gives zero-network caption URLs whenever the active spoofed client includes them.
   - When `playerData` lacks captions (or for language metadata / fallback), `module/src/paradox/dl/Innertube.java` can query `https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false` (with signed-in `Account.headers()` if available, else `ANDROID` / `ANDROID_VR` / `VISIONOS`), parsing `captions.playerCaptionsTracklistRenderer.captionTracks[]` (`baseUrl`, `languageCode`, `name`, `vssId`, `kind`) via `nanojson`, and falling back to `StreamInfo.getSubtitles()` (`NewPipe Extractor`) if needed.
   - Fetching the track's `baseUrl` with `&fmt=json3` returns structured JSON3 (`events[].tStartMs`, `dDurationMs`, `segs[].utf8`, filtering `aAppend == 1`); XML (`timedtext`) and WebVTT (`&fmt=vtt`) can be supported as parser fallbacks.

---

## 6. Manifest, Permissions, and Settings Storage (Verified)

- **No new manifest permissions needed for Gemini hand-off:** `AndroidManifest.xml` in `YouTube_Ultra_v10.21.apk` already declares `android.permission.QUERY_ALL_PACKAGES`, so `PackageManager` can resolve `com.google.android.apps.bard` (`ACTION_SEND` / `getLaunchIntentForPackage`) on Android 11+ without adding permissions or `<queries>` entries.
- **Settings storage:** `Ultra.PREFS = "revanced"` (`Context.getSharedPreferences("revanced", Context.MODE_PRIVATE)`), wired to `patches/res/xml/ytultra_prefs.xml` under `Settings -> YouTube Ultra`.
  - Transcript mode key: `transcript_show_timestamps` (boolean, default `true`).
  - Button visibility switches: `ytultra_show_transcript_button` and `ytultra_show_summary_button` (boolean, default `true`).
