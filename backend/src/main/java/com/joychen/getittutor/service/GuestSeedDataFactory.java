package com.joychen.getittutor.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorProfile;
import com.joychen.getittutor.entity.TutorReviewCard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class GuestSeedDataFactory {

    private final ObjectMapper objectMapper;
    private final DefaultVocabCatalog defaultVocabCatalog;

    public TutorProfile buildSeedProfile(Long userId) {
        Map<String, String> tiers = new LinkedHashMap<>();
        tiers.put("code", "L2");
        tiers.put("dsa", "L2");
        tiers.put("systems", "L1");
        tiers.put("network", "L1");
        tiers.put("database", "L2");
        tiers.put("tooling", "L2");

        Map<String, List<String>> uncheckedVocab = new LinkedHashMap<>();
        uncheckedVocab.put("systems", List.of("内存"));
        uncheckedVocab.put("network", List.of("HTTP"));

        return TutorProfile.builder()
                .userId(userId)
                .initialized(true)
                .tiersJson(toJson(tiers))
                .languagesJson(toJson(List.of("Java", "Python")))
                .scaffoldsJson(toJson(List.of("analogy", "diagram", "code_trace")))
                .uncheckedVocabJson(toJson(uncheckedVocab))
                .bannedWordsJson(toJson(defaultVocabCatalog.getDefaultBannedWords()))
                .boundariesJson(toJson(List.of(
                        "会写 SQL CRUD 不等于理解 InnoDB 间隙锁与 MVCC",
                        "背过三次握手不等于理解 TIME_WAIT 与端口耗尽"
                )))
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    public List<TutorKnowledgePoint> buildSeedKnowledgePoints(Long userId) {
        LocalDate today = LocalDate.now();
        OffsetDateTime now = OffsetDateTime.now();

        List<TutorKnowledgePoint> points = new ArrayList<>();

        points.add(TutorKnowledgePoint.builder()
                .userId(userId)
                .name("写时复制 (Copy-on-Write)")
                .domainsJson(toJson(List.of("systems", "code")))
                .status("mastered")
                .evidence("能用 Redis BGSAVE 与 Linux fork() 解释页表共享和缺页异常触发复制的完整过程")
                .stickingPoint("起初以为 fork() 会立刻拷贝全部物理内存")
                .userWords("父子进程先共享只读物理页，只有谁要写入时才触发缺页异常并复制那一页")
                .aiNote("对按页粒度复制与内存抖动风险理解扎实")
                .keyMaterialJson(toJson(List.of("只读共享页表", "缺页异常 (Page Fault)", "按 4KB 页粒度复制")))
                .signalsJson(toJson(List.of("Redis BGSAVE 期间内存飙升", "fork() 为何瞬间返回")))
                .box(4)
                .learnedAt(today.minusDays(14))
                .nextReviewDate(today.plusDays(14))
                .lastReviewResult("solid")
                .createdAt(now)
                .updatedAt(now)
                .build());

        points.add(TutorKnowledgePoint.builder()
                .userId(userId)
                .name("TCP TIME_WAIT 与四次挥手")
                .domainsJson(toJson(List.of("network", "systems")))
                .status("learned")
                .evidence("能推导主动关闭方为何需要等待 2MSL，以及短连接高并发下端口耗尽的成因")
                .stickingPoint("容易混淆 2MSL 的两个目的：保证最后一个 ACK 到达与清除迷途报文")
                .userWords("主动断开的一方留着四元组等 2MSL，防止旧数据包串到新连接里，也给对方重传 FIN 的机会")
                .aiNote("建议结合 nginx upstream keepalive 场景再巩固一次")
                .keyMaterialJson(toJson(List.of("主动关闭方进入 TIME_WAIT", "2MSL 等待时间", "防止旧连接延迟报文干扰")))
                .signalsJson(toJson(List.of("短连接压测报 Cannot assign requested address", "ss -s 显示大量 TIME-WAIT")))
                .box(2)
                .learnedAt(today.minusDays(4))
                .nextReviewDate(today)
                .lastReviewResult("rusty")
                .createdAt(now)
                .updatedAt(now)
                .build());

        points.add(TutorKnowledgePoint.builder()
                .userId(userId)
                .name("B+ 树索引与回表查询")
                .domainsJson(toJson(List.of("database", "dsa")))
                .status("learned")
                .evidence("能画出 InnoDB 聚簇索引与二级索引的叶子节点差异，并判断何时触发回表")
                .stickingPoint("曾误以为只要走了索引就一定不需要读主键树")
                .userWords("二级索引叶子只存主键值，如果 SELECT 要的列不在二级索引里，就得拿主键再去聚簇索引查一遍")
                .aiNote("覆盖索引优化已掌握，需复习联合索引最左前缀与索引下推")
                .keyMaterialJson(toJson(List.of("聚簇索引叶子存整行", "二级索引叶子存主键", "覆盖索引避免回表")))
                .signalsJson(toJson(List.of("EXPLAIN Extra 出现 Using index", "LIMIT 深分页慢查询")))
                .box(1)
                .learnedAt(today.minusDays(2))
                .nextReviewDate(today.minusDays(1))
                .lastReviewResult("solid")
                .createdAt(now)
                .updatedAt(now)
                .build());

        points.add(TutorKnowledgePoint.builder()
                .userId(userId)
                .name("MySQL 间隙锁与幻读")
                .domainsJson(toJson(List.of("database")))
                .status("parked")
                .evidence("已理解快照读靠 MVCC、当前读靠 Next-Key Lock 防止幻读")
                .breakpoint("尚未推演唯一索引等值查询与范围查询时锁退化的边界情况")
                .stuckReason("时间有限先挂起，下次从唯一索引等值命中开始继续")
                .keyMaterialJson(toJson(List.of("Next-Key Lock = 记录锁 + 间隙锁", "RR 隔离级别下的当前读")))
                .signalsJson(toJson(List.of("并发 INSERT 触发死锁日志", "SELECT ... FOR UPDATE 锁住不存在的行")))
                .box(1)
                .createdAt(now)
                .updatedAt(now)
                .build());

        points.add(TutorKnowledgePoint.builder()
                .userId(userId)
                .name("虚拟内存与多级页表")
                .domainsJson(toJson(List.of("systems")))
                .status("blocked")
                .blockedBy("CPU 缓存行与 TLB 地址转换缓冲")
                .stuckReason("前置概念 TLB 命中与缺页开销尚未理顺，导致多级页表访存次数算不清楚")
                .keyMaterialJson(toJson(List.of("虚拟地址拆分为多级页号 + 页内偏移", "按需分配页表节省空间")))
                .signalsJson(toJson(List.of("大内存进程为何不占用巨量页表空间", "TLB miss 对性能的影响")))
                .box(1)
                .createdAt(now)
                .updatedAt(now)
                .build());

        return points;
    }

    public List<TutorReviewCard> buildSeedReviewCards(Long userId, List<TutorKnowledgePoint> insertedPoints) {
        OffsetDateTime now = OffsetDateTime.now();
        List<TutorReviewCard> cards = new ArrayList<>();

        TutorKnowledgePoint cowPoint = findByName(insertedPoints, "写时复制 (Copy-on-Write)");
        TutorKnowledgePoint tcpPoint = findByName(insertedPoints, "TCP TIME_WAIT 与四次挥手");
        TutorKnowledgePoint bplusPoint = findByName(insertedPoints, "B+ 树索引与回表查询");

        if (cowPoint != null) {
            Map<String, Object> back = new LinkedHashMap<>();
            back.put("causalChain", List.of(
                    "fork() 创建子进程时仅复制页表，不复制物理内存页",
                    "内核将父子共享的物理页标记为只读 (Read-Only)",
                    "当任一方尝试写入该页时，CPU 触发写保护缺页异常",
                    "内核分配新物理页、拷贝 4KB 内容并更新写入方页表为可写"
            ));
            back.put("diagram", "graph LR\n  A[fork() 复制页表] --> B[父子共享只读物理页]\n  B --> C[发生写操作]\n  C --> D[触发缺页异常]\n  D --> E[复制该 4KB 页并改为可写]");
            back.put("misconception", "误区：fork() 会立即翻倍占用物理内存。正解：只有在写入频繁修改大量不同内存页时，物理内存才会逐步逼近 2 倍。");
            back.put("signals", List.of("Redis BGSAVE 期间内存上涨", "Linux 进程创建开销分析"));

            cards.add(TutorReviewCard.builder()
                    .userId(userId)
                    .primaryPointId(cowPoint.getId())
                    .relatedPointIdsJson(toJson(List.of()))
                    .slug("copy-on-write")
                    .title("写时复制：为什么 Redis BGSAVE 不会瞬间内存翻倍？")
                    .front("线上一个占 8GB 内存的 Redis 在 12GB 内存机器上执行 BGSAVE，为什么不会立刻 OOM，却在写入高峰期可能 OOM？")
                    .backJson(toJson(back))
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }

        if (tcpPoint != null) {
            Map<String, Object> back = new LinkedHashMap<>();
            back.put("causalChain", List.of(
                    "主动关闭方收到对方 FIN 后回复最后一个 ACK，进入 TIME_WAIT",
                    "若该 ACK 丢失，被动关闭方会重传 FIN，TIME_WAIT 状态保证还能重发 ACK",
                    "等待 2MSL 让网络中残留的旧连接报文全部自然消亡，避免串入复用端口的新连接"
            ));
            back.put("diagram", "sequenceDiagram\n  Client->>Server: FIN\n  Server-->>Client: ACK\n  Server->>Client: FIN\n  Client-->>Server: ACK (进入 TIME_WAIT 等 2MSL)");
            back.put("misconception", "误区：TIME_WAIT 是服务端故障。正解：谁主动发起关闭谁就进入 TIME_WAIT，高并发短连接客户端更易出现端口耗尽。");
            back.put("signals", List.of("大量短连接报 Cannot assign requested address", "开启 HTTP Keep-Alive 复用连接"));

            cards.add(TutorReviewCard.builder()
                    .userId(userId)
                    .primaryPointId(tcpPoint.getId())
                    .relatedPointIdsJson(toJson(List.of()))
                    .slug("tcp-time-wait")
                    .title("TCP TIME_WAIT：为什么主动关闭方必须等待 2MSL？")
                    .front("压测网关转发短连接时，监控发现大量连接停留在 TIME_WAIT 并开始报错无法分配端口。为什么内核不直接把连接释放掉？")
                    .backJson(toJson(back))
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }

        if (bplusPoint != null) {
            Map<String, Object> back = new LinkedHashMap<>();
            back.put("causalChain", List.of(
                    "InnoDB 二级索引的叶子节点只存储「索引列 + 主键 ID」",
                    "当查询所需字段全部在二级索引中时，直接返回（覆盖索引）",
                    "若查询包含非索引字段，则需拿主键 ID 回到聚簇索引再次查找完整行记录（回表）"
            ));
            back.put("diagram", "graph TD\n  A[查询二级索引 idx_email] --> B[命中叶子节点拿到 id=1024]\n  B --> C{所需列都在索引中?}\n  C -->|是| D[覆盖索引直接返回]\n  C -->|否| E[用 id=1024 查聚簇索引回表]");
            back.put("misconception", "误区：走了索引就一定快。正解：如果扫描行数多且每行都要随机 IO 回表，性能可能反而不如全表顺序扫描。");
            back.put("signals", List.of("SELECT * 导致无法使用覆盖索引", "深分页延迟关联优化"));

            cards.add(TutorReviewCard.builder()
                    .userId(userId)
                    .primaryPointId(bplusPoint.getId())
                    .relatedPointIdsJson(toJson(List.of()))
                    .slug("bplus-tree-lookup")
                    .title("B+ 树二级索引与回表：覆盖索引为何能提速？")
                    .front("一条按二级索引过滤的 SQL 把 `SELECT *` 改成 `SELECT id, email` 后耗时从 180ms 降到 8ms，底层省掉了哪一步？")
                    .backJson(toJson(back))
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }

        return cards;
    }

    private TutorKnowledgePoint findByName(List<TutorKnowledgePoint> points, String name) {
        return points.stream()
                .filter(p -> name.equals(p.getName()))
                .findFirst()
                .orElse(null);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize seed JSON", e);
        }
    }
}
