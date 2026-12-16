# 写时复制（Copy-on-Write, CoW）

- **所属领域**：`systems`
- **适用主题**：`fork()` 进程创建、Redis `BGSAVE` / `BGREWRITEAOF`、内存页共享与缺页异常

## 一、核心问题：为什么 `fork()` 不会立刻把物理内存翻倍？

在类 Unix 操作系统中，父进程调用 `fork()` 创建子进程时，子进程需要看到一份与父进程在 `fork()` 瞬间完全一致的内存视图。如果操作系统在 `fork()` 时把父进程占用的全部物理内存立刻逐字节拷贝一份，不仅会瞬间耗尽内存，还会让 `fork()` 耗时随内存占用线性增长（例如 10GB 的 Redis 实例可能阻塞数秒）。

**写时复制（Copy-on-Write）**的核心思想是「延迟拷贝、按需分家」：只要父子进程都只读不写，它们就可以安全地共享同一批物理内存页；只有当某一方真正要修改某个内存页时，内核才为被修改的那一页单独复制一份物理副本。

## 二、核心因果链

1. **`fork()` 阶段只复制页表，不复制物理页**：内核为子进程新建一套页表，把父进程页表项（PTE）复制过去，使父子进程的虚拟页指向同一批物理页帧，并将这些物理页的引用计数加 1。
2. **双方页表项同时标记为只读（Read-Only）**：即使是原本可写的堆或数据段内存页，内核也会在 `fork()` 时把父子两边的页表项权限都临时改为只读，作为「触发拦截的绊马索」。
3. **只读访问零额外开销**：之后无论父进程还是子进程读取这些页（例如 Redis 子进程顺序扫描内存并写入 RDB 文件），CPU 通过页表正常翻译地址，完全不触发任何拷贝。
4. **首次写入触发硬件写保护缺页异常（Page Fault）**：当父进程（例如 Redis 主线程继续处理客户端写请求）尝试修改某个共享页时，CPU 的 MMU 发现页表项权限为只读，立刻抛出写保护缺页异常并陷入内核。
5. **内核检查引用计数并按页（通常 4KB）复制**：
   - 若该物理页引用计数 `> 1`，内核新分配一页 4KB 物理内存，把旧页内容拷贝到新页，更新写入方的页表项指向新物理页并将权限恢复为可写，同时把旧页引用计数减 1。
   - 若引用计数已降为 `1`（说明另一方已退出或已分离），内核无需拷贝，直接将当前页表项权限改回可写即可。
6. **恢复执行与脏页代价**：异常返回后，CPU 重新执行刚才那条写指令并成功写入新页；另一方仍看到旧页快照，互不干扰。

## 三、常见误区与辨析

- **误区 1：「`fork()` 瞬间完全不占内存」**  
  `fork()` 虽不复制物理数据页，但必须复制页表本身（以 4KB 页、每项 8 字节计，10GB 内存的页表约 20MB），在超大内存实例上页表拷贝仍会造成短暂主线程停顿。
- **误区 2：「写时复制按修改的字段大小（如 8 字节）拷贝」**  
  硬件内存保护的最小粒度是**内存页**（常见 4KB，若开启透明大页 THP 则是 2MB）。哪怕只改了一个 8 字节计数器，也会触发整页复制；因此 Redis 生产环境通常建议关闭 THP，避免写放大导致内存飙升与延迟抖动。
- **误区 3：「只要不写子进程，父进程怎么写都不会增加内存」**  
  只要父子任一方修改共享页，都会触发该页分裂；如果 `BGSAVE` 期间父进程写入覆盖了全部内存页，最坏情况下物理内存仍会逼近原来的 2 倍。

## 四、典型工程场景与识别信号

- **典型场景**：Redis `BGSAVE` 持久化快照、`fork()` 后立刻 `exec()` 启动新程序、容器写时复制文件系统（OverlayFS）、Java `CopyOnWriteArrayList`（用户态思路借鉴）。
- **同类题识别信号**：题干出现「`fork()` 后内存占用」「Redis `BGSAVE` / `AOF` 重写期间内存上涨」「关闭透明大页 THP」「父子进程共享快照但写入隔离」「缺页异常与只读页表标记」。

## 五、公开一手出处

- Linux Kernel Documentation: Memory Management Concepts & `do_wp_page()` (Copy-on-Write page fault handling), https://docs.kernel.org/admin-guide/mm/concepts.html
- POSIX `fork(2)` Manual Page (Linux man-pages project), https://man7.org/linux/man-pages/man2/fork.2.html
- Redis Official Documentation: Persistence & Background Saving (Copy-on-Write behavior and THP recommendation), https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/
