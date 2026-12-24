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

## Builds and advanced compilation

```bash
npm run build:component-styles
npm run build
npm run build:pages
```

`npm run build:pages` cleans generated JavaScript and component CSS, copies the current pinned styles, and runs `shadow-cljs release app`. The release build uses advanced ClojureScript compilation before Jekyll publishes the site.
