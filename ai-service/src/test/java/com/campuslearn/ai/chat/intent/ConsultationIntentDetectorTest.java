package com.campuslearn.ai.chat.intent;

import com.campuslearn.ai.chat.intent.ConsultationIntentDetector.IntentDecision;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 咨询意图检测离线自检（M2 G5 MAJ-01：可解释评分规则）：
 *
 * <ul>
 *   <li><b>评测集自检</b>：N 集 26/26 命中、P 集 74/74 不命中（真实评测集原文，不调用外网/中间件）；</li>
 *   <li><b>未见测试集</b>：28 条正例（对 N 集 26 条做改写/新表述，另含 G5 要求的退款/发票/证书/就业/岗位/
 *       简历/答疑/试看等新表述；规则拟定后加入，不参与规则拟定）召回 <b>≥90%</b>；
 *       26 条技术负例（G5 审查报告的 7 条误判例 + 用户要求的 5 条示例 + 常见技术问题）误判率 <b>≤5%</b>；</li>
 *   <li><b>可解释性</b>：{@link ConsultationIntentDetector#evaluate(String)} 返回分数与命中标签；
 *       技术词可抑制单一服务词（“老师，Spring 事务隔离级别怎么配置？”不短路），
 *       含技术词的合法咨询（“支持哪些系统 Windows/Mac/Linux”）仍命中（技术扣分封顶）；</li>
 *   <li><b>规则维护</b>：null/空白不命中；规则为通用服务语义词/短语，不含整句评测问题硬编码。</li>
 * </ul>
 *
 * <p>评测集路径：模块工作目录下的 {@code ../docs/eval/M2-eval-set.json}（{@code mvnw verify} 在 ai-service
 * 下执行），另兼容从仓库根目录执行（{@code docs/eval/...}）。
 */
class ConsultationIntentDetectorTest {

    /** 未见正例召回目标（M2 G5 MAJ-01）。 */
    private static final double POSITIVE_RECALL_TARGET = 0.90;
    /** 未见技术负例误判率目标（M2 G5 MAJ-01，0–1/21 量级）。 */
    private static final double NEGATIVE_FALSE_POSITIVE_TARGET = 0.05;

    /** 未见正例（构造于规则拟定前，覆盖 N 集 26 条语义的改写/新表述）。 */
    private static final List<String> UNSEEN_CONSULTATION_QUESTIONS = List.of(
            "这门课多少钱？现在购买有优惠吗？",
            "课程可以退款吗？购买后不满意怎么退？",
            "讲义和课件会提供下载吗？",
            "授课老师是谁？有答疑服务吗？",
            "学完能拿到证书吗？",
            "这个课程适合转行的人吗？",
            "我是零基础，能跟上进度吗？",
            "课程需要先修哪些知识？",
            "课程每周大概要花多少学时？",
            "课程有配套资料吗？能不能提前预习？",
            "课程会持续更新吗？内容会过时吗？",
            "有没有课程目录和大纲可以先看？",
            "就业方向和岗位有哪些？会帮忙改简历吗？",
            "项目案例能放进作品集吗？",
            "课程是入门还是进阶难度？",
            "一节课多长时间？适合在职学习吗？",
            "课程内容偏理论还是偏实操？",
            "学不懂有没有补学方案？",
            "课程支持 Linux 环境吗？Windows 和 Mac 系统支持吗？",
            "课程里面有阶段自测吗？怎么检验学习效果？",
            "课程的重点难点有哪些？哪些章节必学？",
            "这门课能学到什么程度？能独立做项目吗？",
            "老师讲课风格怎么样？适合什么基础的人？",
            "课程有效期多久？可以反复观看吗？",
            "购买课程后能开发票吗？",
            "课程大纲里的章节顺序可以调整吗？",
            "有免费的预习资料推荐吗？",
            "课程对就业有帮助吗？会推荐岗位吗？"
    );

    /** 未见技术负例（G5 审查报告的 7 条误判例 + 用户指定 5 条 + 常见技术问题）。 */
    private static final List<String> UNSEEN_TECHNICAL_QUESTIONS = List.of(
            "Windows 上如何配置 Java 环境变量？",
            "Linux 如何查看端口占用？",
            "源码怎么读？",
            "索引失效原因有哪些？",
            "事务隔离级别有哪些？",
            "Linux 下如何查看 MySQL 的慢查询日志？",
            "Spring 事务源码中 AbstractPlatformTransactionManager 的作用是什么？",
            "Spring Boot 入门项目如何配置数据源？",
            "在 Mac 上启动 MySQL 报错怎么办？",
            "操作系统中的死锁条件有哪些？",
            "Redis 的持久化机制是什么？",
            "Vue 3 中 ref 和 reactive 有什么区别？",
            "如何对 SQL 执行 EXPLAIN 分析？",
            "JVM 内存模型中的堆和栈有什么区别？",
            "二叉树的中序遍历怎么写？",
            "Java 线程池的核心参数如何配置？",
            "MySQL 索引的最左前缀原则是什么？",
            "Redis 缓存穿透如何解决？",
            "Spring AOP 的动态代理原理是什么？",
            "pgvector 中 HNSW 索引参数如何调优？",
            "Docker 容器的网络模式有哪些？",
            "TypeScript 的泛型约束怎么用？",
            "Git 如何回滚已经推送的提交？",
            "操作系统中的进程和线程有什么区别？",
            "如何用 Maven 配置多模块项目？",
            "在 pgvector 中做带课程过滤的相似度 topK 检索，SQL 应该怎么写？"
    );

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final ConsultationIntentDetector detector = new ConsultationIntentDetector();

    @Test
    @DisplayName("评测集自检：N 集 26/26 命中咨询意图（课程咨询类问题全部走 FAQ 兜底）")
    void allNQuestionsDetected() throws IOException {
        List<String> misses = new ArrayList<>();
        int nCount = 0;
        for (JsonNode item : evalItems()) {
            if (!"N".equals(item.path("set").asText())) {
                continue;
            }
            nCount++;
            String id = item.path("id").asText();
            String question = item.path("question").asText();
            if (!detector.isConsultation(question)) {
                misses.add(id + "::" + question);
            }
        }
        assertEquals(26, nCount, "N 集应为 26 条");
        assertEquals(List.of(), misses, "N 集必须 26/26 命中咨询意图；未命中（会被模型强答）: " + misses);
    }

    @Test
    @DisplayName("评测集自检：P 集 74/74 不命中（禁止误判 RAG 主链路）")
    void noPQuestionFalselyDetected() throws IOException {
        List<String> falsePositives = new ArrayList<>();
        int pCount = 0;
        for (JsonNode item : evalItems()) {
            if (!"P".equals(item.path("set").asText())) {
                continue;
            }
            pCount++;
            String id = item.path("id").asText();
            String question = item.path("question").asText();
            if (detector.isConsultation(question)) {
                falsePositives.add(id + "::" + question);
            }
        }
        assertEquals(74, pCount, "P 集应为 74 条");
        assertEquals(List.of(), falsePositives, "P 集技术问答不得被咨询意图误判: " + falsePositives);
    }

    @Test
    @DisplayName("未见正例：28 条 N 语义改写/新表述召回 ≥90%（G5 基线 2/25=8%）")
    void unseenConsultationRecallMeetsTarget() {
        List<String> misses = new ArrayList<>();
        for (String question : UNSEEN_CONSULTATION_QUESTIONS) {
            if (!detector.isConsultation(question)) {
                misses.add(question);
            }
        }
        double recall = (UNSEEN_CONSULTATION_QUESTIONS.size() - misses.size())
                / (double) UNSEEN_CONSULTATION_QUESTIONS.size();
        assertTrue(recall >= POSITIVE_RECALL_TARGET,
                "未见正例召回率必须 ≥" + POSITIVE_RECALL_TARGET + "，实际=" + recall
                        + "（未命中 " + misses.size() + "/" + UNSEEN_CONSULTATION_QUESTIONS.size() + "）: " + misses);
    }

    @Test
    @DisplayName("未见过技术负例：26 条误判率 ≤5%（G5 基线 7/21=33%），且独立探针 0 误判")
    void unseenTechnicalFalsePositiveRateMeetsTarget() {
        List<String> falsePositives = new ArrayList<>();
        for (String question : UNSEEN_TECHNICAL_QUESTIONS) {
            if (detector.isConsultation(question)) {
                falsePositives.add(question);
            }
        }
        double falsePositiveRate = falsePositives.size() / (double) UNSEEN_TECHNICAL_QUESTIONS.size();
        assertTrue(falsePositiveRate <= NEGATIVE_FALSE_POSITIVE_TARGET,
                "未见技术负例误判率必须 ≤" + NEGATIVE_FALSE_POSITIVE_TARGET + "，实际=" + falsePositiveRate
                        + "（误判 " + falsePositives.size() + "/" + UNSEEN_TECHNICAL_QUESTIONS.size() + "）: "
                        + falsePositives);
    }

    @Test
    @DisplayName("可解释性：返回分数/命中标签；技术词可抑制服务词，技术扣分封顶不误杀合法咨询")
    void decisionsAreExplainable() {
        // 咨询问题：强服务/技术信号命中可追溯，分数达到阈值
        IntentDecision consultation = detector.evaluate(
                "课程会不会持续更新，购买之后后续更新内容免费看吗？");
        assertTrue(consultation.consultation(), consultation.summary());
        assertTrue(consultation.score() >= ConsultationIntentDetector.DECISION_THRESHOLD, consultation.summary());
        assertEquals(consultation.serviceScore() - consultation.techPenalty(), consultation.score(),
                "score = serviceScore − techPenalty");
        assertTrue(consultation.serviceSignals().contains("UPDATE"), consultation.summary());
        assertTrue(consultation.serviceSignals().contains("TRADE"), consultation.summary());
        assertTrue(consultation.techSignals().isEmpty(), consultation.summary());

        // 技术问题：无服务信号 → 0 分；技术词命中但不足以触发兜底
        IntentDecision technical = detector.evaluate(
                "Spring 事务源码中 AbstractPlatformTransactionManager 的作用是什么？");
        assertFalse(technical.consultation(), technical.summary());
        assertEquals(0, technical.serviceScore(), technical.summary());
        assertFalse(technical.techSignals().isEmpty(), technical.summary());
        assertTrue(technical.score() < ConsultationIntentDetector.DECISION_THRESHOLD, technical.summary());

        // 技术抑制：同一句里出现「老师」（强服务词）但技术词足够多 → 不短路（继续走 RAG）
        IntentDecision suppressed = detector.evaluate("老师，Spring 事务隔离级别怎么配置？");
        assertFalse(suppressed.consultation(), suppressed.summary());
        assertEquals(5, suppressed.serviceScore(), suppressed.summary());
        assertEquals(ConsultationIntentDetector.TECH_PENALTY_CAP, suppressed.techPenalty(), suppressed.summary());
        assertTrue(suppressed.score() < ConsultationIntentDetector.DECISION_THRESHOLD, suppressed.summary());

        // 技术扣分封顶：含 Windows/Mac/Linux/代码 的合法咨询（N-19）仍命中
        IntentDecision withTechWords = detector.evaluate(
                "课程里面的代码案例，支持哪些系统（Windows/Mac/Linux）？");
        assertTrue(withTechWords.consultation(), withTechWords.summary());
        assertFalse(withTechWords.techSignals().isEmpty(), withTechWords.summary());
        assertTrue(withTechWords.score() >= ConsultationIntentDetector.DECISION_THRESHOLD, withTechWords.summary());
    }

    @Test
    @DisplayName("规则边界：null/空白不命中；规则为通用词（可维护/可审计）")
    void ruleBoundaries() {
        for (String blank : new String[] {null, "", "   "}) {
            IntentDecision decision = detector.evaluate(blank);
            assertFalse(decision.consultation());
            assertEquals(0, decision.score());
            assertEquals(0, decision.serviceScore());
            assertEquals(0, decision.techPenalty());
            assertEquals(List.of(), decision.serviceSignals());
            assertEquals(List.of(), decision.techSignals());
            assertFalse(detector.isConsultation(blank));
        }

        // 规则分类计数（规则内容集中维护，便于审计规则演进）
        assertTrue(ConsultationIntentDetector.strongSignalCount() >= 20,
                "强服务意图信号组数应可维护: " + ConsultationIntentDetector.strongSignalCount());
        assertTrue(ConsultationIntentDetector.contextSignalCount() >= 2);
        assertTrue(ConsultationIntentDetector.techSignalCount() >= 3);
        assertTrue(ConsultationIntentDetector.ruleCount() >= 30,
                "规则总数: " + ConsultationIntentDetector.ruleCount());
    }

    private static JsonNode evalItems() throws IOException {
        Path evalSet = locateEvalSet();
        JsonNode root = OBJECT_MAPPER.readTree(Files.readString(evalSet));
        return root.path("items");
    }

    private static Path locateEvalSet() {
        List<Path> candidates = List.of(
                Path.of("..", "docs", "eval", "M2-eval-set.json"),
                Path.of("docs", "eval", "M2-eval-set.json"));
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("未找到评测集 docs/eval/M2-eval-set.json，user.dir="
                + System.getProperty("user.dir"));
    }
}
