# UI design report: Sapna's Kitchen AI Agent v2.0.0

Every observation below comes from the installed final APK running on an Android 15 emulator at 1080×2400 (420 dpi), together with the theme source (`coreui/theme/Theme.kt`). Screenshots are in this folder; open `index.html` to view them side by side in light and dark mode. Nothing in the app was changed to take them.

## Color palette
The custom Material 3 scheme is built on Indian-kitchen tones. It does not use Android's wallpaper-based dynamic color, so the brand looks the same on every phone.

| Role | Light | Dark | Used for |
|---|---|---|---|
| Primary (saffron) | `#A8431A` | `#FFB597` | Main buttons, section headers, active toggles, splash background |
| Primary container | `#FFDBCD` | `#842D06` | Kitchen icon tile, owner message bubbles |
| Secondary (curry-leaf green) | `#2F6A55` | `#96D4BA` | Integration icons, selected navigation item, selected chips |
| Secondary container | `#B2F0D6` | `#13513F` | Kitchen OPEN card, nav pill |
| Tertiary (turmeric) | `#7A5A00` | `#F0C048` | Notes, warning accents |
| Background / surface | `#FFFAF7` | `#1A120F` | Warm off-white / warm near-black |
| Card surface (low) | `#FFF1EB` | `#221A16` | Cards |
| Error | `#BA1A1A` | `#FFB4AB` | Destructive actions ("Close Kitchen") |

**Status colors:** status pills and banners use one fixed tone per meaning.

| Tone | Light | Dark |
|---|---|---|
| Success | `#D4F5DF` on `#0B5129` | `#14432A` on `#A8EBC1` |
| Warning | `#FFEBC2` on `#6B4500` | `#4D3500` on `#FFD98A` |
| Danger | `#FFDAD6` on `#8C1D18` | `#5C1512` on `#FFB4AB` |
| Info | `#DCE6FF` on `#1B3F86` | `#1C3463` on `#B8CCFF` |
| Neutral | grey | grey |

Status is always shown as text plus a dot as well as color, for example "• Awaiting owner approval" or "• Delivered", so it never relies on color alone.

## Typography
- The font is the system font (Roboto on stock Android). This keeps Hindi and Gujarati text rendering correctly.
- The type scale is Material 3, with titles, headlines and labels raised to **SemiBold** and large headings tightened slightly (−0.25 to −0.5 sp letter spacing).
- Screen titles are large (`titleLarge`) with an optional subtitle, for example the order number with its status underneath.
- Section headers are small capitals in the primary color ("ITEMS", "DROP ADDRESSES · 1", "BUSINESS").
- Amounts use tabular figures (`tnum`) so rupee values line up.

## Buttons
| Type | Look | Example |
|---|---|---|
| Primary | Filled saffron, rounded 16 dp, at least 52 dp tall, optional leading icon | "Approve order", "Configure", "Save changes" |
| Secondary | Outlined, same height and shape, primary-colored text | "Call / Map / Chat", "Edit order", "Porter deliveries" |
| Destructive | Error-colored text or fill | "Close Kitchen" |
| Disabled | Faded container and text | "Open Kitchen" while already open, "Save changes" with no edits |
| Chips | Filter chips; selected ones fill in green | Orders filters, Reports "Today / 7 days / 30 days", chat "Reply / Customer said / Note" |
| Icon buttons | Back, edit, open-in-WhatsApp, round send button | Top bars, chat composer |

All touch targets are 48 dp or larger, which suits use with busy or wet hands in a kitchen.

## Cards and layout
- Rounded cards everywhere: 16 dp radius for standard cards, 22–28 dp for large cards. Cards use the soft `surfaceContainerLow` tint, with no heavy shadows.
- **Status cards** on the dashboard (Kitchen, AI agent, Porter) follow one pattern: an icon tile, a title, a status pill, a one-line explanation, then two actions side by side.
- **Banners** (`InfoBanner`) are tinted full-width boxes with plain-language explanations, such as "Received while the kitchen was closed…" or "Keys are encrypted…".
- **List rows** have an avatar or icon, a title and subtitle, and a time or status pill on the right.
- Empty states show a large tinted circle icon, a bold headline and one helpful sentence (see Reports).
- Single-column layout; a scrolling column per screen.

## Navigation
- **Bottom navigation bar** with 5 tabs: Home, Orders, Chats, Kitchen, More. The selected tab has a green pill indicator.
- The **More** hub gives access to Porter deliveries, Customers, AI test chat, Menu, Reports, Settings and About.
- **Settings** is grouped into Business, Integrations, Privacy & security, and About.
- Detail screens have a top bar with a back arrow, a title and subtitle, and context actions (edit, open in WhatsApp).
- Bottom sheets are used for focused tasks: alerts, booking entry, location check, the priority request and a new customer.
- Snackbars give short feedback, for example "Saved. AI did not reply: AI is paused."

## Spacing
There is a fixed spacing scale: 2 / 4 / 8 / 12 / 16 / 20 / 24 / 32 dp. Screens have a 16 dp side margin, cards are 12–16 dp apart, and content inside cards is padded 12–16 dp. The spacing is consistent from screen to screen.

## Light and dark themes
- Both themes are complete. By default the app follows the system setting; Light or Dark can be forced in app settings.
- Dark mode uses warm browns (`#1A120F`) rather than pure black, a pastel saffron primary and a deep-green kitchen card. Text contrast stays high.
- The splash screen uses the saffron brand color with the cooking-pot logo.

## Overall UI/UX assessment
**Strengths**
- The owner can see what matters at a glance. The dashboard leads with kitchen, AI and Porter states in large type, with a bell counting what needs attention.
- Wording is honest throughout: "Not configured", "Opened in WhatsApp — sending not confirmed", "Estimated delivery (approx.)". Nothing pretends to work when it doesn't.
- Next-step design: each order shows one main action ("Approve order", "Mark ready", "Record rider booking") with the less common actions below it.
- The palette is consistent and food-appropriate, with clear status colors in both themes.
- Large touch targets and readable text sizes.

**Weaknesses and possible improvements** (observations only; nothing was changed)
- Order details are long. On smaller phones the items and timeline sit below several banners and buttons.
- Some screens leave a lot of empty space when there is little data (Reports, Customer details). Showing a few helpful cards would help.
- The dashboard's three large status cards push the "Today's business" numbers below the fold.
- The setup wizard itself was not captured (see below).

## Screens captured
Every screen was captured in both light and dark mode. The files are `light_<n>_<screen>.png` and `dark_<n>_<screen>.png`.

| # | Screen | # | Screen |
|---|---|---|---|
| 01 | Splash | 10 | Porter deliveries |
| 02 | Business profile (setup form) | 11 | Menu |
| 03 | Dashboard (top) | 12 | Customers |
| 03b | Dashboard (scrolled) | 12b | Customer details |
| 04 | Orders | 13 | Reports |
| 05 | Order details (top) | 13b | AI test chat |
| 05b | Order details (scrolled) | 14 | Settings |
| 06 | Chats | 15 | API configuration |
| 07 | Chat details | 15b | WhatsApp automation |
| 08 | Kitchen | 16 | Permissions |
| 09 | More | 17 | Activity log |
| | | 18 | Backup & restore |

**Setup wizard: not captured.** Setup was already completed on this emulator. The wizard only appears before setup is done, so showing it would mean clearing the app's data, which you asked me not to do. The Business profile screen (02) uses the same form fields the wizard uses.

Dark mode was captured by switching the **emulator's** system dark mode (`cmd uimode night yes`), not the app's own setting. The emulator was switched back to light mode afterwards.
