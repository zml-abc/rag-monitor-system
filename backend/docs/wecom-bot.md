---
title: 企业微信群机器人接入（智能机器人 · 长连接）
---

# 企业微信群机器人接入

本文说明如何把本项目的问答能力接到**企业微信群里**：群成员 `@机器人` 提问，后端按知识库回答；答不上来时保持群内静默、把工单提醒推到项目组群。

> 结论先行：**企业微信「群机器人 webhook」只能发消息，收不到群消息。**
> 要在群里接收 @ 消息，必须使用企业微信的**「智能机器人」**能力。本项目采用它的
> **API 模式 / 长连接**：由后端主动连企业微信服务器，因此**不需要公网 IP、不需要域名、
> 不需要内网穿透**，本机 `127.0.0.1:8080` 就能用。

---

## 1. 两条通道，不要混用

| 通道 | 方向 | 本项目用途 | 配置 |
|---|---|---|---|
| 群机器人 webhook | 后端 → 群（单向） | 答不上来时提醒项目组 | `app.wecom.webhook-url` |
| 智能机器人（长连接） | 双向 | 接收群里 @机器人 的提问并回复 | `app.wecom.aibot.*` |

前端设置页里的「企业微信 webhook」是第一条通道；本文新增的是第二条。

---

## 2. 企业微信后台配置（一次性）

以下操作需要**企业微信管理员**账号，界面名称以你后台实际版本为准。

1. 登录 [企业微信管理后台](https://work.weixin.qq.com/)。
2. 进入 **应用管理 → 智能机器人**（部分版本叫「AI 助手」或「智能机器人」）。
   如果找不到入口，通常是企业未开通该能力，或当前账号不是管理员。
3. **创建智能机器人**：填写名称（例如「资产知识库」）、头像、简介，可见范围选项目组。
4. 在机器人详情里把接收消息方式设为 **API 模式 / 长连接**（不是「回调地址」）。
5. 复制两个凭证：
   - **Bot ID**（形如 `aibot_xxxxxxxx` 或一串 ID）
   - **Secret**（长连接专用密钥；不是群机器人的 webhook key）
6. 把机器人**添加进项目群**：群设置 → 群机器人 → 添加机器人 → 选择刚创建的智能机器人。
   群里出现机器人后，成员发送 `@资产知识库 低于1000元要入固定资产吗` 即可提问。

> 机器人被拉进多个群时，所有群都会触发后端。若只想服务指定群，请配置第 3 节的
> `WECOM_AIBOT_CHAT_IDS` 白名单。

---

## 3. 后端配置

### 3.1 推荐：写在 `backend/.env`

`application.yml` 已开启 `spring.config.import: optional:file:./.env[.properties]`，
在 `backend/` 目录下新建 `.env`（该文件已在 `backend/.gitignore` 中忽略，不要提交）：

```properties
# 智能机器人（长连接）
WECOM_AIBOT_ENABLED=true
WECOM_AIBOT_BOT_ID=你的BotID
WECOM_AIBOT_SECRET=你的Secret

# 可选：只允许这些群/会话使用，逗号分隔。留空=机器人被拉进哪个群都能答。
# 群 ID 可在后端日志或 wecom_message.chat_id 里看到，形如 wrXXXXXXXXXXXXXXXX
WECOM_AIBOT_CHAT_IDS=

# 可选行为开关（默认值如下）
WECOM_AIBOT_REPLY_ON_NO_MATCH=true
WECOM_AIBOT_REPLY_ON_ERROR=true
WECOM_AIBOT_MAX_CONCURRENT=3
WECOM_AIBOT_TIMEOUT_SECONDS=60

# 内部提醒群（群机器人 webhook）：机器人答不上来时推给项目组
WECOM_WEBHOOK_URL=https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=你的key

# 大模型
DEEPSEEK_API_KEY=你的DeepSeekKey
```

改完重启后端（`start.bat`）即可。YAML 里的 `${WECOM_AIBOT_*:默认值}` 也支持直接用系统环境变量。

> 现有前端「运行设置」页只有 webhook、API Key 等字段，没有 Bot ID / Secret 输入框；
> 这两项走 `.env` 或下面的设置接口即可。设置页里的「回调密钥」状态会在机器人配置完成后
> 显示为「已配置」，可以据此确认后端已认到配置。

### 3.2 在设置接口里保存（写入数据库，立即生效）

适合不想改环境变量的场景。先登录拿 token，再 `POST /api/settings`：

```powershell
$login = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/login' -Method Post `
  -ContentType 'application/json' -Body '{"account":"admin","password":"你的ADMIN_PASSWORD"}'
$body = '{"wecom":{"aibot":{"enabled":true,"bot_id":"你的BotID","secret":"你的Secret","chat_ids":""}}}'
Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/settings' -Method Post `
  -Headers @{ Authorization = "Bearer $($login.token)" } `
  -ContentType 'application/json' -Body $body
```

保存后长连接会自动重连，不需要重启。注意：这样会把 Secret 明文写进 MySQL 的
`app_setting` 表，权限和备份要自己管好；优先推荐 `.env`。

### 3.3 配置项说明

| 配置键 | 环境变量 | 默认值 | 说明 |
|---|---|---|---|
| `app.wecom.aibot.enabled` | `WECOM_AIBOT_ENABLED` | `false` | 总开关 |
| `app.wecom.aibot.bot-id` | `WECOM_AIBOT_BOT_ID` | 空 | 智能机器人 Bot ID |
| `app.wecom.aibot.secret` | `WECOM_AIBOT_SECRET` | 空 | 长连接 Secret |
| `app.wecom.aibot.ws-url` | `WECOM_AIBOT_WS_URL` | `wss://openws.work.weixin.qq.com` | 企微长连接地址 |
| `app.wecom.aibot.chat-ids` | `WECOM_AIBOT_CHAT_IDS` | 空 | 群白名单，空=不限制 |
| `app.wecom.aibot.reply-on-no-match` | `WECOM_AIBOT_REPLY_ON_NO_MATCH` | `true` | 知识库没命中时是否回一句“已记录” |
| `app.wecom.aibot.reply-on-error` | `WECOM_AIBOT_REPLY_ON_ERROR` | `true` | 模型/网络故障时是否回失败提示 |
| `app.wecom.aibot.max-concurrent` | `WECOM_AIBOT_MAX_CONCURRENT` | `3` | 同时处理的提问数，超出直接回“稍后再问” |
| `app.wecom.aibot.timeout-seconds` | `WECOM_AIBOT_TIMEOUT_SECONDS` | `60` | 单条提问的总超时 |
| `app.wecom.aibot.placeholder` | `WECOM_AIBOT_PLACEHOLDER` | `正在查询知识库，请稍等…` | 等待时的气泡文案 |

---

## 4. 启动与验证

1. 停掉旧后端，重新执行 `backend/start.bat`（代码变了必须重新打包）。
2. 看日志应出现：
   ```text
   [wecom] 智能机器人长连接启动中 bot_id=…xxxx 群白名单=不限制
   [wecom] 智能机器人长连接已就绪 bot_id=…xxxx
   ```
   如果一直停在「启动中」或反复重连，看第 6 节。
3. 打开状态接口（需要登录 token）：
   ```powershell
   Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/wecom/status' `
     -Headers @{ Authorization = "Bearer $token" } | ConvertTo-Json -Depth 6
   ```
   期望 `connection.state = "ready"`、`connection.connected = true`。
4. 在群里 `@机器人` 问一个知识库里的问题，例如「低于1000元要入固定资产吗」。
   应看到「正在查询知识库，请稍等…」气泡，几秒后被正式答案替换。
5. 再问一个知识库里没有的问题，项目组群应收到一条「机器人未答上·请人工补充」的提醒。

---

## 5. 运行行为（和前端问答一致的部分）

群消息最终都走 `AskService.ask(...)`，渠道记为 `wecom`、客户端记为 `aibot`，所以：

| 情况 | 群里表现 | 数据 |
|---|---|---|
| 命中知识库 | 回复重组后的答案（失败时回标准答案原文） | `ask_log` 记 `matched=1` |
| 知识问题但没命中 | 回模型按原话生成的一句友好告知（失败回退「这个问题我先记下了…」） | 建工单 + 内部群提醒 |
| 事务性消息（约时间、催办、让人干活） | **不说话**（静默），清掉“正在输入”气泡 | 建工单 + 内部群提醒 |
| 寒暄/闲聊 | **不说话** | 记 `silent_chitchat` |
| 大模型超时/不可用 | 回「抱歉，机器人暂时查询不了…」 | 建工单 + 内部群提醒 |
| 并发超过上限 | 回「提问比较集中，请稍等…」 | 不建工单 |
| 同一 `msgid` 重复推送 | 忽略，不重复回答 | `wecom_message` 幂等 |

补充说明：

- **去重**：企微长连接断线重连后会重推当日历史消息，`wecom_message` 表以 `msgid` 为主键
  做 `INSERT IGNORE`，重启服务也不会重复回答旧问题。
- **白名单**：`chat-ids` 非空时，不在名单里的群和单聊都会被静默忽略；被忽略时日志会打印
  `chatId`，可以据此补名单。
- **未命中友好回复**：模型只负责生成“已记录、已转项目组、稍后回复”这一句话，不允许回答
  业务问题或编造规则；模型异常时自动回退固定文案。工单的内部提示里会多一行
  `已回复用户：…`，前端待处理详情展示这句话，并每 15 秒轮询新工单弹提示。
- **人工兜底**：内部群提醒由 `WECOM_WEBHOOK_URL` 发出；`WECOM_NOTIFY_ON_FALLBACK=false`
  可整条关掉（关掉后工单照建、待处理照常显示，只是不再在群里发「机器人未答上」）；
  没配置 webhook 时工单只入库，不推送。
- **统计**：`GET /api/wecom/status` 里的 `messages` 是本次进程内的计数（重启清零）；
  历史数据看监控主页的统计和 `ask_log` / `ticket`。

---

## 6. 排错

| 现象 | 原因 | 处理 |
|---|---|---|
| 日志反复「建立连接失败/订阅被拒绝 errcode=853000」 | Bot ID 和 Secret 填反、填错，或不是长连接凭证 | 回后台重新复制；确认不是群机器人 webhook key |
| 订阅返回 40008 | 平台不接受 `text` 回复帧 | 本项目已统一使用 `stream` 帧，出现请升级代码 |
| 回复报 846608 | 流式气泡不存在 | 本项目复用入站 `stream.id`；若平台未下发 `stream` 才会新建，检查回调体 |
| 群里没反应，状态 `ready` | 群不在白名单 / 未 @机器人 / 消息不是文字 | 看日志 `忽略未授权会话`、`忽略非文字消息` |
| 状态 `stopped`，`last_error=已被新的机器人连接接管` | 同一 Bot 有另一个进程/实例在连（企微只允许一个长连接） | 关掉重复实例，再 `POST /api/wecom/reconnect` |
| 反复重连，最后 `心跳超时` | 本机到 `openws.work.weixin.qq.com` 的网络被代理/防火墙拦截 | 放行 443 出站；必要时配置 `WECOM_AIBOT_WS_URL` |
| 内部群没收到提醒 | 未配置 webhook / `notify_on_fallback=false` / 超过 20 条每分钟 | 用设置页「测试 webhook」验证；降低提醒频率 |
| 群里回复「抱歉，机器人暂时查询不了」 | 大模型 Key 失效、网络不通或超时 | 看后端日志 `[LLM]`；在设置页换 Key 或调大超时 |

手动重连（管理员）：

```powershell
Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/wecom/reconnect' -Method Post `
  -Headers @{ Authorization = "Bearer $token" }
```

---

## 7. 已知限制

1. **一个 Bot 同时只能有一条长连接**。本机跑一个后端即可；不要同时开两个实例连同一个 Bot，
   否则会互相顶掉（后连的接管，先连的收到 `disconnected_event` 后停下）。
   当前版本只实现**长连接**接入；如果你的企微后台只提供「回调 URL」模式，需要把后端部署到
   有公网地址的服务器并补一个 `/api/wecom/callback` 的验签解密入口，本仓库暂未包含。
2. **不支持图片、文件、语音提问**。非文字消息会回一句「目前只支持文字提问」。
3. **不是逐字流式输出**。当前是「占位 → 完整答案」两帧；知识答案本身只有几百字，
   体验上等价于“几秒后一次性出现”。后续要逐字输出可在 `WeComBotService` 里按累积全文分帧。
4. **回复窗口 10 分钟**。正常问答几秒完成；若模型长时间卡住，超过窗口的回复平台会丢弃。
5. **长连接断开期间的消息收不到**。企微不会补推断线期间的消息（重连后会重推当日历史，
   已由 `msgid` 去重拦住），关键问题请用户重发。
6. **Secret 是敏感信息**。不要提交到仓库、不要发群；泄露后在后台重置 Secret 并更新 `.env`。

---

## 8. 代码位置（便于二次开发）

| 文件 | 作用 |
|---|---|
| `wecom/WeComGateway.java` | WebSocket 连接、订阅、心跳、重连、帧收发 |
| `wecom/WeComBotService.java` | 群消息解析、白名单、幂等、占位/终帧回复 |
| `wecom/WeComBotManager.java` | 生命周期与状态 |
| `wecom/WeComNotifier.java` | 内部群 webhook 提醒（20 条/分钟限流） |
| `config/WeComBotSettings.java` | 智能机器人配置 |
| `config/WeComNotifySettings.java` | 内部群通知配置 |
| `controller/WeComBotController.java` | `/api/wecom/status`、`/api/wecom/reconnect` |
| `schema.sql` → `wecom_message` | 消息幂等/审计表 |

协议实现参考了企业微信智能机器人 API 模式（`aibot_subscribe` / `aibot_msg_callback` /
`aibot_respond_msg`，`stream` 帧全量替换语义）。平台行为可能调整，升级企微客户端后
建议先在测试群验证一遍。
