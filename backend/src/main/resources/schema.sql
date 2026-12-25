CREATE TABLE IF NOT EXISTS faq (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    code VARCHAR(32) NOT NULL DEFAULT '',
    question TEXT NOT NULL,
    answer TEXT NOT NULL,
    aliases TEXT NOT NULL,
    category VARCHAR(64) NOT NULL DEFAULT '通用',
    tags TEXT NOT NULL,
    source VARCHAR(32) NOT NULL DEFAULT 'manual',
    source_ref VARCHAR(512) NOT NULL DEFAULT '',
    support INT NOT NULL DEFAULT 1,
    status VARCHAR(32) NOT NULL DEFAULT 'active',
    origin VARCHAR(32) NOT NULL DEFAULT 'manual',
    question_norm VARCHAR(512) NOT NULL DEFAULT '',
    confidence VARCHAR(16) NOT NULL DEFAULT 'medium',
    scope VARCHAR(64) NOT NULL DEFAULT '未明确',
    valid_from VARCHAR(32) NOT NULL DEFAULT '',
    review_after VARCHAR(32) NOT NULL DEFAULT '',
    alt_answers TEXT NOT NULL,
    conflict_note VARCHAR(1024) NOT NULL DEFAULT '',
    answer_source TEXT NOT NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    KEY idx_faq_code (code),
    KEY idx_faq_status (status),
    KEY idx_faq_norm (question_norm)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 群文件缺项补充消息：记录已经识别过的“补充：字段=内容”回复，防止重复生成。
CREATE TABLE IF NOT EXISTS wecom_archive_file_supplement (
    msg_id VARCHAR(128) PRIMARY KEY,
    file_task_id BIGINT NULL,
    room_id VARCHAR(128) NOT NULL DEFAULT '',
    sender_id VARCHAR(128) NOT NULL DEFAULT '',
    content TEXT NULL,
    parsed_json MEDIUMTEXT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'received',
    result_text TEXT NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    KEY idx_archive_supplement_task (file_task_id),
    KEY idx_archive_supplement_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ticket (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    question TEXT NOT NULL,
    asker VARCHAR(128) NOT NULL DEFAULT '',
    conversation VARCHAR(255) NOT NULL DEFAULT '',
    channel VARCHAR(32) NOT NULL DEFAULT 'api',
    status VARCHAR(32) NOT NULL DEFAULT 'open',
    notify_state VARCHAR(32) NOT NULL DEFAULT 'none',
    hits TEXT NOT NULL,
    intent VARCHAR(64) NOT NULL DEFAULT '',
    subtype VARCHAR(64) NOT NULL DEFAULT '',
    notice TEXT NOT NULL,
    replied TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL,
    resolved_answer TEXT,
    resolved_at DATETIME,
    faq_id BIGINT,
    KEY idx_ticket_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ask_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    question TEXT NOT NULL,
    answer TEXT NOT NULL,
    reply TEXT NOT NULL,
    reply_mode VARCHAR(32) NOT NULL DEFAULT '',
    confidence DOUBLE NOT NULL DEFAULT 0,
    mode VARCHAR(32) NOT NULL DEFAULT '',
    top_faq_id BIGINT,
    matched TINYINT NOT NULL DEFAULT 0,
    ticket_id BIGINT,
    client VARCHAR(64) NOT NULL DEFAULT '',
    asker VARCHAR(128) NOT NULL DEFAULT '',
    conversation VARCHAR(255) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL,
    KEY idx_ask_created (created_at),
    KEY idx_ask_matched (matched)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS app_setting (
    setting_key VARCHAR(128) PRIMARY KEY,
    setting_value TEXT NOT NULL,
    updated_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS app_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(64) NOT NULL,
    email VARCHAR(128) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'user',
    status VARCHAR(16) NOT NULL DEFAULT 'active',
    last_login_at DATETIME NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    UNIQUE KEY uk_app_user_username (username),
    UNIQUE KEY uk_app_user_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS app_session (
    token_hash CHAR(64) PRIMARY KEY,
    user_id BIGINT NULL,
    username VARCHAR(64) NOT NULL DEFAULT '',
    email VARCHAR(128) NOT NULL DEFAULT '',
    role VARCHAR(16) NOT NULL DEFAULT 'user',
    created_at DATETIME NOT NULL,
    expires_at DATETIME NOT NULL,
    KEY idx_session_user (user_id),
    KEY idx_session_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 企业微信智能机器人收到的群消息。
-- 主键用企微原始 msgid：断线重连后企微会重推当日历史消息，靠 INSERT IGNORE 做幂等。
CREATE TABLE IF NOT EXISTS wecom_message (
    msg_id VARCHAR(128) PRIMARY KEY,
    chat_id VARCHAR(128) NOT NULL DEFAULT '',
    chat_type VARCHAR(16) NOT NULL DEFAULT '',
    user_id VARCHAR(64) NOT NULL DEFAULT '',
    content TEXT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'received',
    created_at DATETIME NOT NULL,
    KEY idx_wecom_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 企业微信会话内容存档：按 seq 拉取的本地游标（只有一行 id=1）。
CREATE TABLE IF NOT EXISTS wecom_archive_cursor (
    id INT PRIMARY KEY,
    last_seq BIGINT NOT NULL DEFAULT 0,
    -- 本机上一次成功运行的存活时间；空表示这台库还从未进入过文件处理。
    last_alive_at DATETIME(3) NULL,
    -- 本次进程启动时间，启动前的文件按首次启动/停机重启分别忽略或转入人工队列。
    started_at DATETIME(3) NULL,
    updated_at DATETIME NOT NULL,
    KEY idx_archive_cursor_seq (last_seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 企业微信会话内容存档：解密后的群消息。msg_id 唯一，重复拉取用 INSERT IGNORE 去重。
-- raw_json 保存解密后的原始消息（包含 text/file 等类型自己的内容）。
CREATE TABLE IF NOT EXISTS wecom_archive_message (
    msg_id VARCHAR(128) PRIMARY KEY,
    seq BIGINT NOT NULL,
    room_id VARCHAR(128) NOT NULL DEFAULT '',
    sender_id VARCHAR(128) NOT NULL DEFAULT '',
    msg_type VARCHAR(32) NOT NULL DEFAULT '',
    msg_action VARCHAR(32) NOT NULL DEFAULT '',
    msg_time DATETIME(3) NULL,
    raw_json MEDIUMTEXT NOT NULL,
    created_at DATETIME NOT NULL,
    KEY idx_archive_seq (seq),
    KEY idx_archive_room_time (room_id, msg_time),
    KEY idx_archive_type (msg_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 企业微信内部群信息缓存：roomid -> 群名/群主/公告/成员。
-- name_source=api 表示从 msgaudit/groupchat/get 解析；unsupported 表示该群不支持（例如外部群）。
CREATE TABLE IF NOT EXISTS wecom_archive_group (
    room_id VARCHAR(128) PRIMARY KEY,
    room_name VARCHAR(255) NOT NULL DEFAULT '',
    creator VARCHAR(128) NOT NULL DEFAULT '',
    notice TEXT NULL,
    member_count INT NOT NULL DEFAULT 0,
    members_json MEDIUMTEXT NULL,
    name_source VARCHAR(32) NOT NULL DEFAULT '',
    fetched_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- userid -> 姓名缓存。
CREATE TABLE IF NOT EXISTS wecom_archive_user (
    user_id VARCHAR(128) PRIMARY KEY,
    name VARCHAR(255) NOT NULL DEFAULT '',
    fetched_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 智能机器人回调里的 open_userid（wo...）-> 明文 userid 映射缓存。
CREATE TABLE IF NOT EXISTS wecom_archive_open_user (
    open_user_id VARCHAR(128) PRIMARY KEY,
    user_id VARCHAR(128) NOT NULL DEFAULT '',
    fetched_at DATETIME NOT NULL,
    KEY idx_archive_open_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 群文件自动解析任务：一条群文件消息对应一条记录，负责下载、提交 Python 解析、缺项提示。
CREATE TABLE IF NOT EXISTS wecom_archive_file_task (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    msg_id VARCHAR(128) NOT NULL,
    room_id VARCHAR(128) NOT NULL DEFAULT '',
    group_name VARCHAR(255) NOT NULL DEFAULT '',
    sender_id VARCHAR(128) NOT NULL DEFAULT '',
    sender_name VARCHAR(255) NOT NULL DEFAULT '',
    file_name VARCHAR(512) NOT NULL DEFAULT '',
    file_ext VARCHAR(32) NOT NULL DEFAULT '',
    file_size BIGINT NOT NULL DEFAULT 0,
    md5 VARCHAR(64) NOT NULL DEFAULT '',
    sdk_file_id MEDIUMTEXT NOT NULL,
    local_path VARCHAR(1024) NOT NULL DEFAULT '',
    form_task_id VARCHAR(64) NOT NULL DEFAULT '',
    parse_job_id VARCHAR(64) NOT NULL DEFAULT '',
    parse_status VARCHAR(32) NOT NULL DEFAULT 'pending',
    parse_percent INT NOT NULL DEFAULT 0,
    parse_stage VARCHAR(128) NOT NULL DEFAULT '',
    item_count INT NOT NULL DEFAULT 0,
    missing_json MEDIUMTEXT NULL,
    missing_text TEXT NULL,
    result_json MEDIUMTEXT NULL,
    parse_error VARCHAR(1000) NOT NULL DEFAULT '',
    notify_status VARCHAR(32) NOT NULL DEFAULT 'pending',
    notify_error VARCHAR(1000) NOT NULL DEFAULT '',
    notify_text TEXT NULL,
    -- 手动点“发送群提示”时为 1，允许绕过历史/重复保护；自动流程为 0。
    notify_force TINYINT NOT NULL DEFAULT 0,
    -- 企微消息原始时间（非任务发现时间），用于历史消息/重复提醒保护。
    message_time DATETIME(3) NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    UNIQUE KEY uk_archive_file_msg (msg_id),
    KEY idx_archive_file_status (parse_status),
    KEY idx_archive_file_notify (notify_status),
    KEY idx_archive_file_room (room_id),
    KEY idx_archive_file_dup (room_id, md5, notify_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 自动表单生成异常：记录失败原因，供工作台「生成异常」列人工处理。
CREATE TABLE IF NOT EXISTS wecom_form_generation_exception (
    form_task_id VARCHAR(64) PRIMARY KEY,
    task_name VARCHAR(512) NOT NULL DEFAULT '',
    source VARCHAR(32) NOT NULL DEFAULT 'manual',
    file_task_id BIGINT NULL,
    reason TEXT NULL,
    reported_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    resolved_at DATETIME NULL,
    KEY idx_form_exception_resolved (resolved_at),
    KEY idx_form_exception_reported (reported_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
