package com.campuslearn.ai.support;

/**
 * 测试语料生成器（Markdown/TXT/DOCX），保证内容长度足以切出多块且包含中文/英文/句号边界。
 */
public final class RagFixtures {

    private RagFixtures() {
    }

    /** 生成约 1800–2200 字符的 Markdown 知识库文档（含标题/段落/句子边界）。 */
    public static String markdown(String topic, String marker) {
        StringBuilder builder = new StringBuilder();
        builder.append("# ").append(topic).append(" 课程知识库\n\n");
        builder.append("本文档用于 M2 RAG 入库管道集成测试。").append(marker).append("\n\n");
        for (int i = 1; i <= 12; i++) {
            builder.append("## 第").append(i).append("节 ").append(topic).append("核心要点\n\n");
            builder.append("这是关于").append(topic).append("的第").append(i)
                    .append("个知识点说明。它包含定义、典型使用场景与常见误区。")
                    .append("学习时建议结合示例代码与课堂练习理解其边界条件。")
                    .append("若遇到异常，请先检查配置与版本，再查看日志中的 traceId。\n\n");
        }
        builder.append("## 小结\n\n以上内容由 CampusLearn AI 知识库维护。\n");
        return builder.toString();
    }

    /** 生成纯文本（含段落空行），用于 TXT 下载/解析。 */
    public static String plainText(String topic, String marker) {
        StringBuilder builder = new StringBuilder();
        builder.append(topic).append(" 纯文本笔记 ").append(marker).append("\n\n");
        for (int i = 1; i <= 8; i++) {
            builder.append("第").append(i).append("段：").append(topic)
                    .append(" 的要点说明包含边界条件与注意事项。\n\n");
        }
        return builder.toString();
    }
}
