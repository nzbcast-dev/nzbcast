---
name: "NzbCast Web UI"
description: "Midnight obsidian and broadcast teal design system for NzbCast's zero-build server-rendered Settings (/settings), Sign-in (/signin), first-run password setup, and Logs (/logs) interfaces."
---

## Overview

NzbCast is a self-hosted living-room media streamer. Its admin UI (`/settings`, `/signin`, first-run password setup, and `/logs`) is designed for server owners on desktop and mobile browsers over a local network: deep midnight-obsidian surfaces (`#101418`) reduce glare in living-room lighting, crisp broadcast-teal accents (`#5ADACE`) highlight primary actions and required fields, and subtle slate-teal borders keep dense 6-column configuration forms and live log streams scannable without a CSS framework or build step.

## Colors

The palette is strictly dark-mode, anchored on a midnight obsidian ground (`#101418`), raised slate surfaces (`#1D2025`), and recessed field surfaces (`#0B0E13`). Broadcast teal (`#5ADACE`) serves as the primary accent for focus rings, active jump-rail links, required markers, and the `Save and restart` CTA. Warm orange (`#FF7A4D`) marks a second chart series beside teal, and nothing else.

```yaml
colors:
  ground: "#101418"
  raised: "#1D2025"
  field: "#0B0E13"
  line: "#3C4947"
  accent: "#5ADACE"
  accent-hover: "rgba(90, 218, 206, 0.14)"
  on-accent: "#003733"
  accent-warm: "#FF7A4D"
  text: "#E1E2E9"
  muted: "#BBC9C7"
  placeholder: "#75837F"
  ok: "#B2FFF5"
  ok-background: "#053733"
  warn: "#F0C674"
  warn-background: "#332914"
  warn-line: "#8F7236"
  error: "#FFB4AB"
  on-error: "#241012"
  error-background: "#3B2022"
  error-line: "#B45D5D"
  dark:
    primary: "#5ADACE"
    on-primary: "#003733"
    surface: "#101418"
    on-surface: "#E1E2E9"
    surface-container: "#1D2025"
    surface-container-low: "#0B0E13"
    on-surface-variant: "#BBC9C7"
    outline: "#3C4947"
    error: "#FFB4AB"
    on-error: "#241012"
    error-container: "#3B2022"
    on-error-container: "#FFB4AB"
```

## Typography

Uses the native system UI stack (`system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif`) at a `16px` (`1rem`) base with `1.45` line-height for zero-latency local rendering, and `ui-monospace, SFMono-Regular, Menlo, Consolas, monospace` at `13.5px` / `1.5` line-height for `.log-rows` lines.

Icons: inline SVG only (no external icon libraries or icon fonts).

```yaml
typography:
  display-lg:
    fontFamily: "system-ui"
    fontSize: 32px
    fontWeight: 700
    lineHeight: 38px
    letterSpacing: -0.48px
  headline-md:
    fontFamily: "system-ui"
    fontSize: 18px
    fontWeight: 700
    lineHeight: 24px
    letterSpacing: 0px
  title-md:
    fontFamily: "system-ui"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0px
  body-lg:
    fontFamily: "system-ui"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 23px
    letterSpacing: 0px
  body-md:
    fontFamily: "system-ui"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "system-ui"
    fontSize: 13px
    fontWeight: 400
    lineHeight: 18px
    letterSpacing: 0px
  label-lg:
    fontFamily: "system-ui"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0px
  label-md:
    fontFamily: "system-ui"
    fontSize: 13px
    fontWeight: 600
    lineHeight: 18px
    letterSpacing: 0px
  label-sm:
    fontFamily: "system-ui"
    fontSize: 12px
    fontWeight: 700
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

- **Settings workspace (`.page-shell`):** Centered container (`max-width: 72rem`) with a 4-column responsive telemetry strip (`.telemetry-strip`, collapsing to 2 columns at `56rem` and 1 column at `32rem`) above a 2-column `.settings-layout`: a `14.5rem` sticky left jump-rail (`.jump-rail`) paired with `<main class="settings-content">`. Below `56rem`, `.settings-layout` stacks vertically and `.jump-rail` becomes a sticky horizontal pill strip with `scroll-padding-top: 4rem`.
- **Sign-in & first-run setup (`.signin-shell`):** Vertically centered single-column container (`max-width: 32rem`) wrapping one `.settings-card`.
- **Log viewer (`#logs` card on `/settings` & standalone `.logs-shell` at `/logs`):** Embedded inside `/settings` as a `section#logs.settings-card` below `#maintenance` (reachable from the jump-rail with a `Live` badge, bounded to `28rem` / `65vh` height, with a `Full screen` link to `/logs`), and also available full-screen at `/logs` as a pinned full-viewport flex column (`max-width: 72rem`, `height: 100vh`). Both share `#stream-badge`, `.log-toolbar` (`14px` radius, search input with inline SVG icon, `.filter-group` level pills, pause/request-logging controls), and `.log-console` (`14px` radius) pairing a fixed `.log-console-bar` (`STREAM OUTPUT` + visible entry count) above scrollable monospace `.log-rows` (`--error` for errors, `--warn` for warnings, `--muted` for HTTP requests).
- **Form grid (`.fields`):** 6-column CSS Grid (`grid-template-columns: repeat(6, 1fr)`) that stacks full-width on narrow screens and switches to `.span2`, `.span3`, and `.span4` column spans at `34rem` (`544px`).
- **Sticky save bar (`footer.sticky-save`):** Sits at the bottom of `<main class="settings-content">` (linked via `form="settings-form"`), styled as a raised bordered bar (`--raised`, `1px solid --line`, `14px` radius), and stays hidden until the form has unsaved changes (or opens with validation errors / missing required settings).

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 20px
  section: 24px
  page-margin: 20px
```

## Elevation & Depth

Flat tonal layering without drop shadows: `#101418` ground -> `#1D2025` raised section cards, telemetry cards, and jump-rail -> `#0B0E13` recessed inputs, collapsible sub-groups (`details.sub-group`), info boxes, lock rows, and repeatable item cards, separated by `1px solid #3C4947` borders.

## Shapes

Distinct radius tiers communicate hierarchy: `14px` for outer `.settings-card` sections, `.log-toolbar`, and `.log-console`, `12px` for `.telemetry-card`, `.jump-rail`, `details.sub-group`, `.item-card`, and `.filter-group`, `10px` for banners and `.info-box`, `8px` for inputs, `.rail-link`, `.filter-pill`, and `.lock-row`, `6px` for `.test-result` and `.log-level` pills, and `999px` (`full`) for all pill buttons, `.stream-badge`, `.priority-badge`, and `.rail-badge` pills.

```yaml
rounded:
  xs: 6px
  sm: 8px
  md: 10px
  lg: 12px
  xl: 14px
  pill: 999px
```

## Motion & Micro-interaction

Minimal, immediate feedback: `700ms` linear rotation for the inline Health check spinner, `150ms` ease background/color/border transitions on jump-rail links and `/logs` filter pills, smooth anchor scrolling gated by `@media (prefers-reduced-motion: no-preference)`, and native `<details>` disclosure for collapsible playback sub-groups.

```yaml
motion:
  state-change:
    duration: 150ms
    delay: 0ms
    timingFunction: ease
  spinner:
    duration: 700ms
    delay: 0ms
    timingFunction: linear
```

## Voice & Content Strategy

- **Tone:** Direct, candid, and operational. Explain what a setting does and whether a change triggers a server restart (`Saving restarts the server. Apps reconnect by themselves a few seconds later.`).
- **Distinction:** Clearly separate **Configuration** (submitted together via `Save and restart`) from **Live Actions** (Health check, Test Connection, Maintenance clears, and Library backup, which run immediately without saving or restarting).
- **Validation:** Required fields carry a teal `*` marker; invalid fields highlight with `--error-line` border, `--error-background` fill, inline `--error` text, `aria-invalid="true"`, and a red `.rail-badge.is-error` count in the jump-rail.
