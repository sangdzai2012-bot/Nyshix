# Google Material 3 Expressive Design Specification for Nyshix

Nyshix's interface is built strictly around the **Google Material 3 Expressive** design system introduced in 2024–2025. It abandons uniform rounded rectangles and arbitrary drop-shadows in favor of an **emotion-driven, functional visual hierarchy**.

---

## 1. Visual & Surface Hierarchy

Instead of relying on heavy elevations or gradients, depth is established using the **Material 3 Surface Container Scale**:

| Surface Token | Usage Context | Light Mode Hex | Dark Mode Hex |
| :--- | :--- | :--- | :--- |
| `surfaceContainerLowest` | Background of embedded textboxes, cards inside cards | `#FFFFFF` | `#0B0F11` |
| `surfaceContainerLow` | Main page scaffold background | `#F7F2FA` | `#181C1E` |
| `surfaceContainer` | Navigation Bars & Navigation Rails | `#F3EDF7` | `#1C2022` |
| `surfaceContainerHigh` | Primary functional cards (quick actions, settings groups) | `#ECE6F0` | `#272A2D` |
| `surfaceContainerHighest` | Elevated dialogs, search bars, chips | `#E6E0E9` | `#313538` |

---

## 2. Intentional Shape System

Nyshix uses varying radii depending on component purpose rather than applying a single radius everywhere:

- **Sharp / Minimal (4dp - 8dp)**: Form fields, metadata items, technical code chips.
- **Medium Rounded (16dp)**: Action cards, list items, dialog action buttons.
- **Large Rounded (24dp)**: Bottom sheets, dialogs, connection method cards.
- **Expressive Shapes (28dp)**: Main Server Status Card, Floating action buttons, hero indicators.

---

## 3. Semantic Color System

Colors convey functional system state:

- **Running / Active**: Semantic Green container (`#C7F3D6`) with on-container `#1B873F`.
- **Connecting / Starting**: Amber container (`#FEF3C7`) with on-container `#D97706`.
- **Stopped / Inactive**: Neutral surface container with muted accent.
- **Error / Failure**: Error container (`#FFDAD6`) with on-container `#BA1A1A`.
- **Dynamic Color**: When supported on Android 12+, wallpaper tones harmonize throughout the theme while preserving semantic clarity.

---

## 4. Typography Scale & Multilingual Support

- Font family: **Roboto** with full support for Vietnamese diacritics (`ă`, `â`, `đ`, `ê`, `ô`, `ơ`, `ư`, tones).
- Clear visual weight distinction between Display, Headline, Title, Body, and Label styles.
- Monospace font for shell commands, UIDs, and technical logs.

---

## 5. Motion & Accessibility

- **Spring-based curves** (`Curves.easeOutCubic`, `Curves.fastOutSlowIn`) for natural, fluid micro-interactions.
- **Reduce Motion**: Fully honors system-wide reduce motion accessibility preferences.
- **Adaptive Layout**: Automatically transitions from `NavigationBar` (Phone) to `NavigationRail` (Tablet >= 600dp width) without stretching or distorting phone views.
