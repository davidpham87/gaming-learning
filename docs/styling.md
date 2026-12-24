---
layout: doc
title: Component styling
description: Switch cljs-components skins and color themes without rewriting the webapp.
permalink: /docs/styling/
---

# Component styling

The webapp uses [davidpham87/cljs-components](https://github.com/davidpham87/cljs-components) as a pinned Git dependency in `deps.edn`. The current revision is `27b0e97769e92960bbd30bd85367330b0d030764`; update the SHA deliberately when upgrading.

## Switch the component skin

`src/app/config.cljs` contains the single app-wide setting:

```clojure
(def component-skin :semantic-css)
```

The app passes this value to every layout, card, button, link, and theme-select component. Change it to `:unstyled` to remove the library's semantic classes while preserving the app's own layout classes. A custom skin can be registered with `cljs-components.style.core/resolve-skin` and selected here without changing component call sites.

## Switch color themes at runtime

The header's **Color theme** selector uses the library's controlled theme-select component. It supports System, Light, Dark, Paper, Zenburn, Nord, Solarized, Material UI, Zerodark, Gruvbox, and Catppuccin palettes.

The selection updates the root `data-theme` attribute and CSS variables. Explicit choices persist in local storage under `gaming-learning/theme`; System follows the browser's color-scheme preference.

## Stylesheet boundaries

`npm run build:component-styles` copies the pinned dependency's `tokens.css` and semantic CSS resources into `docs/assets/cljs-components/`. The webapp loads them in this order:

1. `tokens.css` for design tokens and browser defaults.
2. `semantic.css` for reusable component skins.
3. `app.css` for Gaming Learning layout and token-based overrides.

Keep component-specific colors in the library skin or tokens. Keep only app-specific layout and overrides in `docs/assets/app.css`.

## Mobile-first rules

- The default layout is a single column with a stacked header, full-width theme selector, and full-width actions. Actions move into a row at 30rem; the header and two-column content layout start at 48rem.
- Links, buttons, inputs, selects, and textareas have targets of at least 44 by 44 pixels. The phone theme selector uses a font of at least 16 pixels to avoid iOS focus zoom while respecting larger user preferences.
- `viewport-fit=cover` and safe-area padding protect notched devices. Dynamic viewport units avoid mobile browser-chrome sizing issues.
- Check 320, 375, and 390-pixel phones plus a 768-pixel tablet whenever layout or component styles change. Include touch input, dark mode, and reduced motion.

## Measured browser verification

A real Chromium 161 audit of the advanced production build covered 320, 375, 390, and 768-pixel viewports with touch enabled. All four had no horizontal overflow, no browser errors, and no interactive target below 44 by 44 pixels. Phone and tablet screenshots were also inspected in light and dark themes.

Measured contrast passed at phone and tablet sizes in both themes. The lowest normal-text ratio was 4.79:1 against a 4.5:1 target; the lowest large-heading ratio was 10.36:1 against a 3:1 target.

## Builds and advanced compilation

```bash
npm run build:component-styles
npm run build
npm run build:pages
```

`npm run build:pages` cleans generated JavaScript and component CSS, copies the current pinned styles, and runs `shadow-cljs release app`. The release build uses advanced ClojureScript compilation before Jekyll publishes the site.
