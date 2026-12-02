# Design rules: colour and component style

The single source of truth for how the app looks. Rules name **roles**, never hex values: any of the nine colour styles (Settings › Appearance › Colour style) can be active, in light, dark or dark with pure black, without a screen changing.

The `ui-style-guardian` agent (`.claude/agents/ui-style-guardian.md`) reviews UI changes against these rules, and `ColourRulesTest` (part of `./docker/build.sh`) enforces the mechanical ones. Spacing, insets and windows have their own rules in AGENTS.md (System bars, keyboard and windows; Consistent spacing).

## 1. Where colours live

- **`Palette.kt` is the only file that defines colours.** It holds `AppPalette` (one style's colours for light or dark), `AppStyle` (the nine styles), the component helpers (§4), `PhysicalColors` and `EspHomeLogColors` (§6).
- `AppScreen` builds the theme once: `MaterialTheme(colorScheme = palette.colorScheme())` and `LocalAppColors provides palette`. Screens read colours from `MaterialTheme.colorScheme.<role>` or `LocalAppColors.current.<role>`, nothing else.
- Light, dark and pure black are chosen in `AppScreen` from Settings (theme and "Pure black background"). Screens never branch on `isSystemInDarkTheme()` or on luminance to pick colours; if two themes need different colours, that is a role with different values per palette.
- **Never** write `Color(0x…)`, `Color.Red`/`Color.White`/…, `colorResource(...)` or hex in a screen, and never put a raw colour in a local `val` to hide it. `Color.Transparent` and `Color.Unspecified` are fine. A raw colour needed for a non-visual reason (e.g. the bottom fade's alpha mask in `AppWindows.kt`) carries a `// raw colour: <why>` comment on the same line.

## 2. Roles

`MaterialTheme.colorScheme` is built from the palette (`AppPalette.colorScheme()`), so Material components pick up the style automatically. App roles beyond Material's are on `LocalAppColors.current`:

| Role (`LocalAppColors`) | Material role it also feeds | Use |
|---|---|---|
| `background` | `background` | Page behind everything |
| `top`, `topLine` | | Header bar (`ScreenHeader`, also behind the status bar) and its 1 dp line; the line also separates the bottom bar and the rail |
| `card`, `cardLine` | `surface`, `outlineVariant` | Cards, settings groups and list cards, and their 1 dp border |
| `cardOn` | | Card of a light, switch or fan that is on |
| `divider` | `surfaceVariant` | Dividers inside cards, chart grid lines |
| `onSurface`, `onSurfaceVariant` | same | Text and icons; variant for secondary text, captions, chevrons, idle icons, every state value ("Off", "Unknown", "Waiting for state") |
| `offName` | | Name of a toggle entity that is not on |
| `primary`, `onPrimary` | same | **The one accent**: sliders, switches on, selected radio/checkbox, text buttons, links (the location row), headings (`PageSectionTitle`; second-level `PageSubTitle`, such as an area inside a location on the Devices tab, uses `onSurfaceVariant`), the chart line and the sensor value in the controls sheet |
| `primaryContainer`, `onPrimaryContainer` | same, plus `secondaryContainer` | Selected navigation pill, device avatar circle, selected chips, tonal containers |
| `warm`, `glow` | `tertiary`, `tertiaryContainer` | Icon of an entity that is on, and the soft circle behind it on tiles; on segments of the binary timeline |
| `online` | | "Connected", the online dot, completed-step ticks in progress lists (`ProgressSteps`), the "connected" tick when adding a device, and a passed Test connection ("Works" on `TestConnectionButton`, with its tint and border, and on `TestConnectionCard`) |
| `powerOff`, `powerOffIcon` | `surfaceContainerHighest` | Idle grey: offline dot on device avatars, inactive tracks |
| `navBackground`, `navLabel`, `navIcon` | | Bottom bar and navigation rail |
| `sheet`, `scrim` | `surfaceContainerHigh`, `scrim` | Bottom sheets (`AppBottomSheet`) and the dim layer behind them |
| `settingsIcons[0..4]` | | Glyph colours of the Settings categories (dashboards, locations, appearance, chart, about; logs reuses 1, connections reuses 0, devices reuses 2), drawn on `tonal(colour)` circles; Edit device and Add device (`DeviceForm.kt`: `PlaceIconColor`, `ConnectionIconColor`) reuse them for their rows (place: 1; connection, address and dashboard: 0; the device being added: 2) |
| | `error` | Errors only: setup errors, failed commands, a failed Test connection ("Failed", same places as `online`), destructive actions |

## 3. Element rules

- **Header and navigation:** `ScreenHeader` uses `top`/`topLine`; title and actions `onSurface`. Bottom bar and rail use `navBackground` with a 1 dp `topLine` edge and `appNavBarItemColors()` / `appNavRailItemColors()`.
- **Tiles:** `appCardColors(if on cardOn else card)`, `appCardBorder()`, `AppCardShape`. Entity icon via `entityTint` (`warm` when on, `onSurfaceVariant` when off or unknown, `primary` for entities without on/off), with the `glow` circle when on. Name `offName` when a toggle is not on. **No power button**: the tile toggles through its tap or long-press action. The brightness slider is a standard Material slider (it follows `primary`).
- **Unknown state:** "Unknown" and "Waiting for state" are plain `onSurfaceVariant` text like any other value: no dot, no status colour (user decision).
- **Offline devices:** the dashboard's "Dim offline devices" setting (default on) dims a tile or row with alpha 0.5. It is a user setting and the one allowed whole-card alpha.
- **Lists of readings and controls:** a value takes at most half the row, on one line ending in "…"; in the controls sheet and on the device page a value that does not fit beside its name moves to its own line (`NameAndValue`). Values use the name's text size.
- **Sheets:** `AppBottomSheet` draws `sheet` over `scrim`, with the drag handle from Material. The device row in a sheet: avatar `primaryContainer` with an `online` or `powerOffIcon` dot ringed in `sheet`; "Connected" in `online`.
- **Charts:** line, area fill and latest point in `primary` (or the chart colour chosen in Settings › Chart), grid lines `divider`, labels `onSurfaceVariant`, latest point ringed in `sheet`. Status colours are never series colours.
- **Settings:** groups are cards; each category row uses `CircleIcon(icon, settingsIcons[i])` (tonal circle, coloured glyph). Titles `onSurface`, summaries `onSurfaceVariant`.
- **Logs:** each line (level bar, tag, message, state icon) in its level's colour from `EspHomeLogColors`, the same colours as ESPHome's own logs and independent of the style (§6); errors bold, time grey, lines without a level in normal text. Debug lines use the normal text colour (white in dark, black in light; user decision). State updates (made by the app from state messages, without a level) keep ESPHome's debug cyan (`EspHomeLogColors.state`). The level filter chips double as a legend: a shown level's chip uses its log colour (`logChipColors`/`logChipBorder`), a hidden one is dimmed grey.
- **Section titles:** the colours a user picks for a section title (`TitleColor` presets and Custom in `SectionLook.kt`) are the user's content, not the style, and stay the same across styles.

## 4. Component helpers (in `Palette.kt`)

`AppCardShape`, `appCardColors(container)`, `appCardElevation()` (0 dp), `appCardBorder()` (1 dp `cardLine`), `appNavBarItemColors()`, `appNavRailItemColors()`, `AppPalette.tonal(colour)`, `testButtonColors(status)` and `testButtonBorder(status, enabled)` (Test connection: plain outlined before a result, then the `online` or `error` word on a `lerp` of card and status; results are a coloured word, no check or cross icon). Screens never call `CardDefaults.cardColors(...)`, `SliderDefaults.colors(...)`, `NavigationBarItemDefaults.colors(...)` or any other `*Defaults.*colors(...)` themselves: add a helper here instead. Components left at Material defaults (switches, radios, chips, text fields, buttons) already follow the palette through `colorScheme`.

## 5. Shape, borders and elevation

- Cards: `AppCardShape` (16 dp), flat (0 dp elevation, transparent `surfaceTint`) with a 1 dp `cardLine` border. No shadows or tonal elevation anywhere, except the small shadow under the light-control picker thumbs.
- Borders are 1 dp, in `cardLine` (cards), `topLine` (chrome) or `divider` (inside cards).
- Spacing follows AGENTS.md › Consistent spacing (`PageGap` 12 dp, `GroupGap` 8 dp).

## 6. Fixed colours and alpha

- `PhysicalColors` holds the few colours that show physical light rather than the style: the white overlay and thumbs of the colour plane and kelvin strip, the dark start of the brightness bar with white text on it, the label pill on colour surfaces, the thumb ring of the section-colour sliders, and `contentOn(background)` for black or white marks on a colour swatch.
- `EspHomeLogColors` holds the log level colours, as in ESPHome's firmware and web UI (error red, warning yellow, info green, config magenta, verbose grey; debug in the normal text colour, state updates in ESPHome's debug cyan), fixed across styles; the light theme uses darker shades of the same hues for contrast on white.
- Alpha is allowed for: the scrim (already in the role), chart area fill, chart halo, disabled Material controls (Material's own), verbose log lines, "Dim offline devices", the bottom fade mask, and `PhysicalColors.Shade`. Do not fade a role to invent a new colour; add a role (§8).

## 7. Checking a change

- [ ] `./docker/build.sh` passes, including `ColourRulesTest` and `WindowInsetsRulesTest`.
- [ ] Every colour comes from a role (§2) chosen for what the element is, not for how it looks.
- [ ] `primary` is the only accent; status colours (`online`, `error`) only mean status and always come with text.
- [ ] Cards, navigation and sheets use the helpers (§4); no shadows; borders 1 dp.
- [ ] Checked on the phone with `tools/phone/phone.py` (AGENTS.md › Phone checks): light, dark and dark with pure black, in at least two colour styles, portrait and landscape (rail).

## 8. Changing the system

- **New role:** only when no role in §2 describes the element. Add it to `AppPalette`, give it a value in **every** style for light and dark (or derive it, like `warning`), and add it to §2 in the same change.
- **New style:** add an `AppStyle` entry with every token for light and dark.
- **Never** fix one screen with a local colour: change or add a role.
