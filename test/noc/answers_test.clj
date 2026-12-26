(ns noc.answers-test
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [noc.answer-book :as guide]
            [noc.answers :as a]
            [noc.book :as book]
            [noc.math :as m]))

(deftest exercise-coverage
  (let [org (book/original-org)
        qs (guide/prompts org)
        items (guide/entries)]
    (is (= 152 (count qs)))
    (is (= 164 (count items) (count a/by-id)))
    (is (= (set (keys qs)) (set (remove #(str/ends-with? % ".P") (keys a/by-id)))))
    (doseq [[chapter n] (map-indexed vector [10 8 16 17 14 21 14 14 13 14 7 4])]
      (let [file (format "notebooks/ch%02d.clj" chapter)
            expected (conj (mapv #(str chapter "." %) (range 1 (inc n))) (str chapter ".P"))
            embedded (mapcat (comp edn/read-string second)
                             (re-seq #"\(notebook/answers (\[.*?\])\)" (slurp file)))]
        (is (= expected (mapv :id (a/chapters chapter)) (vec embedded)) file)))
    (doseq [{:keys [id question title answer code result]} items]
      (testing id
        (is (every? (complement str/blank?) [question title answer code result]))
        (is (not (re-find #"##(?:NaN|-?Inf)" result)))
        ;; Read back only expressions printed from this project's own compiled forms.
        (binding [*ns* (the-ns 'noc.answers) *read-eval* false m/*rng* (m/seeded 42)]
          (is (= result (a/formatted (eval (read-string code))))))))))

(deftest representative-results
  (is (= 1/221 (a/solve "0.2")))
  (is (= [-1/3 -5/3] (a/solve "1.7")))
  (is (= [0.0 0.0] (a/solve "2.8")))
  (is (= 4 (count (a/solve "3.7"))))
  (is (= [1 3 0] (a/solve "4.13")))
  (is (= [[13 14 1]] (a/solve "5.20")))
  (is (true? (a/solve "6.3")))
  (is (true? (second (a/solve "7.5"))))
  (is (= [48 true] (a/solve "8.2")))
  (is (= (range 1 32) (sort (flatten (a/solve "8.6")))))
  (is (apply not= (a/solve "9.4")))
  (is (= [true "向右"] (a/solve "10.5")))
  (is (= 1 (a/solve "11.1")))
  (is (true? (a/solve "11.3"))))
