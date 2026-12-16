package com.joychen.getittutor.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.common.BusinessException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class DefaultVocabCatalog {

    public static final List<String> DOMAIN_KEYS = List.of(
            "code", "dsa", "systems", "network", "database", "tooling"
    );

    public static final Set<String> DOMAIN_KEY_SET = Set.copyOf(DOMAIN_KEYS);

    public static final List<String> TIER_KEYS = List.of("L0", "L1", "L2", "L3");

    public static final Set<String> TIER_KEY_SET = Set.copyOf(TIER_KEYS);

    public static final List<String> SCAFFOLD_CODES = List.of("analogy", "diagram", "code_trace");

    public static final Set<String> SCAFFOLD_CODE_SET = Set.copyOf(SCAFFOLD_CODES);

    private static final String VOCAB_RESOURCE_PATH = "catalog/default-vocab.json";

    private final Map<String, Map<String, List<String>>> rawVocab;
    private final List<DomainMeta> domains;
    private final List<String> languageOptions;
    private final List<ScaffoldMeta> scaffoldOptions;
    private final List<BannedWordRule> defaultBannedWords;

    public DefaultVocabCatalog(ObjectMapper objectMapper) {
        this.rawVocab = loadVocab(objectMapper);
        this.domains = buildDomainMetas();
        this.languageOptions = List.of(
                "Python",
                "Java",
                "C / C++",
                "JavaScript / TypeScript",
                "Go",
                "Rust",
                "尽量少用代码"
        );
        this.scaffoldOptions = List.of(
                new ScaffoldMeta("analogy", "生活场景类比", "先用熟悉的日常或工程场景建立直觉，再落到技术概念"),
                new ScaffoldMeta("diagram", "示意图 / 流程图", "用结构图、状态流转图或时序图把因果关系画出来"),
                new ScaffoldMeta("code_trace", "极简代码推演", "用几行最简代码逐步跟踪变量变化与执行过程")
        );
        this.defaultBannedWords = List.of(
                new BannedWordRule("钉住", "固定", ""),
                new BannedWordRule("喂给", "传给", ""),
                new BannedWordRule("驱逐", "清理掉 / 淘汰", ""),
                new BannedWordRule("心智负担", "要记的东西多", ""),
                new BannedWordRule("颗粒度", "细致程度", "粒度（如锁粒度）"),
                new BannedWordRule("显然", "可以推导出", "")
        );
    }

    public List<DomainMeta> getDomains() {
        return domains;
    }

    public List<String> getLanguageOptions() {
        return languageOptions;
    }

    public List<ScaffoldMeta> getScaffoldOptions() {
        return scaffoldOptions;
    }

    public List<BannedWordRule> getDefaultBannedWords() {
        return defaultBannedWords;
    }

    public Map<String, String> getDefaultTiers() {
        Map<String, String> tiers = new LinkedHashMap<>();
        for (String key : DOMAIN_KEYS) {
            tiers.put(key, "L1");
        }
        return Collections.unmodifiableMap(tiers);
    }

    public void validateDomain(String domain) {
        if (domain == null || !DOMAIN_KEY_SET.contains(domain)) {
            throw BusinessException.badRequest("非法领域代号: " + domain);
        }
    }

    public void validateTier(String tier) {
        if (tier == null || !TIER_KEY_SET.contains(tier)) {
            throw BusinessException.badRequest("非法能力档位: " + tier + "，仅支持 L0~L3");
        }
    }

    public void validateFullTiers(Map<String, String> tiers) {
        if (tiers == null || tiers.isEmpty()) {
            throw BusinessException.badRequest("必须提供全部 6 个领域的能力档位");
        }
        for (String key : tiers.keySet()) {
            validateDomain(key);
        }
        for (String requiredKey : DOMAIN_KEYS) {
            if (!tiers.containsKey(requiredKey)) {
                throw BusinessException.badRequest("缺少领域档位: " + requiredKey);
            }
            validateTier(tiers.get(requiredKey));
        }
    }

    public void validateScaffolds(List<String> scaffolds) {
        if (scaffolds == null || scaffolds.isEmpty()) {
            throw BusinessException.badRequest("请至少选择 1 种讲解方式");
        }
        for (String code : scaffolds) {
            if (code == null || !SCAFFOLD_CODE_SET.contains(code)) {
                throw BusinessException.badRequest("非法讲解方式代号: " + code);
            }
        }
    }

    public List<String> getCumulativeVocab(String domain, String tier) {
        validateDomain(domain);
        validateTier(tier);
        if ("L0".equals(tier)) {
            return List.of();
        }
        Map<String, List<String>> domainVocab = rawVocab.getOrDefault(domain, Map.of());
        LinkedHashSet<String> result = new LinkedHashSet<>();
        result.addAll(domainVocab.getOrDefault("L1", List.of()));
        if ("L2".equals(tier) || "L3".equals(tier)) {
            result.addAll(domainVocab.getOrDefault("L2", List.of()));
        }
        if ("L3".equals(tier)) {
            result.addAll(domainVocab.getOrDefault("L3", List.of()));
        }
        return List.copyOf(result);
    }

    public Map<String, List<String>> previewVocab(Map<String, String> tiers) {
        if (tiers == null || tiers.isEmpty()) {
            throw BusinessException.badRequest("档位参数不能为空");
        }
        for (Map.Entry<String, String> entry : tiers.entrySet()) {
            validateDomain(entry.getKey());
            validateTier(entry.getValue());
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (String domain : DOMAIN_KEYS) {
            if (tiers.containsKey(domain)) {
                result.put(domain, getCumulativeVocab(domain, tiers.get(domain)));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private Map<String, Map<String, List<String>>> loadVocab(ObjectMapper objectMapper) {
        ClassPathResource resource = new ClassPathResource(VOCAB_RESOURCE_PATH);
        try (InputStream is = resource.getInputStream()) {
            Map<String, Map<String, List<String>>> loaded = objectMapper.readValue(
                    is, new TypeReference<>() {}
            );
            Map<String, Map<String, List<String>>> immutable = new LinkedHashMap<>();
            for (String domain : DOMAIN_KEYS) {
                Map<String, List<String>> tierMap = loaded.get(domain);
                if (tierMap == null) {
                    throw new IllegalStateException("default-vocab.json 缺少领域定义: " + domain);
                }
                Map<String, List<String>> immutableTiers = new LinkedHashMap<>();
                for (String t : List.of("L1", "L2", "L3")) {
                    List<String> terms = tierMap.getOrDefault(t, List.of());
                    immutableTiers.put(t, List.copyOf(terms));
                }
                immutable.put(domain, Collections.unmodifiableMap(immutableTiers));
            }
            return Collections.unmodifiableMap(immutable);
        } catch (IOException e) {
            throw new IllegalStateException("无法加载默认词表资源: " + VOCAB_RESOURCE_PATH, e);
        }
    }

    private List<DomainMeta> buildDomainMetas() {
        List<DomainMeta> list = new ArrayList<>();
        list.add(new DomainMeta(
                "code",
                "编程与代码",
                "语法、函数、面向对象、异步与并发模型",
                tierDescriptions(
                        "几乎没写过代码，需要从零开始用白话解释",
                        "写过基础脚本或小功能，熟悉变量、循环、函数和类",
                        "有完整项目开发经验，熟悉泛型、异步、测试与常见设计模式",
                        "深入理解并发内存模型、GC、元编程或编译器底层机制"
                )
        ));
        list.add(new DomainMeta(
                "dsa",
                "数据结构与算法",
                "数组链表、树堆图、复杂度分析与常见算法思维",
                tierDescriptions(
                        "只听过名词，没系统接触过数据结构与算法",
                        "熟悉数组、链表、栈、队列、哈希表和基础递归排序",
                        "能分析时间空间复杂度，掌握树、堆、二分、BFS/DFS 等常见套路",
                        "能拆解动态规划、图论、平衡树与 B+ 树等复杂结构与权衡"
                )
        ));
        list.add(new DomainMeta(
                "systems",
                "操作系统与底层",
                "进程线程、虚拟内存、锁、系统调用与内核 I/O",
                tierDescriptions(
                        "不了解操作系统内部如何调度程序和管理内存",
                        "知道 CPU、内存、硬盘、进程与线程的基本分工",
                        "理解虚拟内存、上下文切换、锁与死锁、用户态/内核态及 I/O 多路复用",
                        "熟悉多级页表、写时复制、CPU 缓存行、零拷贝与 epoll 底层原理"
                )
        ));
        list.add(new DomainMeta(
                "network",
                "计算机网络",
                "IP/DNS、HTTP/HTTPS、TCP/UDP 与高并发连接管理",
                tierDescriptions(
                        "只知道上网需要网址，不清楚请求如何到达服务器",
                        "了解 IP、端口、DNS、HTTP 请求响应与常见状态码",
                        "理解 TCP/UDP、三次握手四次挥手、HTTPS/TLS 与反向代理",
                        "熟悉 TIME_WAIT、拥塞控制、HTTP/2、负载均衡与抓包排查"
                )
        ));
        list.add(new DomainMeta(
                "database",
                "数据库与存储",
                "SQL、索引、事务隔离、缓存与底层存储引擎",
                tierDescriptions(
                        "没写过 SQL，不了解数据库如何组织和检索数据",
                        "会写常见 SQL 增删改查、JOIN，知道主键、事务和索引概念",
                        "理解 B+ 树索引、最左前缀、隔离级别、EXPLAIN 与 Redis 缓存",
                        "深入理解 MVCC、间隙锁、WAL 日志、主从复制与分库分表"
                )
        ));
        list.add(new DomainMeta(
                "tooling",
                "工程工具与部署",
                "Git、Linux 终端、Docker、Nginx 与可观测性",
                tierDescriptions(
                        "很少使用命令行和版本控制工具",
                        "会用 Git 日常提交、终端基本操作、包管理器与 IDE 调试",
                        "熟练使用 Docker、Linux 日志排查、Git 冲突处理与基础 CI/CD",
                        "熟悉容器编排、Nginx 调优、性能剖析与生产可观测性体系"
                )
        ));
        return Collections.unmodifiableList(list);
    }

    private Map<String, String> tierDescriptions(String l0, String l1, String l2, String l3) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("L0", l0);
        map.put("L1", l1);
        map.put("L2", l2);
        map.put("L3", l3);
        return Collections.unmodifiableMap(map);
    }

    public record DomainMeta(String key, String name, String topics, Map<String, String> tiers) {
    }

    public record ScaffoldMeta(String code, String label, String description) {
    }

    public record BannedWordRule(String bad, String good, String except) {
    }
}
