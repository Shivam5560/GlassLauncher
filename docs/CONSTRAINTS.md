# Glass Launcher — Platform Constraints & Fallbacks

Target: Redmi Turbo 5, HyperOS (Android 15/16). minSdk 31. Every feature must follow this file: if the ideal path is blocked, ship the listed fallback and tell the user in-app, never fail silently.

Status legend: ✅ works as designed · ⚠️ works with a caveat · ❌ not possible, fallback used

## Cross-cutting

| Topic | Status | Rule |
|---|---|---|
| Sideloaded app permissions | ⚠️ | Accessibility and notification access need **Settings → Apps → Glass Launcher → ⋮ → Allow restricted settings** first. Onboarding must explain this before linking. |
| HyperOS background killing | ⚠️ | Overlays and listeners die unless **Autostart = on** and **Battery = No restrictions**. Onboarding deep-links both; a health check in Settings shows a red row if either is off. |
| "Clear all" in Recents | ⚠️ | HyperOS ends every app, the Home app included ("SwipeUpClean"), unless it is locked in Security → Boost speed → Lock apps. Glass restarts by itself; finished icons and app names are kept on disk, and Home fades in once it is complete (at most 1.5 s) instead of assembling itself on screen. Android then marks the gesture service as crashed and leaves it off. Glass takes it off the accessibility list and, half a second later, puts it back, because without that pause Android sees no change; it repeats this until the service is bound (needs `WRITE_SECURE_SETTINGS`). Test with `am stop-app`, not `am crash`: a crash also makes Android forget the default home app. The notification listener has the same trouble: Android tries once, 10 s later, and with Autostart off HyperOS refuses if Glass isn't running yet (`AutStart Unable to bind` in the log). Access still counts as on, so Glass lets the listener go and asks for it again when it starts, on unlock and when Notification Centre opens. |
| Every permission | ✅ | Ask lazily, at first use, with a one-line reason. Feature degrades gracefully if denied. |
| Analytics, ads, billing | — | None. No network except weather and Google search intents. |
| Fonts and memory | ⚠️ | `.ttf` files stay uncompressed in the APK (`noCompress`) and every loaded cut is shared by all windows. Android unpacks a compressed font into the Java heap once per typeface and its text renderer never lets go: Inter alone reached 220 MB, garbage collection stalled frames, and Android destroyed Home ("low-mem"). |

## Phase 1 — Launcher core

| Feature | Status | Ifs and buts → fallback |
|---|---|---|
| Liquid Glass refraction | ⚠️ | Needs the wallpaper as a bitmap. Android 14+ blocks apps from reading it. **Path A:** wallpaper set via our picker → we keep the bitmap (default). **Path B:** user grants "All files access" → read via `WallpaperManager` (verify on HyperOS). **Path C:** live wallpaper or no access → blur + tint + rim only, no refraction. **Never** use screen capture / MediaProjection. |
| Background blur | ⚠️ | `blurBehindRadius` needs `WindowManager.isCrossWindowBlurEnabled()`. It turns false in battery saver and on some HyperOS builds. Fallback: pre-blurred wallpaper bitmap (Path A/B), else a solid tinted glass. Listen for the change at runtime. |
| AGSL shaders | ⚠️ | API 33+. If compiling the shader fails → frosted-only. |
| Adaptive tint | ✅ | `WallpaperColors`, no permission needed. |
| Gesture navigation | ⚠️ | AccessibilityService + `performGlobalAction`. No native "app shrinks into icon" animation. Recents opens the HyperOS recents screen. Edge zones can clash with in-app back swipes, keyboards and games → per-app exclusion list + an auto-pause when the keyboard is up. |
| Double-tap to lock | ⚠️ | Needs the accessibility service on; otherwise the gesture is hidden in settings. |
| Contacts in Spotlight | ✅ | READ_CONTACTS, asked at first search. WhatsApp button only if WhatsApp is installed. |
| App shortcuts | ⚠️ | `LauncherApps.getShortcuts` works only while we are the default home app. |
| Badges | ⚠️ | Needs notification access. Counts are per notification, not each app's own unread number. |
| Locked apps | ⚠️ | Lock prompt only when opened **from our launcher**. Opening from notifications or recents bypasses it. State this in the UI. |
| Hidden apps | ⚠️ | Hidden from our grid, library and search only. Still visible in system settings. |
| Icon packs | ✅ | ADW/Nova `appfilter.xml`. Unmapped icons → squircle mask. `<calendar component prefix>` gives a Calendar icon with today's date: `<prefix>tue_22` if the pack has it, else `<prefix>22`. |

## Phase 2 — Widgets & Today view

| Feature | Status | Ifs and buts → fallback |
|---|---|---|
| Music widget | ⚠️ | `MediaSessionManager.getActiveSessions` needs notification access (the existing listener's ComponentName is the token). Album art and seek only if the player app exposes them (`ACTION_SEEK_TO`); otherwise a plain progress line. **Fallback:** without access the widget shows a glass prompt that deep-links to notification access. |
| Weather | ✅ | Open-Meteo, no key. Needs location (coarse is enough); fallback = manually picked city (Open-Meteo geocoding search). The only network use besides search intents. Cached in `files/weather.json`; refreshed when older than 30 min on screen, every 45 min by WorkManager (network required), or on tap. Offline → last forecast plus an "Offline" note. |
| Calendar | ✅ | READ_CALENDAR, asked when the user taps the widget's prompt. Denied → the prompt stays and offers App info after a permanent denial. |
| Battery (earbuds) | ⚠️ | Phone battery always (time-left estimate from the observed drain; charge time from `BatteryManager`). Bluetooth earbud battery only via `BluetoothDevice` battery level (Android 13+ BLUETOOTH_CONNECT), and many earbuds don't report it → hide that row. Without the permission: phone only, with a button to allow it. |
| Photos widget | ✅ | Use the Photo Picker (no storage permission). The user picks photos; Glass keeps downscaled copies so no long-lived URI grant is needed. Photos stay still between changes; the short crossfade is disabled when system animations are off. |
| Clock / world clock, Notes, Search bar | ✅ | No permissions. World clock uses the system time-zone database. |
| Smart Stack | ⚠️ | Rotation is by time of day only (calendar mornings, weather daytime, music evenings, batteries at night); there is no on-device usage learning. A manual swipe stays until the next part of the day. |
| Third-party widgets | ⚠️ | `AppWidgetHost` works; some widgets demand a bind permission dialog the first time (shown through an invisible trampoline activity), and some open a configure activity first; cancelling either frees the id. Resizing follows the provider's resize mode and minimum size. A widget whose provider was uninstalled shows a "no longer available" glass card. |
| Fluid / free placement grid | ✅ | Pure layout work. Widgets own cells and never overlap; icons reflow around them (overflowing onto the next page). Widgets drag within their page in edit mode; moving one to another page means removing it and adding it there. |
| Today view, page manager | ✅ | Pure layout work. Removing a page keeps its apps in the App Library and removes its widgets (confirmed first). |

## Phase 3 — Dynamic Island, Control Center, Notification Center

| Feature | Status | Ifs and buts → fallback |
|---|---|---|
| Island overlay | ⚠️ | Accessibility overlay (preferred, no extra permission) or SYSTEM_ALERT_WINDOW. Cutout position from `DisplayCutout`; manual offset slider for calibration. Stays on the lock screen as on iOS (message previews hide there); hidden in fullscreen video and games. |
| Island content (music, calls, timer, navigation, downloads) | ⚠️ | All come from notifications or media sessions. If an app doesn't post a progress or ongoing notification, nothing shows for it. |
| Charging animation | ✅ | Broadcast `ACTION_POWER_CONNECTED` + BatteryManager. Charging watts are estimated (current × voltage); some devices report 0. |
| Camera / mic privacy dots | ⚠️ | `CameraManager.AvailabilityCallback` works; mic in-use detection is limited, so best-effort only. HyperOS shows its own dots too. |
| Control Center: Wi-Fi, Bluetooth, mobile data, airplane mode | ❌ | Third-party apps can't toggle these since Android 10 → open `Settings.Panel` pop-ups. |
| Control Center: flashlight, brightness, volume, DND, rotation | ✅ | Torch API; WRITE_SETTINGS (user grants once); AudioManager; DND access permission. |
| Control Center: full system quick settings | ✅ | Long-press → `GLOBAL_ACTION_QUICK_SETTINGS`. |
| Notification Center | ⚠️ | Notification access: read, group, dismiss, run actions, inline reply via RemoteInput. HyperOS heads-up banners can't be suppressed. Laid out like iOS 27: sender photo, chat name and picture come from the notification itself; each chat is its own card; what arrived since the last visit sits above the heading. The text is always the app's own: LinkedIn's "Missed Notifications" is a digest LinkedIn posts, not a hidden original. |
| Opening our panels from the top edge | ⚠️ | Corner swipe zones through the accessibility overlay. A pull from the status-bar centre may still open the HyperOS shade, and we can't block it. |
| Replacing the lock screen | ❌ | Not possible without root. Out of scope. |

## Phase 4 — Icons, wallpapers, polish

| Feature | Status | Ifs and buts → fallback |
|---|---|---|
| Icon packs | ✅ | Use installed ADW/Nova packs or the app's original icon. The standalone Glass Icons module and generator are retired. Never redraw brand logos; use existing pack artwork or a user-selected photo for per-app overrides. |
| Icon variants (light / dark / tinted) | ⚠️ | Our convention: `<name>_dark` and `<name>_tinted` next to `<name>`. Only packs that ship them change with the style; other packs fall back to their normal drawable. Tinted glyphs are drawn by Glass on its own dark tile in the accent (or chosen) colour. |
| Per-app icon picker | ✅ | Long-press → Edit Icon → any installed pack's drawable, a photo (Photo Picker, no storage permission) or Default. Stored in `files/icon_overrides.json` + `files/custom_icons/`. |
| Pinned shortcuts | ⚠️ | `ACTION_CONFIRM_PIN_SHORTCUT` only reaches the default Home app, and `LauncherApps.startShortcut` / `pinShortcuts` only work while Glass is default. Accepted shortcuts are listed (open / remove) in Settings → Customise → Pinned shortcuts and exposed as `PinnedShortcutStore.shortcuts` for the home grid (Phase 2 owns grid placement). System check shows a row. |
| Wallpapers | ✅ | 20 original designs × light/dark, rendered at 1440×3200 (`tools/wallpapers/generate_wallpapers.py`, WebP). Setting one through the picker keeps a copy → Path A refraction. |
| Auto light/dark wallpaper | ⚠️ | Glass swaps the light/dark version when the system theme changes, while the process is alive (HyperOS may kill it: Autostart + battery rows apply). Stops by itself if the user sets a different wallpaper outside Glass (wallpaper id check). |
| Wallpaper that follows the day | ⚠️ | Dawn, day, sunset and night are the same picture recoloured (`polish/DayPart.kt`); a dark version of its own is used for the night. Sunrise and sunset are worked out from the weather's place, else 6:30 and 18:30. One inexact alarm per part, nothing runs in between. A new wallpaper makes HyperOS recolour itself and can rebuild open apps, so with the screen on the change waits until it is off. |
| Font picker | ⚠️ | Downloadable Google Fonts need Google Play services (font provider `com.google.android.gms.fonts`). Fallback: bundled OFL fonts (Inter, Manrope, Nunito, Space Grotesk, Lora); a downloadable family renders in Inter while loading or if the download fails. The picker and System check say when Play services is missing. One font for text and one for numbers (clock, weather, battery), each −300 to +300 in weight: free for variable fonts, in the four downloaded weights for Google Fonts, not at all for a file without a weight axis. Own `.ttf`/`.otf` files are copied into the app and travel in backups and looks. |
| Backup / restore | ✅ | Storage Access Framework, one JSON file: home layout and other `files/*.json` state, every setting in the `settings` and `polish` DataStores (hidden and locked lists included), per-app icons (base64 PNG), pinned shortcuts. Restore shows a preview first. Not encrypted (stated in the UI). Wallpaper bitmaps are not included. Other phases' DataStores are not included unless added to `BackupManager.stores`. |
| Theme from wallpaper | ⚠️ | Palette from the wallpaper bitmap when readable (Path A/B), else from `WallpaperColors` (Path C). Applies the accent everywhere and writes the glass tint. Manual theme editor (accent + tint) as the alternative. |

## Phase 5 — Smart Launcher parity (own code and design)

Behaviour observed from using Smart Launcher 6 on the device, reimplemented from scratch: no decompiled code, resources or artwork. The RSS/news feed page is out of scope.

| Feature | Status | Ifs and buts → fallback |
|---|---|---|
| UI contrast | ✅ | Glass is dark-tinted by default and every surface picks white or near-black text from the measured backdrop luminance mixed with its tint (WCAG AA, never white on light). Settings and the drawer get a Background-role dim so titles drawn on the wallpaper stay legible. When the wallpaper can't be read (Path C) the estimate uses `WallpaperColors`, so contrast is approximate there. |
| Toned-down lens | ✅ | Defaults refraction 0.3, chroma 0.15, specular 0.45; thin surfaces get a proportionally smaller lens so flat rows never streak. Users still on the old defaults are migrated once (`glass_style_version`). |
| Grouped settings | ✅ | One glass card per section, plain rows with hairline dividers. |
| Auto-categorised drawer | ✅ | Category from `ApplicationInfo.category`, then `FLAG_IS_GAME`, then a built-in package/keyword map, then Other. Apps that declare no category and match no keyword land in Other; users move them with long-press → Move to category. Categories, moves, folders, shortcuts and sorting live in `layout.json` (backed up). |
| Drawer shortcuts | ⚠️ | Deep shortcuts can be listed and started only while Glass is the default Home app (`LauncherApps`). Otherwise the Add shortcut sheet explains it, and tapping an existing one shows a glass toast. System check row. |
| Drawer "most used" sorting | ⚠️ | Learns only from launches made through Glass (no usage-stats permission). |
| Widgets: Note, Smart search, Icon group | ✅ | No permissions. Icon group launches through the launcher, so locked apps still ask first. |
| Widget: At a glance header | ⚠️ | Weather and next event reuse the weather (location/city) and calendar (READ_CALENDAR) rows above; without them the header shows the clock and date only. |
| Widget: Compass | ⚠️ | Needs a rotation-vector sensor (no permission). Without one the widget is not offered in the picker, an existing one shows a note, and System check says so. |
| Ultra-immersive mode | ⚠️ | `WindowInsetsControllerCompat` hides the status bar on Home and in the drawer with transient swipe-to-reveal. The navigation bar is hidden only while Glass Gestures is on: HyperOS forces 3-button navigation for every third-party default launcher, so without our gesture service the buttons are the only navigation. |
| Global appearance | ✅ | Presets Solid / Frosted / Liquid Glass and per-role overrides (Background, Cards & buttons, Widget, Panel: colour, opacity, text colour, blur, stroke, accent) flow through `GlassStyle`/`LocalGlassStyle`; icon shape, size, labels, folders and home animation through `Appearance`. Icon shape only applies to icons Glass masks itself; icon-pack artwork keeps its own shape. |
| Kustom (KWGT / KLWP) | ⚠️ | KWGT widgets are ordinary app widgets hosted by our `AppWidgetHost` (bind dialog and configure activity included). KLWP is a live wallpaper: Glass sends wallpaper offsets as pages scroll when a live wallpaper is set, but refraction falls back to Path C (no readable bitmap). Kustom's launcher integration beyond that is not publicly documented, so it is not implemented. |
| Share your home screen | ✅ | Renders Glass's own recorded home layer (pages, widgets, icons, dock) over Glass's wallpaper copy into a PNG in `cache/share/`, shared through a FileProvider with `ACTION_SEND`. No screen capture. Without a readable wallpaper (Path C, live wallpapers) a neutral gradient replaces it. |
| HyperOS navigation | ⚠️ | HyperOS forces 3-button navigation for ANY third-party default launcher (Smart Launcher too). Onboarding says so plainly; Glass Gestures is the fix (System check row). |

## Widget and overlay refinement — device checks and limits

See [verification record](WIDGET_NOTIFICATION_VERIFICATION.md) for tested paths and remaining limits.

| Feature | Status | Implementation and fallback |
|---|---|---|
| Native island coexistence | ⚠️ | Automatic mode reads the observed HyperOS `support_dynamic_island` capability flag and yields to the native island. System mode always hides Glass; Glass mode is an explicit override. No OEM flags are written. Other OEM islands may require System mode manually. Settings load before overlays become active, and calibration cannot bypass Off or lock-screen hiding. Off persisted across app force-stop/relaunch on the target; full phone reboot behavior still needs verification. |
| Island notification text | ✅ | Physical camera bounds reserve a text-free lane. Expanded peeks scale their height with system font size and show app, title and message on separate rows. Reading time is adjustable from 4–15 seconds with a sample preview. Normal and 150% font-size layouts inspected on the target; physical camera lane and expanded sample checked. |
| System banners | ⚠️ | Glass no longer writes system banner or lock-notification settings during attach, hide, or detach. An explicit Restore system banners action can repair older builds' setting when secure-settings access exists; otherwise it opens system settings with an explanation. |
| Payment-app pause | ⚠️ | While a payment app is open the accessibility service is off, and Back and Home come from HyperOS's floating ball (`com.miui.touchassistant`, `SHOW_FLOATING_WINDOW`). `force_fsg_nav_bar` is not touched: every change of it switches the `gesture.line.overlay` theme, and HyperOS then rebuilds every open activity, which made the shop waiting for the payment lose its page. A phone without the ball gets the button bar as before, with that side effect. |
| Lock screen cards | ⚠️ | Off by default, and only while Android's own lock-screen list is off. The same cards, piles, heading and player as Notification Centre, under the same stretching clock. HyperOS's own clock can't be moved, resized or removed without root, so Glass draws the wallpaper and its clock over it; that needs one static wallpaper for home and lock screen, otherwise the cards go below HyperOS's clock. Clock and cards step aside for the PIN pad and the control centre. What can be read follows Android: secret notifications are dropped, private ones and the player need "sensitive content" allowed, apps locked in Glass stay hidden. Opening waits for the unlock; replies and buttons aren't shown. The system keyguard remains responsible for authentication. Locked panel requests open the system shade. As on iOS 27, only what arrived since the last unlock (and trips and music) is in sight on waking; older cards wait below the edge until a swipe up, and pulling down puts them away again. That swipe starts in the area of the clock and cards; HyperOS's own swipe to unlock keeps the part below it. The area also covers HyperOS's double tap to switch the screen off, so Glass does that itself. While the screen is off the clock window stays as plain black, unless the always-on display is on, so HyperOS's clock doesn't show for a moment on waking. |
| Checklist | ✅ | Up to 20 local tasks per widget, saved in widgets.json and covered by existing widget backup. Medium and Large layouts scroll; no permissions or background work. |
| Focus launchpad | ⚠️ | Opens 25/50/5-minute timer requests in the installed Clock app with the normal SET_ALARM permission. Clock owns timing and alerts; no launcher countdown or background service. Missing handlers show a glass message. |
| Quick actions | ⚠️ | Internet and volume open Android panels; Bluetooth opens its settings; Alarms opens Clock. No direct radio toggles. Missing handlers show a glass message. |
| Quotes | ✅ | Editable Hindi default, optional attribution, Medium/Large glass layouts and local persistence. Long text scrolls. Preview, add, edit/save and process-restart persistence checked on the device. |
| Provider Glass blend | ⚠️ | Per-widget opt-in. Full-size provider cards and scrims fade to the chosen opacity; a full-size photo behind text (LinkedIn) stays at full strength and dissolves into the glass above its caption; text that would clash with the glass is recoloured below 50%. Checked on the device with LinkedIn in light and dark mode. Widgets drawn as one picture stay provider-owned. No capture or pixel rewriting. |
| Spotlight | ⚠️ | iOS layout: suggestions and results from the top, one floating field above the keyboard that finishes the top app's name ("— Open"). Back, Home or a tap beside the results closes it. "Ask Siri" has no Android equivalent, so the row hands the question to the first installed of Claude, Gemini or ChatGPT through the normal share intent; hidden when none is installed, and nothing is sent until it is tapped. |
| Typed commands | ✅ | "timer 10 min", "alarm 6:30", "call …", "torch on" are recognised on the phone, without a service. Timer and alarm go to the Clock app through `AlarmClock` intents; a call needs Return or Go like any other row, and the phone app asks as usual. |
| Looks | ⚠️ | Icons, glass, clock, fonts, colours and wallpaper saved together in `files/looks/`, in the backup's format under another name so that neither can pass for the other. Only an allow-list of settings is ever written, also from someone else's file. A wallpaper set outside Glass is first added to My Wallpapers (needs all files access); without that the look has no wallpaper and says so. An icon pack isn't inside: if it is missing, the icons stay as they are. Not part of a backup. |
| Ticks | ✅ | `performHapticFeedback` when a page lands, a card leaves or joins the pile, and the clock is at its tallest; follows the phone's own touch feedback setting. |
| Live ride and food cards | ⚠️ | Read from what the app already posts: an ongoing notification (or one under 45 minutes old from a known ride or food app) that names a stage or the minutes left. Offers are filtered out. An app that sends only a picture or no text can't be read, and nothing is guessed. Settings → Notification Center has a preview. |
| Lock screen widgets | ✅ | A soft shade behind the row is as dark as the brightest part of the wallpaper there needs for AA, and absent on dark ones. Battery, weather (from the weather widget) and the next event within 12 hours (READ_CALENDAR), drawn in the clock's untouchable window so the fingerprint sensor stays free: they can't be tapped. An event's name is hidden when sensitive content is. |
| Icons that fly in after an unlock | ✅ | Home starts about 30 ms after the keyguard begins to leave; everything on it then glides in within 0.48 s, moved while drawing only. Not when the phone was unlocked into another app, nor with animations switched off. |
| Page turns in a loop | ✅ | Each turn brings in a new neighbour page. It is built a piece per frame once the pages rest (`rememberPagePieces`). The pager also prefetches one page further but lays it out only in the first frame of the next swipe, so that page stays empty until then: filled, it cost a 45–100 ms frame. |
| Memory behind another app | ✅ | Android frees the graphics memory of a stopped screen only when a window of the app goes away, and then only what has been unused for 30 s. The gesture windows never go, so 32 s after Home stops an empty one comes and goes (`freeGraphics`). About 400 → 180–230 MB on a Redmi Turbo 5; coming home is not slower. |
| Notification pull vs. HyperOS's shade | ✅ | Once the panel is up, Android may still read the pull as a swipe for the hidden status bar and hand the finger to it, which opened HyperOS's shade over ours. The panel therefore shows bars transiently by swipe, like Home. |
| Clock styles | ✅ | Four shapes, thickness 6–30 and four colours for Glass's lock screen, Notification Center, StandBy and the clock widgets, which can also have a style of their own. |
| StandBy | ⚠️ | HyperOS has Android's screen savers switched off in the system (`mDreamsSupportedConfig=false` in `dumpsys power`), although it still has a settings page for them. So Glass shows StandBy itself, in an accessibility overlay over a locked phone that is plugged in and lies on its side, and turns the picture, because the lock screen stays upright. It needs the screen on to begin; HyperOS's fingerprint ring stays visible. Photos come from a Photos widget. |
| Live Clock icon | ✅ | Drawn by Glass for known clock apps, one frame a second while on screen. Picking another icon for the app, or a tinted, clear or greyscale style, brings the still picture back. |
| Smart Stack | ✅ | Turns for an event within 30 minutes, a battery below 20%, music or newly connected headphones, then by time of day. It only turns when that reason changes, so a swipe stays. |
| Liquid Glass "Default" | ✅ | The Liquid preset is iOS 27's Default, measured from an iPhone recording: 14% white lift, light blur, a hairline of light on the top and bottom edges. A legibility scrim (AA) still darkens it over very bright wallpaper, a little more than iOS does. The dock is nearly clear and menus use dark glass in dark mode, as on iOS. |
| iOS type | ✅ | Default font is Inter (variable, with its text and title cuts), the closest open match to San Francisco: Apple licenses SF for its own platforms only, so it is not shipped. Sizes and letter spacing are measured from an iPhone recording; menus, dialogs and Settings scale iPhone points to the screen width (`IphoneTextScale`) on top of the phone's text size. |
| Notification material and lists | ✅ | Shared Panel GlassSurface, softened wallpaper backdrop, readable message hierarchy and a separate bottom toolbar. All / Alerting / Quiet filters use Android channel importance. Both lists are lazy. Clear actions preserve ongoing activities. Panel, Quiet filter, stack expansion, sample dismissal and 150% text inspected on the device; lock-card rendering remains compiled only. |
| Light under the finger | ✅ | A press on glass lights it from the fingertip, in the lens shader, together with the glass around it in the same window; only panels within reach are drawn again. Overlay windows and Home don't light each other. |
| Icons that make way | ✅ | The preview asks the same function that applies the drop (`LayoutOps.makeWay`), so letting go never brings a surprise. The gap opens after the finger rests for 0.17 s; going straight to the middle of an icon still makes a folder. On a page without a gap further on, icons move into the one the item left instead of pushing the last icon to the next page. |
| Pages on a string | ✅ | Fifth Home animation. Columns are moved while drawing only and are held back by at most 20 dp each; the pager itself is unchanged, so a page lands as fast as in the other styles. |
| Island drops | ✅ | The second activity leaves and rejoins the pill as a drop with a bridge that tears. The island's window already has room for it. |
| Icons with depth | ⚠️ | Only an app's own adaptive icon has layers that can move apart; icon packs, picked icons and old icons are flat pictures and get the light alone. The sensor runs only while Home is in front, and nothing is drawn while the phone is held still. |
| Weather with a real sky | ✅ | Off by default, per widget. The colours follow the sun at the widget's place (`DayPart.sun`), dark enough for white text at every hour; it moves for 7.5 s when it comes into view. |
| Music on the glass | ✅ | A breath of the cover's two main colours over the dock and the music widget while a session plays. Needs notification access and a player that exposes its cover. The glass material itself doesn't change. |
| Compact clock | ⚠️ | Off by default, and only with Glass's own lock screen clock. Without cards Glass takes no touches on the lock screen, so the small clock gets a window of its own to be tapped; a swipe up that begins on it unlocks. |
| Charging wave | ⚠️ | Only while Home is in front. On the lock screen HyperOS plays a full-screen charging animation of its own that has no setting and can't be switched off by an app (read in OS3.0's `MiuiChargeController`, not yet seen on the device); unlocked it only shows its pill, which the island covers (checked with a real charger). |
| Clock numerals that turn over | ✅ | Lock screen, Notification Center, StandBy and the clock widget: one 0.9 s movement at the full minute, only when the clock is on screen at that moment. |

## Definition of done for every phase
1. CI green, APK artifact uploaded.
2. Each feature row in this file marked as verified on a real device, or as compiled only.
3. Each ⚠️/❌ fallback actually implemented and reachable, not just documented.
4. The in-app Settings → "System check" screen lists every permission or HyperOS setting the phase needs, with its status and a fix button.
