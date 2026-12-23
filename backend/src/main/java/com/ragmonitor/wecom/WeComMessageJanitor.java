package com.ragmonitor.wecom;

import com.ragmonitor.mapper.WeComMessageMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 清理消息幂等表。
 *
 * <p>企微只在当日重推历史消息，保留 30 天足够覆盖去重窗口，也避免 `wecom_message`
 * 无限增长。每天凌晨低峰执行一次。</p>
 */
@Slf4j
@Component
public class WeComMessageJanitor {
    private static final int KEEP_DAYS = 30;

    private final WeComMessageMapper messages;

    public WeComMessageJanitor(WeComMessageMapper messages) {
        this.messages = messages;
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void purge() {
        try {
            int removed = messages.deleteBefore(LocalDateTime.now().minusDays(KEEP_DAYS));
            if (removed > 0) {
                log.info("[wecom] 清理 {} 条超过 {} 天的消息去重记录", removed, KEEP_DAYS);
            }
        } catch (Exception e) {
            log.warn("[wecom] 清理消息去重记录失败：{}", e.getMessage());
        }
    }
}
