package com.ragmonitor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.mapper.AskLogMapper;
import com.ragmonitor.model.AskLog;
import com.ragmonitor.model.Faq;
import com.ragmonitor.model.Ticket;
import com.ragmonitor.wecom.WeComNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
public class AskService {
    public static final String INTENT_KNOWLEDGE = "knowledge_question";
    public static final String INTENT_TRANSACTIONAL = "transactional_message";
    public static final String INTENT_IRRELEVANT = "irrelevant";
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
    private static final Pattern ID = Pattern.compile("(?<!\\d)(\\d{4})\\d{10}(\\d{3}[\\dXx])(?!\\d)");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final KnowledgeIndexService knowledgeIndex;
    private final TicketService ticketService;
    private final AskLogMapper askLogMapper;
    private final LlmClient llmClient;
    private final ReplyComposer replyComposer;
    private final ObjectMapper json;
    private final WeComNotifier notifier;

    public AskService(KnowledgeIndexService knowledgeIndex, TicketService ticketService, AskLogMapper askLogMapper,
                      LlmClient llmClient, ReplyComposer replyComposer, ObjectMapper json,
                      WeComNotifier notifier) {
        this.knowledgeIndex = knowledgeIndex;
        this.ticketService = ticketService;
        this.askLogMapper = askLogMapper;
        this.llmClient = llmClient;
        this.replyComposer = replyComposer;
        this.json = json;
        this.notifier = notifier;
    }

    public Map<String, Object> ask(String rawQuestion, String asker, String conversation,
                                   String channel, String client, boolean dryRun) {
        String question = mask(rawQuestion == null ? "" : rawQuestion.trim());
        if (question.isBlank()) throw new IllegalArgumentException("问题为空");
        if (!llmClient.available()) {
            return llmFailure(question, "模型调用", new LlmClient.LlmException("大模型未启用或缺少 API Key", false),
                    asker, conversation, channel, client, dryRun, null);
        }
        Gate gate;
        try {
            gate = gate(question);
        } catch (LlmClient.LlmException e) {
            return llmFailure(question, "门禁判断", e, asker, conversation, channel, client, dryRun, null);
        }
        String basis = "模型判断：" + (gate.reason().isBlank() ? gate.category() : gate.reason());
        if ("chitchat".equals(gate.category())) {
            if (!dryRun) log(question, "", "", 0.0, "silent_chitchat", null, false, null, client, asker, conversation);
            return result(question, "", INTENT_IRRELEVANT, "闲聊/寒暄", basis, "silent_chitchat",
                    asker, conversation, false, "", "", null, false, "low", 0.0, null, "", false, List.of(), dryRun);
        }
        if ("transactional".equals(gate.category())) {
            return silentTicket(question, asker, conversation, channel, client,
                    basis, "transactional_message", "事务性消息",
                    "模型判断为事务性消息：" + basis, "silent_transactional", dryRun, "");
        }

        QuestionCatalog catalog = knowledgeIndex.catalog();
        Faq matched;
        try {
            matched = match(question, catalog);
        } catch (LlmClient.LlmException e) {
            return llmFailure(question, "问题匹配", e, asker, conversation, channel, client, dryRun, gate.reason());
        }
        if (matched == null) {
            // 语义没命中：先让模型按用户原话生成一句友好告知，失败再回退固定文案；
            // 工单照常创建，并把这句话写进内部提示，前端待处理能看到机器人已经怎么回。
            String friendly = friendlyReply(question);
            return silentTicket(question, asker, conversation, channel, client,
                    "门禁：" + (gate.reason().isBlank() ? "需要查知识库" : gate.reason()) + "；匹配：问题清单里没有",
                    "knowledge_question", "知识库没有匹配的问题",
                    "问题清单中没有匹配的条目", "no_match", dryRun, friendly);
        }

        String answer = matched.getAnswer() == null ? "" : matched.getAnswer().trim();
        String reviewAfter = matched.getReviewAfter() == null ? "" : matched.getReviewAfter();
        boolean stale = !reviewAfter.isBlank() && reviewAfter.compareTo(LocalDate.now().toString()) <= 0;
        List<Map<String, Object>> sources = List.of(source(matched));
        ReplyComposer.Result composed = replyComposer.compose(question, matched, stale);
        if (!dryRun) {
            log(question, answer, composed.reply(), 1.0, composed.mode(), matched.getId(), true, null, client,
                    asker, conversation);
        }
        Map<String, Object> response = result(question, answer, INTENT_KNOWLEDGE, "一般知识提问",
                "门禁：" + (gate.reason().isBlank() ? "需要查知识库" : gate.reason()) + "；匹配：" + catalog.keyOf(matched),
                "kb", asker, conversation, true, "high", reviewAfter, matched.getId(), false,
                "high", 1.0, matched.getId(), reviewAfter, stale, sources, dryRun);
        response.put("reply", composed.reply());
        response.put("reply_mode", composed.mode());
        return response;
    }

    private Map<String, Object> silentTicket(String question, String asker, String conversation, String channel,
                                              String client, String basis, String intent, String subtype,
                                              String reason, String mode, boolean dryRun, String reply) {
        Long ticketId = null;
        boolean notified = false;
        String notice = notice(intent, subtype, conversation, asker, question, reason);
        if (reply != null && !reply.isBlank()) notice = notice + "\n已回复用户：" + reply;
        if (!dryRun) {
            Ticket ticket = ticketService.create(question, asker, conversation, channel, intent, subtype, notice, "[]");
            ticketId = ticket.getId();
            notified = notifier.willNotify();
            notifier.notifyFallbackAsync(ticket, notice);
            log(question, "", reply, 0.0, mode, null, false, ticketId, client, asker, conversation);
        }
        Map<String, Object> response = result(question, "", intent, subtype, basis, mode, asker, conversation, true,
                "low", "", null, dryRun, "low", 0.0, ticketId, "", false, List.of(), dryRun,
                notice, reason, notified);
        if (reply != null && !reply.isBlank()) {
            response.put("reply", reply);
            response.put("reply_mode", "ai_fallback");
        }
        return response;
    }

    /**
     * 语义没命中时给客户的一句友好告知。
     *
     * <p>只负责“已记录、已转人工”，不允许回答业务问题或编造规则；模型不可用时回退固定文案，
     * 保证这条链路始终有对外回复、工单始终能建。</p>
     */
    private String friendlyReply(String question) {
        try {
            String reply = llmClient.chat(NO_MATCH_REPLY_SYSTEM, NO_MATCH_REPLY_USER.formatted(question), 80, 0.4);
            reply = reply == null ? "" : reply.trim()
                    .replaceAll("^[\"'“”‘’]+|[\"'“”‘’]+$", "").trim();
            if (reply.isBlank()) throw new LlmClient.LlmException("友好回复为空", false);
            return reply.length() > 60 ? reply.substring(0, 60) + "…" : reply;
        } catch (Exception e) {
            log.warn("[LLM] 未命中友好回复生成失败，使用兜底文案：{}", e.getMessage());
            return notifier.willNotify()
                    ? "这个问题我先记下了，已通知项目组，稍后会有同事回复你。"
                    : "这个问题我先记下了，稍后会有同事回复你。";
        }
    }

    private Map<String, Object> llmFailure(String question, String stage, LlmClient.LlmException error,
                                           String asker, String conversation, String channel, String client,
                                           boolean dryRun, String gateReason) {
        String detail = error.timeout() ? stage + "超时：" + error.getMessage() : stage + "失败：" + error.getMessage();
        if (gateReason != null && !gateReason.isBlank()) detail += "（门禁：" + gateReason + "）";
        log.error("[LLM] {}｜原文：{}", detail, question);
        String subtype = "模型超时/不可用";
        String notice = notice(INTENT_KNOWLEDGE, subtype, conversation, asker, question, detail);
        Long ticketId = null;
        boolean notified = false;
        if (!dryRun) {
            Ticket ticket = ticketService.create(question, asker, conversation, channel,
                    INTENT_KNOWLEDGE, subtype, notice, "[]");
            ticketId = ticket.getId();
            notified = notifier.willNotify();
            notifier.notifyFallbackAsync(ticket, notice);
            log(question, "", "", 0.0, "llm_error", null, false, ticketId, client, asker, conversation);
        }
        return result(question, "", INTENT_KNOWLEDGE, subtype, detail, "llm_error", asker, conversation,
                true, "low", "", null, dryRun, "low", 0.0, ticketId, "", false, List.of(), dryRun, notice, detail, notified);
    }

    private Map<String, Object> result(String question, String answer, String intent, String subtype,
                                       String basis, String mode, String asker, String conversation,
                                       boolean needHuman, String confidence, String reviewAfter, Long faqId,
                                       boolean stale, String confidenceLevel, double score, Long ticketId,
                                       String review, boolean staleField, List<Map<String, Object>> sources,
                                       boolean dryRun) {
        return result(question, answer, intent, subtype, basis, mode, asker, conversation, needHuman,
                confidence, reviewAfter, faqId, stale, confidenceLevel, score, ticketId, review, staleField,
                sources, dryRun, "", "", false);
    }

    private Map<String, Object> result(String question, String answer, String intent, String subtype,
                                       String basis, String mode, String asker, String conversation,
                                       boolean needHuman, String confidence, String reviewAfter, Long faqId,
                                       boolean stale, String confidenceLevel, double score, Long ticketId,
                                       String review, boolean staleField, List<Map<String, Object>> sources,
                                       boolean dryRun, String notice, String reason, boolean notified) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("question", question);
        result.put("answer", answer == null ? "" : answer);
        result.put("reply", answer == null ? "" : answer);
        result.put("reply_mode", "");
        result.put("intent", intent);
        result.put("subtype", subtype);
        result.put("internal_notice", notice);
        result.put("intent_basis", basis);
        result.put("matched", faqId != null);
        result.put("need_human", needHuman);
        result.put("transfer_reason", reason);
        result.put("confidence", confidenceLevel);
        result.put("confidence_score", score);
        result.put("mode", mode);
        result.put("faq_id", faqId);
        result.put("matched_knowledge_id", faqId);
        result.put("review_after", review);
        result.put("stale", staleField);
        result.put("sources", sources == null ? List.of() : sources);
        result.put("ticket_id", ticketId);
        result.put("notified", notified);
        result.put("asker", asker);
        result.put("conversation", conversation);
        result.put("dry_run", dryRun);
        return result;
    }

    private Gate gate(String question) {
        String raw = llmClient.chat(GATE_SYSTEM, GATE_USER.formatted(question), 120);
        JsonNode data = extractJson(raw);
        if (data == null) throw new LlmClient.LlmException("门禁返回无法解析", false);
        JsonNode needNode = data.get("need_kb");
        Boolean need = needNode == null ? null : (needNode.isBoolean() ? needNode.asBoolean() : boolValue(needNode.asText()));
        String category = data.path("category").asText("").toLowerCase();
        if (need == null) {
            if (List.of("knowledge", "transactional", "chitchat").contains(category)) need = "knowledge".equals(category);
            else throw new LlmClient.LlmException("门禁缺少 need_kb", false);
        }
        if (need) category = "knowledge";
        else if (!List.of("transactional", "chitchat").contains(category)) category = "transactional";
        return new Gate(category, data.path("reason").asText(""));
    }

    private Faq match(String question, QuestionCatalog catalog) {
        if (catalog.size() == 0) return null;
        String raw = llmClient.chat(MATCH_SYSTEM, MATCH_USER.formatted(catalog.text(), question), 120);
        JsonNode data = extractJson(raw);
        if (data == null) {
            Faq bare = catalog.lookupKey(raw.trim());
            if (bare != null) return bare;
            throw new LlmClient.LlmException("匹配结果无法解析", false);
        }
        JsonNode idNode = data.get("id");
        if (idNode == null || idNode.isNull() || (idNode.isTextual() && idNode.asText().isBlank())) return null;
        String value = idNode.asText("").trim();
        if (List.of("null", "none", "无", "无匹配", "没有").contains(value.toLowerCase())) return null;
        Faq matched = catalog.lookupKey(value);
        if (matched == null) matched = catalog.lookupQuestion(value);
        if (matched != null) return matched;
        throw new LlmClient.LlmException("匹配结果不在问题清单内：" + value, false);
    }

    private void log(String question, String answer, String reply, double confidence, String mode, Long topFaqId,
                     boolean matched, Long ticketId, String client, String asker, String conversation) {
        AskLog row = new AskLog();
        row.setQuestion(question);
        row.setAnswer(answer == null ? "" : answer);
        row.setReply(reply == null ? "" : reply);
        row.setReplyMode(mode == null ? "" : mode);
        row.setConfidence(confidence);
        row.setMode(mode);
        row.setTopFaqId(topFaqId);
        row.setMatched(matched ? 1 : 0);
        row.setTicketId(ticketId);
        row.setClient(client == null ? "" : client);
        row.setAsker(asker == null ? "" : asker);
        row.setConversation(conversation == null ? "" : conversation);
        row.setCreatedAt(LocalDateTime.now());
        askLogMapper.insert(row);
    }

    private static Map<String, Object> source(Faq faq) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("type", "faq");
        source.put("id", faq.getId());
        source.put("code", faq.getCode());
        source.put("question", faq.getQuestion());
        source.put("answer", faq.getAnswer());
        source.put("category", faq.getCategory());
        source.put("source_ref", faq.getSourceRef());
        source.put("review_after", faq.getReviewAfter());
        return source;
    }

    private static String notice(String intent, String subtype, String conversation, String sender,
                                 String question, String reason) {
        String head = INTENT_KNOWLEDGE.equals(intent) ? "【机器人未答上·请人工补充】" : "【需人工及时回复·机器人未发言】";
        String next = INTENT_KNOWLEDGE.equals(intent)
                ? "→ 请项目组在群内回复，并把标准答案补成知识条目"
                : "→ 请项目组尽快在群内人工回复";
        return String.join("\n", head,
                "会话：" + (conversation == null || conversation.isBlank() ? "-" : conversation)
                        + " ｜ 客户：" + (sender == null || sender.isBlank() ? "未知" : sender)
                        + " ｜ 时间：" + LocalDateTime.now().format(TIME),
                "原文：" + question,
                "类型：" + subtype,
                "原因：" + reason,
                next);
    }

    private JsonNode extractJson(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```[A-Za-z]*\\s*", "").replaceFirst("\\s*```$", "");
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        try {
            return json.readTree(text.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private static Boolean boolValue(String value) {
        String text = value == null ? "" : value.trim().toLowerCase();
        if (List.of("true", "1", "yes", "y", "是", "需要", "要").contains(text)) return true;
        if (List.of("false", "0", "no", "n", "否", "不需要", "不要").contains(text)) return false;
        return null;
    }

    private static String mask(String text) {
        String masked = ID.matcher(text).replaceAll("$1**********$2");
        return PHONE.matcher(masked).replaceAll("$1****$2");
    }

    private record Gate(String category, String reason) {}

    private static final String GATE_SYSTEM = """
            你是企业微信客服机器人的前置门禁，只判断客户这句话要不要查“资产知识库”来回答，不回答客户。

            知识库收录的是固定资产管理业务的标准口径：入固标准、入库资料、折旧、月报年报、处置盘点、系统操作等。

            判为 knowledge（需要查库）：
            - 在问规则、口径、定义、标准、资料清单、操作步骤、系统怎么用；
            - 例如“低于1000要入固吗”“入库要什么资料”“月报几号前报”。

            判为 transactional（不需要查库，但需要人去做）：
            - 约时间、问排期、催办进度；
            - 要求我们派人、查数、填表、截图、发文件、改东西；
            - 提交材料、反馈问题、投诉或表达情绪。

            判为 chitchat（不需要查库，也不用打扰人）：
            - 问候、寒暄、感谢、收到、闲聊、表情，以及与工作无关的话。

            拿不准时：在问业务规则的选 knowledge；在让人做事或催结果的选 transactional。
            只输出一个 JSON 对象，不要加代码块、不要解释：
            {"need_kb": true, "category": "knowledge", "reason": "问的是入固标准"}
            category 只能是 knowledge / transactional / chitchat，reason 不超过 20 个字。
            """;

    private static final String GATE_USER = """
            【客户消息】
            %s

            只输出 JSON。
            """;

    private static final String MATCH_SYSTEM = """
            你是知识库问题匹配器。下面【问题清单】是知识库里已有的问题（只有问题，没有答案）。
            请判断【客户问题】与清单里的哪一条是同一个问题，只负责指路，不回答客户。

            规则：
            1. 只能选清单里真实存在的编号，编号必须原样输出；
            2. 同义说法、口语改写、常见错别字算同一条；判断是不是“同一件事”，要同时看：
               - 问的对象是否一致（入库资料 / 月报时间 / 某个具体物品要不要入固……）；
               - 要的东西是否一致（要标准、要资料、要步骤、要时间、要编号，不能混）；
            3. 对象一致但诉求不同，不算同一条。例如客户问“月报单户表怎么填”，清单只有“月报什么时间报、要什么资料”，不能选；
            4. 清单只有通用标准、客户问某个具体物品，除非清单里明确提到这个物品，否则不算同一条；
            5. 宁可不匹配，也不要选一条话题相近的；
            6. 不允许编造编号，不允许回答客户问题，不允许解释；
            7. 没有真正匹配的条目就输出 null，不要勉强选一条。

            只输出一个 JSON 对象，不要加代码块：
            {"id": "RK-001"}
            没有匹配时：
            {"id": null}
            """;

    private static final String MATCH_USER = """
            【问题清单】
            %s

            【客户问题】
            %s

            只输出 JSON。
            """;

    /** 没命中时给客户的一句话：只做友好告知，绝不代替人工回答业务问题。 */
    private static final String NO_MATCH_REPLY_SYSTEM = """
            你是固定资产知识库客服机器人。用户问了一个知识库暂时没有收录的问题。
            请用一句友好、简短的中文回复用户：说明这个问题已经记录并转给项目组同事，稍后会有同事回复。

            要求：
            1. 只输出一句话，不超过 45 个字；
            2. 不要回答业务问题、不要猜测规则、不要编造答案；
            3. 不要提“知识库没有匹配”“模型”等内部说法；
            4. 不要加引号、表情或解释。

            只输出这一句回复，不要加代码块。
            """;

    private static final String NO_MATCH_REPLY_USER = """
            【用户问题】
            %s

            只输出这一句回复。
            """;
}
