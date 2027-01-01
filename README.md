# Noval OS Launcher - Noval OS Launcher 1.0.3 - Ambade Cosmic

An iOS-inspired Android home screen with Material design - Material 3 Expressive design language yet keeping features and infusing transperaent glass / Aero components in Kotlin and Jetpack Compose. No ads, analytics or trackers, and no internet permission.

Requires Android 12 (API 31) or later.

## Build

    ./gradlew :app:assembleRelease        # optimised, debug-signed for sideloading
    ./gradlew :app:testDebugUnitTest

Judge smoothness on the release build; debug Compose builds are much slower.

## Code map

| Package | Role |
|---|---|
| `model` | Layout data and `LayoutEngine`: pure functions for every rearrangement |
| `data` | Installed apps, masked icon cache, persistence |
| `widget` | `AppWidgetHost`: picking, previews, binding, configuring, sizing |
| `search` | On-device matching across apps, shortcuts, settings and contacts |
| `system` | Lock screen state (`ACTION_USER_PRESENT`) and blur availability |
| `ui/home` | Grid, dock, drag and drop, edit mode, widget picker |
| `ui/{folder,applist,search,settings}` | The other surfaces |
| `ui/common` | Springs, glass, squircle, icons |

## Design language

Icons, widgets, folders, the dock and every panel share three things, all defined in `ui/common`:

- **One corner curve** (`Squircle.kt`). Every corner is a quarter of the icon superellipse; sizes are listed in `Corners`.
- **One lit edge** (`Rim` in `Glass.kt`), baked into icon bitmaps and drawn over everything else.
- **One grid and label style.** A widget card runs from its first icon's edge to its last icon's edge, name below.

`WidgetCardView` makes other apps' widgets fit: it squares off their full-size backgrounds so only the launcher's
curve shows, and reports widgets with no background so they get a glass card. Rounding that is part of a picture,
or a card an app draws smaller than its widget, is left alone.

## Platform limits

- **App open animation.** Animating another app's window with a custom spring needs a system-only permission.
  Noval OS Launcher gives the system the icon's rectangle to open from and springs its own content around it.
- **Glass.** Apps can only blur the wallpaper behind the whole window, not behind one shape. The full blur appears
  behind folders, search, the App List and the widget picker; the dock and pills use a translucent glass fill.
