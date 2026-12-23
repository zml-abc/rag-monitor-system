package com.ragmonitor.wecom.archive;

/** 会话存档 SDK 调用或响应错误，保留企业微信返回码方便排查。 */
public class WeComArchiveException extends RuntimeException {
    private final int code;

    public WeComArchiveException(int code, String message) {
        super(message);
        this.code = code;
    }

    public WeComArchiveException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public int code() {
        return code;
    }
}
