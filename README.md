# matbakhy — recipe library (v1.1 work in progress)

Offline dish library for the مطبخي Android app. Plain JSON batches, one file per authoring pass.

- `catalog.js` — canonical ingredient list (name, emoji, category). Every dish ingredient must match a name here.
- `validate.js` — `node validate.js` checks schema, step count, forbidden pork/alcohol terms, ingredient membership, duplicate dish names, non-Arabic values, and prints a cuisine histogram.
- `batches/*.json` — dish batches. Fields per dish: `n` name, `e` emoji, `c` cuisine, `k` category (رئيسي/حلو/فطار/سلطة/شوربة/مشروب...), `t` minutes, `s` servings, `d` difficulty 1-3, `ing` [[ingredient, qty]], `steps` [3-7 Arabic steps].
- `gen.js` — emits the app's `data.js` (CATS, ING, CUISINES, DISHES) from catalog + batches.
- `PROGRESS.md` — plan and counts.

Content rules: Egyptian colloquial Arabic, no pork and no alcohol anywhere (world dishes adapted, not labelled as substitutions unless the dish name depends on it).
