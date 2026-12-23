package com.ragmonitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ragmonitor.mapper.AskLogMapper;
import com.ragmonitor.mapper.FaqMapper;
import com.ragmonitor.mapper.TicketMapper;
import com.ragmonitor.model.AskLog;
import com.ragmonitor.wecom.WeComChatDirectory;
import com.ragmonitor.wecom.archive.WeComArchiveDirectory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class StatsService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final FaqMapper faqMapper;
    private final TicketMapper ticketMapper;
    private final AskLogMapper askLogMapper;
    private final WeComArchiveDirectory archiveDirectory;
    private final WeComChatDirectory chatDirectory;

    public StatsService(FaqMapper faqMapper, TicketMapper ticketMapper, AskLogMapper askLogMapper,
                        WeComArchiveDirectory archiveDirectory, WeComChatDirectory chatDirectory) {
        this.faqMapper = faqMapper;
        this.ticketMapper = ticketMapper;
        this.askLogMapper = askLogMapper;
        this.archiveDirectory = archiveDirectory;
        this.chatDirectory = chatDirectory;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> faq = new LinkedHashMap<>();
        faq.putAll(mapCounts(faqMapper.statusCounts()));
        faq.put("captured_this_week", faqMapper.createdSince(LocalDateTime.now().minusDays(7)));
        result.put("faq", faq);
        result.put("tickets", mapCounts(ticketMapper.statusCounts()));
        result.put("ask", window(30));
        result.put("ask_today", window(1));
        result.put("ask_7d", window(7));
        return result;
    }

    private Map<String, Object> window(int days) {
        LocalDateTime since = LocalDateTime.now().minusDays(days);
        long total = askLogMapper.selectCount(Wrappers.<AskLog>lambdaQuery().ge(AskLog::getCreatedAt, since));
        long matched = askLogMapper.selectCount(Wrappers.<AskLog>lambdaQuery()
                .ge(AskLog::getCreatedAt, since).eq(AskLog::getMatched, 1));
        long errors = askLogMapper.selectCount(Wrappers.<AskLog>lambdaQuery()
                .ge(AskLog::getCreatedAt, since).eq(AskLog::getMode, "llm_error"));
        List<Map<String, Object>> recent = new ArrayList<>();
        for (Map<String, Object> row : askLogMapper.recent(since)) {
            Map<String, Object> item = new LinkedHashMap<>();
            String client = text(row.get("client"));
            String asker = text(row.get("asker"));
            String conversation = text(row.get("conversation"));
            item.put("question", row.get("question"));
            item.put("answer", row.get("answer"));
            item.put("confidence", row.get("confidence"));
            item.put("matched", row.get("matched"));
            item.put("mode", row.get("mode"));
            // 已回答消息也要展示群名和发送人；企微来源的 asker/roomid 需转成展示名。
            item.put("asker", asker);
            item.put("conversation", conversation);
            item.put("asker_name", askerName(asker, conversation, client));
            item.put("conversation_name", conversationName(conversation, client));
            item.put("created_at", formatDate(row.get("created_at")));
            recent.add(item);
        }
        List<Map<String, Object>> topMiss = new ArrayList<>();
        for (Map<String, Object> row : askLogMapper.topMiss(since)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("question", row.get("question"));
            item.put("n", row.get("n"));
            topMiss.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("matched", matched);
        result.put("missed", total - matched);
        result.put("errors", errors);
        result.put("match_rate", total == 0 ? 0.0 : Math.round((matched * 10000.0 / total)) / 10000.0);
        result.put("recent", recent);
        result.put("top_miss", topMiss);
        return result;
    }

    private static Map<String, Long> mapCounts(List<Map<String, Object>> rows) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            result.put(String.valueOf(row.get("status")), ((Number) row.get("n")).longValue());
        }
        return result;
    }

    private static String formatDate(Object value) {
        if (value instanceof LocalDateTime time) return time.format(TIME);
        return value == null ? "" : String.valueOf(value);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 与 TicketService.askerName 相同的展示口径：企微 open_userid → 通讯录/存档姓名。 */
    private String askerName(String asker, String conversation, String client) {
        if (asker.isBlank()) return "";
        if (!"aibot".equalsIgnoreCase(client)) return asker;
        if (simulatedConversation(conversation)) return asker;
        return archiveDirectory.displayUserNameForWeComAsker(asker);
    }

    /** 与 TicketService.conversationName 相同的展示口径：企微 roomid → 官方群名/手工映射。 */
    private String conversationName(String conversation, String client) {
        if (conversation.isBlank()) return "";
        boolean wecom = "aibot".equalsIgnoreCase(client);
        if (wecom && simulatedConversation(conversation)) {
            String mapped = chatDirectory.nameOf(conversation);
            return mapped.isBlank() ? "未命名群聊" : mapped;
        }
        if (wecom) {
            if (conversation.startsWith("single:")) return "单聊";
            String archiveName = archiveDirectory.displayGroupName(conversation);
            if (!archiveName.isBlank() && !"未知群聊".equals(archiveName)) return archiveName;
            String mapped = chatDirectory.nameOf(conversation);
            if (!mapped.isBlank()) return mapped;
            return "未知群聊";
        }
        String mapped = chatDirectory.nameOf(conversation);
        if (!mapped.isBlank()) return mapped;
        if (conversation.startsWith("single:")) return "单聊";
        return "";
    }

    private static boolean simulatedConversation(String conversation) {
        return conversation != null
                && (conversation.startsWith("mock") || conversation.startsWith("wrSimulated"));
    }
}
