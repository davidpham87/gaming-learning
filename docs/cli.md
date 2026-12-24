---
layout: doc
title: CLJC and CLJS CLI
description: Run shared schema validation, redaction, and property-based tests on JVM Clojure and Node ClojureScript.
permalink: /docs/cli/
---

# CLJC and CLJS CLI

The command parser and dispatcher live in `learning.cli` and are shared by JVM Clojure and Node ClojureScript. Platform adapters only read EDN files, print results, and set exit codes.

## Prerequisites

- Java 21
- Clojure CLI
- Node.js 20 or newer
- Project npm dependencies: `npm install`

## Property-based tests

Run the JVM suite:

```bash
clojure -X:test
```

Compile and run the same portable suite on Node:

```bash
clojure -M:cljs:cljs-test:shadow-cljs compile node-test
node target/node/tests.js
```

The explicit aliases are required when invoking shadow-cljs directly through the Clojure CLI. The suites cover valid and invalid schemas, versioned references, registered types, locales, assets, hint timing, ledger invariants, CLI dispatch, and answer-key redaction.

## JVM CLI

```bash
clojure -M:cli version
clojure -M:cli validate test/fixtures/pack.edn
clojure -M:cli view test/fixtures/pack.edn
```

## Node CLI

```bash
clojure -M:cljs:shadow-cljs compile node-cli
node target/node/cli.js version
node target/node/cli.js validate test/fixtures/pack.edn
node target/node/cli.js view test/fixtures/pack.edn
```

## npm workflow

```bash
npm test
npm run build
npm run cli:clj -- validate test/fixtures/pack.edn
npm run cli -- validate test/fixtures/pack.edn
```

`npm run cli` uses the compiled Node adapter; run `npm run build` first. Results are EDN. Exit code `0` means success, `1` means validation failure, and `2` means usage, parsing, or file-I/O failure.

## Validation and redaction

`validate` checks the authoring schema and semantic invariants. The default composition root registers reading and mental-arithmetic exercise types; shared API callers can supply another `:exercise-types` set without changing the core validator.

Validate the playable French draft with:

```bash
clojure -M:cli validate docs/packs/french-foundations.edn
node target/node/cli.js validate docs/packs/french-foundations.edn
```

Reading reference-answer metadata is validated when present so legacy packs remain valid. The French app additionally requires prompt and reference speech text, matching locales, and a declared local audio engine for every exercise in its draft pack.

`view` validates the authoring pack, then constructs a learner view through top-level and exercise allowlists. It removes `:answer-key`, `:grading`, and unknown authoring metadata. The closed `content-pack-view` and `exercise-view` schemas reject unknown top-level fields and answer keys even if a caller constructs a view manually.

Nested `prompt`, `response`, `lessons`, and asset metadata remain open for subject adapters. Before ranked or high-stakes use, each exercise-type adapter must define learner-safe nested schemas so custom fields cannot smuggle answer material into a view.

## JVM and Node parity

CI captures `version`, `validate`, and `view` results from both runtimes for the fixture and French packs, checks French answer-key redaction, and compares parsed EDN values so map printing order does not cause false failures:

```bash
clojure -M:scripts -m compare-edn /tmp/gaming-learning-jvm-view.edn /tmp/gaming-learning-node-view.edn
```

The comparator exits `0` for equal values, `1` for different values, and `2` for usage, file-reading, or EDN-parsing errors. Missing-asset validation errors include the exact content path, including vector indexes.

## Pages build

```bash
npm run build:pages
jekyll build --source docs --destination /tmp/gaming-learning-site
```

`build:pages` removes stale development output before creating the production bundle. The Pages workflow runs this build and Jekyll on pull requests, but deploys only after a push to `main`.
