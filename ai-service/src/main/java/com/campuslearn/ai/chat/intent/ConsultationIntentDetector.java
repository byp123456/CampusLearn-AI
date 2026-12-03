package com.campuslearn.ai.chat.intent;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 咨询/服务意图检测（M2 G5 MAJ-01 重写：可解释评分规则，替代 T2.14 的 22 条按 N 集语义拟定的正则）。
 *
 * <p><b>为什么需要</b>：N 集是「课程咨询/服务」类问题（是否零基础可学、更新与购买承诺、讲义/课件资源、
 * 难度人群、学习节奏、就业作品集等），其答案不在任何课程<em>知识库语料</em>中。仅靠相似度阈值会把其中
 * 一部分（top1 相似度 0.50–0.64 &gt; 0.5）送进模型强答，产生「课程承诺类」无依据回答（M2-eval-report §11.6
 * 预验证 N 兜底仅 42.31%）。因此在<b>检索/模型之前</b>做意图判定：命中即走 FAQ 兜底（FAQ 库为空则
 * {@code fallbackType=NONE} + “未找到可靠内容，建议联系教师”），{@code citations=[]}。
 *
 * <p><b>评分模型（可解释、可审计）</b>：
 * <pre>
 * 服务意图得分 serviceScore = 强信号命中数×{@value #STRONG_SIGNAL_WEIGHT}
 *                          + 课程语境命中数×{@value #CONTEXT_SIGNAL_WEIGHT}
 *                          + 弱服务词命中×{@value #WEAK_SIGNAL_WEIGHT}
 * 技术抑制分 techPenalty   = min(技术词命中组数×{@value #TECH_SIGNAL_WEIGHT}, {@value #TECH_PENALTY_CAP})
 * 最终得分 score           = serviceScore − techPenalty
 * 判定 consultation        = score ≥ {@value #DECISION_THRESHOLD}
 * </pre>
 *
 * <p><b>为什么这样设计</b>：
 * <ul>
 *   <li>强信号是「课程服务语义」词/短语（购买/价格/退款/讲义/课件/大纲/零基础/先修/转行/在职/难度/人群/
 *       推荐/补学/证书/就业/岗位/简历/作品集/答疑/老师/系统支持…），单一强信号即可判定；</li>
 *   <li>课程语境（这门课/本课程/课程内容/学完…）与弱服务词只做加权，避免「课程」一词出现在技术问题里
 *       （如 pgvector「带课程过滤的 topK 检索」）就被误判；</li>
 *   <li>技术词（源码/代码/环境变量/端口/索引/事务/算法/内存/配置/Windows/Linux…）做负向抑制，
 *       防止「Spring 事务源码的作用是什么」「Windows 上如何配置 JDK 环境变量」等合法技术问题被短路；
 *       抑制分封顶 {@value #TECH_PENALTY_CAP}，保证「课程代码案例支持哪些系统（Windows/Mac/Linux）」
 *       这类含技术词的合法咨询问题仍可命中；</li>
 *   <li>不使用整句/具体评测问题硬编码；规则按「服务语义类别」维护，新增表述只需补通用词/短语。</li>
 * </ul>
 *
 * <p><b>质量目标（由 {@code ConsultationIntentDetectorTest} 离线锁定，读取 {@code docs/eval/M2-eval-set.json}）</b>：
 * <ul>
 *   <li>评测集 N 集 <b>26/26 命中</b>（咨询问题必须兜底）；P 集 <b>74/74 不命中</b>（技术问答不得削弱主链路）；</li>
 *   <li>未见测试集（构造时未参与本类规则拟定）：正例（N 语义改写/新表述）召回 <b>≥90%</b>；
 *       技术负例误判率 <b>≤5%</b>（G5 审查基线为未见正例 2/25、未见技术误判 7/21）。</li>
 * </ul>
 *
 * <p><b>边界</b>：只在答疑链路「检索前」做短路；未命中则完全保持原 RAG 流程；规则不引入模型调用/额外依赖。
 * 判定过程通过 {@link #evaluate(String)} 返回命中标签与分数，便于测试与排障追溯（{@link IntentDecision}）。
 */
@Component
public class ConsultationIntentDetector {

    /** 强服务意图信号权重：单一强信号即可判定。 */
    static final int STRONG_SIGNAL_WEIGHT = 5;
    /** 课程语境信号权重（「这门课/本课程/课程内容/学完」等）。 */
    static final int CONTEXT_SIGNAL_WEIGHT = 3;
    /** 弱服务词权重（「课程/资料/推荐/更新」等，单独不足以判定）。 */
    static final int WEAK_SIGNAL_WEIGHT = 1;
    /** 技术词每命中一组扣分。 */
    static final int TECH_SIGNAL_WEIGHT = 2;
    /** 技术词扣分上限：避免含少量技术词的合法咨询（如“支持哪些系统 Windows/Mac/Linux”）被误杀。 */
    static final int TECH_PENALTY_CAP = 3;
    /** 判定阈值：服务分减技术抑制分达到该值才判定为咨询意图。 */
    public static final int DECISION_THRESHOLD = 5;

    /** 强服务意图信号（26 组，按语义类别命名；每组命中 +{@value #STRONG_SIGNAL_WEIGHT}）。 */
    private static final List<Signal> STRONG_SIGNALS = List.of(
            signal("TRADE", "购买|买课|下单|支付|付款|报名|开发票"),
            signal("PRICE", "价格|多少钱|费用|收费|免费|优惠|折扣|发票|退款|退费|有效期|反复观看|观看期限|回放|直播|录播"),
            signal("FOUNDATION", "零基础|基础差|没有基础|无基础|有基础"),
            signal("PREREQUISITE", "先修|前置课程|前置知识|预备知识|提前准备|需要准备"),
            signal("CAREER_TRANSITION", "转行|在职|在校|学生党"),
            signal("AUDIENCE", "人群|适合.{0,4}(人群|什么人|什么基础|新手|小白)|适合.{0,8}(水平|基础)|适不适合自己|适合自己"),
            signal("PACE", "学习周期|多久学完|学多久|能学多久|学完.{0,6}多久|多长时间.{0,4}(课|学|看)|每周.{0,6}(学时|时间|安排)|学时"),
            signal("CONTENT_DEPTH", "理论还是实操|实操占比|(理论|实操).{0,6}(占比|比例)|偏.{0,2}(理论|实操)|实操.{0,4}多"),
            signal("UPDATE", "持续更新|后续更新|定期更新|更新内容|更新频率|更新周期|会不会更新|会更新|更新吗|内容过时|最新技术版本|技术版本|版本过时|过时"),
            signal("OUTLINE", "课程大纲|大纲目录|课程目录|先看大纲|大纲|章节.{0,8}(顺序|安排)"),
            signal("RESOURCE", "讲义|课件|拓展阅读|补充讲解|预习资料|配套资料|学习资料|资料下载|资料.{0,4}(获取|提供|下载)|试看|试听|授课形式"),
            signal("DATA_SOURCE", "数据集|(源码|代码|案例|项目).{0,10}(获取|下载|在哪)|(获取|下载).{0,10}(源码|数据集|资料)"),
            signal("REMEDIAL", "补学|跟不上"),
            signal("KEY_POINT", "重点.{0,6}难点|难点.{0,6}重点|核心必学|必学章节"),
            signal("SELF_TEST", "阶段性小结|阶段自测|检验学习效果|自测"),
            signal("ENV_SUPPORT", "支持.{0,6}(系统|平台|环境)|系统.{0,4}支持|兼容.{0,4}(windows|mac|linux)|windows.{0,12}(mac|linux)|(windows|mac|linux).{0,12}(支持|环境)"),
            signal("COURSE_LEVEL", "入门.{0,8}(进阶|高阶)|(进阶|高阶).{0,8}入门|进阶课程|高阶课程|课程.{0,4}(难度|级别)"),
            signal("DIFFICULTY", "课程难度|难度.{0,6}(水平|如何|怎么样)"),
            signal("CAREER_VALUE", "作品集|求职|就业|岗位|简历|能做什么项目|独立做.{0,6}项目"),
            signal("SERVICE_ROLE", "证书|答疑|老师|教师|讲师|授课|讲课风格"),
            signal("RECOMMEND", "推荐.{0,8}(课程|资料|学习)|接着学|下一步学|接下来学"),
            signal("FIT", "匹配度|企业实际|工作需求|特定行业|通用场景|行业场景|实际工作"),
            signal("TEACHING_STYLE", "只教调用|调用工具|会不会讲|讲.{0,4}底层原理|底层原理.{0,4}(吗|么)"),
            signal("GOAL", "学完.{0,10}(能|可以|达到|水平|程度)|能学到什么|达到什么(水平|程度)|值不值|值得(学|买)"),
            signal("CLASS_LENGTH", "一节课.{0,8}(多长|时间)|碎片化|整块时间|每天.{0,6}(学|时间)"),
            signal("ORDER", "跳过.{0,8}(章节|部分|内容)|(章节|部分|内容).{0,8}(跳过|快速过)|快速过|按顺序学|必须按顺序")
    );

    /** 课程语境信号（2 组，每组命中 +{@value #CONTEXT_SIGNAL_WEIGHT}）。 */
    private static final List<Signal> CONTEXT_SIGNALS = List.of(
            signal("COURSE_CONTEXT", "这门课|本课程|这个课程|该课程|课程内容|课程里面|课程中|课程的|课程会|课程有"
                    + "|课程支持|课程需要|课程讲|课程学"),
            signal("LEARNING_CONTEXT", "学完|学习这门|学习本课程|学了这门")
    );

    /** 弱服务词（1 组，命中 +{@value #WEAK_SIGNAL_WEIGHT}；单独不足以判定）。 */
    private static final List<Signal> WEAK_SIGNALS = List.of(
            signal("WEAK_SERVICE_VOCAB", "课程|学习|资料|推荐|更新|目录|章节|大纲|案例|项目|系统|支持|入门|进阶|高阶"
                    + "|难度|适合|周期|人群")
    );

    /** 技术词抑制信号（3 组，每组命中 −{@value #TECH_SIGNAL_WEIGHT}，总扣分封顶 {@value #TECH_PENALTY_CAP}）。 */
    private static final List<Signal> TECH_SIGNALS = List.of(
            signal("TECH_PROGRAMMING", "源码|代码|函数|变量|环境变量|端口|索引|事务|算法|内存|线程|进程|死锁|隔离级别"
                    + "|隔离|复杂度|链表|二叉树|递归|排序|哈希|数组|数据库|查询|缓存|注解|依赖注入|依赖|编译|报错|异常"
                    + "|原理|机制|作用|实现|请求|响应|序列化|部署|架构|中间件|框架|组件|集群|持久化|回滚|传播行为"
                    + "|分库分表|慢查询|调优|排查|配置|性能|优化|参数|模型|向量|检索|召回|评测|切分|字段|锁|日志|接口"
                    + "|注入|代理|反射|容器|字节码|垃圾回收|协议|并发|幂等|熔断|限流|超时|编排|向量化|索引结构|sql|api|http|tcp"),
            signal("TECH_ENGLISH", "spring|boot|redis|mysql|vue|java|python|typescript|javascript|axios|pinia|rag|llm"
                    + "|pgvector|embedding|chunk|explain|hnsw|jvm|maven|mybatis|docker|kubernetes|linux|windows|macos"
                    + "|git|npm|node|json|nginx|css|html"),
            signal("TECH_OS", "操作系统|mac|ubuntu|centos")
    );

    /**
     * 是否为「咨询/服务意图」（N 集语义）问题。
     *
     * @param question 用户问题原文（可为 null/空白；空白返回 false，交由参数校验处理）
     * @return true=命中咨询意图，应在检索/模型前走 FAQ 兜底；false=走原 RAG 流程
     */
    public boolean isConsultation(String question) {
        return evaluate(question).consultation();
    }

    /**
     * 可解释判定：返回分数、服务/技术信号命中标签，便于测试断言/排障追溯。
     *
     * @param question 用户问题原文（null/空白返回「非咨询、0 分」）
     * @return 判定结果（{@code score >= DECISION_THRESHOLD} 即 consultation=true）
     */
    public IntentDecision evaluate(String question) {
        if (question == null || question.isBlank()) {
            return new IntentDecision(false, 0, 0, 0, List.of(), List.of());
        }
        String normalized = question.toLowerCase(Locale.ROOT);
        List<String> serviceSignals = new ArrayList<>();
        List<String> techSignals = new ArrayList<>();
        int serviceScore = collect(STRONG_SIGNALS, STRONG_SIGNAL_WEIGHT, normalized, serviceSignals);
        serviceScore += collect(CONTEXT_SIGNALS, CONTEXT_SIGNAL_WEIGHT, normalized, serviceSignals);
        serviceScore += collect(WEAK_SIGNALS, WEAK_SIGNAL_WEIGHT, normalized, serviceSignals);
        int techScore = collect(TECH_SIGNALS, TECH_SIGNAL_WEIGHT, normalized, techSignals);
        int techPenalty = Math.min(techScore, TECH_PENALTY_CAP);
        int score = serviceScore - techPenalty;
        return new IntentDecision(score >= DECISION_THRESHOLD, score, serviceScore, techPenalty,
                List.copyOf(serviceSignals), List.copyOf(techSignals));
    }

    /** 规则总数（测试/留证用；分类计数见 {@link #strongSignalCount()} 等）。 */
    public static int ruleCount() {
        return STRONG_SIGNALS.size() + CONTEXT_SIGNALS.size() + WEAK_SIGNALS.size() + TECH_SIGNALS.size();
    }

    /** 强服务意图信号组数。 */
    public static int strongSignalCount() {
        return STRONG_SIGNALS.size();
    }

    /** 课程语境信号组数。 */
    public static int contextSignalCount() {
        return CONTEXT_SIGNALS.size();
    }

    /** 弱服务词组数。 */
    public static int weakSignalCount() {
        return WEAK_SIGNALS.size();
    }

    /** 技术抑制信号组数。 */
    public static int techSignalCount() {
        return TECH_SIGNALS.size();
    }

    private static int collect(List<Signal> signals, int weight, String question, List<String> matched) {
        int score = 0;
        for (Signal signal : signals) {
            if (signal.pattern().matcher(question).find()) {
                score += weight;
                matched.add(signal.label());
            }
        }
        return score;
    }

    private static Signal signal(String label, String regex) {
        return new Signal(label, Pattern.compile(regex));
    }

    /**
     * 可解释判定结果。
     *
     * @param consultation  是否判定为咨询/服务意图
     * @param score         最终得分（serviceScore − techPenalty）
     * @param serviceScore  服务意图原始得分（强/语境/弱信号加权）
     * @param techPenalty   技术词抑制分（已封顶，从 serviceScore 中扣除）
     * @param serviceSignals 命中的服务意图信号标签（去重前按规则顺序）
     * @param techSignals   命中的技术词信号标签
     */
    public record IntentDecision(
            boolean consultation,
            int score,
            int serviceScore,
            int techPenalty,
            List<String> serviceSignals,
            List<String> techSignals) {

        /** 判定摘要（日志/排障用，不含用户问题原文）。 */
        public String summary() {
            return "consultation=" + consultation
                    + " score=" + score
                    + " serviceScore=" + serviceScore
                    + " techPenalty=" + techPenalty
                    + " serviceSignals=" + serviceSignals
                    + " techSignals=" + techSignals;
        }
    }

    /** 规则：标签 + 正则（规则内容集中维护，便于审计）。 */
    private record Signal(String label, Pattern pattern) {
    }
}
