# Sapna's Kitchen — Design System v2 ("Chili & Cream")

This is the design system for the v2.1.0-redesign of the owner app. All values live in code. Screens never hardcode colours.

| Layer | Source file |
|---|---|
| Colour, type, shape and spacing tokens | `app/src/main/java/com/sapnaskitchen/aiagent/coreui/theme/Theme.kt` |
| Components | `app/src/main/java/com/sapnaskitchen/aiagent/coreui/components/Components.kt` |
| Status → tone / stage mapping | `coreui/components/StatusMapping.kt` |
| Icon family (Compose) | `coreui/icons/SkIcons.kt` (generated) |
| Icon and logo generator (single source of path data) | `tools/gen_icons.py` |
| SVG exports | `deliverables/brand/` |

## 1. Colour tokens

| Token | Light | Dark | Use |
|---|---|---|---|
| Primary (Chili) | `#C62828` | `#FF6B5E` | Main actions, selected states, brand |
| Secondary (Turmeric orange) | `#E87532` | `#E87532` | Secondary accent, warm gradient |
| Background | `#FFF8F0` (Cream) | `#171412` (Night) | Screen background |
| Surface | `#FFFFFF` | `#24201D` | Cards and sheets (`surfaceContainerLow`) |
| Text primary | `#241D19` | NightInk | Titles and body |
| Text secondary | `#81766D` | NightInkSoft | Captions and meta |
| Success | `#27865A` | tuned | Delivered, online, open |
| Warning | `#E5A12C` | tuned | Approval needed, review |
| Error | `#D83B36` | tuned | Cancelled, failures, destructive |

`BrandTokens` (read with `SkBrand.tokens`) adds:
- `hero`: the chili→orange gradient;
- `warm`: the orange gradient;
- `heroOn` and `heroMuted`: text on the gradients;
- `cardBorder`: the hairline border;
- `shadow`: a warm shadow;
- `chart`: the series palette;
- `navBar` and `navIndicator`.

Status containers (success, warning, danger, info and neutral) come from `SkBrand.status` / `LocalStatusColors`.

## 2. Typography (mandatory: Space Grotesk only)

**Space Grotesk** is the only font family in the app. It is a variable font bundled offline at `res/font/space_grotesk.ttf` under the OFL licence (`licenses/SpaceGrotesk-OFL.txt`).

- Weights used: 400 Regular, 500 Medium, 600 SemiBold and 700 Bold. No other weights are used.
- It is applied globally through `MaterialTheme.typography` (`SkTypography`). Every Material component inherits it: buttons, navigation, dialogs, sheets, snackbars, text fields, chips and switches.
- It is also set as `android:fontFamily` in the XML theme, for any View-based text.
- No screen sets its own font family. A repository scan finds no Roboto, Default, SansSerif or Monospace usage.

Tokens (`SkType` in `Theme.kt`):

| Token | Size / line height | Weight | Material slot |
|---|---|---|---|
| `display` | 40 / 46, -1.2 letter-spacing | Bold | displaySmall |
| `screenHeading` | 28 / 34, -0.6 | Bold | headlineSmall |
| `sectionHeading` | 18 / 24, -0.2 | SemiBold | titleMedium |
| `cardTitle` | 16 / 22 | SemiBold | titleSmall |
| `body` | 15 / 22 | Regular | bodyMedium |
| `supporting` | 13 / 18 | Regular | bodySmall |
| `label` | 12 / 16, +0.3 | Medium | labelSmall |
| `button` | 15 / 20, +0.2 | SemiBold | labelLarge |
| `stat` | 30 / 36, tabular figures | Bold | headlineMedium; `MonoNumberStyle` |

Charts render their axis labels with `Text`, so they use these tokens as well.

**Platform limits.** These are outside the app's control:
- system permission dialogs;
- the notification shade's title and body text (Android renders them with the system font);
- the system share sheet.

## 3. Shape, spacing, elevation

- **Corner radii:**
  - chips are fully round;
  - controls (buttons, fields) 16 dp;
  - tiles 18 dp;
  - cards 24 dp;
  - hero cards 28 dp;
  - sheets 32 dp at the top.
- **Spacing:** a 4 dp scale (`Spacing.xs` to `Spacing.xxxl`). Screen gutter is 20 dp.
- **Elevation:** light theme uses a soft warm shadow plus a 1 dp hairline border. Dark theme uses the border only, with no shadows.

## 4. Components

| Component | Purpose |
|---|---|
| `SkScreen` | Editorial header (round back button, 28 sp title, subtitle), snackbar, FAB, bottom bar |
| `SkCard` / `HeroCard` | Standard surface; gradient hero for the single most important status |
| `SkLogoMark` / `SkWordmark` | Brand mark and wordmark |
| `KpiCard`, `MetricTile`, `AnimatedNumber` | Count-up metrics |
| `StatusPill`, `StatusDot`, `InfoBanner` | Status, with a pulsing dot for live states |
| `PrimaryButton`, `SecondaryButton`, `RoundIconButton` | 54 dp touch targets and a press-scale micro-interaction |
| `SkTextField`, `SkSearchField`, `SkChip`, `FilterChipRow`, `SegmentedTabs` | Inputs |
| `SettingsRow`, `ToggleRow`, `Avatar`, `Divider` | Lists |
| `BarChart`, `AreaChart`, `RankBar` | Canvas charts with no chart library |
| `Skeleton`, `LoadingState`, `EmptyState`, `ErrorState` | Loading, empty and error states |
| `ConfirmDialog`, `SkBottomSheet` | Confirmations |
| `DishThumb` | Dish image placeholder (warm gradient plus a dish glyph) |

## 5. Icon library

23 stroke icons on a 24 grid, 1.8 stroke, with round caps and joins. All are drawn from one path source in `tools/gen_icons.py`. There is no emoji, no cartoon chicken and no clipart.

- **Food and kitchen:**
  - Drumstick, ChickenLeg, Wings, CurryBowl, ChickenBreast;
  - CookingPot, Chef, FoodPrep, Packaging, Serving;
  - DeliveryBag, Restaurant.
- **UI:** Sparkle (AI), Inbox, Receipt, Scooter, Gear, Home, Chart, Users, Bell, Pin, Shield.

To regenerate, run `python tools/gen_icons.py`. It rewrites `SkIcons.kt`, the SVGs, and the launcher, notification and splash vectors.

## 6. Logo

The logo is a rounded-square chili→orange gradient tile with a cream drumstick. It appears on:
- the splash screen (system splash and animated Compose splash);
- the launcher icon (adaptive, with a gradient background);
- the setup welcome screen and the Dashboard header;
- the Settings hub and About;
- the status-bar notification icon (`ic_stat_kitchen`).

Files: `deliverables/brand/logo-mark.svg` and `deliverables/brand/logo-horizontal.svg`.

## 7. Motion

| Motion | Spec |
|---|---|
| Press scale on cards and buttons | 0.97, spring |
| Numbers count up | 900 ms, FastOutSlowIn |
| Bars grow | 800 ms |
| Live status dot pulse | 900 ms |
| Skeleton shimmer | 850 ms |
| Splash logo | Spring scale-in with fade-in of the wordmark |
| Bottom navigation indicator | Colour animation |
| Kitchen status text | Crossfade |
| Order list | `animateItem()` reordering |
