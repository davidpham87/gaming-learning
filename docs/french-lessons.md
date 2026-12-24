---
layout: doc
title: French lessons
description: Playable draft French letter-sound lessons with local browser TTS and mobile-first fallbacks.
permalink: /docs/french-lessons/
---

# French lessons

The webapp now includes a playable `fr-FR` draft with three lessons and 42 exercises:

1. **Les 36 sons du français** — 36 foundation exercises covering 20 consonants, 12 oral vowels, and 4 nasal vowels, with upper- and lowercase graphemes and whole-word examples.
2. **Mots courts avec « oi »** — intermediate work with `moi`, `toi`, and `roi`.
3. **Mots avec « ou », « ain » et « eau »** — intermediate work with `jour`, `pain`, and `beau`.

Every target sound is taught before it appears in a short word or sound sequence. Lessons are untimed and use large touch-friendly choices. The session engine follows versioned exercise references, scores deterministic answers, applies each lesson's `required-correct` rule, and restarts the current lesson without losing the selected lesson index.

## Sound inventory

The foundation uses a common 36-phoneme classroom inventory; it is not a universal count for every French accent:

- **20 consonants:** `/p/` (papa), `/b/` (bébé), `/t/` (tulipe), `/d/` (dune), `/k/` (cas), `/ɡ/` (gare), `/f/` (famille), `/v/` (vallée), `/s/` (salut), `/z/` (zèbre), `/ʃ/` (chat), `/ʒ/` (jour), `/m/` (maman), `/n/` (non), `/ɲ/` (gnome), `/l/` (lune), `/ʁ/` (rouge), `/j/` (yeux), `/w/` (week-end), and `/ɥ/` (huit).
- **12 oral vowels:** `/i/` (ici), `/y/` (lune), `/u/` (jou), `/e/` (été), `/ø/` (peu), `/o/` (beau), `/ə/` (le), `/ɛ/` (père), `/œ/` (peur), `/ɔ/` (porte), `/a/` (papa), and `/ɑ/` (pâte).
- **4 nasal vowels:** `/ɛ̃/` (pain), `/ɑ̃/` (ange), `/ɔ̃/` (nom), and `/œ̃/` (brun).

`/w/` and `/ɥ/` are glides. The foundation teaches `/w/` with `week-end`. In `moi`, `oi` represents the sequence `/w/` + `/a/`; in `huit`, `ui` represents `/ɥ/` + `/i/`. These sequences are not counted as additional phonemes. The later `oi` word lesson combines the previously taught `/w/` and `/a/` into the complete `/wa/` sequence.

The `/a/`–`/ɑ/` and `/ɛ̃/`–`/œ̃/` distinctions vary by accent, and `/ə/` is often elided in rapid speech. These cases are marked in the pack as draft metadata. Audio uses natural words because isolated consonants and glides cannot be pronounced without a supporting vowel. Consonant prompts say **“Écoute le premier son de …”** and vowel prompts say **“Écoute la voyelle de/d’…”**, with elision where required, so the target is explicit in both modes.

## Run and validate

```bash
clojure -M:cli validate docs/packs/french-foundations.edn
npm test
npm run build:pages
jekyll build --source docs --destination /tmp/gaming-learning-site
```

The versioned source pack is `docs/packs/french-foundations.edn`. Generic pack validation checks identities, references, locales, choices, and assets. Reading validation also checks prompt/reference speech text, locale matching, and declared audio engines. The app requires reference answers for this pack; legacy packs without that optional metadata remain valid.

## Immersive first lesson

**Les 36 sons du français** offers **Commencer en plein écran**. This initial gesture is required by browser fullscreen and audio policies. Its immersive layout is intentionally minimal:

- **Lettres** shows only the lower/uppercase grapheme and the phoneme answers. Activating the grapheme replays the word.
- **Son** hides the grapheme, plays the positioned audio cue, and asks for the matching lower/uppercase grapheme. A replay icon remains available.
- Only essential mode, replay, next, restart, and exit icons supplement the learning content. Verbose instructions, metadata, draft notices, and visual feedback paragraphs are hidden; screen-reader status text remains available.
- Leaving immersive mode restores the full standard manual view and the letter mode. Sound mode is disabled when no suitable local voice is available.

Once started, the first lesson:

- Automatically speaks every exercise prompt and each reference answer after the learner chooses an answer.
- Advances automatically 2.5 seconds after the reference sound ends or fails, leaving visible feedback during the delay.
- Uses the native Fullscreen API when available and a scrollable fixed-viewport immersive layout otherwise, including safe-area padding for mobile devices.
- Keeps a next-arrow control available for immediate manual advancement. The exit control or leaving native fullscreen cancels pending audio/timers and restores manual controls.

The other two lessons retain manual audio and navigation. Automatic playback never determines correctness: the versioned `choice-ids` and expected grapheme/phoneme data remain authoritative.

## Local browser TTS

- The adapter selects a French voice only when the browser reports `localService=true`, preferring exact `fr-FR` and then another French locale.
- Voice lists are refreshed through `voiceschanged`; playback uses rate `0.85` and can be replayed or cancelled in manual mode.
- If no suitable local voice exists, audio controls are disabled and visible text plus choices remain fully usable. Automatic mode still advances after the same feedback delay.
- No audio plays before the learner activates an audio control or the immersive start button. There is no silent cloud-TTS fallback.

Browser and OS voice implementations vary. Mocked and real local-voice checks verify requested text, locale, rate, provenance, playback events, and stale-callback isolation; neither proves pronunciation quality on a learner's device.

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
