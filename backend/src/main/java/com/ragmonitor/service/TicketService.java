package com.ragmonitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.mapper.TicketMapper;
import com.ragmonitor.model.Faq;
import com.ragmonitor.model.Ticket;
import com.ragmonitor.wecom.WeComChatDirectory;
import com.ragmonitor.wecom.archive.WeComArchiveDirectory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class TicketService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final TicketMapper mapper;
    private final FaqService faqService;
    private final ObjectMapper json;
    private final WeComChatDirectory chatDirectory;
    private final WeComArchiveDirectory archiveDirectory;

    public TicketService(TicketMapper mapper, FaqService faqService, ObjectMapper json,
                         WeComChatDirectory chatDirectory, WeComArchiveDirectory archiveDirectory) {
        this.mapper = mapper;
        this.faqService = faqService;
        this.json = json;
        this.chatDirectory = chatDirectory;
        this.archiveDirectory = archiveDirectory;
    }

    public List<Map<String, Object>> list(String status, int limit) {
        var wrapper = Wrappers.<Ticket>lambdaQuery()
                .orderByDesc(Ticket::getId)
                .last("LIMIT " + Math.max(1, Math.min(limit, 500)));
        if (status != null && !status.isBlank()) wrapper.eq(Ticket::getStatus, status);
        return mapper.selectList(wrapper).stream().map(this::view).toList();
    }

    public Ticket get(Long id) {
        return mapper.selectById(id);
    }

    public Map<String, Object> detail(Long id) {
        Ticket ticket = mapper.selectById(id);
        return ticket == null ? null : view(ticket);
    }

    public Ticket create(String question, String asker, String conversation, String channel,
                         String intent, String subtype, String notice, String hits) {
        Ticket ticket = new Ticket();
        ticket.setQuestion(question);
        ticket.setAsker(asker == null ? "" : asker);
        ticket.setConversation(conversation == null ? "" : conversation);
        ticket.setChannel(channel == null ? "api" : channel);
        ticket.setStatus("open");
        ticket.setNotifyState("skipped");
        ticket.setHits(hits == null ? "[]" : hits);
        ticket.setIntent(intent == null ? "" : intent);
        ticket.setSubtype(subtype == null ? "" : subtype);
        ticket.setNotice(notice == null ? "" : notice);
        ticket.setReplied(0);
        ticket.setCreatedAt(LocalDateTime.now());
        mapper.insert(ticket);
        return ticket;
    }

    /** 只更新通知状态，避免为一条通知把整张工单读回来再写回去。 */
    public void markNotifyState(Long id, String state) {
        if (id == null) return;
        Ticket patch = new Ticket();
        patch.setId(id);
        patch.setNotifyState(state == null || state.isBlank() ? "none" : state);
        mapper.updateById(patch);
    }

    @Transactional
    public Map<String, Object> resolve(Long id, String answer, boolean createFaq, String category, String scope, String answerer) {
        Ticket ticket = mapper.selectById(id);
        if (ticket == null) return null;
        Long faqId = null;
        if (createFaq) {
            if (answer == null || answer.isBlank()) {
                return Map.of("ok", false, "error", "沉淀为知识条目必须填写标准答复", "faq_id", null);
            }
            Faq existing = faqService.findByNorm(FaqService.norm(ticket.getQuestion()));
            if (existing == null) {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("question", ticket.getQuestion());
                body.put("answer", answer);
                body.put("category", category == null || category.isBlank() ? "通用" : category);
                body.put("scope", scope == null || scope.isBlank() ? "未明确" : scope);
                body.put("confidence", "high");
                body.put("status", "active");
                body.put("source_ref", "ticket:" + id);
                body.put("answer_source", List.of(Map.of(
                        "conversation", ticket.getConversation(),
                        "sender", answerer == null || answerer.isBlank() ? "项目组" : answerer,
                        "sent_at", LocalDateTime.now().format(TIME),
                        "quote", answer.length() > 200 ? answer.substring(0, 200) : answer
                )));
                Faq faq = faqService.create(body);
                faqId = faq.getId();
            } else {
                faqId = existing.getId();
            }
        }
        ticket.setStatus("answered");
        ticket.setResolvedAnswer(answer == null ? "" : answer);
        ticket.setResolvedAt(LocalDateTime.now());
        ticket.setFaqId(faqId);
        mapper.updateById(ticket);
        return Map.of("ok", true, "faq_id", faqId == null ? "" : faqId);
    }

    public Map<String, Object> view(Ticket ticket) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", ticket.getId());
        row.put("question", ticket.getQuestion());
        row.put("asker", ticket.getAsker());
        row.put("asker_name", askerName(ticket));
        row.put("conversation", ticket.getConversation());
        row.put("conversation_name", conversationName(ticket));
        row.put("channel", ticket.getChannel());
        row.put("status", ticket.getStatus());
        row.put("notify_state", ticket.getNotifyState());
        row.put("hits", parseHits(ticket.getHits()));
        row.put("intent", ticket.getIntent());
        row.put("subtype", ticket.getSubtype());
        row.put("notice", ticket.getNotice());
        row.put("ai_reply", aiReplyOf(ticket.getNotice()));
        row.put("replied", ticket.getReplied());
        row.put("created_at", ticket.getCreatedAt() == null ? "" : ticket.getCreatedAt().format(TIME));
        row.put("resolved_answer", ticket.getResolvedAnswer());
        row.put("resolved_at", ticket.getResolvedAt() == null ? "" : ticket.getResolvedAt().format(TIME));
        row.put("faq_id", ticket.getFaqId());
        return row;
    }

    /**
     * 待处理页面展示用的群名：取根目录 .env 的 WECOM_CHAT_NAMES_JSON 映射；
     * 没配映射的企微群聊显示「未命名群聊」，单聊显示「单聊」，非企微来源留空。
     */
    private String conversationName(Ticket ticket) {
        String conversation = ticket.getConversation();
        boolean wecom = "wecom".equalsIgnoreCase(ticket.getChannel());
        if (wecom && simulatedConversation(conversation)) {
            String mapped = chatDirectory.nameOf(conversation);
            return mapped.isBlank() ? "未命名群聊" : mapped;
        }
        if (wecom && conversation != null && !conversation.isBlank()) {
            if (conversation.startsWith("single:")) return "单聊";
            String archiveName = archiveDirectory.displayGroupName(conversation);
            if (!archiveName.isBlank() && !"未知群聊".equals(archiveName)) return archiveName;
            String mapped = chatDirectory.nameOf(conversation);
            if (!mapped.isBlank()) return mapped;
            return "未知群聊";
        }
        String mapped = chatDirectory.nameOf(conversation);
        if (!mapped.isBlank()) return mapped;
        if (conversation != null && conversation.startsWith("single:")) return "单聊";
        if (wecom && conversation != null && !conversation.isBlank()) return "未命名群聊";
        return "";
    }

    /**
     * 待处理页面展示用发送人姓名。企微来源的 asker 是 open_userid，用存档接口转成姓名；
     * 查不到时返回“未知成员”，前端不显示原始 ID。
     */
    private String askerName(Ticket ticket) {
        String asker = ticket.getAsker();
        if (asker == null || asker.isBlank()) return "未知";
        if ("wecom".equalsIgnoreCase(ticket.getChannel())) {
            if (simulatedConversation(ticket.getConversation())) return asker;
            return archiveDirectory.displayUserNameForWeComAsker(asker);
        }
        return asker;
    }

    private static boolean simulatedConversation(String conversation) {
        return conversation != null && (conversation.startsWith("mock") || conversation.startsWith("wrSimulated"));
    }

    /** 从内部提示里取出「已回复用户：…」，供待处理页展示机器人已经怎么回。 */
    private static String aiReplyOf(String notice) {
        if (notice == null || notice.isBlank()) return "";
        for (String line : notice.split("\\R")) {
            String text = line.trim();
            if (text.startsWith("已回复用户：")) return text.substring("已回复用户：".length()).trim();
        }
        return "";
    }

    private List<?> parseHits(String hits) {
        try {
            if (hits == null || hits.isBlank()) return List.of();
            return json.readValue(hits, new TypeReference<List<Object>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
