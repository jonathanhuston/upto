# icon-scan (working name)

A small Clojure library bringing the string scanning of the Icon programming language to Clojure.
The folder name is a placeholder; the library's name is not settled.

## State: Stage 1 done, waiting on Jonathan

There is no library yet. `spike/` holds a throwaway implementation written to judge the API.

- `docs/handoff-2026-12-07.md`: the plan, the staged process and the rules for the work. Read it
  first. Stop at the end of each stage it marks **stop**.
- `docs/prior-art.md`: Stage 0 reading. What exists and what is left for this library.
- `docs/stage-1-cases.md`: the seven example cases side by side, with verdicts and the decisions
  waiting on Jonathan (style, name, positions, platforms, licence).
- `spike/scan/spike.cljc`: the steps and the binding form (`scan`, `scan-all`, `step`).
- `spike/scan/capture.cljc`: the capture-map style, for comparison.
- `spike/scan/cases.cljc`, `cases_test.cljc`: each case as regex, `Matcher`, binding form and
  capture map, and the tests that they agree.
- `spike/icon/cases.icn`: the same cases in Icon, as a check on behaviour.

## Commands

Always pass `-Srepro` to `clojure`.

```bash
clojure -Srepro -M:test
```

```bash
bb -cp spike -e "(require '[clojure.test :as t] 'scan.cases-test) (let [r (t/run-tests 'scan.cases-test)] (System/exit (if (t/successful? r) 0 1)))"
```

```bash
clojure -Srepro -M:cljs -m cljs.main --target node --output-dir target/cljs --output-to target/cljs/tests.js -c scan.node-runner && node target/cljs/tests.js
```

```bash
gcon run spike/icon/cases.icn
```

## Rules (from the handoff)

- Tests pass on the JVM and under Node before every commit.
- Git on `main`, local only. Creating the GitHub repository, pushing, tagging and deploying are
  Jonathan's call each time.
- No credentials, tokens or home-directory paths in committed files.
- Original examples only; quote nothing from the Icon book beyond a short attributed phrase.
- Keep it small. A feature no example case needs waits.
