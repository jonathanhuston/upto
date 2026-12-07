(ns upto.core-test
  "Unit tests: one group for each public name in upto.core."
  (:require [clojure.test :refer [deftest is testing]]
            [upto.core :as u]))

;; ---------------------------------------------------------------------------
;; Character sets

(deftest character-sets
  (testing "letters and digits are plain sets"
    (is (= 52 (count u/letters)))
    (is (= 10 (count u/digits)))
    (is (= "x_1" (u/scan "x_1 = 2" [k (u/tab (u/many (into u/letters "_1")))] k))))
  (testing "a set, a predicate, a string and a character all work"
    (is (= "ab" (u/scan "abc" [x (u/tab (u/many #{\a \b}))] x)))
    (is (= "ab" (u/scan "abc" [x (u/tab (u/many #(not= % \c)))] x)))
    (is (= "ab" (u/scan "abc" [x (u/tab (u/many "ba"))] x)))
    (is (= "a" (u/scan "abc" [x (u/tab (u/many \a))] x))))
  (testing "anything else is refused when the step is made"
    (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/many 42)))
    (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/upto nil)))))

;; ---------------------------------------------------------------------------
;; Position steps

(deftest any-test
  (is (= 1 (u/scan "abc" [i (u/any "a")] i)))
  (is (nil? (u/scan "abc" [i (u/any "b")] i)))
  (is (nil? (u/scan "" [i (u/any "a")] i)) "fails at the end of the string")
  (is (= 2 (u/scan "abc" [_ (u/move 1) i (u/any "b")] i)) "counts from the cursor")
  (is (= "abc" (u/scan "abc" [_ (u/any "a") r (u/tab u/end)] r)) "does not move"))

(deftest many-test
  (is (= 3 (u/scan "aab,c" [i (u/many "ab")] i)))
  (is (nil? (u/scan ",aab" [i (u/many "ab")] i)) "an empty run fails")
  (is (= 3 (u/scan "aab" [i (u/many "ab")] i)) "a run may reach the end")
  (is (= [3] (u/scan-all "aab,c" [i (u/many "ab")] i)) "one result, never a shorter run")
  (is (= "aab,c" (u/scan "aab,c" [_ (u/many "ab") r (u/tab u/end)] r)) "does not move"))

(deftest upto-test
  (is (= 1 (u/scan "a,b;c" [i (u/upto ",;")] i)))
  (is (= [1 3] (u/scan-all "a,b;c" [i (u/upto ",;")] i)))
  (is (= [0] (u/scan-all ",a" [i (u/upto ",")] i)) "a character at the cursor counts")
  (is (= [3] (u/scan-all "a,b;c" [_ (u/move 2) i (u/upto ",;")] i)) "looks from the cursor on")
  (is (nil? (u/scan "abc" [i (u/upto ",")] i)))
  (is (= [] (u/scan-all "" [i (u/upto ",")] i))))

(deftest match-test
  (is (= 2 (u/scan "abc" [i (u/match "ab")] i)))
  (is (nil? (u/scan "abc" [i (u/match "bc")] i)) "only at the cursor")
  (is (= 3 (u/scan "abc" [_ (u/move 1) i (u/match "bc")] i)))
  (is (nil? (u/scan "ab" [i (u/match "abc")] i)) "longer than what is left")
  (is (= 0 (u/scan "abc" [i (u/match "")] i)) "the empty string is everywhere"))

(deftest find-test
  (is (= [1 3] (u/scan-all "banana" [i (u/find "an")] i)))
  (is (= [0 1] (u/scan-all "aaa" [i (u/find "aa")] i)) "occurrences may overlap")
  (is (= [3] (u/scan-all "banana" [_ (u/move 2) i (u/find "an")] i)) "looks from the cursor on")
  (is (nil? (u/scan "banana" [i (u/find "x")] i)))
  (is (= [0 1 2] (u/scan-all "ab" [i (u/find "")] i)) "the empty string is at every position"))

(deftest bal-test
  (testing "positions before a character of the set, outside any brackets"
    (is (= [1 7] (u/scan-all "a+(b+c)+d" [i (u/bal "+")] i)))
    (is (= "((2*x)+3)" (u/scan "((2*x)+3)+(5*y)" [x (u/tab (u/bal "+"))] x)))
    (is (= 0 (u/scan "-35" [i (u/bal "-")] i))))
  (testing "other brackets"
    (is (= "[+, [2, 3]]" (u/scan "[+, [2, 3]], [*, [5, 10]]" [x (u/tab (u/bal "," "[" "]"))] x))))
  (testing "all openers count alike, and all closers"
    (is (= 7 (u/scan "([a+b))+c]" [i (u/bal "+" "([" ")]")] i))))
  (testing "a closer in the set is found while nothing is open, and ends the search"
    (is (= [1 10 13] (u/scan-all "a, g(b, c), d), e" [i (u/bal ",)")] i))))
  (testing "a closer with nothing open ends the search"
    (is (= [] (u/scan-all "a)+b" [i (u/bal "+")] i))))
  (testing "a character in both bracket sets opens"
    (is (= [] (u/scan-all "|a|+b" [i (u/bal "+" "|" "|")] i))))
  (testing "nothing balanced, nothing found"
    (is (nil? (u/scan "(a+b" [i (u/bal "+")] i)))))

(deftest end-test
  (is (= 3 (u/scan "abc" [i u/end] i)))
  (is (= 0 (u/scan "" [i u/end] i)))
  (is (= "bc" (u/scan "abc" [_ (u/move 1) r (u/tab u/end)] r))))

(deftest pos-test
  (is (= :at-end (u/scan "ab" [_ (u/move 2) _ (u/pos u/end)] :at-end)))
  (is (nil? (u/scan "ab" [_ (u/move 1) _ (u/pos u/end)] :at-end)))
  (is (= 0 (u/scan "ab" [i (u/pos 0)] i)) "yields the position")
  (is (nil? (u/scan "ab" [_ (u/move 1) _ (u/pos 0)] :at-start)))
  (is (= :on-comma (u/scan "a,b" [_ (u/move 1) _ (u/pos (u/upto ","))] :on-comma))
      "true if the cursor is at any position the step yields")
  (is (nil? (u/scan "ab" [_ (u/pos 7)] :x)) "a number outside the string fails")
  (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/pos "0"))))

;; ---------------------------------------------------------------------------
;; Matching steps

(deftest tab-test
  (testing "to a number"
    (is (= "ab" (u/scan "abcd" [x (u/tab 2)] x)))
    (is (= "" (u/scan "abcd" [x (u/tab 0)] x)))
    (is (= "abcd" (u/scan "abcd" [x (u/tab 4)] x)))
    (is (nil? (u/scan "abcd" [x (u/tab 5)] x)))
    (is (nil? (u/scan "abcd" [x (u/tab -1)] x))))
  (testing "backwards yields the text between, in reading order"
    (is (= ["abc" "bc"] (u/scan "abcd" [a (u/tab 3) b (u/tab 1)] [a b]))))
  (testing "to a position step"
    (is (= ["a" ",b"] (u/scan "a,b" [x (u/tab (u/upto ",")) r (u/tab u/end)] [x r]))))
  (testing "a position bound earlier is a number like any other"
    (is (= ["key" "a=b"] (u/scan "key=a=b" [i (u/upto "=")
                                           k (u/tab i)
                                           v (u/tab u/end)]
                           [k (subs v 1)]))))
  (testing "over a generator, each position is offered in turn"
    (is (= [["a" "b:c"] ["a:b" "c"]]
           (u/scan-all "a:b:c" [l (u/tab (u/upto ":"))
                               _ (u/move 1)
                               r (u/tab u/end)]
             [l r]))))
  (testing "backtracking picks the split that lets the rest succeed"
    (is (= ["a:b" "80"] (u/scan "a:b:80" [host (u/tab (u/upto ":"))
                                         _    (u/move 1)
                                         port (u/tab (u/many u/digits))
                                         _    (u/pos u/end)]
                          [host port]))))
  (testing "a step that yields text is not a position"
    (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/scan "abc" [x (u/tab (u/lit "a"))] x)))
    (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/tab "1")))))

(deftest move-test
  (is (= "ab" (u/scan "abcd" [x (u/move 2)] x)))
  (is (= "" (u/scan "abcd" [x (u/move 0)] x)))
  (is (= ["abc" "bc"] (u/scan "abcd" [a (u/move 3) b (u/move -2)] [a b])))
  (is (nil? (u/scan "abcd" [x (u/move 5)] x)))
  (is (nil? (u/scan "abcd" [x (u/move -1)] x)))
  (is (= "d" (u/scan "abcd" [_ (u/move 3) x (u/move 1)] x))))

(deftest lit-test
  (is (= "ab" (u/scan "abc" [x (u/lit "ab")] x)))
  (is (= "c" (u/scan "abc" [_ (u/lit "ab") r (u/tab u/end)] r)) "moves past it")
  (is (nil? (u/scan "abc" [x (u/lit "b")] x)))
  (is (nil? (u/scan "a" [x (u/lit "ab")] x))))

(deftest re-test
  (testing "the match, or the match and its groups"
    (is (= "0042" (u/scan "id-0042" [_ (u/lit "id-") n (u/re #"[0-9]{4}")] n)))
    (is (= ["10:14" "10" "14"] (u/scan "10:14" [m (u/re #"([0-9]+):([0-9]+)")] m)))
    (is (= ["a" "a" nil] (u/scan "a" [m (u/re #"(a)(b)?")] m))))
  (testing "only at the cursor, and it moves"
    (is (nil? (u/scan "ab12" [n (u/re #"[0-9]+")] n)))
    (is (= ["12" "x"] (u/scan "ab12x" [_ (u/move 2) n (u/re #"[0-9]+") r (u/tab u/end)] [n r]))))
  (testing "an empty match succeeds in place"
    (is (= ["" "abc"] (u/scan "abc" [x (u/re #"z*") r (u/tab u/end)] [x r]))))
  (testing "one result: the engine's choice, never another"
    (is (= ["aaa"] (u/scan-all "aaa" [x (u/re #"a+")] x)))
    (is (nil? (u/scan "aaa" [_ (u/re #"a+") _ (u/lit "a")] :x))))
  (testing "the pattern sees the whole string"
    (is (nil? (u/scan "ab" [_ (u/move 1) x (u/re #"^b")] x)))
    (is (= "a" (u/scan "ab" [x (u/re #"^a")] x)))
    (is (= "b" (u/scan "ab" [_ (u/move 1) x (u/re #"(?<=a)b")] x)))
    (is (= "b" (u/scan "ab" [_ (u/move 1) x (u/re #"b$")] x))))
  (testing "flags are kept"
    (is (= "ABC" (u/scan "ABC" [x (u/re #"(?i)abc")] x))))
  (testing "one step can be used again and again"
    (is (= ["a1" "b2"] (u/scan "a1b2" [xs (u/rep (u/re #"[a-z][0-9]"))] xs)))))

;; ---------------------------------------------------------------------------
;; Combinators

(deftest alt-test
  (is (= "yes" (u/scan "yes" [w (u/alt (u/lit "no") (u/lit "yes"))] w)))
  (is (nil? (u/scan "maybe" [w (u/alt (u/lit "no") (u/lit "yes"))] w)))
  (testing "every result of each step, in order"
    (is (= [1 3 5] (u/scan-all "a,b,c" [i (u/alt (u/upto ",") u/end)] i)))
    (is (= ["ab" "a"] (u/scan-all "ab" [x (u/alt (u/lit "ab") (u/lit "a"))] x))))
  (testing "a later failure moves on to the next alternative"
    (is (= ["a" "b"] (u/scan "ab" [x (u/alt (u/lit "ab") (u/lit "a"))
                                  y (u/lit "b")]
                       [x y]))))
  (testing "no steps, no results"
    (is (nil? (u/scan "a" [_ (u/alt)] :x)))))

(deftest opt-test
  (is (= ["-" "5"] (u/scan "-5" [sign (u/opt (u/lit "-")) n (u/tab (u/many u/digits))] [sign n])))
  (is (= [nil "5"] (u/scan "5" [sign (u/opt (u/lit "-")) n (u/tab (u/many u/digits))] [sign n])))
  (is (= ["-" nil] (u/scan-all "-5" [sign (u/opt (u/lit "-"))] sign))
      "the step first, then nil"))

(deftest rep-test
  (is (= ["a" "a" "a"] (u/scan "aaab" [xs (u/rep (u/lit "a"))] xs)))
  (is (= [] (u/scan "baaa" [xs (u/rep (u/lit "a"))] xs)) "none is a success")
  (is (= "b" (u/scan "aaab" [_ (u/rep (u/lit "a")) r (u/tab u/end)] r)) "the cursor is after the last")
  (testing "it never gives one back"
    (is (nil? (u/scan "aaa" [_ (u/rep (u/lit "a")) _ (u/lit "a")] :x)))
    (is (= [["a" "a" "a"]] (u/scan-all "aaa" [xs (u/rep (u/lit "a"))] xs))))
  (testing "it takes the first result of the step each time"
    (is (= ["a" "b"] (u/scan "a,b,c" [xs (u/rep (u/step [x (u/tab (u/upto ","))
                                                       _ (u/move 1)]
                                                  x))]
                       xs))))
  (testing "a step that succeeds without moving stops the loop"
    (is (= [] (u/scan "abc" [xs (u/rep (u/opt (u/lit "x")))] xs)))
    (is (= ["a"] (u/scan "abc" [xs (u/rep (u/opt (u/lit "a")))] xs)))))

;; ---------------------------------------------------------------------------
;; The binding forms

(deftest step-test
  (testing "a step made of steps"
    (let [word (u/step [_ (u/tab (u/upto u/letters))
                        w (u/tab (u/many u/letters))]
                 w)]
      (is (= ["tea" "please"] (u/scan "-- tea, please" [a word b word] [a b])))))
  (testing "a later step uses an earlier value"
    (let [field (u/step [n (u/tab (u/many u/digits))
                         _ (u/lit ":")
                         w (u/move (parse-long n))]
                  w)]
      (is (= ["spam" "egg"] (u/scan "4:spam3:egg" [fields (u/rep field)] fields)))))
  (testing ":when and :let"
    (let [month (u/step [m (u/tab (u/many u/digits))
                         :let [m (parse-long m)]
                         :when (<= 1 m 12)]
                  m)]
      (is (= 12 (u/scan "12" [m month] m)))
      (is (nil? (u/scan "13" [m month] m)))))
  (testing "destructuring"
    (is (= ["10" "14"] (u/scan "10:14" [[_ h m] (u/re #"([0-9]+):([0-9]+)")] [h m]))))
  (testing "no bindings: the body, in place"
    (is (= [:here "abc"] (u/scan "abc" [x (u/step [] :here) r (u/tab u/end)] [x r]))))
  (testing "no body yields nil"
    (is (= [nil] (u/scan-all "abc" [x (u/step [_ (u/lit "a")])] x))))
  (testing "several body forms: the last is the value"
    (let [seen (atom [])]
      (is (= "a" (u/scan "abc" [x (u/step [a (u/lit "a")] (swap! seen conj a) a)] x)))
      (is (= ["a"] @seen))))
  (testing "a step is a value: it can be passed around and used twice"
    (let [twice (fn [p] (u/step [a p b p] [a b]))]
      (is (= ["a" "a"] (u/scan "aab" [x (twice (u/lit "a"))] x)))))
  #?(:clj
     (testing "malformed bindings are refused when the form is compiled"
       (is (thrown? Exception (macroexpand '(upto.core/step (a b) a))))
       (is (thrown? Exception (macroexpand '(upto.core/step [a] a))))
       (is (thrown? Exception (macroexpand '(upto.core/step [:while true] 1)))))))

(deftest scan-test
  (is (= {"x" 42} (u/scan "x = 42"
                    [_ (u/tab (u/upto u/letters))
                     k (u/tab (u/many u/letters))
                     _ (u/tab (u/upto u/digits))
                     v (u/tab (u/many u/digits))]
                    {k (parse-long v)})))
  (is (nil? (u/scan "x = ?" [_ (u/tab (u/upto u/digits))] :found)))
  (testing "starts at the beginning and need not reach the end"
    (is (= "a" (u/scan "abc" [x (u/move 1)] x))))
  (testing "the first way that works"
    (is (= 1 (u/scan "banana" [i (u/find "an")] i))))
  (testing "scans nest: the body is ordinary code"
    (is (= ["k" ["1" "2"]]
           (u/scan "k=1,2" [k (u/tab (u/upto "="))
                           _ (u/move 1)
                           v (u/tab u/end)]
             [k (u/scan v [a (u/tab (u/upto ","))
                           _ (u/move 1)
                           b (u/tab u/end)]
                  [a b])]))))
  (testing "no bindings"
    (is (= :ok (u/scan "abc" [] :ok))))
  (testing "only a string can be scanned"
    (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/scan nil [x (u/move 1)] x)))
    (is (thrown? #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) (u/scan 42 [x (u/move 1)] x)))))

(deftest scan-all-test
  (is (= [1 3] (u/scan-all "banana" [i (u/find "an")] i)))
  (is (= [] (u/scan-all "banana" [i (u/find "x")] i)))
  (testing "every combination, the last binding varying fastest"
    (is (= [[1 2] [1 4] [3 4]]
           (u/scan-all "a,b,c" [i (u/upto ",")
                               _ (u/tab i)
                               _ (u/move 1)
                               j (u/alt (u/upto ",") u/end)
                               :let [j (dec j)]]
             [i j]))))
  (testing ":when filters"
    (is (= [3] (u/scan-all "a,b,c" [i (u/upto ",") :when (> i 1)] i)))))

;; ---------------------------------------------------------------------------
;; Laziness and long inputs

(deftest first-result-does-no-extra-work
  (let [looked (atom 0)
        vowel  (fn [ch] (swap! looked inc) (contains? (set "aeiou") ch))]
    (is (= "b" (u/scan "banana" [x (u/tab (u/upto vowel))] x)))
    (is (= 2 @looked) "looked at b and a, and no further")))

(deftest scan-all-is-lazy
  (let [bodies  (atom 0)
        results (u/scan-all "a,b,c,d,e" [i (u/upto ",")] (do (swap! bodies inc) i))]
    (is (= 0 @bodies) "nothing happens until a result is asked for")
    (is (= 1 (first results)))
    (is (= 1 @bodies) "one result asked for, one body run")
    (is (= [1 3 5 7] results))
    (is (= 4 @bodies))))

(deftest long-inputs
  (let [n 100000]
    (testing "rep is a loop"
      (is (= n (count (u/scan (apply str (repeat n "ab "))
                        [ws (u/rep (u/step [_ (u/tab (u/upto u/letters))
                                            w (u/tab (u/many u/letters))]
                                     w))]
                        ws)))))
    (testing "a generator may fail very many times"
      (is (nil? (u/scan (apply str (repeat n "a:"))
                  [_ (u/upto ":")
                   _ (u/lit "!")]
                  :found))))
    (testing "a generator may succeed very many times"
      (is (= n (count (u/scan-all (apply str (repeat n "a:")) [i (u/upto ":")] i)))))
    (testing "a run may be very long"
      (is (= n (u/scan (apply str (repeat n "a")) [i (u/many "a")] i))))))
