(ns noc.answer-book
  "Offline companion generated from the translation and executable solutions."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [noc.answers :as a]
            [noc.book :as book]
            [noc.registry :as registry]))

(defn prompts [org]
  ;; The three headings containing ranges in chapter 9 are followed by numbered bullets.
  (let [items (concat
               (re-seq #"(?m)^\*+ 练习 (\d+\.\d+)\n(?:\n|:.*\n)*([^\n]+)" org)
               (re-seq #"(?m)^- (9\.\d+): (.+)$" org))]
    (into {} (for [[_ id text] items] [id (str/replace text #"[=*]" "")]))))

(def clarifications
  {"0.1" "创建一个更倾向于向下和向右移动的随机游走者。"
   "3.13" "补全弹簧的长度约束。超出允许区间时把重物移回边界并将速度清零。"
   "4.13" "怎样让 addParticle 一次生成指定数量的粒子，省略数量时只生成一个？"
   "1.4" "实现向量限长方法。只在模长超过上限时缩短，保持方向不变。"
   "1.7" "令 v = (1,5)，u = 2v，w = v − u，最后把 w 除以 3。如何避免意外改动 v？"
   "1.8" "让吸引鼠标的加速度随距离而变，比较近强远弱与近弱远强。"
   "2.11" "修改吸引子和运动物体的绘制方法，让圆面积正比于质量。"
   "2.14" "给双体示例加入第三个物体。怎样设置初始位置和速度，让它们依次沿同一周期轨道运动？"
   "2.16" "怎样设置星体的初始位置和速度，形成围绕大质量中心旋转的螺旋星系？"
   "3.3" "炮弹出膛时只受一次冲量，之后持续受重力。如何同时模拟出膛后的自旋？"
   "3.15" "让前一个摆的重物成为下一个摆的支点。串联近似与真实双摆有何差别？"
   "6.1" "补全圆形刚体的构造。给定圆心、半径，摩擦系数为 0.5，恢复系数为 0.8。"
   "7.8" "设计一个六边形网格的自动机。怎样确定六个邻居并画出元胞轮廓？"
   "7.9" "把生命游戏改成概率规则。至少四个活邻居时死亡率 80%，至多一个时死亡率 60%。"
   "8.6" "从竖直主干开始，先向右、后向左分枝，共分枝四次。按实际绘制顺序给每根枝条编号。"})

(def projects
  ["设计一只只靠运动就能表现性格的生物。" "只改动加速度，怎样让小虫转向？"
   "加入水流和泥地，比较两种环境中的阻力。" "怎样让生物围绕移动中的质心振荡？"
   "为种群设计竞争、进食、繁殖和死亡规则。" "让生物追逐食物，同时避开危险。"
   "为生物添加骨架和触须，用碰撞事件触发进食。" "怎样让栖息地依据邻域规则再生食物？"
   "让分形植物生长果实，果实如何成为食物？" "设计可遗传的行为权重，怎样判断两个物种能否共存？"
   "预测运动能耗，并把预测转为行为。" "让有限视野中的生物用神经网络决定转向与推力。"])

(defn entries []
  (let [qs (merge (prompts (book/original-org)) clarifications)]
    (vec (for [{:keys [chapter title]} registry/chapters
               {:keys [id] :as item} (a/chapters chapter)]
           (assoc (a/materialize item) :chapter chapter :chapterName title
                  :question (if (str/ends-with? id ".P") (projects chapter)
                                (or (qs id) (throw (ex-info "题干缺失" {:id id})))))))))

(defn -main [& _]
  (let [items (entries)]
    (spit "answers.html"
          (str/replace (slurp (io/resource "answers.html")) "__DATA__"
                       (str/replace (json/write-str items :escape-unicode false) "<" "\\u003c")))
    (println "已生成 answers.html，共" (count items) "条。")))
