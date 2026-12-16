# 事务隔离级别、间隙锁与幻读（Isolation Levels, Gap Locks & Phantom Reads）

- **所属领域**：`database`
- **适用主题**：事务隔离级别、MVCC 快照读、当前读、行锁与间隙锁（Gap Lock / Next-Key Lock）、幻读防护

## 一、核心问题：在可重复读（RR）下，光靠锁住已存在的行为什么防不住幻读？

并发事务读写同一张表时，可能出现三类典型异常：**脏读**（读到未提交数据）、**不可重复读**（同一事务内两次读同一行值变了）、**幻读**（同一事务内按相同范围条件再次查询/修改，冒出了之前不存在的新行）。

在 MySQL InnoDB 默认的 **Repeatable Read（可重复读，RR）** 隔离级别下，单纯给已存在的记录加行锁（Record Lock）只能阻止别人修改这些旧行，却无法阻止别的事务在**两条记录之间的空隙**里 `INSERT` 进一条符合条件的新行——这就是幻读产生的根源。

## 二、核心因果链

1. **区分两种读：快照读 vs 当前读**：
   - **快照读（Snapshot Read）**：普通的 `SELECT ...`（不带锁后缀）。在 RR 下，事务在首次普通查询时生成一份 **Read View**，利用 **MVCC（多版本并发控制 + Undo Log 版本链）** 只看事务开始前已提交的版本，后续普通查询复用同一 Read View，因此读不到并发新插入的行。
   - **当前读（Current Read）**：`SELECT ... FOR UPDATE`、`SELECT ... LOCK IN SHARE MODE`、`UPDATE`、`DELETE`、`INSERT`。这些语句必须读取数据的**最新已提交版本**并加锁，否则会覆盖别人刚提交的修改。
2. **行锁为什么锁不住还没插入的行**：
   - 行锁（Record Lock）本质上是加在**索引记录**上的。如果某条记录此时还不存在于索引树中，就根本没有「行」可以挂锁。
   - 假设表中有索引值 `10` 和 `20`，事务 A 执行 `SELECT * FROM t WHERE k > 10 FOR UPDATE` 时，如果只锁住 `20` 这条记录，事务 B 依然可以向 `(10, 20)` 区间插入 `k = 15` 并提交，导致事务 A 再次当前读或更新时突然多出 `k = 15`（幻读）。
3. **间隙锁（Gap Lock）与临键锁（Next-Key Lock）如何封堵区间**：
   - **间隙锁（Gap Lock）** 锁定的是索引记录之间的「开区间空隙」（如 `(10, 20)`），它的唯一目的是阻止其他事务在该空隙内插入新记录（插入意向锁会被间隙锁阻塞）；多个事务可以同时持有同一间隙的间隙锁，它们彼此不互斥，只阻塞插入。
   - **临键锁（Next-Key Lock）** = **行锁 + 间隙锁**，锁定左开右闭区间 `(10, 20]`。InnoDB 在 RR 隔离级别下，当前读默认按索引扫描路径加 Next-Key Lock（在唯一索引等值命中已存在记录时退化为纯行锁，在未命中记录时退化为覆盖查询值的间隙锁）。
4. **为什么无索引条件的当前读会锁表**：
   - 因为锁是加在索引上的；若 `WHERE` 条件没有可用索引，InnoDB 只能扫描整棵聚簇索引树，给所有记录及全部间隙都加上 Next-Key Lock，效果等同于锁住整张表，极易引发高并发阻塞与死锁。
5. **从 RR 降级到 RC（Read Committed）的变化**：
   - 在 RC 隔离级别下，每次普通查询都会重新生成 Read View（允许不可重复读），且 InnoDB 禁用常规查询的间隙锁（仅保留外键与唯一键冲突检查时的必要锁），从而大幅减少死锁概率，代价是不再防幻读且要求 binlog 格式为 `ROW`。

## 三、常见误区与辨析

- **误区 1：「InnoDB 的 RR 级别在任何场景下都不会发生幻读」**  
  如果事务 A 先执行普通快照读，期间事务 B 插入一条新行并提交，随后事务 A 对包含该新行的范围执行一次 `UPDATE`（当前读，会把新行的 `trx_id` 改成事务 A 自己），之后事务 A 再次普通快照读就能看到这条原本不存在的新行——这是经典的「快照读混用当前读」引发的幻读现象。
- **误区 2：「间隙锁之间会互相阻塞」**  
  两个事务同时对 `(10, 20)` 加间隙锁是**兼容的**，不会互相阻塞；只有当其中一方尝试往该间隙 `INSERT`（申请插入意向锁）时才会被对方的间隙锁阻塞——而两个事务互相持有间隙锁又各自尝试插入，正是 InnoDB 最常见的间隙锁死锁成因。
- **误区 3：「锁是加在数据库表行上的，和索引没关系」**  
  InnoDB 的行级锁（Record/Gap/Next-Key）全部加在**索引项**上；查错索引或没走索引会导致锁范围急剧扩大。

## 四、典型工程场景与识别信号

- **典型场景**：并发 `SELECT ... FOR UPDATE` 后 `INSERT` 引发间隙锁死锁、未命中索引的 `UPDATE` 导致全表阻塞、业务权衡使用 RC + 唯一索引替代 RR 降低死锁率。
- **同类题识别信号**：题干出现「幻读与不可重复读的区别」「快照读 vs 当前读」「行锁锁不住新插入的行」「Gap Lock / Next-Key Lock」「两个事务同时 `SELECT FOR UPDATE` 再 `INSERT` 死锁」。

## 五、公开一手出处

- MySQL 8.4 Reference Manual: InnoDB Locking (Record Locks, Gap Locks, Next-Key Locks, Insert Intention Locks), https://dev.mysql.com/doc/refman/8.4/en/innodb-locking.html
- MySQL 8.4 Reference Manual: Transaction Isolation Levels & Phantom Rows, https://dev.mysql.com/doc/refman/8.4/en/innodb-transaction-isolation-levels.html
