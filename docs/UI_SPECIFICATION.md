# UI Specification — OpenHost

## Aesthetic Direction
**Precision Developer Studio** — high-contrast dark slate (`#0D1117` / `#161B22`) paired with an equally crisp daylight theme (`#F8FAFC` / `#FFFFFF`). Electric teal (`#2DD4BF` dark / `#0F766E` light) indicates active server state, sky (`#38BDF8` / `#0284C7`) indicates LAN/HTTP routes, amber (`#F59E0B`) indicates runtime warnings or PHP binary setup notices, and coral (`#F43F5E`) indicates stop/error states.

## Bundled Typography (Local `.ttf` via `font-util`)
- **Display**: `Space Grotesk` (`R.font.space_grotesk`)
- **UI Body**: `Inter` (`R.font.inter`)
- **Code / URLs / Logs / Metrics**: `JetBrains Mono` (`R.font.jetbrains_mono`)
- **Bengali Script**: `Noto Sans Bengali` (`R.font.noto_sans_bengali`) — auto-selected when Bengali locale is active.

## Accessibility & Ergonomics
- Minimum `48.dp x 48.dp` touch targets on every interactive button, chip, and icon control.
- Explicit `contentDescription` on all meaningful icons and images.
- `Modifier.testTag(...)` on primary actions for automated UI testing.
- Edge-to-edge rendering with `WindowInsets.safeDrawing` / `navigationBars` padding.
- Full light and dark theme compliance via `MaterialTheme.colorScheme`.
