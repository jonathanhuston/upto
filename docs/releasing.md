# Releasing

Version 0.1.0 was tagged `v0.1.0` and pushed on 7 December 2026, and has a release entry on
GitHub. Nothing is on Clojars. Each step that leaves this machine is Jonathan's call.

The steps below are written for 0.1.0; for a later version change the numbers.

## Before any release

1. The tests pass on all three platforms (commands in the README under Development).
2. `version` in `build.clj` and the heading in `CHANGELOG.md` say the version being released.
3. Everything is committed on `main`.

## First release, from GitHub

1. Push `main` to <https://github.com/jonathanhuston/upto>. The coordinates
   `io.github.jonathanhuston/upto` depend on that account and repository name.
2. Tag the release and push the tag:

   ```bash
   git tag -a v0.1.0 -m "upto 0.1.0"
   ```

   ```bash
   git push origin v0.1.0
   ```

3. Get the short commit id of the tag:

   ```bash
   git rev-parse --short=7 v0.1.0^{commit}
   ```

4. In `README.md`, under Installing, put in the new tag and that id, and in `CHANGELOG.md` give
   the release its date. Commit and push. The tag stays where it is: the README of the tagged
   commit cannot contain its own id.
5. Create the release entry on GitHub, with the changelog's section for this version and the
   install line as its notes:

   ```bash
   gh release create v0.1.0 --verify-tag --title "upto 0.1.0" --notes-file notes.md
   ```

6. Check it from an empty folder:

   ```bash
   clojure -Sdeps '{:deps {io.github.jonathanhuston/upto {:git/tag "v0.1.0" :git/sha "SHA"}}}' -M -e "(require '[upto.core :as u]) (prn (u/scan-all \"banana\" [i (u/find \"an\")] i))"
   ```

   It should print `(1 3)`.

## Clojars, if wanted

Checked against <https://clojure-doc.org/articles/ecosystem/libraries_authoring> on
7 December 2026.

1. Sign in to Clojars through GitHub. That verifies the group `io.github.jonathanhuston`
   automatically.
2. Create a deploy token on Clojars. It is used in place of a password and goes nowhere but an
   environment variable at deploy time.
3. Build the jar and look at it:

   ```bash
   clojure -Srepro -T:build jar
   ```

4. Deploy, with the Clojars user name and the token in the environment:

   ```bash
   env CLOJARS_USERNAME=<user name> CLOJARS_PASSWORD=<deploy token> clojure -Srepro -T:build deploy
   ```

5. Add the Maven coordinates to the README: `io.github.jonathanhuston/upto {:mvn/version "0.1.0"}`.
   cljdoc builds the API documentation from the Clojars release.
