(ns upto.node-runner
  "Runs the tests under Node and sets the exit code."
  (:require [cljs.test :as t]
            [upto.core-test]
            [upto.examples-test]
            [upto.properties-test]))

(defmethod t/report [::t/default :end-run-tests] [m]
  (when-not (t/successful? m)
    (set! (.-exitCode js/process) 1)))

(t/run-tests 'upto.core-test 'upto.examples-test 'upto.properties-test)
