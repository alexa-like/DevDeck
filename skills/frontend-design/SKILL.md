---
name: "frontend-design"
description: >-
  High-craft frontend design guidelines for developer tools and AI assistant workspaces.
  Focuses on intentional typography, high-contrast dark/light color systems, dense information
  layout, tactile touch feedback, and avoiding generic "AI slop" aesthetics.
---

# Frontend Design Guidelines for AI Developer Workspaces

This skill guides engineers on creating distinctive, professional, high-craft user interfaces for developer tools, terminal environments, and AI assistant apps.

## 1. Avoid Generic AI Slop Aesthetics
- **No uniform purple gradients**: Avoid generic soft violet/purple glow cards that make apps look like low-effort mockups.
- **Intentional surfaces**: Use solid, high-contrast dark backdrops (`#0A0A0A`, `#101116`, `#0F172A`) for OLED battery savings and crisp readability, paired with subtle borders (`1.dp` with 8-12% opacity).
- **Light mode integrity**: Do not treat light mode as an afterthought. Ensure crisp `#FFFFFF` surfaces with high-contrast `#111827` primary text and `#6B7280` secondary text that meet WCAG AAA standards.

## 2. Typography Hierarchy
- **Primary Body Font**: Clean, geometric or neo-grotesque sans-serif (e.g., `Inter`, `Roboto`, `Geist`).
- **Code & Technical Font**: Distinct monospaced typeface (e.g., `JetBrains Mono`, `Fira Code`, `SF Mono`). Use for all file paths, terminal output, diff line numbers, model slugs, and hash tokens.
- **Weights & Proportions**:
  - Headings: 600 SemiBold with tight letter-spacing (`-0.02em`).
  - Labels & Tool Badges: 650/700 Bold uppercase with tracking (`0.08em`).
  - Monospace Data: 500 Medium at 12-13sp with proportional line heights.

## 3. Density & Information Architecture
- Developer tools need information density, not empty whitespace.
- Use tabular alignment for file lists, size columns, and line numbers.
- Collapse auxiliary telemetry into expandable disclosure headers.
- Keep status badges compact: 20-24dp height with 6-8dp horizontal padding.

## 4. Adaptive & Responsive Layouts
- **Compact screens (< 600dp)**:
  - Vertical stack with top app bar, scrollable message list, and sticky bottom composer.
  - Modal navigation drawer for recent chat threads and settings.
- **Expanded screens (>= 600dp / Foldables & Tablets)**:
  - Replace bottom navigation with an ergonomic side `NavigationRail` or persistent sidebar.
  - Side-by-side List-Detail and Split-Screen Preview views (e.g. Chat on left, Live Web Preview on right).

## 5. Touch & Accessibility
- Minimum interactive component size: **48dp x 48dp** (`minimumInteractiveComponentSize`).
- Material ripples or pressed scale feedback on all clickable elements.
- Screen reader semantic descriptions (`contentDescription`, `role = Role.Button`) for all icon buttons.
