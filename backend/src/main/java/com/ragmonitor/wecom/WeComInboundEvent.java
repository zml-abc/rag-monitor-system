package com.ragmonitor.wecom;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 智能机器人长连接收到的一帧回调。
 *
 * @param cmd   命令：aibot_msg_callback / aibot_event_callback
 * @param reqId 平台下发的 req_id，回复时必须原样带回
 * @param body  与 URL 回调明文同构的消息体
 */
public record WeComInboundEvent(String cmd, String reqId, JsonNode body) {
}
