# Reference launcher analysis

`TouchWizHome_2017.apk` · sha256 `5bfbe08b…19c2` · package `com.sec.android.app.launcher`

**The filename is misleading.** The APK identifies itself as version 18.0.07.59, min SDK 35, target SDK 37.
It is a current Samsung One UI Home built on Samsung's "honeyspace" architecture, not TouchWiz from 2017.
It was read with jadx and androguard for structure and tuning values only. No Samsung code or assets are in Noval OS Launcher.

## Architecture

| Reference | Observation | Noval OS Launcher |
|---|---|---|
| `HomeScreen.*`, `AppScreen.*` (`com.honeyspace.sdk`) | The UI is a state machine: Normal, Edit, Select, Drag, Grid, OpenFolder, WidgetList, ApplicationLaunch… Each state supplies its own blur, dim and scale. | Same idea, far fewer states, each expressed as a continuous 0..1 progress so transitions can be interrupted. |
| `honeypots/{workspace,hotseat,folder,applist,widgetlist}` | Each surface is its own module with a view model | One package per surface, one shared `HomeController` |
| View + data binding, Hilt, many process-wide receivers and providers | 50 activities, 15 services, 33 receivers, 22 providers, 5 dex files | 2 activities, a hand-wired container, no services or manifest receivers of its own |
| `LauncherApps`, `AppWidgetHost` | Standard platform entry points | Same |
| `WorkspacePot.initUserUnlockedEvent` | Listens for `USER_PRESENT` | `UnlockMonitor`, which gates the search pill |

Much of the reference depends on signature-level permissions (`CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS`,
`INTERNAL_SYSTEM_WINDOW`, `INJECT_EVENTS`…) that a sideloaded app cannot hold.

## Layout

- Phone grid default: **4 × 6** (`PhoneCellLayoutInfo.DEFAULT_X/Y`). Adopted.
- Icon size: 58, 63 or 68 dp depending on device class. Noval OS Launcher uses 60 dp, shrinking on small screens.
- Page edit scale 0.75; select mode scale 0.93. Noval OS Launcher edits in place, as iOS does.
- Multi-select enables "create folder" only for two or more items, none of them a folder. Same rule in Noval OS Launcher.

## Motion

| Interaction | Reference | Noval OS Launcher (`Motion.kt`, damping / stiffness) |
|---|---|---|
| App window scale | spring 0.96 / 260 | launch recede: 0.96 / 260 |
| App window centre X/Y | spring 0.82 / 140 | home return: 0.78 / 220 |
| Home content while an app opens | scale to 0.85 over 800 ms | scale to 0.85, spring-driven |
| Workspace item springs | 0.67 / 225 and 0.99 / 360 | icon reflow: 0.78 / 360 |
| Page reorder | 0.5 / 200 growing, 0.75 / 200 shrinking | – |
| Widget resize | 1.0 / 250, 0.7 / 200 on reset | outline follows the finger, neighbours use reflow |
| Folder open | fixed-duration animators, 150–350 ms | overlay spring: 0.84 / 320, interruptible |
| Signature ease | bezier (0.22, 0.25, 0, 1) | none; springs throughout |

The main difference: the reference runs folder and state changes on fixed durations, which cannot be
redirected smoothly. Noval OS Launcher drives everything from `Animatable`, so an interrupted animation keeps its velocity.

## Blur

The reference uses Samsung-only blur (`SemBlurInfo`, captured blur) and a "reduce transparency" path that
raises dimming from 25 % to 80 % instead. Noval OS Launcher's Reduce Glass is the same trade: blur off, surfaces near-opaque.

## Left out

`SALogging` / Samsung Analytics / DiagMon are referenced by 224 classes under `com/honeyspace` and `com/sec`, with
upload endpoints at `dc.di.atlas.samsung.com` and `regi.di.atlas.samsung.com`. Also present: Rubin personalisation,
app suggestions, and Netflix and Play discovery hooks. None of it has a counterpart in Noval OS Launcher, which does not
request the `INTERNET` permission.
