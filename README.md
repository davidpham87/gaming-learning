# Gaming Learning

Mobile-first, multi-language reading and mental-arithmetic learning with optional vocal input, user-authored lessons, on-device ML, and separate Three.js games that award credits.

The repository currently contains the CLJC/shadow-cljs starter template. The target architecture is proposed in these documents:

- [Learning and game platform design](docs/learning-platform-design.md)
- [Learning platform schema](docs/learning-platform-schema.md)
- [Implementation plan and requirements traceability](docs/learning-platform-plan.md)

## Development

```bash
clojure -X:test
clojure -M:shadow-cljs compile app
clojure -M:nrepl
```

The design keeps domain logic in shared CLJC, browser adapters in ClojureScript, and authoritative server logic in Clojure. See the implementation plan for the phased delivery and verification gates.
