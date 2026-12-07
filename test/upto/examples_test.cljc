(ns upto.examples-test
  "Each example case: the expected answers, and that every version gives
  them. The Matcher versions exist only on the JVM."
  (:require [clojure.test :refer [deftest is testing]]
            [upto.examples :as ex]))

(defn- agree
  "Checks that every version maps each input to its expected value."
  [versions expectations]
  (doseq [[input expected] expectations
          [label f]        versions]
    (testing (str label " on " (pr-str input))
      (is (= expected (f input))))))

(deftest key-value
  (agree (merge {"regex" ex/kv-regex "upto" ex/kv}
                #?(:clj {"matcher" ex/kv-matcher}))
         {"x = 42"                    ["x" 42]
          "  retries = 42  # default" ["retries" 42]
          "timeout: 30s"              ["timeout" 30]
          "no number here"            nil
          "1234"                      nil
          ""                          nil}))

(deftest every-word
  (agree (merge {"regex" ex/words-regex "upto" ex/words}
                #?(:clj {"matcher" ex/words-matcher}))
         {"It's 10:14, time for tea" ["It" "s" "time" "for" "tea"]
          "one"                      ["one"]
          "  --  42  "               []
          ""                         []}))

(deftest length-prefixed-fields
  (agree (merge {"regex" ex/fields-regex "upto" ex/fields}
                #?(:clj {"matcher" ex/fields-matcher}))
         {"4:spam3:egg"    ["spam" "egg"]
          "0:5:a:b:c1:x"   ["" "a:b:c" "x"]
          "11:hello world" ["hello world"]
          ""               []
          "4:spa"          nil
          "4:spam3"        nil
          "spam"           nil}))

(deftest csv-line
  (agree (merge {"regex" ex/csv-regex "upto" ex/csv}
                #?(:clj {"matcher" ex/csv-matcher}))
         {"a,\"b,c\",\"say \"\"hi\"\"\",,d" ["a" "b,c" "say \"hi\"" "" "d"]
          "a,b,c"                           ["a" "b" "c"]
          ",a,"                             ["" "a" ""]
          "\"\""                            [""]
          "\"\"\"\",x"                      ["\"" "x"]
          ""                                [""]}))

(deftest csv-line-malformed
  ;; The versions part ways on a line that is not CSV. Recorded, not hidden.
  (let [line "\"a\"b,c"]
    (is (= ["a" "c"] (ex/csv-regex line)))
    (is (= ["\"a\"b" "c"] (ex/csv line)))
    #?(:clj (is (nil? (ex/csv-matcher line))))))

(deftest top-level-arguments
  (agree (merge {"regex" ex/args-regex "upto" ex/args}
                #?(:clj {"matcher" ex/args-matcher}))
         {"f(a, g(b, c), d)" ["a" "g(b, c)" "d"]
          "max(1, 2)"        ["1" "2"]
          "f(x)"             ["x"]})
  (testing "two levels of nesting: the regex version cannot follow"
    (let [call     "f(a, g(h(b), c), d)"
          expected ["a" "g(h(b), c)" "d"]]
      (is (= expected (ex/args call)))
      #?(:clj (is (= expected (ex/args-matcher call))))
      (is (= ["a" "g" "h(b)" "c" "d"] (ex/args-regex call)))))
  (testing "unbalanced text fails"
    (is (nil? (ex/args "f(a, g(b, c")))))

(deftest host-and-port
  (agree (merge {"regex" ex/hostport-regex "upto" ex/hostport}
                #?(:clj {"matcher" ex/hostport-matcher}))
         {"fe80::1:8080"   ["fe80::1" 8080]
          "localhost:80"   ["localhost" 80]
          ":443"           ["" 443]
          "localhost"      nil
          "localhost:"     nil
          "localhost:http" nil}))

(deftest date-with-fallback
  (agree (merge {"regex" ex/date-regex "upto" ex/date}
                #?(:clj {"matcher" ex/date-matcher}))
         {"07/12/2026"  [2026 12 7]
          "12/25/2026"  [2026 12 25]
          "7/1/2026"    [2026 1 7]
          "25/13/2026"  nil
          "07/12/26"    nil
          "07/12/20261" nil
          "07-12-2026"  nil}))
