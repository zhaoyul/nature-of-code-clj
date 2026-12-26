(ns offline-cells
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [noc.answers :as answers]
            [noc.notebook :as nb]
            [noc.registry :as registry]))

(defn scene [commands & [size]]
  (merge {:kind "scene" :width 640 :height 360 :commands (vec commands)} size))
(defn sketch [id & [config]]
  (let [s (registry/example id)]
    {:kind "sketch" :id id :config (or config {}) :height (:height s 360) :title (:title s)}))

(defn collect [file]
  (binding [*ns* *ns* *read-eval* false]
    (let [source (slurp file)
          lines (vec (str/split-lines source))
          reader (clojure.lang.LineNumberingPushbackReader. (java.io.StringReader. source))]
      (loop [prev 0 cells []]
        (let [form (read reader false ::eof)]
          (if (= ::eof form)
            cells
            (let [end (.getLineNumber reader)
                  block (subvec lines prev (min end (count lines)))
                  intro (take-while #(or (str/blank? %) (str/starts-with? % ";;")) block)
                  notes (str/join "\n" (map #(str/replace % #"^;; ?" "") intro))
                  src (str/join "\n" (drop-while #(str/starts-with? % "^{") (drop (count intro) block)))
                  ns? (and (seq? form) (= 'ns (first form)))
                  value (eval form)
                  display (if (and (map? value) (string? (:kind value)))
                            value {:kind "result" :result (answers/formatted value)})]
              (recur end (cond-> cells
                           (not (str/blank? notes)) (conj {:kind "md" :text notes})
                           (not ns?) (conj (assoc display :source src)))))))))))

(.mkdirs (io/file "target/offline"))
(with-redefs [clerk/md (fn [text] {:kind "md" :text text})
              clerk/table (fn [rows] {:kind "table" :rows (vec rows)})
              clerk/code (fn [code] {:kind "source" :code code})
              nb/links (fn [links] {:kind "links" :links links})
              nb/navigation (fn [links] {:kind "links" :links links})
              nb/force-comparison (fn [] {:kind "lab"})
              nb/scene scene nb/sketch sketch
              nb/answers (fn [ids] {:kind "answers" :ids ids})]
  (doseq [file (sort (.listFiles (io/file "notebooks"))) :when (str/ends-with? (.getName file) ".clj")]
    (println (.getName file))
    (spit (str "target/offline/" (.getName file) ".json") (json/write-str (collect file) :escape-unicode false))))
(shutdown-agents)
