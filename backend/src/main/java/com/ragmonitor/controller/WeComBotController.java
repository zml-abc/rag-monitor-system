package com.ragmonitor.controller;

import com.ragmonitor.wecom.WeComBotManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 智能机器人运维接口。
 *
 * <p>{@code GET /api/wecom/status} 任何登录用户可看；{@code POST /api/wecom/reconnect}
 * 需要管理员，用于「被新连接接管」或改完凭证后手动重连。</p>
 */
@RestController
@RequestMapping("/api/wecom")
public class WeComBotController {
    private final WeComBotManager manager;

    public WeComBotController(WeComBotManager manager) {
        this.manager = manager;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("settings", manager.settingsView());
        result.put("connection", manager.status());
        return result;
    }

    @PostMapping("/reconnect")
    public Map<String, Object> reconnect() {
        manager.reconnect();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("connection", manager.status());
        return result;
    }
}
