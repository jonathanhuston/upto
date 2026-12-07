(ns build
  "Build tasks.

    clojure -Srepro -T:build clean
    clojure -Srepro -T:build jar
    clojure -Srepro -T:build deploy   (to Clojars; see docs/releasing.md first)"
  (:require [clojure.tools.build.api :as b]))

(def lib 'io.github.jonathanhuston/upto)
(def version "0.1.0")

(def class-dir "target/classes")
(def jar-file (format "target/%s-%s.jar" (name lib) version))

;; A delay, so that nothing is downloaded until a task needs it.
(def basis (delay (b/create-basis {:project "deps.edn"})))

(def ^:private repository "https://github.com/jonathanhuston/upto")

(defn clean
  "Deletes everything that has been built."
  [_]
  (b/delete {:path "target"}))

(defn jar
  "Builds target/upto-<version>.jar: the source, the clj-kondo configuration
  and a pom."
  [_]
  (b/delete {:path class-dir})
  (b/write-pom {:class-dir class-dir
                :lib       lib
                :version   version
                :basis     @basis
                :src-dirs  ["src"]
                :scm       {:url                 repository
                            :connection          (str "scm:git:" repository ".git")
                            :developerConnection "scm:git:ssh://git@github.com/jonathanhuston/upto.git"
                            :tag                 (str "v" version)}
                :pom-data  [[:description "String scanning in the style of the Icon programming language."]
                            [:url repository]
                            [:licenses
                             [:license
                              [:name "Eclipse Public License 2.0"]
                              [:url "https://www.eclipse.org/legal/epl-2.0/"]]]]})
  (b/copy-dir {:src-dirs ["src" "resources"] :target-dir class-dir})
  (b/jar {:class-dir class-dir :jar-file jar-file})
  (println "Wrote" jar-file))

(defn deploy
  "Deploys the jar to Clojars. Needs CLOJARS_USERNAME and CLOJARS_PASSWORD in
  the environment; the password is a deploy token, never the account's
  password. Run jar first."
  [_]
  ((requiring-resolve 'deps-deploy.deps-deploy/deploy)
   {:installer :remote
    :artifact  jar-file
    :pom-file  (b/pom-path {:lib lib :class-dir class-dir})}))
