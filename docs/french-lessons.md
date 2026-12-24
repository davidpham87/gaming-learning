---
layout: doc
title: French lessons
description: Playable draft French letter-sound lessons with local browser TTS and mobile-first fallbacks.
permalink: /docs/french-lessons/
---

# French lessons

The webapp now includes a playable `fr-FR` draft with three lessons and twelve exercises:

1. **Premiers sons** — six foundation exercises for `a`, `i`, `oi`, `ou`, `ain`, and `eau`, including upper- and lowercase graphemes.
2. **Mots courts avec « oi »** — intermediate work with `moi`, `toi`, and `roi`.
3. **Mots avec « ou », « ain » et « eau »** — intermediate work with `jour`, `pain`, and `beau`.

Every target grapheme is taught before it appears in a short word. Lessons are untimed and use large touch-friendly choices. The session engine follows versioned exercise references, scores deterministic answers, applies each lesson's `required-correct` rule, and restarts the current lesson without losing the selected lesson index.

## Run and validate

```bash
clojure -M:cli validate docs/packs/french-foundations.edn
npm test
npm run build:pages
jekyll build --source docs --destination /tmp/gaming-learning-site
```

The versioned source pack is `docs/packs/french-foundations.edn`. Generic pack validation checks identities, references, locales, choices, and assets. Reading validation also checks prompt/reference speech text, locale matching, and declared audio engines. The app requires reference answers for this pack; legacy packs without that optional metadata remain valid.

## Immersive first lesson

**Premiers sons** offers **Commencer en plein écran**. This initial gesture is required by browser fullscreen and audio policies. Once started, the first lesson:

- Automatically speaks every exercise prompt and each reference answer after the learner chooses an answer.
- Advances automatically 2.5 seconds after the reference sound ends or fails, leaving visible feedback during the delay.
- Uses the native Fullscreen API when available and a scrollable fixed-viewport immersive layout otherwise, including safe-area padding for mobile devices.
- Keeps **Exercice suivant** available for immediate manual advancement. **Quitter le mode immersif** or leaving native fullscreen cancels pending audio/timers and restores manual controls.

The other two lessons retain manual audio and navigation. Automatic playback never determines correctness: the versioned `choice-ids` and expected grapheme/phoneme data remain authoritative.

## Local browser TTS

- The adapter selects a French voice only when the browser reports `localService=true`, preferring exact `fr-FR` and then another French locale.
- Voice lists are refreshed through `voiceschanged`; playback uses rate `0.85` and can be replayed or cancelled in manual mode.
- If no suitable local voice exists, audio controls are disabled and visible text plus choices remain fully usable. Automatic mode still advances after the same feedback delay.
- No audio plays before the learner activates an audio control or the immersive start button. There is no silent cloud-TTS fallback.

Browser and OS voice implementations vary. Browser verification used a mocked local French voice to check requested text, locale, rate, provenance, and stale-callback isolation; it does not prove pronunciation quality on a learner's device.

## Draft and privacy boundaries

This static draft contains answer keys so the browser can grade local, provisional practice. Anyone who downloads the EDN can read those answers; the file is not an access-control boundary. The app stores no attempts and awards no credits or rankings.

Before publication:

- A French reviewer must approve every mapping, word, prompt, and generated reference answer on representative devices.
- Answer keys must move behind an authorized service, with learners receiving redacted views.
- A small on-device French TTS model must be evaluated if local browser voices are insufficient.
- Generated-audio caching, source-text digests, voice/model versions, retention, and license metadata must be implemented and tested.

## Implementation map

- `docs/packs/french-foundations.edn` — versioned draft curriculum and answer metadata.
- `src/learning/reading.cljc` — localized labels, deterministic choice checks, speech text, and reading metadata validation.
- `src/learning/session.cljc` — versioned exercise selection, answers, scoring, progression, and restart behavior.
- `src/app/tts.cljs` — local-voice selection, voice loading, playback, and unsupported states.
- `src/app/core.cljs` — pack loading and the mobile-first Reagent lesson player.
