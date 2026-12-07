(ns scan.node-runner
  "Runs the spike's tests under Node and sets the exit code."
  (:require [cljs.test :as t]
            [scan.cases-test]))

(defmethod t/report [::t/default :end-run-tests] [m]
  (when-not (t/successful? m)
    (set! (.-exitCode js/process) 1)))

(t/run-tests 'scan.cases-test)
