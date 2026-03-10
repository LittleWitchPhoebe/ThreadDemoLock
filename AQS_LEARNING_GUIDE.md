# 交替打印奇偶数：Condition 与 AQS 学习指南

**任务**：线程 A 打印 1, 3, 5, ...，线程 B 打印 2, 4, 6, ...，交替进行。

**目标**：用两种方式实现，理解“等待/通知、唤醒”机制。  
你负责写代码，本指南只做**分步讲解**和**原理说明**。

---

## 一、先理解“通知/唤醒”在做什么

两个线程要**严格交替**执行：

- 若没有协调：A 和 B 各打各的，顺序随机。
- 协调方式：**“轮到谁谁干活，没轮到的等着；干完的人负责通知下一个。”**

所以核心是两件事：

1. **等待**：当前不该我执行时，我要**挂起**（不占 CPU），而不是忙等。
2. **唤醒**：该我执行的人执行完一步后，**通知**另一个线程“该你了”。

Java 里实现“等待/唤醒”的常见手段：

- **Object.wait() / notify()**：配合 synchronized，经典方式。
- **Lock + Condition**：和 ReentrantLock 搭配，一个 Lock 可以绑多个 Condition，更灵活。
- **AQS**：用“状态 + 队列”，线程拿不到“许可”就进队列挂起，释放时唤醒下一个——Condition 和 ReentrantLock 底层都依赖 AQS。

下面先做 **Condition 版**（直观），再做 **AQS 思想版**（理解底层模型）。

---

## 二、方式一：ReentrantLock + Condition

### 2.1 思路

- 一把 **ReentrantLock**，两个 **Condition**：`condA`（A 的等待队列）、`condB`（B 的等待队列）。
- 一个共享变量表示**当前该谁打印**，例如 `int turn`：0 表示该 A，1 表示该 B（或你用 boolean）。
- **A 的逻辑**：  
  - 在循环里：若 `turn != 0`，说明不该我，就 `condA.await()`（释放锁并挂起，等别人 signal）。  
  - 被唤醒后：打印当前奇数，更新“下一个数”，把 `turn` 改成 1，然后 `condB.signal()` 叫醒 B，自己继续循环（可能再次 await）。
- **B 的逻辑**：  
  - 若 `turn != 1`，就 `condB.await()`。  
  - 被唤醒后：打印当前偶数，更新“下一个数”，把 `turn` 改成 0，然后 `condA.signal()` 叫醒 A。

这样“等待/唤醒”就清晰了：**不该我时 await，干完一步后 signal 对方**。

### 2.2 你要写的结构（按步骤来）

1. **共享数据（在类里或通过参数传给两个线程）**
   - `ReentrantLock lock = new ReentrantLock();`
   - `Condition condA = lock.newCondition();`
   - `Condition condB = lock.newCondition();`
   - `int turn = 0;`   // 0 表示该 A 打印，1 表示该 B 打印
   - `int nextOdd = 1;`、`int nextEven = 2;`（或一个 `int count` 你自己判断奇偶也可以）

2. **线程 A 的 run()**
   - `lock.lock();` 后包在 **try-finally** 里，finally 里 `lock.unlock();`。
   - 在 try 里写循环（比如打印到 10 或 20 就停）：
     - `while (turn != 0) { condA.await(); }`  // 不该我则等待
     - 打印 `nextOdd`，然后 `nextOdd += 2`
     - `turn = 1;`
     - `condB.signal();`  // 唤醒 B
   - 注意：`await()` 会**释放锁**，被唤醒后会**重新抢锁**，所以被 signal 醒来后要再检查一次 `turn`（用 while 而不是 if，防止虚假唤醒）。

3. **线程 B 的 run()**
   - 同理：`lock.lock()` + try-finally。
   - `while (turn != 1) { condB.await(); }`
   - 打印 `nextEven`，`nextEven += 2`
   - `turn = 0;`
   - `condA.signal();`

4. **主线程**
   - 创建 lock、condA、condB、turn、nextOdd、nextEven（或封装在一个对象里传给 A、B）。
   - 启动 A 和 B，必要时 `join()` 等它们打完。

### 2.3 关键点小结（Condition）

- **await()**：释放当前持有的 lock，当前线程进入该 Condition 的等待队列并挂起；被 signal 后会参与竞争 lock，拿到锁后从 await() 返回。
- **signal()**：从该 Condition 的等待队列里移出一个线程，让它去竞争 lock，竞争到后就会从 await() 返回。
- **为什么用 while (turn != 0)**：防止“虚假唤醒”（spurious wakeup），即没被 signal 也被唤醒，所以醒来后要再次判断条件。

做到这里，你就已经实现了“等待/唤醒”：**等的人 await，干完的人 signal**。

---

## 三、方式二：AQS 的思想来实现

### 3.1 AQS 在干什么（用一句话记）

**AQS = 用一个 int 状态 + 一个等待队列，实现“拿不到就排队挂起，释放时唤醒下一个”。**

- **state**：表示“资源”或“谁可以执行”。我们这里用 state 表示**当前该谁打印**：比如 0 = 该 A，1 = 该 B。
- **拿不到时**：当前线程会进 AQS 的**队列**，并**挂起**（类似 LockSupport.park）。
- **释放时**：释放的人会**唤醒**队列里的下一个（类似 LockSupport.unpark），被唤醒的人再检查 state，若轮到自己就干活。

所以用 AQS 做交替打印，本质是：**每个线程在“轮到我”时相当于拿到一次许可，用一次就释放并把 state 改成对方，让对方被唤醒。**

有两种常见做法，你都值得理解：

- **做法 1（推荐先做）**：不直接继承 AQS，而是**模仿 AQS 的思路**：用一个 `volatile int state` + 一个 `ReentrantLock` + 一个 `Condition`，自己维护“该谁”和“等待/唤醒”。逻辑和上面 Condition 版几乎一样，只是把“谁该执行”显式抽象成 **state**，方便后面理解 AQS 的 state。
- **做法 2**：真正写一个类继承 `AbstractQueuedSynchronizer`，用 `state` 表示“当前该谁”（0/1），重写 `tryAcquire`/`tryRelease`，让“获取”= 轮到我时返回 true，否则进队列挂起；“释放”= 把 state 改成对方并唤醒一个。这样你就用了 JDK 里的 AQS 队列和 park/unpark。

下面先讲**做法 1（AQS 思想，不继承 AQS）**，再讲**做法 2（真正用 AQS 类）**。

---

### 3.2 做法 1：用“state + Lock + Condition”模仿 AQS 思想

这里不直接用 AbstractQueuedSynchronizer，而是用它的**思想**：**状态驱动 + 等的人挂起、放的人唤醒**。

1. **状态**
   - 一个 `volatile int state`：0 = 该 A 打印，1 = 该 B 打印。
   - 再有两个数：当前要打印的奇数值、偶数值。

2. **同步**
   - 仍然用一把 `ReentrantLock` 和一个 `Condition`（一个就够，两个也可以）。
   - 规则：**只有 state 指向我时，我才能打印；否则我就 await；我打印完把 state 改成对方，并 signal。**

3. **线程 A**
   - 加锁后循环：
     - `while (state != 0) { cond.await(); }`
     - 打印奇数，更新奇数，`state = 1`，`cond.signal()`。

4. **线程 B**
   - `while (state != 1) { cond.await(); }`
   - 打印偶数，更新偶数，`state = 0`，`cond.signal()`。

这样你就把“该谁”抽象成了 **state**，和 AQS 里用 state 表示“许可数量”或“锁的持有者”是同一类思路。区别只是 AQS 还帮你做了“拿不到就入队、释放时唤醒”的队列管理；这里用 Condition 的队列代替了。

---

### 3.3 做法 2：真正用 AbstractQueuedSynchronizer

这里用 JDK 的 AQS，把“轮到我打印”当成“拿到一次许可”。

**设计**：

- **state**：0 = 当前该 A，1 = 当前该 B（只取 0/1，所以是“二值状态”）。
- **“获取”**（对应打印权）：只有当前线程对应的 state 才算“获取成功”；否则 AQS 会把我放进队列并 park。
- **“释放”**：打印完后把 state 改成对方，并唤醒队列里的一个线程（让对方去 tryAcquire，发现 state 是自己就成功）。

实现步骤建议：

1. **写一个内部类，继承 AbstractQueuedSynchronizer**
   - 例如 `class Sync extends AbstractQueuedSynchronizer { ... }`

2. **重写 tryAcquire(int acquires)**
   - 我们这里用 state 表示“当前该谁”，不表示“许可个数”，所以可以这样理解：
     - 线程 A 调用 `sync.acquire(0)` 时，希望“轮到我”才返回；线程 B 调用 `sync.acquire(1)` 时同理。
   - 更简单的方式：**不用 acquire，而是用 state 做判断 + 一个 Condition**，AQS 只用来做“挂起/唤醒”的队列。但若你要纯 AQS，可以：
     - 约定：state=0 表示该 A，state=1 表示该 B。
     - tryAcquire：当前若是 A 且 state==0，就把 state 设为 1 并返回 true；当前若是 B 且 state==1，就把 state 设为 0 并返回 true；否则返回 false（AQS 会把我入队并 park）。
   - 注意：AQS 的 state 通常表示“可用资源数”，这里我们用来表示“阶段”，所以 tryAcquire 里会**修改 state**（从 0 变 1 或从 1 变 0），表示“这一轮我用了，下一轮是对方”。

3. **重写 tryRelease(int releases)**
   - 若采用“tryAcquire 里已经切换 state”的写法，打印完后不需要再 release，因为“获取”时已经切换了；或者你在“获取”时只检查 state，不修改，在“释放”时再修改 state 并唤醒下一个。两种都可以，选一种统一即可。
   - 若你在 tryAcquire 里只判断 state 是否轮到我、不修改 state，那可以在“打印完”后调用 release，在 tryRelease 里把 state 改成对方，并返回 true，这样 AQS 会唤醒队列里的一个线程。

4. **使用方式**
   - 主类持有一个 `Sync sync = new Sync();`，初始 state=0（先 A 打印）。
   - 线程 A：循环里 `sync.acquire(0);`（或你定义的语义），拿到后打印奇数，然后 `sync.release(1);`（或 release(0)，取决于你怎么设计 tryRelease）。
   - 线程 B：循环里 `sync.acquire(1);`，拿到后打印偶数，然后 `sync.release(0);`。

建议你先查一下 **AbstractQueuedSynchronizer** 的文档：**tryAcquire 返回 false 时，AQS 会把当前线程加入队列并 park；release 成功后会 unpark 后继节点。** 你只要保证“轮到谁谁 tryAcquire 成功，成功的人干完再 release 把 state 改成对方”，就能实现交替。

若你愿意，也可以**先只做做法 1**，把“state + 一个 Condition”写熟，再来看 AQS 源码里 state 和队列的关系，会更容易懂。

---

## 四、建议的实现顺序

1. **先写 Condition 版**  
   按第二节：lock、两个 Condition、turn、两个线程里 while + await + 打印 + 改 turn + signal。跑通并理解 await/signal 的“等待/唤醒”。

2. **再写“AQS 思想”版（做法 1）**  
   把 turn 改名为 state，逻辑不变，体会“用状态驱动谁该执行”。

3. **最后（可选）写真正 AQS 版（做法 2）**  
   继承 AbstractQueuedSynchronizer，用 state 表示该谁，重写 tryAcquire/tryRelease，用 acquire/release 驱动两个线程。这样你就既会用了 Condition，又理解了 AQS 的“状态 + 队列 + park/unpark”。

---

## 五、一句话对照

- **Condition**：等的人 `await()`，干完的人 `signal()`；锁保护共享变量（如 turn）。
- **AQS 思想**：用 **state** 表示“该谁”；拿不到（state 不是我）就进队列挂起，释放的人把 state 改成对方并唤醒下一个。

你按这个顺序自己敲代码即可。遇到具体报错、死锁、或打印顺序不对，把代码和现象贴出来，我可以帮你逐行讲原因和改法。
