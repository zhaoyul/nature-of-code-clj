(ns noc.force-lab
  "Sample both textbook models on the JVM. The page only plots their results."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [noc.engine :as engine]
            [noc.registry :as registry]))

(defn samples [id]
  (let [spec (registry/example id)
        env (engine/defaults spec)
        initial (engine/setup spec env)
        y0 (get-in initial [:bodies 0 :position 1])]
    ;; At default gravity the larger body hits the floor on step 28.
    (mapv (fn [{:keys [bodies]}]
            (mapv (fn [{:keys [position velocity mass]}]
                    {:mass mass :dy (- (second position) y0) :vy (second velocity)})
                  bodies))
          (take 28 (iterate #(engine/step spec % env) initial)))))

(defn page []
  (str/replace (slurp (io/resource "force-lab.html"))
               "__SAMPLES__" (json/write-str (mapv samples ["2.2" "2.3"]))))

(defn -main []
  (spit "force-lab.html" (page)))
