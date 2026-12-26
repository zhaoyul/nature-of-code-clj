(ns noc.answers
  "每题一个独立表达式。固定随机种子，避免翻页顺序影响实验。"
  (:require [clojure.edn :as edn]
            [clojure.set :as sets]
            [clojure.pprint :as pp]
            [noc.math :as m]
            [clojure.data.json :as json]
            [noc.chapters.ch09 :as ga]
            [noc.chapters.ch10 :as neural]
            [noc.engine :as engine]
            [noc.learning :as learn]
            [noc.chapters.ch05 :as steer]
            [noc.chapters.ch06 :as phys]
            [noc.chapters.ch07 :as ca]
            [noc.chapters.ch08 :as fractal]))

(defn noise3 [x y t]
  (let [z (m/floor t) u (- t z)
        layer (fn [k] (m/noise (+ x (* 37 k)) (+ y (* 71 k))))]
    (m/lerp (layer z) (layer (inc z)) (* u u (- 3 (* 2 u))))))

(defmacro chapter [& entries]
  (mapv (fn [[id title answer form :as entry]]
          (assert (= 4 (count entry)) id)
          `{:id ~id :title ~title :answer ~answer
            :code ~(binding [pp/*print-right-margin* 68 pp/*print-pprint-dispatch* pp/code-dispatch] (with-out-str (pp/pprint form)))
            :run (fn [] (binding [m/*rng* (m/seeded 42)] ~form))})
        entries))

(def chapters
  [(chapter
    ["0.1" "让游走者偏向右下"
     "向右和向下各占 4 份，向左和向上各占 1 份。屏幕的 y 轴向下，每步的期望位移为 [0.3, 0.3]。重复一千次观察终点。"
     (let [steps [[1 0] [1 0] [1 0] [1 0] [0 1] [0 1] [0 1] [0 1] [-1 0] [0 -1]]]
       (reduce m/v+ [0 0] (repeatedly 1000 (fn [] (m/choose steps)))))]
    ["0.2" "连续抽到两张 A"
     "不放回时，第一张为 A 的概率为 4/52。抽中后只剩 3 张 A 和 51 张牌，所以答案为 1/221，约 0.4525%。若放回则为 1/169。"
     (* 1/13 1/17)]
    ["0.3" "一半时间追随鼠标"
     "每步重新读鼠标坐标。先抛硬币决定是否追踪，再把方向单位化。随机分支也可能靠近鼠标，因此 50% 指追踪分支的概率。"
     (let [p [3 4] mouse [9 12]]
       (m/v+ p (if (< (m/random) 0.5) (m/normalize (m/v- mouse p)) (m/random-vector))))]
    ["0.4" "调节高斯喷漆的散布"
     "将滑块值作为标准差 σ，横纵坐标独立采样。色相在 210° 附近波动并环绕到 0–360°。把 σ 从 8 调到 40，色调分布不变，点云会变宽。"
     (let [spray (fn [sd] [(m/gaussian 160 sd)
                           (m/gaussian 90 sd)
                           (mod (m/gaussian 210 15) 360)])]
       (mapv spray [8 8 40 40]))]
    ["0.5" "高斯步长"
     "均匀选方向，再用均值 5、标准差 1 的高斯数控制步长。长度不能为负，负样本重抽，得到截断正态分布。"
     (let [r (first (drop-while neg? (repeatedly (fn [] (m/gaussian 5 1)))))]
       (m/v* (m/random-vector) r))]
    ["0.6" "按平方概率选择步长"
     "均匀抽取 x 和 u，只有 u 小于 x² 才接受 x。归一化后密度为 3x²，平均值为 0.75。乘以 10 后平均步长约 7.5。"
     (letfn
      [(step
         []
         (loop [x (m/random)]
           (if (< (m/random) (* x x)) (* 10 x) (recur (m/random)))))]
       (/ (reduce + (repeatedly 1000 step)) 1000))]
    ["0.7" "用噪声决定增量"
     "两条错开的噪声轨道分别给出横纵增量，映射到 −3 至 3 后累加。噪声接近中点时步子很小，位置不会跳回画布中心。"
     (reduce
      m/v+
      [100 80]
      (for [t (range 0 1 0.02)] (mapv (fn [u] (- (* 6 (m/noise u)) 3)) [t (+ 100 t)])))]
    ["0.8" "改变纹理的方向与粗糙度"
     "每层采样频率翻倍，振幅乘 0.5，最后除以总权重。横向增量比纵向小，纹理沿水平方向拉长。提高高频权重会增加细节。"
     (let [x (* 20 0.01)
           y (* 8 0.06)
           n (/ (reduce + (for [f [1 2 4 8]] (/ (m/noise (* x f) (* y f)) f))) 1.875)]
       [(* 255 n) 80 (* 255 (- 1 n))])]
    ["0.9" "让二维噪声连续演变"
     "固定像素的 x、y，每帧把第三坐标增加 0.01。这里用 noise3 在两张错位噪声切片间平滑插值，近似三维噪声。同一帧的所有像素共用时间。"
     (mapv (fn [t] (noise3 0.2 0.7 t)) [0 0.01 0.02 0.03])]
    ["0.10" "生成地形高度"
     "网格坐标乘空间频率，噪声减去 0.5 再放大为正负高度。逐行连接相邻两行的对应顶点成三角带，低于零的点可涂成水面。"
     (mapv
      (fn [y] (mapv (fn [x] (* 160 (- (m/noise (* x 0.1) (* y 0.1)) 0.5))) (range 3)))
      (range 3))]
    ["0.P" "生态项目 · 水面的小虫"
     "让小虫大多数时间沿缓慢转动的方向前进，每十步左右突然偏航。与每帧随机选方向的版本比较，前者有短而连贯的轨迹。"
     (reduce
      (fn [p i]
        (m/v+
         p
         (if (< (m/random) 0.1)
           (m/random-vector)
           (m/from-angle (* m/tau (m/noise (/ i 50)))))))
      [0 0]
      (range 100))])
   (chapter
    ["1.1" "改用向量游走"
     "位置用二元向量保存，随机抽取一个单位步向量相加。reductions 保留起点和每个途经点，可直接连成轨迹。"
     (vec
      (reductions
       m/v+
       [0 0]
       (repeatedly 4 (fn [] (m/choose [[1 0] [-1 0] [0 1] [0 -1]])))))]
    ["1.2" "把标量草图改为向量"
     "以弹球为例，将 x、y 合成位置，vx、vy 合成速度。一次向量加法完成移动，越界时只翻转对应轴的速度。"
     (let [p [94 50] v [3 2]] (m/bounce (m/v+ p v) v 100 100 5))]
    ["1.3" "让球在立方体中反弹"
     "每轴独立处理，球心限于半径 r 和边长减 r 之间。下面只有 z 轴撞墙，显示时用三个新坐标平移球心。"
     (mapv
      (fn [p v] (let [x (+ p v)] [(m/clamp x 5 95) (if (<= 5 x 95) v (- v))]))
      [20 30 94]
      [1 -2 3])]
    ["1.4" "实现速度上限"
     "先比较模长平方与上限平方，超限才归一化并乘上限。小向量及零向量保持原样。[3,4] 限到 2 后为 [1.2,1.6]。"
     (let [v [3 4] cap 2] (if (> (m/mag-sq v) (* cap cap)) (m/set-mag v cap) v))]
    ["1.5" "按键加速与制动"
     "上键每步增速 0.2，下键每步减速 0.4。限制在 0 到 6，停住后继续制动不会倒车。每步再沿车头方向移动相应距离。"
     (vec
      (reductions
       (fn [v k] (m/clamp (+ v (get {:up 0.2, :down -0.4} k 0)) 0 6))
       0
       [:up :up :down :down]))]
    ["1.6" "用噪声控制加速度"
     "将两条噪声曲线移到零附近，积分得到速度，再用限速后的速度更新位置。相邻样本越接近，转弯越平滑。"
     (let [t 0.2
           a (mapv (fn [u] (* 0.2 (- (m/noise u) 0.5))) [t (+ t 70)])
           v (m/limit (m/v+ [1 0] a) 3)]
       (m/v+ [4 8] v))]
    ["1.7" "保留原向量的运算顺序"
     "p5.js 依次写 let v = createVector(1,5)、let u = p5.Vector.mult(v,2)、let w = p5.Vector.sub(v,u)、w.div(3)。前两次运算保留 v，最终 w = [−1/3, −5/3]。"
     (let [v [1 5] u (m/v* v 2) w (m/v- v u)] (mapv (fn [c] (/ c 3)) w))]
    ["1.8" "随距离变化的吸引力"
     "以指向鼠标的单位向量为方向，强度取 100/max(25,d²)。距离小于 5 时封顶，重合时返回零。改成 0.01d 可得到远处更强的版本。"
     (mapv (fn [d] (m/set-mag d (/ 100 (max 25 (m/mag-sq d))))) [[0 0] [5 0] [10 0]])]
    ["1.P" "生态项目 · 转向的惯性"
     "保留小虫的速度，只让噪声改变加速度。限制最高速度并环绕画布。比较前后两帧方向，惯性会缓和突变。"
     (let [v (m/limit (m/v+ [2 0] [0 0.4]) 2)]
       {:velocity v, :position (m/wrap (m/v+ [319 90] v) 320 180)})])
   (chapter
    ["2.1" "氦气球与阵风"
     "向下重力 0.1，向上浮力 0.16，水平风随时间连续变化。积分后在距顶部一个半径处反射，水平速度保持不变。"
     (let [v (m/v+ [0 -1] [(- (m/noise 0.2) 0.5) -0.06])]
       (m/bounce (m/v+ [80 11] v) v 160 120 10))]
    ["2.2" "不改变输入力"
     "用 p5.Vector.div(force, this.mass) 新建加速度，再累加到 this.acceleration。Clojure 的向量运算返回新值，同一份风力可以给多个物体使用。"
     (let [f [4 6]] [(m/v+ [0 1] (m/vdiv f 2)) f])]
    ["2.3" "隐形边界"
     "以离墙 20 像素为缓冲区，向内推力为 0.1×max(0,20−间距)。相对两墙的力取差，纵轴同理。高速时缩小时间步防止穿墙。"
     (let [push (fn [d] (* 0.1 (max 0 (- 20 d))))]
       (mapv (fn [x] (- (push x) (push (- 100 x)))) [2 50 98]))]
    ["2.4" "圆缘触墙"
     "预测圆心，越过宽度减半径时将其拉回并令水平速度为负。左侧则取正，纵轴同理。接触时仅反射朝墙分量，避免反复翻转。"
     (let [x 90 v 5 r 5 w 100]
       [(m/clamp (+ x v) r (- w r))
        (cond (>= (+ x v) (- w r)) (- (abs v)) (<= (+ x v) r) (abs v) :else v)])]
    ["2.5" "鼠标风扇"
     "从鼠标指向物体，距离越远风越弱。最大推力设为 2，距离 100 时减半，重合时方向为零。"
     (let [d (m/v- [100 80] [40 0])] (m/set-mag d (/ 2 (+ 1 (/ (m/mag d) 100)))))]
    ["2.6" "两物体的摩擦"
     "将 μ 和质量存入各自物体。水平面上摩擦力取反向 μmg，单步不超过动量大小。除以质量后，同 μ 的物体减速一样快。"
     (mapv
      (fn [[mass mu]] (m/limit (m/set-mag [2 0] (* -1 mu mass 0.1)) (* mass 2)))
      [[2 0.3] [4 0.5]])]
    ["2.7" "鼠标投掷"
     "拖动时让球跟随指针，保存最近两次带时间的位置。释放时用位移除以帧差并限速，随后恢复重力，不能每帧重复施加投掷速度。"
     (m/limit (m/vdiv (m/v- [58 32] [40 44]) 2) 12)]
    ["2.8" "阻力不能把物体弹出水面"
     "阻力大小随入水速度平方增加。把力限制在 m|v|/Δt，或把阻力引起的速度变化限制在 |v|。下例即使阻力很大也只会停下。"
     (let [v [0 8]
           mass 2
           dt 0.5
           drag (m/set-mag v (* -4 (m/mag-sq v)))
           dv (m/v* drag (/ dt mass))]
       (m/v+ v (m/limit dv (m/mag v))))]
    ["2.9" "迎水宽度"
     "二维盒子竖直下沉时以水平边长作为单位厚度下的迎水面积。令密度和系数都为 1，相同速度下宽度翻倍，阻力也翻倍。"
     (mapv (fn [w] (* 0.5 w 3 3)) [10 20])]
    ["2.10" "升力方向"
     "屏幕 y 向下。向右飞时把速度旋转 −90° 得向上方向，再乘与速率平方成正比的大小。用点积为零检验垂直性。"
     (let [[x y :as v] [4 0] lift (m/set-mag [y (- x)] (* 0.1 (m/mag-sq v)))]
       [lift (m/dot v lift)])]
    ["2.11" "面积代表质量"
     "两类圆统一用直径 2√m，面积就是 πm。若面密度为 ρ，则直径应为 2√(m/(πρ))。质量变成四倍，直径只翻倍。"
     (mapv (fn [mass] (* 2 (m/sqrt mass))) [1 4 9])]
    ["2.12" "多个隐藏的引力源"
     "每个运动者先把各引力源产生的加速度相加，再统一积分。隐藏引力源，给背景加低透明度蒙层保留尾迹。对称放置时中点合力为零。"
     (reduce
      m/v+
      [0 0]
      (for [p [[-10 0] [10 0]]] (m/set-mag p (/ 50 (max 1 (m/mag-sq p))))))]
    ["2.13" "靠近排斥，远离吸引"
     "设 d 指向目标，沿 d 的力取 0.02(|d|−30)。平衡距离为 30，加少量速度阻尼可使系统稳定下来。"
     (mapv (fn [r] (m/set-mag [r 0] (* 0.02 (- r 30)))) [10 30 50])]
    ["2.14" "三体编舞"
     "三个等质量物体均匀放在半径 R 的圆上，速度沿同向切线。取 G=m=1，两份引力的径向合力为 1/(√3 R²)，故 v=√(1/(√3 R))。采用未截断引力和小步长，比较三条轨迹，数值误差会破坏对称。"
     (let [r 10 v (m/sqrt (/ 1 (* (m/sqrt 3) r)))]
       (mapv
        (fn [i]
          (let [u (m/from-angle (* m/tau (/ i 3)))]
            [(m/v* u r) (m/v* (phys/perpendicular u) v)]))
        (range 3)))]
    ["2.15" "互斥但追踪鼠标"
     "对每个物体计算朝鼠标的弱弹性力，加上背离邻居的短程排斥力。排除自身并封顶，所有力读取同一帧的位置。"
     (let [p [10 10]]
       (reduce
        m/v+
        (m/v* (m/v- [30 10] p) 0.02)
        (for
         [q [[12 10] [10 16]] :let [d (m/v- p q)]]
          (m/set-mag d (/ 5 (max 4 (m/mag-sq d)))))))]
    ["2.16" "螺旋星系"
     "用 r=5+2θ 撒点，第二条臂把角度加 π。固定重心，取 GM=100，初速度沿切线、大小 √(GM/r)。内圈更快，保持中心引力的平方反比关系。"
     (mapv
      (fn [a]
        (let [r (+ 5 (* 2 a)) u (m/from-angle a)]
          [(m/v* u r) (m/v* (phys/perpendicular u) (m/sqrt (/ 100 r)))]))
      [0 2 4])]
    ["2.P" "生态项目 · 逆流游动"
     "水阻力取决于相对水流的速度。水流比小虫快时会推着它走，进入泥区后提高阻力系数。两者等速时水阻消失。"
     (let [rel (m/v- [1 0] [3 0])] (m/set-mag rel (* -0.1 (m/mag-sq rel))))])
   (chapter
    ["3.1" "绕中点旋转"
     "局部端点取 ±40，先绕局部原点旋转，再加画布中心。两端的中点始终不动，等价于先平移坐标系再旋转。"
     (mapv (fn [p] (m/v+ [100 80] (m/rotate p (/ m/pi 4)))) [[-40 0] [40 0]])]
    ["3.2" "鼠标控制角加速度"
     "鼠标横坐标映射到正负角加速度，回到中心后每步角速度乘 0.95，小于阈值归零。角度累加新角速度。"
     (let [a (m/map-range 160 0 320 -0.01 0.01) w (* 0.95 (+ 0.2 a))]
       (if (< (abs w) 0.001) 0 w))]
    ["3.3" "炮弹与自旋"
     "发射时将冲量除以质量作为初速度，偏心冲量的叉积除以转动惯量给出初始角速度。飞行期间只累加重力，画一条半径标记自旋。"
     (let [j [12 -8] v (m/vdiv j 2) w (/ (phys/cross [0 1] j) 60)]
       {:v3 (m/v+ v [0 0.6]), :angle3 (* 3 w)})]
    ["3.4" "车头沿速度方向"
     "左右键改变水平加速度，积分后用 atan2(vy,vx) 定向。零速时保留上一次角度，避免停车后跳转。"
     (let [v (m/v+ [0 1] [-0.2 0])] (if (zero? (m/mag-sq v)) 0 (m/heading v)))]
    ["3.5" "从圆变成螺旋"
     "把固定半径改成从零开始的变量。每帧角度加 0.1、半径加 0.5，保留旧点。转满一圈半径增加约 31.4。"
     (mapv (fn [n] (m/v* (m/from-angle (* n 0.1)) (* n 0.5))) [0 10 20])]
    ["3.6" "旋转与推进分离"
     "左右键只改变朝向，按 Z 才沿机头方向增加速度。松开按键后保留惯性，越界环绕。转身时航向不会瞬间跟着变。"
     (let [theta (+ 0 0.08) v (m/v+ [0 1] (m/v* (m/from-angle theta) 0.2))]
       [theta v (m/wrap (m/v+ [30 179] v) 320 180)])]
    ["3.7" "悬挂重物"
     "把正弦值从 [−1,1] 映射到高度 [60,140]，另一端固定在顶部。周期 120 步，30 步到最低点，90 步到最高点。"
     (mapv (fn [t] (m/map-range (m/sin (* m/tau (/ t 120))) -1 1 60 140)) [0 30 60 90])]
    ["3.8" "振荡器组成虫腿"
     "三对腿沿躯干排列，相邻腿相差 π，左右镜像腿也错半个周期。每条腿尖沿椭圆运动，把根部连到腿尖。"
     (vec
      (for
       [i (range 3) s [-1 1] :let [a (+ 0.5 (* i m/pi) (if (neg? s) m/pi 0))]]
        [(+ (* 15 i) (* 6 (m/cos a))) (* s (+ 12 (* 4 (m/sin a))))]))]
    ["3.9" "振荡器角加速度"
     "每个方向分别更新角速度和相位。恒定正角加速度会逐渐缩短周期，限制角速度可避免每步跨过过多相位。"
     (let [w (m/limit (m/v+ [0.1 0.2] [0.01 -0.02]) 0.5)] (m/v+ [1 2] w))]
    ["3.10" "噪声波"
     "把横坐标乘频率再加时间偏移，采样噪声并映射到中心线两侧。增加偏移会让纹理向左移动。"
     (mapv (fn [x] (m/map-range (m/noise (+ 0.4 (* 0.03 x))) 0 1 60 140)) (range 0 40 8))]
    ["3.11" "封装两条波"
     "用闭包保存振幅和波长。按 x 递增顺序把每组点连成折线，波长较短的一组在同样距离内完成更多周期。"
     (letfn
      [(wave [a l] (fn [x] [x (* a (m/sin (* m/tau (/ x l))))]))]
       (mapv (fn [f] (mapv f [0 10 20 30])) [(wave 20 80) (wave 10 40)]))]
    ["3.12" "在同一位置叠波"
     "先把各波相对中线的偏移相加，最后只加一次中线。两列等幅反相波会抵消。"
     (let [x 10]
       (+ 100 (* 20 (m/sin (* m/tau (/ x 80)))) (* 10 (m/sin (* m/tau (/ x 40))))))]
    ["3.13" "限制弹簧长度"
     "从锚点指向重物，越界才把相对向量缩到最近允许长度，再加回锚点并清零速度。重合时指定一个备用方向。"
     (let [a [10 0] p [90 0] d (m/v- p a) r (m/mag d)]
       (if (<= 20 r 60)
         [p [1 0]]
         [(m/v+ a (m/set-mag (if (zero? r) [1 0] d) (m/clamp r 20 60))) [0 0]]))]
    ["3.14" "活动端点的弹簧"
     "用节点编号对保存连接。每根弹簧给两端施加等大反向的力，先汇总再积分。下例总内力为零。"
     (let [d (m/v- [30 0] [5 0]) f (m/set-mag d (* 0.2 (- (m/mag d) 15)))]
       [f (m/v* f -1)])]
    ["3.15" "串联两个摆"
     "分别以 −g sinθ/L 更新角速度，再更新角度。第二段从第一段末端出发。此近似忽略下摆对上摆的反作用，不能用来验证真实双摆能量守恒。"
     (reduce
      (fn [p [a l]]
        (let [b (- a (* (/ 0.4 l) (m/sin a)))]
          (m/v+ p (m/v* [(m/sin b) (m/cos b)] l))))
      [100 0]
      [[0.4 60] [-0.6 40]])]
    ["3.16" "斜面法向力"
     "坡面与水平夹角为 θ，重力在法线方向的投影大小为 mg cosθ。没有垂直坡面的加速度时，支持力大小相同、方向相反。水平时等于重力。"
     (* 10 (m/cos (/ m/pi 6)))]
    ["3.17" "箱子沿斜坡滑动"
     "静止时先比较 tanθ 和静摩擦系数。超过阈值才起滑，下滑加速度为 g(sinθ−μk cosθ)。上滑时摩擦力方向相反。"
     (let [a (/ m/pi 6)]
       (if (<= (m/sin a) (* 0.4 (m/cos a))) 0 (* 9.8 (- (m/sin a) (* 0.3 (m/cos a))))))]
    ["3.P" "生态项目 · 摆尾"
     "让小虫的质心继续沿水流移动，在垂直于速度的方向叠加正弦偏移。只把偏移用于显示，避免把摆动误当成下一步速度。"
     (m/v+ [30 50] (m/set-mag (phys/perpendicular [2 1]) (* 4 (m/sin 1.2))))])
   (chapter
    ["4.1" "封装粒子的一帧"
     "顺序为累加力、更新速度与位置、扣寿命、生成绘图命令。统一入口避免漏调用，但若直接画图就难以单测。这里返回新状态和图元。"
     (let [v (m/v+ [1 0] [0 0.1]) p (m/v+ [4 2] v)]
       [{:p p, :v v, :life (dec 100)} [:circle (first p) (second p) 4]])]
    ["4.2" "让旋转可见"
     "每步给角度加角速度，把三角形三个局部顶点旋转再平移。圆形绕自身中心旋转没有方向标记，三角形尖端可以清楚显示转角。"
     (mapv (fn [p] (m/v+ [50 50] (m/rotate p (* 8 0.1)))) [[8 0] [-4 3] [-4 -3]])]
    ["4.3" "移动发射器"
     "先按鼠标或运动方程更新发射源。出生时把当时的位置存入粒子，之后粒子独立积分，旧粒子就能留下尾迹。"
     (let [origins (reductions m/v+ [0 0] [[2 0] [2 1] [2 2]])]
       (mapv (fn [p] {:p p, :v [0 -1]}) origins))]
    ["4.4" "尾喷粒子"
     "仅在推进时生成粒子。喷口在机头反方向 12 像素处，喷气速度是飞船速度减去朝向向量乘喷速。叠加小角度扰动可形成锥形尾焰。"
     (let [u (m/from-angle 0)]
       {:p (m/v- [80 20] (m/v* u 12)), :v (m/v- [2 0] (m/v* u 5))})]
    ["4.5" "自动回收发射器"
     "每发射一个粒子扣一次配额。逐帧剔除死亡粒子，只有配额耗尽且没有活粒子的系统才删除，防止误删暂时空闲的系统。"
     (filterv
      (fn [{:keys [left live]}] (or (pos? left) (seq live)))
      [{:left 0, :live []} {:left 0, :live [1]} {:left 3, :live []}])]
    ["4.6" "点击碎裂"
     "测试指针是否落在各形状内，只替换被命中的对象。把矩形切成等面积小格，碎片从各格中心朝外飞，再叠加原物体速度。对称碎片的额外动量抵消。"
     (vec
      (for
       [x [-5 5] y [-5 5]]
        {:p (m/v+ [60 60] [x y]), :v (m/v+ [1 0] (m/set-mag [x y] 3))}))]
    ["4.7" "模拟转动"
     "从偏心力得到力矩，除以转动惯量得到角加速度。每帧先更新角速度再加到角度上。力通过质心时角速度保持不变。"
     (let [a (/ (phys/cross [2 0] [0 1]) 10) w (+ 0.1 a)] {:omega w, :angle (+ 0.5 w)})]
    ["4.8" "三类粒子"
     "共享位置、寿命和积分函数，按类型分派加速度和外形。雨滴下落，火星上升，尘埃随风横移。添加第四类时只需增加一项描述。"
     (mapv
      (fn [[shape a]] [shape (m/v+ [1 0] a)])
      [[:line [0 0.5]] [:triangle [0 -0.3]] [:dot [0.1 0]]])]
    ["4.9" "统一吸引与排斥"
     "用同一个径向场函数，正强度吸引，负强度排斥。对各场的力求和并限制近距离峰值。若使用类，共用基类只让子类提供有符号强度。"
     (reduce
      m/v+
      [0 0]
      (for
       [[p k] [[[5 0] 10] [[-5 0] -10] [[0 4] 8]]]
        (m/set-mag p (/ k (max 4 (m/mag-sq p))))))]
    ["4.10" "粒子两两影响"
     "每对只算一次。对 i 累加力，对 j 累加反作用力，收集完再更新所有位置。三粒子只有三对，总内力为零。"
     (let [ps [[0 0] [2 0] [0 2]]]
       (reduce
        (fn [fs [i j]]
          (let [f (m/v- (ps i) (ps j))] (-> fs (update i m/v+ f) (update j m/v- f))))
        [[0 0] [0 0] [0 0]]
        [[0 1] [0 2] [1 2]]))]
    ["4.11" "把烟雾变成火焰"
     "复用中心亮、边缘透明的径向纹理。火苗向上加速，随年龄从黄变橙红、尺寸收缩、透明度降低。用加法混合叠亮底部。"
     (mapv
      (fn [t] {:rgba [255 (* 220 (- 1 t)) 12 (* 255 (- 1 t))], :size (* 24 (- 1 t))})
      [0 0.5 1])]
    ["4.12" "共享纹理缓存"
     "初始化时按路径去重并各加载一次。粒子只保存索引，绘制时从共享数组取图片。下例四个粒子只需两个纹理，替换路径为已加载对象即可。"
     (let [images ["texture.png" "emitter.png"]] (mapv images [0 1 1 0]))]
    ["4.13" "一次发射多个粒子"
     "用两个参数个数的函数实现默认值。无数量参数时转到数量为 1 的版本，每次独立构造新粒子。传 0 时不发射。"
     (letfn
      [(add
         ([ps] (add ps 1))
         ([ps n] (into ps (repeatedly n (fn [] {:v (m/random-vector)})))))]
       (mapv count [(add []) (add [] 3) (add [] 0)]))]
    ["4.14" "彩虹与混合方式"
     "用年龄映射色相，先染色再叠加。以下为不透明单通道的归一化结果，依次为加、减、取亮、取暗、差值、排除、正片叠底。加法易饱和，乘法使交叠处变暗，减法要看渲染器是否支持。"
     (let [a 0.7 b 0.4]
       [(min 1 (+ a b))
        (max 0 (- a b))
        (max a b)
        (min a b)
        (abs (- a b))
        (- (+ a b) (* 2 a b))
        (* a b)])]
    ["4.P" "生态项目 · 进食与寿命"
     "把食物分给距离最近的个体，每份食物只能领取一次。每步扣基础代谢，零能量移除，满 20 分裂并平分能量。快虫和慢虫可用不同代谢率。"
     (vec
      (mapcat
       (fn [e] (cond (<= e 0) [] (>= e 20) [(/ e 2) (/ e 2)] :else [e]))
       (map + [1 10 18] [-1 -1 3])))])
   (chapter
    ["5.1" "逃离威胁"
     "把目标指向自己的方向设为期望速度，再减当前速度并限力。不能直接取寻找力的相反数，否则速度修正项也会反号。"
     (m/limit (m/v- (m/set-mag (m/v- [2 0] [9 0]) 4) [1 0]) 0.3)]
    ["5.2" "环境决定速度和转向"
     "令泥泞程度 q 在 0 到 1 之间。用它在干地与泥地两组上限间插值，转向前限制力，积分后再限制速度。"
     (mapv (fn [q] [(m/lerp 6 2 q) (m/lerp 0.4 0.1 q)]) [0 0.5 1])]
    ["5.3" "追逐移动目标"
     "预测步数取距离除以最大速度并封顶，目标位置加上速度乘步数，再向预测点寻找。目标静止时退化为普通寻找。"
     (let [v {:position [0 0], :velocity [1 0]}
           p [20 0]
           n (min 10 (/ (m/distance (:position v) p) 4))]
       (steer/seek v (m/v+ p (m/v* [0 1] n)) 4 0.2))]
    ["5.4" "漫游圆"
     "在当前速度前方放一个圆心，每步微调上一帧的极角，寻找圆周上的目标。保留极角才能得到连续转弯，静止时沿上次朝向放圆。"
     (let [v {:position [0 0], :velocity [2 0]}
           a (+ 0.5 (m/random -0.1 0.1))
           target (m/v+ [30 0] (m/v* (m/from-angle a) 10))]
       (steer/seek v target 3 0.2))]
    ["5.5" "沿圆轨道巡航"
     "期望速度由沿圆周的切向速度和径向纠偏组成。超过半径就向内，距离不足就向外。到达半径时只剩切向分量。"
     (let [r [60 0]
           desired (m/v+
                    (m/set-mag (phys/perpendicular r) 3)
                    (m/set-mag r (* 0.1 (- 50 (m/mag r)))))]
       (m/limit (m/v- desired [0 2]) 0.2))]
    ["5.6" "同心环流场"
     "对每个格点求相对中心的向量 [x,y]，旋转为 [−y,x] 后单位化。与半径点积为零，中心处取零向量。"
     (mapv
      (fn [p] (m/normalize (phys/perpendicular (m/v- p [50 50]))))
      [[70 50] [50 70] [50 50]])]
    ["5.7" "随时间变化的流场"
     "空间坐标决定局部方向，时间作为第三维缓慢递增。将噪声乘 2π 转成单位向量，同一帧所有格点共享时间。"
     (mapv (fn [t] (m/from-angle (* m/tau (noise3 0.2 0.3 t)))) [0 0.1 0.2])]
    ["5.8" "从暗到亮的场"
     "把像素转成亮度，分别求右减左、下减上的中心差分。梯度指向较亮处，反向即可趋暗。平坦区域取零，边缘复制邻近像素。"
     (let [[l r u d] [20 80 40 120]] (m/normalize [(- r l) (- d u)]))]
    ["5.9" "动态夹角"
     "两条射线共用起点，一条跟随鼠标。用 atan2(|叉积|,点积) 得到 0 到 π 的夹角，再换算为度。零向量时隐藏角度。"
     (let [a [1 0] b [-1 1]]
       (when (every? pos? (map m/mag-sq [a b]))
         (* (/ 180 m/pi) (m/atan2 (abs (phys/cross a b)) (m/dot a b)))))]
    ["5.10" "法足是否在线段内"
     "已知点 p 在直线上，若 |ap|+|pb| 超出 |ab| 和容差之和，它就在段外。段外取最近端点，退化线段取唯一端点。"
     (let [a [0 0] b [4 0]]
       (mapv
        (fn [p] (<= (+ (m/distance a p) (m/distance p b)) (+ 1.0E-8 (m/distance a b))))
        [[2 0] [5 0]]))]
    ["5.11" "移动的路径"
     "给每个控制点不同相位，使它沿纵向摆动。先更新所有点，再用同一份路径计算载具的投影目标。也可将每点视为寻找锚点的载具。"
     (let [path (mapv (fn [i] [(* 50 i) (+ 60 (* 12 (m/sin (+ 0.4 i))))]) (range 4))]
       (steer/path-target {:position [20 40], :velocity [1 0]} path))]
    ["5.12" "向过远的邻居聚合"
     "只选感知范围内且超出舒适距离的邻居，求平均位置并向它寻找。空集合返回零力，避免车辆被错误地拉向原点。"
     (let [ps (filterv (fn [p] (< 10 (m/mag p) 60)) [[2 0] [20 10] [40 0]])]
       (if (seq ps)
         (steer/seek
          {:position [0 0], :velocity [1 0]}
          (m/vdiv (reduce m/v+ ps) (count ps))
          4
          0.2)
         [0 0]))]
    ["5.13" "群体跟随路径"
     "分别求跟踪路径的力和短程分离力。路径内只保留分离，路径外合并两力并统一限幅。拥堵时提高分离权重。"
     (let [follow [0.2 0] separate [-0.1 0.2]]
       (m/limit (m/v+ follow (m/v* separate 1.5)) 0.25))]
    ["5.14" "动态行为权重"
     "用正弦互补地调节两种偏好，为每辆车加入固定相位差。两权重之和不变，便于区分策略变化和总推力变化。"
     (mapv (fn [phase] (let [s (m/sin (+ 0.7 phase))] [(+ 1 s) (- 1 s)])) [0 m/pi])]
    ["5.15" "限制对齐视野"
     "先按半径过滤，再比较单位前向与邻居方向的点积。全视角 120° 时阈值为 cos60°。只对通过检查的邻居求平均速度，静止时可保留旧朝向。"
     (filterv
      (fn [d] (and (< 0 (m/mag-sq d) 2500) (>= (m/dot [1 0] (m/normalize d)) 0.5)))
      [[3 1] [-3 0] [10 30]])]
    ["5.16" "让鸟群避开威胁"
     "先合并分离、对齐、凝聚。捕食者进入 40 像素时叠加逃离力，距离越近权重越大。最终限制总力，避免突然超速。"
     (let [d [10 0] flock [0.1 0.1]]
       (m/limit (m/v+ flock (m/set-mag d (- (max 0 (- 1 (/ (m/mag d) 40)))))) 0.3))]
    ["5.17" "横移避让遮挡"
     "将相对位置投到前向和侧向。在前方狭带内才避让，向侧向投影的反方向移动。正前方重合时固定选一侧，防止反复摇摆。"
     (let [u [1 0] n (phys/perpendicular u) d [20 3] side (m/dot d n)]
       (if (and (< 0 (m/dot d u) 40) (< (abs side) 6))
         (m/v* n (if (neg? side) 0.2 -0.2))
         [0 0]))]
    ["5.18" "同时调节五个参数"
     "每个滑块映射到独立非负区间，帧开始时读取同一组参数。也可给每个量使用不同偏移的噪声。下例依次返回分离、凝聚、对齐、最大力和最高速度。"
     (mapv
      (fn [offset cap] (* cap (m/noise (+ 0.4 offset))))
      [0 10 20 30 40]
      [3 2 2 0.5 6])]
    ["5.19" "把鸟群画成流线"
     "保存最近 20 个位置，逐段提高透明度，用速度控制线宽。跨越环绕边界时断开长线。这样能看出运动历史和转弯。"
     (vec
      (for
       [[a b]
        (partition 2 1 [[1 1] [4 2] [8 4] [319 4]])
        :when
        (< (m/distance a b) 20)]
        {:line [a b], :width (* 0.5 (m/distance a b))}))]
    ["5.20" "四叉树邻域查询"
     "每帧用旧位置建树，先查外接正方形，再按半径筛圆。用编号排除自身，重合的不同个体仍保留。与遍历所有点的结果比较。"
     (let [tree (steer/quadtree
                 [[10 10 0] [13 14 1] [15 15 2] [90 90 3]]
                 [0 0 100 100]
                 1)]
       (filterv
        (fn [[x y id]] (and (not= id 0) (<= (m/mag-sq [(- x 10) (- y 10)]) 25)))
        (steer/query-tree tree [5 5 11 11])))]
    ["5.21" "减少临时向量"
     "邻域筛选直接累加两个坐标差的平方，无需开方或分配差向量。只在方向归一化时开方。比较时半径也必须平方。"
     (filterv
      (fn [[x y]] (let [dx (- x 10) dy (- y 10)] (< (+ (* dx dx) (* dy dy)) 100)))
      [[11 13] [20 20]])]
    ["5.P" "生态项目 · 追食与避险"
     "预测食物位置并寻找，叠加水流和同伴分离。危险进入视野时提高逃离权重。用相同初始状态比较进食量和被捕次数。"
     (m/limit (m/v+ [0.2 0] [0.02 0] [0 0.1] (m/v* [-0.2 0] 2)) 0.3)])
   (chapter
    ["6.1" "圆形刚体"
     "原题填 Bodies.circle(x, y, radius, {friction: 0.5, restitution: 0.8})，再加入世界。圆形绘制直径为 2r。这里演示等价的形状和材质记录，本地求解器的弹性由世界参数传入，摩擦并非逐物体配置。"
     (let [b (phys/circle-body 1 [40 20] 12 1)]
       {:shape (:shapes b), :friction 0.5, :restitution 0.8})]
    ["6.2" "三个静态边界"
     "底边和左右侧壁分别创建矩形并锁定。用同一刚体的位置和尺寸绘图，动态箱子另设不同编号。静态体的逆质量为零，碰撞时不会被推走。"
     (mapv (fn [b] (select-keys b [:id :position :inv-mass])) (phys/boundaries 320 180))]
    ["6.3" "不规则碰撞体"
     "按轮廓顺序给出局部凸多边形顶点，用与绘图相同的刚体变换做碰撞检测。凹多边形先分解为凸片。下面的梯形与地面相交。"
     (let [a (phys/polygon-body 1 [50 90] [[-8 -6] [6 -6] [10 8] [-10 8]] 1)
           b (phys/static-body (phys/box-body 2 [50 100] 100 10 1))]
       (boolean (phys/collision a b)))]
    ["6.4" "复合刚体与关节"
     "用横杆和两个等质量端球组成哑铃，两球关于质心对称。复合体共享一个姿态，部件夹角不变。拆成独立刚体用转轴连接，受力后允许相对转动。"
     (let [parts [(phys/rectangle 40 4)
                  {:type :circle, :offset [-20 0], :radius 6}
                  {:type :circle, :offset [20 0], :radius 6}]]
       (count (:shapes (phys/compound-body 1 [80 80] parts 3))))]
    ["6.5" "约束桥梁"
     "半径 5 的节点间隔 10，锁住首尾，每相邻两点连一根原长 10 的约束。重力下迭代求解。降低刚度会增大下垂，若缝隙过大则缩小间距或加桥板。"
     (let [nodes (mapv
                  (fn [i] (phys/particle i [(* 10 i) 30] (contains? #{0 10} i)))
                  (range 11))
           links (mapv (fn [i] (phys/spring i (inc i) 10 0.9)) (range 10))]
       [(count nodes) (count links) (mapv :id (filter :locked? nodes))])]
    ["6.6" "两节机械臂"
     "固定基座，第一段末端作为第二段的转轴，局部锚点分别距两杆中心半个杆长。第二杆的世界角为两角之和。改变杆长时同步更新锚点偏移。"
     (let [a (/ m/pi 6) joint (m/v* (m/from-angle a) 40)]
       [joint (m/v+ joint (m/v* (m/from-angle (+ a (/ m/pi 3))) 25))])]
    ["6.7" "偏心引力"
     "对每个刚体求指向鼠标的力。相对质心的施力点为 r，力矩为 r×F。质心施力只有平移，换到两侧可观察到相反旋转。"
     (let [f (m/set-mag (m/v- [100 50] [20 50]) 2)]
       (mapv (fn [r] (phys/cross r f)) [[0 0] [0 5] [0 -5]]))]
    ["6.8" "持续接触与分离"
     "用排序后的编号对记录接触。新旧集合的交集保持亮色，旧集合减新集合触发褪色，新集合减旧集合触发闪烁。存在其他接触时不要提早熄灭。"
     (let [old #{[2 3] [1 2]} now #{[1 4] [1 2]}]
       {:active (sets/intersection old now),
        :end (sets/difference old now),
        :start (sets/difference now old)})]
    ["6.9" "碰撞后安全删除"
     "回调只收集发生碰撞的粒子编号，去重后在本步结束时同时过滤物理世界、显示列表与相关约束。需要碎裂时在该阶段追加碎片。"
     (let [dead (set (mapcat identity [[1 2] [2 3]]))]
       {:bodies (filterv (complement dead) [1 2 3 4 5]),
        :links (filterv (fn [pair] (not-any? dead pair)) [[3 4] [4 5]])})]
    ["6.10" "布料网格"
     "按行编号，固定顶行两角。每点只连右侧和下侧，避免重复。3×3 网格有 12 根结构弹簧。沿每格对角加长为间距乘 √2 的弹簧可减少剪切。"
     (vec
      (for
       [y
        (range 3)
        x
        (range 3)
        :let
        [i (+ x (* 3 y))]
        [dx dy]
        [[1 0] [0 1]]
        :when
        (and (< (+ x dx) 3) (< (+ y dy) 3))]
        [i (+ i dx (* 3 dy))]))]
    ["6.11" "可撕裂软体"
     "将八个轮廓点首尾相连并用四根对径弹簧支撑。拖动时临时锁住最近点，释放时同步当前位置与前一位置。长度超过原长 1.8 倍的连接在步末移除。"
     (let [edges (concat
                  (for [i (range 8)] [i (mod (inc i) 8)])
                  (for [i (range 4)] [i (+ i 4)]))]
       [(count edges)
        (filterv (fn [[len rest-len]] (<= len (* 1.8 rest-len))) [[14 10] [19 10]])])]
    ["6.12" "柔软生物骨架"
     "在完全连接的簇中把头部锁到鼠标，其余节点按 Verlet 法加入重力，再多次松弛弹簧。下例头部固定，尾部向原长收缩。移动头部时保留尾部惯性。"
     (let [nodes [(phys/particle 0 [10 10] true) (phys/particle 1 [10 40] false)]]
       (mapv :position (phys/relax-spring nodes (phys/spring 0 1 20 0.7))))]
    ["6.13" "簇间最小距离"
     "用簇内普通弹簧表达同组关系，跨组连接只在距离过小时推开。适合画课程与知识点分组图。把初距从 10 改为 40，超过阈值后两点不会被拉回。"
     (mapv
      :position
      (phys/relax-spring
       [(phys/particle 0 [0 0] false) (phys/particle 1 [10 0] false)]
       (assoc (phys/spring 0 1 20 1) :minimum? true)))]
    ["6.14" "靠近时收缩，离开时展开"
     "按簇中心到吸引子的距离更新目标原长，再叠加节点间最小距离约束。靠近时原长降到 8，远离后恢复到 24。最小距离设为 6 可防止节点重合。"
     (mapv (fn [d] (m/lerp 8 24 (m/clamp (/ d 100) 0 1))) [0 50 200])]
    ["6.P" "生态项目 · 触手与进食"
     "将头部和触须用弹簧串起来，头部沿转向力移动。首次触碰食物才增加能量，步末移除食物及关联弹簧。用接触集合之差避免重复奖励。"
     (let [new-food (sets/difference #{4 3} #{3})] (+ 10 (* 5 (count new-food))))])
   (chapter
    ["7.1" "到底换规则"
     "当前行到达最后一行时清空历史，重置中间单个活细胞。新规则从其余 255 个编号中均匀抽取，保证和上次不同。"
     (let [old 90 rule (mod (+ old 1 (m/random-int 255)) 256)]
       [rule (ca/elementary-next [0 0 1 0 0] rule)])]
    ["7.2" "随机初代"
     "逐格抛硬币生成第一行。比较规则时必须复用同一行，避免把初始差异误当作规则效果。首尾固定为零。"
     (let [row (assoc (vec (repeatedly 11 (fn [] (m/random-int 2)))) 0 0 10 0)]
       [row (ca/elementary-next row 30) (ca/elementary-next row 90)])]
    ["7.3" "用同心圆表现世代"
     "代数决定半径，格子索引决定极角，仅给活细胞画点。每行使用同一角度起点，便于追踪相邻代的分支。"
     (vec
      (for
       [[i alive] (map-indexed vector [1 0 1 1 0 0]) :when (= 1 alive)]
        (m/v* (m/from-angle (* m/tau (/ i 6))) 40)))]
    ["7.4" "滚动历史"
     "用长度固定的队列保存行，删除最早一行并把最新一行追加到底部。长期运行时内存只随窗口容量变化。"
     (let [rows [[0 0 1 0 0] [0 1 0 1 0]]]
       (conj (vec (rest rows)) (ca/elementary-next (peek rows) 90)))]
    ["7.5" "手工设置生命游戏"
     "暂停时按像素坐标除以格宽定位，点击切换 0 和 1。2×2 方块稳定，三连线每两步复原。滑翔机可用 010、001、111，在留足空白的棋盘上四步后沿对角移动一格。"
     (let [b (reduce
              (fn [board p] (assoc-in board p 1))
              (vec (repeat 5 [0 0 0 0 0]))
              [[2 1] [2 2] [2 3]])
           step (fn [x] (ca/life-next x 5 5))]
       [(step b) (= b (step (step b)))])]
    ["7.6" "环绕边界"
     "对行、列分别取模，跳过中心，只从旧棋盘读取八邻域。Clojure 的 mod 能把 −1 正确映射到最后一列。"
     (vec
      (for
       [dy [-1 0 1] dx [-1 0 1] :when (not= [dx dy] [0 0])]
        [(mod dy 4) (mod dx 5)]))]
    ["7.7" "双缓冲"
     "预分配两个等大的数组，每轮从 src 读取并覆盖 dst 的所有格子，交换两个引用。下例用规则 90 展示同样的交换过程，固定边界初始为零。"
     (loop [src (int-array [0 0 1 0 0]) dst (int-array 5) n 2]
       (if (zero? n)
         (vec src)
         (do
           (doseq [i (range 1 4)]
             (aset-int dst i (bit-xor (aget src (dec i)) (aget src (inc i)))))
           (recur dst src (dec n)))))]
    ["7.8" "六边形自动机"
     "轴坐标的邻居是 ±(1,0)、±(0,1)、±(1,−1)。取六个方向上的旧状态之和，恰好两邻居存活则下一代活。绘制六角时每次转 π/3，最后闭合。"
     (let [live #{[1 0] [1 -1]} offsets [[1 0] [-1 0] [0 1] [0 -1] [1 -1] [-1 1]]]
       {:next (= 2 (count (filter live offsets))),
        :corners (mapv (fn [i] (m/v* (m/from-angle (* i (/ m/pi 3))) 10)) (range 6))})]
    ["7.9" "概率生命游戏"
     "活细胞有至少四个邻居时存活概率为 0.2，至多一个时为 0.4，另两种情况必活。死细胞仍只在三邻居时复活。每格独立采样。"
     (letfn
      [(alive?
         [live n]
         (if live (< (m/random) (cond (>= n 4) 0.2 (<= n 1) 0.4 :else 1)) (= n 3)))]
       (mapv alive? [true true true false] [4 1 2 3]))]
    ["7.10" "连续状态规则"
     "用三格均值驱动连续状态。大于 0.5 时增亮 0.1，低于 0.2 时变暗 0.1，其余保持。最后截断到合法区间。"
     (let [v [0.6 0.7 0.9] avg (/ (reduce + v) 3)]
       (m/clamp (+ (second v) (cond (> avg 0.5) 0.1 (< avg 0.2) -0.1 :else 0)) 0 1))]
    ["7.11" "像素即元胞"
     "把颜色表示为 RGB 三元组，新像素取自身与上下左右四邻的逐通道均值。整帧读旧写新，重复后锐利边界会逐渐模糊。"
     (let [pixels [[255 0 0] [0 255 0] [0 0 255] [0 0 0] [0 0 0]]]
       (mapv (fn [s] (/ s 5)) (apply mapv + pixels)))]
    ["7.12" "按寿命着色"
     "记录同一状态连续保持的步数，状态变化时重置为 1。活时加深绿、死时加深蓝。可设连续存活满 8 步强制休眠一代，比较稳定方块是否消失。"
     (let [old 1 age 8 proposed 1 next-state (if (and (= old 1) (>= age 8)) 0 proposed)]
       [next-state (if (= old next-state) (inc age) 1)])]
    ["7.13" "带状态的鸟群"
     "按当前距离重建邻域。周围至少两只警戒鸟就进入警戒，提高分离权重。所有鸟先同步决定状态，再根据新状态转向。"
     (let [neighbors [[10 1] [25 1] [80 1]]
           alarm (count (filter (fn [[d s]] (and (< d 30) (= s 1))) neighbors))]
       (if (>= alarm 2) {:state 1, :separation 3} {:state 0, :separation 1}))]
    ["7.14" "嵌套自动机"
     "外层每格保存一行内层元胞。先演化内部规则 90，再以活细胞占比是否过半决定外层状态。下一轮可据外邻居选择内层规则。"
     (mapv
      (fn [row]
        (let [r (ca/elementary-next row 90)] [r (> (reduce + r) (/ (count r) 2))]))
      [[0 1 0 0 1 0 0] [0 0 0 1 0 0 0]])]
    ["7.P" "生态项目 · 食物再生"
     "把水域划成格子，已被吃掉的位置进入两步冷却。冷却结束且周围至少两格有食物时重新生长。所有格子使用上一帧资源快照。"
     (mapv
      (fn [[cool n]]
        (cond (pos? cool) [:empty (dec cool)] (>= n 2) [:food 0] :else [:empty 0]))
      [[2 4] [0 2] [0 1]])])
   (chapter
    ["8.1" "三叉递归图案"
     "从一条长度 60 的主干开始，每个末端沿原方向和左右各 30° 生出三段，长度减半。深度归零时只画当前段，三次分枝共 40 段。"
     (letfn
      [(branch
         [p a len n]
         (let [q (m/v+ p (m/v* (m/from-angle a) len))]
           (cons
            [p q]
            (when (pos? n)
              (mapcat
               (fn [k] (branch q (+ a (* k (/ m/pi 6))) (/ len 2) (dec n)))
               [-1 0 1])))))]
       (count (branch [0 0] 0 60 3)))]
    ["8.2" "封闭 Koch 雪花"
     "沿屏幕顺时针列出等边三角形三边，保证新尖端一致向外。每轮每边变四段，长度缩为三分之一。第二轮共有 48 段，末点回到起点。"
     (let [a [0 0]
           b [60 0]
           c [30 (* 30 (m/sqrt 3))]
           segs (nth (iterate fractal/koch-generation [[a b] [b c] [c a]]) 2)]
       [(count segs) (= (ffirst segs) (last (last segs)))])]
    ["8.3" "逐段绘制 Koch 曲线"
     "先生成有序线段，每帧只显示前 n 段。不要按 x 排序，回折处会断开。用余数控制重播，包含最后一帧。"
     (let [segs (fractal/koch-lines 3) n (mod 67 (inc (count segs)))]
       (vec (take n segs)))]
    ["8.4" "对象数组表示 Cantor 集"
     "用起点和长度表示一段，每轮只保留左、右三分之一。每一代单独留一行，第二代共有四段，中间三分之一始终空白。"
     (letfn
      [(split [[x len]] (let [s (/ len 3)] [[x s] [(+ x s s) s]]))]
       (vec (nth (iterate (fn [xs] (mapcat split xs)) [[0 81]]) 2)))]
    ["8.5" "Sierpiński 三角形"
     "三边各取中点，只对三个角的子三角递归。深度为零时返回实心三角形。第 3 层有 27 块，面积为原来的 27/64。"
     (letfn
      [(mid [a b] (m/v* (m/v+ a b) 0.5))
       (tri
         [a b c n]
         (if (zero? n)
           [[a b c]]
           (let [u (mid a b) v (mid b c) w (mid c a) k (dec n)]
             (concat (tri a u w k) (tri u b v k) (tri w v c k)))))]
       (count (tri [0 0] [8 0] [4 8] 3)))]
    ["8.6" "给图中的 31 根树枝编号"
     "按先序深度优先。主干为 1，先调用正角度，在屏幕上先走右子树 2–16，再走左子树 17–31。从上到下、每层从左到右读取下面的数组。最先到达的右端叶枝编号 5。"
     (letfn
      [(rows
         [i n]
         (if (zero? n)
           [[i]]
           (let [right (rows (inc i) (dec n))
                 left (rows (+ i (bit-shift-left 1 n)) (dec n))]
             (cons [i] (mapv into left right)))))]
       (vec (reverse (rows 1 4))))]
    ["8.7" "粗干细枝"
     "每深入一层将线宽乘 0.7，下限 0.6。绘制两侧子树都从父级线宽计算，防止后一侧继承前一侧末梢的细线。"
     (mapv (fn [depth] (max 0.6 (* 8 (m/pow 0.7 depth)))) (range 6))]
    ["8.8" "用向量保存树枝"
     "用起点和位移记录枝条，终点是二者之和。下一代从终点出发，把位移旋转并缩短。每次显示一代，只有没有子枝的端点才画叶子。"
     (let [p [50 90] v [0 -30] q (m/v+ p v)]
       (mapv (fn [a] {:start q, :delta (m/v* (m/rotate v a) 0.7)}) [-0.4 0.4]))]
    ["8.9" "噪声风中的树"
     "用固定枝条编号错开噪声坐标，让同一根枝在相邻帧读相邻样本。父枝转动后用新端点计算子枝起点，整棵树就不会散开。"
     (mapv (fn [t] (+ 0.4 (* 0.3 (- (m/noise 7.2 t) 0.5)))) [0 0.02 0.04])]
    ["8.10" "支撑弹簧树"
     "根和近根节点固定，父子间用长度弹簧，祖孙间加斜撑以抵抗折叠。每步保留 97% 的 Verlet 位移，再加重力并迭代松弛。只有长度约束的单链会倒下。"
     (let [ps [(phys/particle 0 [0 0] true)
               (phys/particle 1 [0 -10] true)
               (phys/particle 2 [9 -18] false)]
           links [(phys/spring 1 2 10 0.8) (phys/spring 0 2 18 0.5)]]
       (mapv :position (reduce phys/relax-spring ps links)))]
    ["8.11" "把 L 系统编译为线段"
     "保存当前位置、方向和栈。F 计算终点并追加线段，正负号转向，左括号压入位置和方向，右括号恢复。两侧分支应共享起点。"
     (fractal/turtle-lines "F[+F][-F]F" 10 (/ m/pi 4))]
    ["8.12" "随机改写植物"
     "引入 G 表示移动但不画线。每次遇到 F 独立选择一种分枝规则，只改写上一代字符，避免刚生成的枝再次展开。每条规则的括号必须配对。"
     (apply str (map (fn [c] (if (= c \F) (m/choose ["F[+F]G" "F[-F]F"]) c)) "F+F-F"))]
    ["8.13" "递归写作"
     "用文本代替图形。把一个名词替换成两个带修饰语的同类短语，深度为零时输出叶词。第 n 层有 2ⁿ 个叶词，左右短语保留相同结构。"
     (letfn
      [(story
         [n]
         (if (zero? n) "岛" (let [s (story (dec n))] (str "（晨光中的" s "与暮色中的" s "）"))))]
       (story 2))]
    ["8.P" "生态项目 · 树梢的食物"
     "找出不再是其他枝起点的端点，给每个端点一颗果实。风力越过阈值时把果实转为受重力的粒子，落地后供小虫采食。深度 3 的二叉树有 8 个末端。"
     (let [lines (fractal/tree-lines [0 0] -1.57 30 0.7 0.4 3 false)
           starts (set (map first lines))]
       (count (remove starts (map second lines))))])
   (chapter
    ["9.1" "随机拼出 cat"
     "均匀生成三个小写字母，一次命中率为 1/17576，平均等待 17576 次。下面返回固定种子的实测尝试数，REPL 中用 time 包住表达式可测耗时。把三个字母索引映射成色相、半径、角度即可生成图案。"
     (loop [n 1]
       (if (= [2 0 19] (vec (repeatedly 3 (fn [] (m/random-int 26)))))
         n
         (recur (inc n))))]
    ["9.2" "接受拒绝法选择父代"
     "均匀抽一个个体，用适应度除以最大值作为接受概率，否则重抽。要求非空、非负权重。全为零时均匀选择，避免无限循环。"
     (let [scores [0 2 7] top (apply max scores)]
       (loop []
         (let [i (m/random-int (count scores))]
           (if (or (zero? top) (< (m/random top) (scores i))) i (recur)))))]
    ["9.3" "按名次选择"
     "从弱到强排序，分配 1 到 n 的权重，再除以权重总和。同分者平分占据名次的权重。即使最强者分数为一百万，三人中的最高概率也只有一半。"
     (let [xs (sort [1000000 2 8]) n (count xs)]
       (mapv vector xs (map (fn [i] (/ (* 2 i) (* n (inc n)))) (range 1 (inc n)))))]
    ["9.4" "确保父母不同"
     "先抽一个编号，移除该编号后再按剩余权重抽第二个。两个相同基因型仍可能是不同个体。种群不足两人时应拒绝配对。"
     (let [fitness [2 8 1]
           ids (vec (range (count fitness)))
           a (learn/weighted-choice ids fitness)]
       [a (learn/weighted-choice (filterv (fn [i] (not= i a)) ids) fitness)])]
    ["9.5" "逐基因交叉"
     "父母基因长度相同。每个位置都独立掷一次硬币，从父亲或母亲的相同位置取值，因此可以出现多次切换。"
     (apply str (map (fn [a b] (m/choose [a b])) "AAAAAA" "bbbbbb"))]
    ["9.6" "记录种群统计并停止"
     "每代先算位置匹配率，再报告最佳短语和平均值。完全匹配时直接返回该代，别让交叉和突变覆盖答案。"
     (let [xs ["car" "cat" "cut"]
           score (fn [s] (/ (count (filter true? (map = s "cat"))) 3))
           best (apply max-key score xs)]
       {:generation 7,
        :best best,
        :mean (/ (reduce + (map score xs)) (count xs)),
        :stop (= best "cat")})]
    ["9.7" "自适应变异"
     "平均适应度归一到 0 至 1 后，从 0.15 线性降到 0.005。下限保留探索，避免尚未命中时整个种群被锁死。"
     (mapv (fn [avg] (m/lerp 0.15 0.005 avg)) [0 0.5 1])]
    ["9.8" "非线性选择压力"
     "把匹配数平方再除以总和。1、2、3 个命中对应的权重从 1:2:3 变成 1:4:9。全为零时均匀选择，指数形式可用 exp(k·命中率)。"
     (let [w (mapv (fn [x] (* x x)) [1 2 3])] (mapv (fn [x] (/ x (reduce + w))) w))]
    ["9.9" "比较收敛与多样性"
     "将目标移到 [320,280]，每代 18 枚火箭飞 45 步。用同样的五个种子比较距离倒数与其平方。每对数依次为首个命中代数（nil 表示八代内没有命中）、末代轨迹中点占据的 10 像素网格数。后者越小，路径越集中。本次两种方法都命中 3 次，末代占格数中位数分别为 5 与 4。小样本只说明本组条件下的效果。"
     (letfn [(trial [seed power]
               (binding [m/*rng* (m/seeded seed)]
                 (loop [pop (:population (ga/rocket-setup {:population 18 :lifespan 45}))
                        gen 1 first-hit nil]
                   (let [fly (fn [rs t] (mapv (fn [r] (ga/rocket-update r t [320 280] true)) rs))
                         middle (reduce fly pop (range 22))
                         end (reduce fly middle (range 22 45))
                         hit (or first-hit (when (some :hit? end) gen))
                         weight (fn [r] (m/pow (/ 1.0 (max 1 (:record-distance r))) power))
                         pick (fn [] (:genes (learn/weighted-choice end weight)))]
                     (if (= gen 8)
                       [hit (count (set (map (fn [r] (mapv (fn [x] (long (/ x 10))) (:position r))) middle)))]
                       (recur (mapv (fn [_] (ga/rocket (learn/mutate-genes (learn/crossover (pick) (pick)) 0.03 ga/force-gene))) pop)
                              (inc gen) hit))))))]
       (mapv (fn [power] (mapv (fn [seed] (trial seed power)) [1 2 3 4 5])) [1 2]))]
    ["9.10" "障碍、完成时间与奖励"
     "逐步对所有障碍做线段碰撞检测，首次撞击或完成即冻结。碰撞得 0，未完成按最近距离给 0 至 1 分，完成得 2 加剩余时间比例。先完成的分数更高。"
     (mapv
      (fn [[hit t d]] (cond hit 0 t (+ 2 (- 1 (/ t 100))) :else (/ 1 (inc d))))
      [[true nil 2] [false nil 5] [false 25 0]])]
    ["9.11" "显示多推进器"
     "将局部喷口位置按机身朝向旋转，平移到世界坐标。尾焰沿推力反向发射，长度随推力大小变化，零推力时关闭。"
     (let [a 0.4 p [40 50]]
       (mapv (fn [offset] (m/v+ p (m/rotate offset a))) [[-10 -4] [-10 4]]))]
    ["9.12" "进化导航场"
     "把二维网格按行展开，每个基因保存一个方向角。火箭按位置查表得到推力，同一地点始终执行同一动作。交叉按格选择，变异给角度加小量。"
     (let [dna [0 0.5 1 1.5] [x y] [15 23] i (+ (quot x 20) (* 2 (quot y 20)))]
       (m/from-angle (dna i)))]
    ["9.13" "多人选择图案"
     "把花瓣数、颜色和旋转角编码为基因。每位评审对同一批随机排序的图案各投一次，先按人归一化再平均，避免偏爱高分的评审主导结果。均分最高者保留一份。"
     (let [votes [[2 8] [3 1]]
           rows (mapv (fn [v] (mapv (fn [x] (/ x (reduce + v))) v)) votes)]
       (mapv (fn [s] (/ s (count rows))) (apply mapv + rows)))]
    ["9.14" "进化关节网络"
     "节点存质量、形状，边存锚点、振幅、频率和相位。用正弦目标角驱动关节，固定时长后按向前位移减能耗评分。变异加肢时连接已有节点，拒绝断开的后代。"
     (let [edge {:a 0, :b 1, :amp 0.5, :frequency 2, :phase 0} t 0.1]
       {:angle (* (:amp edge) (m/sin (+ (* m/tau (:frequency edge) t) (:phase edge)))),
        :fitness (- 15 (* 0.02 100))})]
    ["9.P" "生态项目 · 捕食与遗传"
     "把觅食、逃离、聚群权重作为基因。邻近且能量足够的两亲各扣能量产生一个孩子，逐位交叉并小幅变异。用多组种子比较两物种共同存活时长，避免奖励短期暴增。"
     (mapv
      (fn [a b] (m/clamp (+ (m/choose [a b]) (m/gaussian 0 0.02)) 0 2))
      [1 0.8 0.2]
      [0.5 1.2 0.7])])
   (chapter
    ["10.1" "画出感知机的边界"
     "令 wx·x + wy·y + b = 0。在 wy 非零时取 x=−1 和 1 求 y，再用 to-canvas 映射两个端点。wy 为零时画 x=−b/wx 的竖线，两权重全零则没有唯一分界线。"
     (let [[a b c] [-0.3 1 0.2]]
       (cond
         (not (zero? b)) (mapv
                          (fn [x] (neural/to-canvas [x (/ (- (+ (* a x) c)) b)]))
                          [-1 1])
         (not (zero? a)) [:vertical (/ (- c) a)]
         :else :no-line))]
    ["10.2" "用进化搜索感知机权重"
     "把两权重和偏置作为染色体，用整批正确数评分，不按单个误差更新。保留冠军，其余由父代交叉和扰动产生。下例固定 40 个评价点，比较第 0 与第 20 代。真实评估另留测试集。"
     (let [pts (vec (repeatedly 40 neural/training-point))
           score (fn [w]
                   (count
                    (filter
                     (fn [p] (= (:label p) (neural/perceptron-guess w (:inputs p))))
                     pts)))
           initial (vec (repeatedly 12 (fn [] (vec (repeatedly 3 m/gaussian)))))
           evolve (fn [pop]
                    (let [best (apply max-key score pop)]
                      (into
                       [best]
                       (repeatedly
                        11
                        (fn []
                          (mapv
                           (fn [x] (+ x (m/gaussian 0 0.1)))
                           (learn/crossover
                            best
                            (learn/weighted-choice pop score))))))))]
       (mapv
        (fn [p] (apply max (map score p)))
        [initial (nth (iterate evolve initial) 20)]))]
    ["10.3" "比较归一化前后的训练"
     "只用训练集统计尺度，常量特征映射到零，偏置仍为 1。下面把横坐标放大千倍，比较相同样本顺序、初值和学习率下三轮的错误数。归一化能避免大尺度坐标主导更新，不能保证每一轮都更好。"
     (let [pts (vec (repeatedly 80 neural/training-point))
           trial (fn [scale]
                   (let [xs (mapv (fn [p] (update-in p [:inputs 0] * scale)) pts)
                         epoch (fn [w]
                                 (reduce
                                  (fn [v p]
                                    (neural/perceptron-train
                                     v
                                     (:inputs p)
                                     (:label p)
                                     0.1))
                                  w
                                  xs))]
                     (mapv
                      (fn [w]
                        (count
                         (remove
                          (fn [p]
                            (= (:label p) (neural/perceptron-guess w (:inputs p))))
                          xs)))
                      (take 3 (rest (iterate epoch [0 0 0]))))))]
       {:raw (trial 1000), :normalized (trial 1)})]
    ["10.4" "采集手势样本"
     "按下时保存起点，松开时取终点减起点。丢弃短于 5 像素的抖动，单位化并带上人工标签。追加到数组后用 saveJSON 导出，这里演示同样的 JSON 记录。"
     (let [delta (m/v- [110 38] [30 40])]
       (when (> (m/mag delta) 5)
         (json/write-str [{:inputs (m/normalize delta), :label "right"}])))]
    ["10.5" "分离采集、训练与部署"
     "采集端只写带标签的向量。训练端固定方向类别顺序和归一化规则，保存模型、类别和预处理版本。部署端加载后用同一规则预测。示例用 EDN 文本往返模拟文件读写，并检查预测保持一致。"
     (let [net (nth
                (iterate (fn [n] (neural/gesture-epoch n 0.4)) (learn/brain 2 8 4))
                200)
           saved (pr-str {:model net, :labels neural/gesture-labels, :version 1})
           restored (edn/read-string saved)
           x (neural/normalized-input [1 0])
           y (learn/predict (:model restored) x)]
       [(= y (learn/predict net x)) (nth (:labels restored) (learn/best-index y))])]
    ["10.6" "长手势的固定维度"
     "沿折线按等弧长插值出 K+1 个点，再取 K 个相邻差向量并展平，输入长度始终为 2K。重复点跳过，零长度笔画丢弃。下例把直角折线采成四段。"
     (let [pts [[0 0] [3 0] [3 5]]
           pairs (partition 2 1 pts)
           spans (mapv (fn [[a b]] (m/distance a b)) pairs)
           ends (rest (reductions + 0 spans))
           at (fn [s]
                (first
                 (for
                  [[[a b] len end]
                   (map vector pairs spans ends)
                   :when
                   (and (pos? len) (<= s end))]
                   (m/v+ a (m/v* (m/v- b a) (- 1 (/ (- end s) len)))))))
           ps (mapv at (range 0 9 2))]
       (vec (mapcat m/v- (rest ps) ps)))]
    ["10.7" "以 21 个关键点识别手势"
     "每帧以手腕为原点，腕到中指根的距离为尺度，保留上下方向。展平 21 个二维点为 42 个输入，以拇指向上、向下为两个输出。采集不同人的标注样本，按人划分测试集。下例用合成点检验输入形状和一次训练更新。"
     (let [points (mapv (fn [i] [i (- 20 i)]) (range 21))
           origin (points 0)
           scale (max 1.0E-6 (m/distance origin (points 9)))
           x (vec (mapcat (fn [p] (m/vdiv (m/v- p origin) scale)) points))
           net (learn/train (learn/brain 42 8 2) x [1 0] 0.1)]
       [(count x) (learn/predict net x)])]
    ["10.P" "生态项目 · 预测能耗"
     "用已完成的轨迹训练，输入标准化速度和体型，输出下一步能耗除以最大能耗。若预测超过预算就减速。按个体留出测试数据，用平均绝对误差与恒定均值预测比较。下例展示单样本更新。"
     (let [x [0.8 0.3] net (learn/train (learn/brain 2 4 1) x [0.7] 0.3)]
       (if (> (first (learn/predict net x)) 0.6) :slow :cruise))])
   (chapter
    ["11.1" "每过一组障碍只计一次"
     "比较更新前后的右边缘。上一帧在角色中心右侧或相等，这一帧已在左侧且角色仍存活，才加一分。一组只用一条记录。下例在 50 处只触发一次。"
     (let [edges [55 52 50 48 46]]
       (count
        (filter (fn [[old now]] (and (< now 50) (>= old 50))) (partition 2 1 edges))))]
    ["11.2" "训练加速与指标"
     "每次画图前连续推进多步，只画最后一帧。统计当前存活数、代数和历代最长生存步数。数值模拟仍逐帧执行，不能把重力直接乘加速倍数。"
     (let [s (:state (engine/run "11.2" 120 {:population 15, :seed 42}))]
       (assoc
        (select-keys s [:generation :best-fitness :age])
        :alive
        (count (filter :alive? (:birds s)))))]
    ["11.3" "保存和恢复冠军"
     "在淘汰前按适应度选出最佳个体。保存权重、网络结构和输入顺序，恢复时先比对同一输入下的预测。这里用 pr-str 和 edn/read-string 做本地模型序列化，可分别接 spit 和 slurp。新种群保留一份原模型，其余副本变异。"
     (let [birds (get-in (engine/run "11.2" 20 {:population 10}) [:state :birds])
           best (:brain (apply max-key :fitness birds))
           saved (pr-str {:net best, :features [:height :speed :top :distance]})
           x [0.4 0.02 0.3 0.7]]
       (= (learn/predict best x) (learn/predict (:net (edn/read-string saved)) x)))]
    ["11.4" "让火箭感知速度"
     "将位置除以宽高，相对目标位移除以画布尺度，两个速度分量除以最大速率，再把有符号量映射到 0 至 1。这里用六维输入，旧权重不能直接复用。相同位置反向飞行应产生不同特征。"
     (let [norm (fn [x cap] (m/clamp (+ 0.5 (/ x (* 2 cap))) 0 1))
           features (fn [[vx vy]] [(/ 160 640.0)
                                   (/ 90 360.0)
                                   (norm 80 640)
                                   (norm -45 360)
                                   (norm vx 5)
                                   (norm vy 5)])]
       (mapv features [[3 -4] [-3 4]]))]
    ["11.P" "生态项目 · 有限视野的神经控制"
     "给每个个体左右两侧的食物与威胁传感器，再加剩余能量。超过感知半径的信号为零。两个输出分别控制转向和推力，猎物奖励存活，捕食者奖励捕食。限制食物再生并收取繁殖成本，跨种子记录灭绝率。"
     (let [sense (fn [d] (max 0 (- 1 (/ d 60.0))))
           x (conj (mapv sense [20 90 45 80]) 0.7)
           [turn thrust] (learn/predict (learn/brain 5 6 2) x)]
       {:turn (- (* 2 turn) 1), :thrust thrust})])])

(defn all [] (vec (apply concat chapters)))
(defn solve [id]
  (if-let [entry (some (fn [a] (when (= id (:id a)) a)) (all))]
    ((:run entry))
    (throw (ex-info "未知练习" {:id id}))))

(defn formatted [value]
  (binding [pp/*print-right-margin* 68]
    (with-out-str (pp/pprint value))))

(defn materialize [{:keys [id run] :as entry}]
  (assoc (dissoc entry :run) :result (formatted (run))
         :repl (str "(noc.answers/solve " (pr-str id) ")")))

(def by-id (into {} (map (juxt :id identity) (all))))
