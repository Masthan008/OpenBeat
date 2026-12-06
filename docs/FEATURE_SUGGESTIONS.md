# OpenBlast feature suggestions

**Status:** updated for v2.0.2.5 implementation and next-step review.

**Current checkout reviewed:** Android declares **v2.0.2.5 (version code 59)** in `app/build.gradle.kts`. A matching store changelog was not present during review, and the version bump plus related work are uncommitted in this checkout. Treat this as the code being reviewed, not confirmation of a published release.

## Project snapshot

OpenBlast has grown beyond a single Android player. The repository includes Android and Android TV, an early desktop client, a native iOS client, and a browser app that depends on a companion extension for YouTube Music playback. The shared core already covers substantial playback, discovery, lyrics, downloads, playlists, podcasts, radio, audio processing, imports, and listening history. Several supporting services and add-on paths are also present.

That breadth makes continuity between clients and library organization more valuable than adding another isolated playback effect. The clearest documented limits are that libraries and preferences are device/browser-specific, browser Listen Together is not interoperable with Android rooms, and iOS has a smaller feature set than Android. The desktop client is explicitly described as early and has some source and sign-in limits.

The current working tree also contains in-progress TV ambient screensaver and remote-focus changes, among other edits. Those are not presented below as new ideas. Android already has a visual waveform, animated player themes, Echo motion options, cover transitions, and broad audio DSP controls, so animation and effect proposals below aim to connect existing systems or add genuinely different presentation modes.

## Existing features checked in the current code

- **Offline playback:** users can download individual songs, albums, and playlists, with quality and Wi-Fi controls. `preloadUpcoming` prepares the next queue item in the playback buffer for faster transitions; it is a separate, temporary streaming cache and does not save those songs for offline use.
- **Ringtones and sounds:** Android can set an already downloaded song or a local phone file as the ringtone, notification sound, or alarm. The Android system's Modify system settings access is required to change the default. The current flow sets the whole track; it has no clip-selection editor.
- **History and replay:** playback history is stored on device (up to 10,000 listens), has a chronological screen where songs can be played or queued again, and feeds Replay/Wrapped summaries. History is not the same as a missing feature; the opportunity is to make it easier to search, filter, manage, and recover.
- **Audio controls:** the project already has an equalizer, AutoEq, loudness normalization, tone/balance, bass and spatial effects, speed/pitch, crossfade, and signal-path details. New suggestions should improve control and usability rather than repeat basic DSP features.
- **Playback notifications:** Android uses a Media3 `MediaLibraryService` / media session and a playback notification channel. The app also has separate alerts such as followed-artist and app-update notifications. These notification types have different permission and delivery behavior.
- **Dynamic Island / Origin Island:** the playback notification code adds several OEM-specific extras, but I found no public Vivo contract for those keys. Android's supported path is a standard media session and its current metadata/playback state. A notification extra alone cannot guarantee an OEM surface.

## Findings and solution directions

## Added in the current v2.0.2.5 working build

- **Recent songs offline:** Settings › Downloads can retain the last 5, 10, or 20 listened tracks, optionally only while charging. These are managed separately from manual downloads.
- **History search and replay:** Listening history supports title, artist, and album search, Today / 7 days / All time filters, replay of the filtered set, and tapping any listen to resume from that point. Rows animate when the visible result set changes.
- **Ringtone clips:** the system tone flow can export and set a selected AAC clip as ringtone, notification sound, or alarm, with start/end selection and preview. Keep the full-track option for other supported audio.
- **Notification settings shortcut:** Settings links directly to Android app notification controls. Playback media notifications still rely on Android's media-session behavior and OEM settings.

For device review, use these screens to validate the features before expanding the scope. Items marked **In v2.0.2.5** are included in this build; the remaining items are future proposals.

### Offline preload versus offline downloads

The feature already present under **Preload upcoming songs** buffers the next items in the active queue to make skips start faster. It does not persist a chosen set for an airplane trip or unreliable connection. Manual offline downloads are already available, so frame the next feature as **Smart Offline Prep**:

- Let a listener pin a playlist, album, or a short list of favorites for offline use, with optional automatic refresh.
- Offer explicit rules such as Wi-Fi only, charging only, minimum free storage, maximum storage budget, and a cap on how many recent-history songs to keep.
- Show per-list readiness, last refreshed time, failed items, and a one-tap retry; never silently remove pinned downloads to make room.
- Keep the existing upcoming-song buffer as a separate playback setting and explain its temporary/data-using behavior clearly.

### Ringtone clips from favorite songs

The current Android implementation already supports setting local or downloaded audio as ringtone, notification sound, or alarm. A stronger version would add **Set a clip as…**: a waveform/seek editor with start/end handles, preview, and a reset-to-full-track option. Save a trimmed copy in shared Ringtones storage, preserve useful title/artist metadata, and show the required system permission before opening Android settings. Keep the original download unchanged. Validate supported codecs, very short clips, files with unusual containers, and OEM ringtone pickers before promising support. This is Android-specific; iOS does not expose the same system-wide ringtone-setting flow to third-party apps.

### History that is easier to revisit

Build on the existing chronological history and Replay rather than adding another history system. Useful additions are search, date and artist filters, a selected-day listening timeline, remove-one/remove-range controls, and a **Play this day** action. Keep history and account sync controls visible; history is local by default and can contain sensitive listening patterns. Consider a portable history export and restore option that works without enabling cloud sync.

### Sound controls that adapt without taking control away

Prioritize the previously suggested per-device listening profiles. Add a safe A/B preview for EQ/AutoEq and normalization presets, clear indicators for which processing is active, and a quick return to neutral. A profile change should ramp DSP values smoothly to prevent clicks, keep automatic volume behavior opt-in, and never infer a safe listening level from a device name. Avoid applying multiple spatial/reverb effects invisibly.

### Why Origin Island may not appear

The code already has a standard Android media session plus `extra_notification_capsule`, `ox.dynamic.island`, and other speculative notification extras. Those extras are not a stable Android API, so they may be ignored by Vivo/FuntouchOS, ColorOS, or other vendor builds. Public Vivo manuals expose an **Origin island** setting and per-app notification controls, but do not document the app-side extras seen in this code. An independent OriginOS toolkit describes the island as notification-driven; treat that as community evidence, not a vendor guarantee.

**Recommended repair path:**

1. First verify the standard system media surface works: playback notification in the shade, lock screen controls, Android System UI media player, and `MediaSession` title, artist, artwork, duration, position, and active playback state.
2. Check OriginOS/FuntouchOS version, exact device model/region, the app's notification and media-player switches, Origin Island switch, battery/background restrictions, and whether another media app appears on the island on the same device.
3. Compare against a known-good player on that exact firmware. Capture `dumpsys media_session` and notification state while playing, paused, and after a track change. If the media session is missing or stale, fix session lifecycle/metadata first; if Android controls work but the island does not, document it as OEM/firmware eligibility rather than promising a code-only fix.
4. Remove undocumented extras from the success criteria. Keep any vendor-specific experiment isolated behind device/OS detection and a setting, with no effect on the standard media notification.
5. Add a small in-app diagnostics view that reports media-session state, playback notification channel state, app notification permission, and current OEM/OS version, with links to relevant system settings. Do not collect or upload this diagnostic data automatically.

Android 13+ System UI media notifications are populated from the media session; Media3 guidance warns that custom notification-provider changes do not control the System UI media surface on API 33+. This makes correct session metadata and media-button preferences more important than arbitrary notification extras. Android 16 Live Updates are a separate promoted-notification feature with eligibility requirements; the manifest comment claiming the playback notification is an Android 16 Live Update does not by itself implement or promote one. Treat Live Updates as a separate investigation, not as a fix for Vivo Island.

### Why notifications may not work

The code requests `POST_NOTIFICATIONS` immediately in `MainActivity.onCreate` on Android 13+ for phones, while the app also has notification channels for playback, downloads, app updates, and new releases. A denied or system-disabled permission can suppress ordinary alerts. Playback media-session notifications are exempt from the Android 13 permission change, so a missing playback control notification should also prompt checks of the active media session, foreground playback service, channel/user settings, and OEM battery policies.

**Recommended repair path:**

- Separate **playback controls** from **optional alerts** in both diagnostics and user guidance. Check `areNotificationsEnabled()`, `POST_NOTIFICATIONS`, each relevant channel's importance/enabled state, and whether the media session is active.
- Move ordinary-alert permission requests into context (for example, when a listener enables new-release alerts), with a clear explanation and an in-app status/retry route. Android's guidance recommends explaining the value and requesting permission after the user has encountered the feature, rather than interrupting first launch.
- Ensure channel IDs/names remain stable across releases. Do not recreate a channel to override a user's chosen settings; direct the user to that channel's system settings instead.
- Test fresh install, upgrade, allow, deny, later re-enable, channel disabled, app process killed during playback, paused playback, next-track metadata changes, and each supported Android/API/OEM combination.
- On OriginOS/FuntouchOS and other aggressive battery managers, provide optional manufacturer-specific guidance for auto-start/background operation, but do not request notification-listener access unless the app truly needs to read other apps' notifications.

The current source review cannot establish the exact cause on a particular phone. No physical-device reproduction, notification dump, or media-session dump was supplied, so treat these as prioritized diagnostic steps rather than a confirmed root cause.

## Recommended features

### 1. Private library sync across devices — highest priority

**What it would do:** Let a listener carry their OpenBlast-owned library between Android, desktop, web, and iOS: local playlists, likes, followed artists, listening history, and selected preferences. YouTube Music or other account-owned data would continue to follow that service's own account behavior.

**Why it fits:** The web parity notes say browser preferences and source order are browser-specific, and Android's phone and TV keep separate local libraries. The app already has device export/import, account pairing, and playlist sync concepts to build on, but these do not provide general cross-client library continuity.

**Suggested first release:** Start with opt-in sync for OpenBlast playlists, likes, followed artists, and playback position/history. Offer a documented self-hosted endpoint or an explicitly configured sync service, plus exportable backups. Make conflict resolution visible and retain offline operation.

**Key decisions:** End-to-end encryption and recovery, account/device identity, deletion propagation, duplicate matching across catalog IDs, and merge rules for edits made offline. Do not sync login cookies, add-on credentials, or other secrets as ordinary library data.

### 2. One Listen Together room protocol across clients — high priority

**What it would do:** Allow Android, web, and eventually desktop listeners to join the same room, share queue changes, and stay in playback sync, with clear host permissions and reconnect behavior.

**Why it fits:** Android uses Nostr rooms while the browser implementation uses a different protocol and requires a separately configured compatible server. The current docs correctly avoid claiming cross-platform interoperability. A shared protocol would make the existing feature work as one product across clients.

**Suggested first release:** Define a versioned, transport-neutral room message format and implement interoperability for room creation/joining, queue updates, play/pause, and position correction. Keep transport configuration explicit and show room connection/latency state.

**Key decisions:** Room ownership, invite revocation, host handoff, queue conflict rules, clock drift, relay/server discovery, and whether guest devices may resolve tracks from different catalogs. Do not assume identical stream availability across regions or providers.

### 3. Smart playlists and playlist cleanup — high user value

**What it would do:** Let listeners create auto-updating playlists from simple rules such as recently liked, played in the last month, never played, a selected artist/album, or a chosen rating/tag. Add playlist search, sorting, and duplicate review to make larger libraries easier to maintain.

**Why it fits:** The app already records local listening history and supports likes, downloads, and playlists. Those are useful inputs for listener-controlled organization. The existing `docs/spotify-playlists-and-folders.md` blueprint proposes folders, sorting, duplicate handling, custom covers, and playlist recommendations; this suggestion narrows the first step to locally computed rules and cleanup.

**Suggested first release:** Start with local smart playlists based on stable library/history fields, preview matching songs before saving, and provide manual refresh. Add sorting and duplicate review to regular playlists. Keep rule evaluation on-device and do not silently edit a YouTube Music or Spotify playlist.

**Key decisions:** Whether rule results are snapshots or live views, what happens when a song becomes unavailable, how to represent tracks with multiple catalog IDs, and whether generated lists can be exported or downloaded.

### 4. Bring iOS closer to Android — medium-high priority

**What it would do:** Close the most visible capability gaps in the native iOS app, beginning with a parametric equalizer and additional lyric providers, followed by account/library integration and configurable audio sources where platform and service rules allow.

**Why it fits:** The README describes iOS as supporting core browsing, playback, lyrics, downloads, and AirPlay, while lacking Android's equalizer, sign-in, and add-on sources; lyrics currently come from LRCLIB only. A focused parity track gives existing iOS users more of the product without requiring every Android-specific feature to be copied.

**Suggested first release:** Prioritize features that can share platform-neutral models and tests: richer lyric-source selection and a basic EQ. Treat sign-in and third-party audio sources as separate investigations with explicit platform constraints and security review.

**Key decisions:** Which features have enough iOS demand, audio-processing behavior and battery cost, provider terms, and how to label features that remain platform-specific.

### 5. CarPlay listening experience — medium priority

**What it would do:** Provide a driving-focused iOS interface for recent items, liked songs, playlists, search, and playback controls, with safe browsing depth and voice-friendly navigation.

**Why it fits:** Android Auto is already listed as supported, while the iOS feature description calls out background playback and AirPlay but not CarPlay. This would make the iOS client more useful in the same everyday context as the Android app.

**Suggested first release:** Build around approved CarPlay audio-app templates and a small set of stable library destinations. Keep complex settings, lyric editing, and long browsing flows in the phone app while parked.

**Key decisions:** Apple entitlement and review requirements, offline metadata availability, search/voice behavior, and a safe fallback when a selected source cannot play in the car.

### 6. Per-device listening profiles — medium priority

**What it would do:** Let listeners set a playback profile for each output route, such as wired headphones, a named Bluetooth device, the phone speaker, USB DAC, or Cast target. A profile could select EQ, AutoEq, loudness, balance, spatial effects, and a safe volume ceiling.

**Why it fits:** OpenBlast already offers deep sound controls and reports the signal path, but those controls are mostly manual. Remembering a listener's chosen setup for each output would make existing audio features easier to use day to day.

**Suggested first release:** Start with a small set of user-named profiles and an explicit confirmation when a known output connects. Transition DSP settings with a short ramp to avoid clicks; keep automatic volume changes opt-in and provide a visible active-profile control and one-tap bypass.

**Key decisions:** How reliably each platform identifies an output, what to do when device names change, profile precedence, and which processing stages can change without restarting playback. Never infer a safe listening level from device type alone.

### 7. Library listening goals and session tools — medium priority

**What it would do:** Add user-controlled listening sessions such as a focus block, a short break, or an album-length session. A session can start from a playlist or queue, show elapsed/remaining time, and optionally fade out at its chosen end point.

**Why it fits:** The project already has sleep timers, playback history, queues, and playlists. A session view would connect these into a purposeful flow while keeping the existing timer and queue available.

**Suggested first release:** Allow a duration or end-of-album target, optional quiet finish, and a session summary stored locally. Keep prompts minimal and do not turn listening history into a social leaderboard by default.

**Key decisions:** Whether a session pauses, stops, or continues when the queue ends; how downloads and interruptions affect it; and how session data relates to privacy and history controls.

### 8. Smart Offline Prep — medium-high priority

**In v2.0.2.5:** recent listening history can be retained as up to 20 managed offline songs, optionally while charging. Playlist pinning, storage budgets, and readiness reporting remain future work.

**What it would do:** Automatically prepare a listener's pinned songs and playlists for offline playback using clear storage, network, and charging limits.

**Why it fits:** Individual and whole-list downloads already exist, but upcoming-song preloading is only a temporary playback buffer. This fills the gap between manual download actions and a library that is ready before the listener loses connectivity.

**Suggested first release:** Pin playlists for Wi-Fi-only refresh, cap storage, show readiness and failed items, and preserve pinned copies until the user removes them. Keep this distinct from the in-memory queue preload toggle.

### 9. Favorite-song ringtone clip editor — Android-specific

**In v2.0.2.5:** the Android song menu exposes ringtone/sound actions for streamed songs too, offers a download action when a local copy is needed, and provides clip range selection and preview for AAC audio. Broader codec export and OEM ringtone-picker validation remain future work.

**What it would do:** Let a listener select and preview a section of a downloaded or local song, then save that clip as a ringtone, alarm, or notification sound.

**Why it fits:** Setting an entire local/downloaded track already works in the Android code. A clip editor makes the existing feature useful for the common case where the listener wants a chorus or intro rather than a full-length sound.

**Suggested first release:** Add start/end handles, playback preview, a supported-format export path, and clear system-permission guidance. Keep the original audio and default ringtone unchanged until the listener confirms the new clip.

### 10. History explorer — medium priority

**In v2.0.2.5:** history search, Today / 7 days / All time filters, filtered replay, and tap-to-replay are included, with animated row changes. Clear-range, per-listen deletion, export, and restore remain future work.

**What it would do:** Make the existing all-listens history easier to use as a personal music journal with search, date/artist filters, replay-this-day, and safe remove-one or clear-range actions.

**Why it fits:** History already records repeat listens and its rows can be played or added to the queue. These controls improve the existing feature while keeping the local-first behavior and Replay summaries.

**Suggested first release:** Add search and date grouping, a Play this day action, and explicit privacy controls for clearing/exporting history. Keep account sync a separate opt-in.

## Motion, effects, and transitions

Treat these as optional presentation ideas. Keep playback controls immediate, avoid motion that competes with lyrics or artwork, and honor the platform's reduced-motion setting and the app's own animation controls.

**In v2.0.2.5:** history rows animate when filtering changes the visible list, and ringtone clip controls expand/collapse with a short fade and size transition. The broader shared-cover and queue-motion proposals below remain future work.

### A. Continuous cover-to-page transitions

Carry the selected artwork from a song row or album into the mini-player and full player, then into lyrics or queue views, with a shared-element expansion and coordinated background color shift. Returning should reverse the same path so the listener keeps their place. This extends the existing player morph work into browse-to-play transitions instead of adding unrelated animations to every screen.

### B. Queue changes with clear spatial feedback

Animate a song sliding into its new queue position after Play next, Add to queue, or reorder. Use a brief highlighted destination and a soft settle, with undo available for accidental removal. On TV, preserve focus on the moved row; on web, support reduced-motion and keyboard users without relying on animation to communicate the change.

### C. A spectrum visualizer mode

Offer a compact spectrum or spectrogram presentation alongside the existing waveform, using decoded audio data already available in the playback path rather than microphone access. Let listeners choose a low-distraction bar, line, or waterfall style, cap refresh work on low-power devices, and avoid claiming studio-grade analysis. This gives users a distinct visualizer choice without changing the audio signal.

### D. Subtle artwork depth for static covers

For listeners who want motion, add a restrained depth treatment to static artwork: gentle parallax, a slow light sweep, or a soft edge glow derived from the cover palette. Keep movement slow, freeze it when paused or when the player is not visible, and never alter the cover image itself. Animated Apple Music or Spotify artwork should take precedence when available.

### E. Transition intensity and sound feedback controls

Provide a few coherent motion levels such as Minimal, Balanced, and Expressive, mapping existing cover motion, player morphs, button feedback, and background animation to one preference. Keep haptics and UI sounds separately switchable, since sound feedback can be disruptive in quiet environments. Include a preview in settings and make the reduced-motion system setting authoritative.

**Suggested motion order:** first unify and tune existing transitions (A and E), then add queue feedback (B), then consider new visualizer/artwork modes (C and D). This improves consistency before expanding the number of effects.

## Existing proposal to revisit

`docs/spotify-playlists-and-folders.md` already lays out playlist folders, custom covers, sorting, duplicate detection, recommendation cards, and collaborative playlists. Before adopting it as a roadmap, check which items have since shipped and revise the broad scope. In particular, folders and playlist cleanup can be evaluated alongside smart playlists above; collaborative queue or playlist behavior should align with the existing Listen Together design.

## Suggested order

1. **Smart playlists and cleanup:** useful without a new service and can build on local history and playlist support.
2. **Cross-client room interoperability:** extends a distinctive feature and addresses a documented protocol split.
3. **Private library sync:** high long-term value, with the largest backend, security, and conflict-resolution cost.
4. **iOS parity:** deliver as small, independently reviewable increments.
5. **CarPlay:** pursue after confirming entitlement, review, and user-demand constraints.
6. **Per-device profiles:** build on current DSP controls after confirming route detection on each supported platform.
7. **Listening sessions:** reuse the timer, queue, and history systems with privacy-conscious defaults.
8. **Motion refinements:** unify current transitions before adding optional visualizer and artwork effects.
9. **Smart Offline Prep:** extend existing download controls with pinned lists, quotas, and readiness status.
10. **Ringtone clip editor:** implement after validating format support and ringtone behavior on target Android versions.
11. **History explorer:** improve search and replay affordances on top of the current local history.

This ordering balances user impact with dependency and service cost. It is a discussion proposal, not a committed release plan.

## Review questions

- Which user group should the next release optimize for: existing power users, people moving between devices, or iOS listeners?
- Should sync be self-hosted, use a project-operated service, or remain out of scope for now?
- Is Android/web Listen Together interoperability more valuable than playlist organization in the next milestone?
- Which items from the existing playlist blueprint are still wanted?
- Should per-device audio profiles or listening sessions be the next practical quality-of-life feature?
- Which motion level should be the default, and should new effects be limited to Android initially?
- Should offline preparation automatically refresh pinned playlists, or stay manual with a single queue of downloads?
- Should ringtone clip editing be included in the next Android release, given format and OEM-picker testing needs?
- Which Vivo/OriginOS and other OEM devices and OS versions can be used for a repeatable notification and island test matrix?

## v2.0.2.5 release planning gate

The checkout declares v2.0.2.5 / build 59, but the matching store changelog was absent during this review and the version bump is uncommitted. Before making a release plan, confirm the intended scope and actual device status. Treat the work below as a release checklist proposal, not evidence that these issues are fixed.

1. **Stabilize the build:** confirm final version metadata and changelog; review all current working-tree edits together; run the project-prescribed build and checks after implementation work is approved.
2. **Verify core playback:** streaming and downloads, offline playback in airplane mode, queue preloading versus persistent downloads, history recording/replay, and ringtone/alarm setting from downloaded and local files.
3. **Verify notifications separately:** media session controls, lock screen, ordinary new-release/update alerts, permission allow/deny/re-enable, and app/channel settings.
4. **Run OEM checks:** on physical Vivo/FuntouchOS devices, validate standard media session behavior first, then Origin Island appearance/control; repeat on at least one non-Vivo Android device and record model, region, OS build, and settings.
5. **Set release claims from evidence:** list supported behavior and known OEM limits in the changelog. Do not claim universal Dynamic Island/Origin Island support or reliable notifications based only on a successful compile.

No code change, release, or publish action is included in this review-document update.

## References checked

- [Android notification runtime permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission): permission behavior, media-session exemption, checking notification settings, and contextual request guidance.
- [Media3 background playback and notifications](https://developer.android.com/media/media3/session/background-playback): media-session notification metadata, lifecycle, and API 33+ System UI guidance.
- [Vivo user manual: Origin island and app notification controls](https://asia-exstatic-vivofs.vivo.com/PSee2l50xoirPK7y/1785307864115/8d576394902ae52d05c9dd06148bc502.pdf): user-facing settings; it does not document third-party notification-extra keys.
- [OriginOS toolkit community notes](https://github.com/cameleonnbss/originos-toolkit/blob/main/docs/ORIGINISLAND.md): useful reverse-engineering context, not an official Vivo API contract.
- Project files reviewed include `PlaybackService.kt`, `MediaItems.kt`, `Ringtones.kt`, `RingtoneDialog.kt`, `History.kt`, `ListeningHistoryScreen.kt`, `LibraryHome.kt`, `SettingsScreen.kt`, `MainActivity.kt`, and `AndroidManifest.xml`.
