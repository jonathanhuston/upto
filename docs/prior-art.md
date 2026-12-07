# Prior art

Stage 0 reading, 7 December 2026. What each thing does, and what is left for this library.

## What exists

- **Icon** (Griswold and Griswold, *The Icon Programming Language*, third edition, chapters 3
  and 18; checked against Gcon 0.11's scanning reference and by running programs). `s ? expr`
  sets a subject and a position. Analysis functions (`any`, `many`, `match`, `upto`, `find`, `bal`)
  return positions and never move; only `tab` and `move` move, and they return the text passed
  over. `upto`, `find` and `bal` are generators, and `tab` undoes its move when something later
  fails, so the next position is tried. Chapter 18 goes further and builds SNOBOL-style patterns
  (`arb`, `arbno`) out of "matching procedures", which is the parser-combinator idea in Icon's own
  terms.
- **Scout** (davidsantiago/scout, 190 lines, JVM only, last pushed 2017). An immutable scanner:
  string, position, and the last regex match. `scan` matches a regex at the cursor, `scan-until`
  searches ahead, `check` looks without moving. There are no character sets, no generators and no
  backtracking: a failed scan returns the same scanner without match data, and the caller tests
  for that.
- **Ruby's `StringScanner`**. The same model as Scout but mutable: a string, a byte position and
  the last match. `scan`, `skip`, `check` at the cursor; `scan_until` and relatives ahead; one
  attempt per call, no way to ask for the next alternative.
- **Kern, Parsatron, Parsesso**. Parsec-style combinators. All three already have a binding form
  in which a later parser uses an earlier value: Kern's `bind`, Parsatron's `let->>`, Parsesso's
  `p/for`. Parsatron's README uses a length-prefixed example. Parsesso (last pushed 2025) runs on
  the JVM, ClojureScript and Babashka. They produce one result and commit to a choice unless told
  to try again (`attempt`, `<:>`, `p/maybe`); they are built around tokens, error messages and
  grammars.
- **Instaparse**. A written grammar in, a parse tree out. A different job.
- **Regex and `Matcher`**. Regex backtracks, but only inside one pattern, and cannot use a matched
  value to decide what comes next. `Matcher` adds a cursor (`region`, `lookingAt`, `usePattern`)
  at the cost of index arithmetic.

## What is left

Less than the handoff assumed. Two things it listed as new are not: values bound to names that
later steps use, and one source for three platforms. Parsesso has both.

What no Clojure library has:

1. **Icon's vocabulary**: character sets as plain predicates, and positions as ordinary values
   that a step produces and another consumes (`upto`, `many`, `find`, then `tab`).
2. **Generators with backtracking by default**: `tab(upto(":"))` offers every colon, and whatever
   follows chooses. In the Parsec family that has to be requested and arranged by hand.
3. **`bal`**: balanced text in one call.
4. **Smallness**: a few hundred lines with no notion of tokens, grammars or error reporting.

The mechanics underneath are a parser-combinator core (Wadler's list of successes). The README
should say so plainly: this is Icon's scanning vocabulary on that core, kept deliberately small,
for lines of text and not for languages.

The seven cases were not written in Parsesso. If the decision turns on how it compares, that is
the next thing to do.
