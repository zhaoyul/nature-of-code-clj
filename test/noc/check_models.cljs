(ns noc.check-models (:require [noc.registry :as reg] [noc.engine :as engine]))
(defn finite? [v]
  (cond (number? v) (js/Number.isFinite v)
        (map? v) (every? finite? (vals v))
        (coll? v) (every? finite? v)
        :else true))
(defn -main [& _]
  (doseq [spec reg/examples]
    (let [id (:id spec) result (engine/run id 120)]
      (when-not (and (= 120 (get-in result [:state :_frame])) (seq (:scene result)) (finite? result))
        (throw (js/Error. (str "Failed: " id))))))
  (println "CLJS models & scenes passed" (count reg/examples)))
(set! *main-cli-fn* -main)
