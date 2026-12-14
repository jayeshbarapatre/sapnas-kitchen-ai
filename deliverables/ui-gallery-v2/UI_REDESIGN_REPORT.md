# UI/UX Redesign Report: v1 → v2

Open `index.html` in this folder for the light/dark gallery, the small-screen captures and the side-by-side comparison with v1 (`../ui-gallery`).

## Captured screens

All are real emulator screenshots at 1080×2400, in light and dark: 28 screens × 2 themes, plus 2 small-screen captures.

The screens are:
- splash and Dashboard (three scroll positions);
- AI Agent control centre;
- Inbox and chat detail;
- Orders, order detail and its scrolled view;
- Delivery (Porter);
- Settings hub and its scrolled view;
- Kitchen board and Menu;
- Customers and customer detail;
- Analytics and its scrolled view, and AI test chat;
- All settings and Business profile;
- API configuration, WhatsApp automation, Permissions;
- Activity log, Backup & restore, About.

## What changed

| Area | v1 | v2 |
|---|---|---|
| Visual language | Stock Material 3, green and teal tones | "Chili & Cream": chili red, turmeric orange, cream, warm ink, gradient hero cards, hairline cards with soft warm shadows |
| Type | Default Roboto | Space Grotesk (bundled, 400–700) everywhere, tabular numbers |
| Icons | Mixed Material icons | Custom 23-icon stroke family: drumstick, wings, curry bowl, pot, chef, scooter and others |
| Logo | "SK" letters in a circle | Drumstick mark on splash, launcher, header, settings, About and notifications |
| Navigation | Home / Orders / Chats / Kitchen / More | **Home / Inbox / Orders / Delivery / Settings** in a floating pill bar with an animated indicator. Kitchen moved to Home and Settings. |
| Dashboard | Stacked status cards and a 3×3 grid | Kitchen hero with revenue, 4-up status strip, KPI cards, pipeline, 7-day activity chart, recent orders |
| AI | One card on the dashboard | New **AI Agent control centre** |
| Orders | Plain card | Avatar, stage pill, address, divider, large total, **AI · WhatsApp** indicator |
| Inbox | Cards | WhatsApp-style list: avatar, AI badge, unread counter, dividers |
| Menu | Text rows | Dish image placeholders (gradient tile and a dish glyph chosen from the dish name) |
| Analytics | "Reports" key–value list | Revenue hero, segmented range, ranked best-seller bars |
| Customers | Plain rows | Avatars, and a total-spend hero on the detail screen |
| States | Spinner | Skeleton shimmer, illustrated empty states, confirm sheets |

## Honest deviations from the brief

1. **No login screen.** The app has no user accounts or authentication, so a login screen would be fake. The redesigned setup welcome screen and splash serve as the onboarding instead.
2. **No invented menu items.** The example dishes (Chicken Gravy, Wings, Thali and so on) were not seeded, and no prices were added or changed. The menu shows the owner's real items with image placeholders. Dish glyphs map automatically to names such as "wings", "gravy" or "thali".
3. **No payment status on order cards.** Orders have no payment-status field, and adding one would invent data. Cards show the real fields only.
4. **Order statuses.** The seven requested labels (New, Confirmed, Preparing, Ready, Delivery pending, Delivered, Cancelled) are a display grouping of the existing 17 workflow statuses (`OrderStage` in `StatusMapping.kt`). Order detail still shows the exact status.
5. **Splash screenshot.** It shows the Android 12+ system splash with the new mark. The animated Compose splash appears only for the instant the app needs to load settings.
6. **Business hours and notification preferences.** These do not exist as settings in the app. The Settings hub links to the existing Business profile and Notifications & permissions screens; no new settings logic was added.
