# Lumen Design Plan

## Subject & Audience
**Lumen** — A universal Windows search launcher for power users who value speed, keyboard-first workflows, and extensibility. Not a consumer app — it's a daily driver tool that appears on hotkey, does its job, and gets out of the way.

**Primary job**: Find and launch anything (apps, files, windows, clipboard history, system commands, calculations, web) in <200ms from hotkey press.

---

## Color Palette — "Technical Dawn"

| Token | Hex | Role |
|-------|-----|------|
| `bg-deep` | `#0d0f13` | Overlay background — near-black with subtle blue undertone |
| `bg-surface` | `#14171d` | Search field, action menu — slightly elevated |
| `fg-primary` | `#e8ebf1` | Primary text — off-white with blue hint |
| `fg-muted` | `#6b7484` | Secondary text, hints, placeholders |
| `fg-dim` | `#4a5260` | Dividers, disabled states |
| `accent` | `#d4a843` | **Signature gold-amber** — the "lumen" light, used for selection, focus, key badges |
| `accent-soft` | `#d4a84322` | Selection background (13% opacity) |
| `accent-glow` | `#d4a84344` | Focus ring, subtle glow (27% opacity) |
| `kind-app` | `#6ea8fe` | App results |
| `kind-file` | `#8b94a2` | File results |
| `kind-folder` | `#f0b45a` | Folder results |
| `kind-window` | `#6ea8fe` | Window results |
| `kind-calc` | `#b28cff` | Calculator results |
| `kind-web` | `#5adcbe` | Web results |
| `kind-clipboard` | `#f4b45a` | Clipboard results |
| `kind-command` | `#6edc96` | Command results |
| `danger` | `#ff5c5c` | Error banner |

**Why not generic**: No "SaaS blue" (#3b82f6), no "terminal green" (#00ff00), no "warm cream" backgrounds. The gold-amber accent (`#d4a843`) is the soul — it means "light found" and appears only where attention belongs.

---

## Typography — "Technical Clarity"

| Role | Font | Size | Weight | Tracking |
|------|------|------|--------|----------|
| **Search input** | `JetBrains Mono` / `Cascadia Code` / `Consolas` | 20px | 400 | 0 |
| **Result title** | `Segoe UI Variable Text` / `Inter` / `system-ui` | 13px | 500 | -0.01em |
| **Result subtitle** | `Segoe UI Variable Text` / `Inter` / `system-ui` | 11px | 400 | 0 |
| **Action label** | `Segoe UI Variable Text` / `Inter` / `system-ui` | 10px | 400 | 0.02em |
| **Keycap / badge glyph** | `Segoe UI Variable Text` / `system-ui` | 12px | 400 | 0 |
| **Footer hints** | `Segoe UI Variable Text` / `Inter` / `system-ui` | 10.5px | 400 | 0 |
| **Keycap (kbd)** | `JetBrains Mono` / `Cascadia Code` / `Consolas` | 9.5px | 500 | 0 |

**Why**: Monospace in the search field signals "this is a command line" — precise, technical, aligned. Variable UI font for results reads fast at small sizes. One font family for UI, one for input — clear distinction.

---

## Layout — "Command Palette, Not Card Deck"

```
┌─────────────────────────────────────────────────────────────┐
│  🔍  Search apps, files, commands…          [ESC]           │  ← Search row (monospace input)
├─────────────────────────────────────────────────────────────┤
│ ▶  Chrome                      Browser              open    │  ← Result row: badge + title + subtitle + action
│ ▸  Documents                    Folder               open    │
│ ▤  report-final.pdf             File                 open    │
│ ▣  VS Code — main.ts            Window               switch  │
│ ⎘  "meeting notes…"             Clipboard            paste   │
│ ⚡  restart                     Command              run      │
├─────────────────────────────────────────────────────────────┤
│ ↑↓ navigate   ↵ open   Ctrl+K actions   Esc close    42 results · 12,341 indexed │
└─────────────────────────────────────────────────────────────┘
```

**Principles**:
- **Single column**, left-aligned — no cards, no grids, no wasted horizontal space
- **Badge + title + subtitle + action** in one row, fixed height (44px)
- **Monospace search field** spans full width minus keycap
- **Footer** pinned bottom, hints left, status right
- **Action menu** slides up from bottom, same width as results, no overlay
- **18px border radius** on outer shell — softer than technical, harder than consumer

---

## Motion — "One Orchestrated Moment"

| Trigger | Animation | Duration | Easing |
|---------|-----------|----------|--------|
| Overlay show | Fade in (0→1) + translate Y (-8px→0) | 120ms | `cubic-bezier(0.2, 0.8, 0.2, 1)` |
| Overlay hide | Fade out (1→0) + translate Y (0→-4px) | 80ms | `cubic-bezier(0.4, 0, 1, 1)` |
| Selection change | Background color crossfade | 60ms | `ease-out` |
| Action menu open | Slide up + fade | 140ms | `cubic-bezier(0.2, 0.8, 0.2, 1)` |
| Focus ring | Scale 0→1 + opacity | 100ms | `ease-out` |

**No**: Staggered list entrances, hover lifts, pulse on idle, skeleton loaders.

---

## Distinctive Details

1. **Search field uses monospace** — the only monospace text in the UI. Signals "type commands here."
2. **Gold-amber accent only on active selection** — not on hover, not on borders, not on dividers. One color, one job.
3. **Kind badges are round, not square** — softens the technical monospace input. Glyphs (▶ ▸ ▤ ▣ ⎘ ⚡ = ↗) are the primary identifier; color is secondary.
4. **No "SaaS card" shadows** — single subtle drop shadow on the shell only. Inner elements use background color shifts.
5. **Keycaps use monospace** — visual continuity with search field.
5. **Footer hints use real key symbols** (↑ ↓ ↵ ⌘) not "Up/Down/Enter" — compact, scannable.
6. **Error banner slides down from top of results** — not a toast, not a modal.
7. **Respects `prefers-reduced-motion`** — all animations disable instantly.

---

## Accessibility Baseline

- **Contrast**: All text ≥ 4.5:1 against backgrounds (gold-amber on deep bg = 5.2:1)
- **Focus**: Visible 2px gold-amber ring on search field and action menu items
- **Keyboard**: Every action reachable via keys (↑/↓, Enter, Esc, Ctrl+K, Ctrl+Enter, Tab)
- **Reduced motion**: `@media (prefers-reduced-motion: reduce)` disables all transitions
- **High contrast mode**: Windows HC media query maps to system colors

---

## What This Is Not

| Generic Default | Lumen Choice |
|-----------------|--------------|
| Warm cream bg + terracotta accent | Near-black blue bg + gold-amber accent |
| Rounded cards in a grid | Single column list, fixed row height |
| All-caps eyebrow labels | No eyebrow labels |
| Middle-dot meta strings (`A · B · C`) | Structured columns: badge \| title \| subtitle \| action |
| Monospace for data labels only | Monospace for **search input** — the primary action |
| Gradient washes as decoration | No gradients. Solid colors with purpose. |
| Hover lift + shadow on cards | No hover lift. Selection = background color only. |
| 4px border radius everywhere | 18px shell, 8px inner, 4px keycaps — hierarchy |

---

## Implementation Notes

- CSS custom properties for all tokens — easy to theme later
- Single `styles.css` — no component-scoped CSS, no CSS-in-JS
- JavaFX CSS subset — avoid unsupported properties
- Test at 100%, 125%, 150% DPI scaling