# upto

A small Clojure library that brings the string scanning of the Icon programming language to
Clojure. The library is called `upto`; the folder is still called `icon-scan`.

## State: Stage 4 done, nothing published

The library, its tests, the README and the packaging exist and are committed locally on `main`.
There is no GitHub repository, no tag and no Clojars release. Each of those is Jonathan's call:
prepare, then ask. The steps are in `docs/releasing.md`.

## Layout

- `src/upto/core.cljc`: the whole public API, 20 names, each with a docstring and examples.
- `src/upto/impl.cljc`: the machinery (lazy sequences of results, `bind`, the expansion of the
  binding forms). Not public.
- `resources/clj-kondo.exports/`: the clj-kondo configuration shipped to users.
- `test/upto/core_test.cljc`: unit tests, one group per public name.
- `test/upto/examples.cljc`, `examples_test.cljc`: the README's seven cases as regex, `Matcher`
  and upto, and the tests that they agree.
- `test/upto/properties_test.cljc`: property tests against naive implementations.
- `test/upto/doc_test.clj`: JVM only. Evaluates every example in the docstrings and the README,
  and checks that the README's cases are the same code as `examples.cljc`.
- `test/icon/cases.icn`: the seven cases in Icon, as a check on behaviour.
- `docs/handoff-2026-12-07.md`: the original plan and the rules for the work.
- `docs/prior-art.md`, `docs/stage-1-cases.md`: what exists already, and the comparison that
  decided the API.
- `docs/releasing.md`: how to release.

## Commands

Always pass `-Srepro` to `clojure`.

```bash
clojure -Srepro -M:test
```

```bash
clojure -Srepro -M:test:cljs && node target/cljs/tests.js
```

```bash
bb test
```

```bash
gcon run test/icon/cases.icn
```

```bash
clojure -Srepro -T:build jar
```

Lint with a current clj-kondo; the one installed on this machine is from 2022 and does not know
`parse-long`:

```bash
clojure -Srepro -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version "RELEASE"}}}' -M -m clj-kondo.main --lint src test build.clj
```

## Rules

- Tests pass on the JVM and under Node before every commit. Commit messages end with a
  `Co-Authored-By:` trailer.
- Local commits on `main` are fine. Creating the GitHub repository, pushing, tagging and
  deploying to Clojars are Jonathan's call each time.
- No credentials, tokens or home-directory paths in committed files.
- Original examples only; quote nothing from the Icon book beyond a short attributed phrase.
- Keep it small. A feature no example needs waits. The library must not grow into a parser
  combinator library with grammars and error messages.
- Every public name has a docstring with an example whose value is marked `;; =>`. A change to
  an example case goes in `test/upto/examples.cljc` and in the README, which must match.
- Sequences of results are built one element at a time with `lazy-seq`, never with `map`,
  `mapcat` or `concat`, which compute results ahead.
