package com.ragmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 企业微信「会话内容存档」配置。
 *
 * <p>这些配置来自 {@code backend/.env}，经 {@code application.yml} 的
 * {@code app.wecom.archive.*} 注入。SDK、私钥和 Secret 都只留在本地，
 * 云端服务器只作为 SOCKS5 转发出口。</p>
 */
@Component
public class WeComArchiveSettings {
    private final boolean enabled;
    private final String corpId;
    private final String secret;
    private final String privateKeyPath;
    private final int publicKeyVersion;
    private final String sdkLibraryPath;
    private final String proxy;
    private final String proxyUsername;
    private final String proxyPassword;
    private final long pollIntervalMs;
    private final int pageSize;
    private final int maxPagesPerRun;
    private final int timeoutSeconds;
    private final Set<String> roomIds;
    private final boolean includeDirect;
    private final Set<String> targetGroupNames;
    private final String formApiBaseUrl;
    private final String fileDir;
    private final boolean fileParseEnabled;
    private final boolean notifyEnabled;

    public WeComArchiveSettings(
            @Value("${app.wecom.archive.enabled:false}") boolean enabled,
            @Value("${app.wecom.archive.corp-id:}") String corpId,
            @Value("${app.wecom.archive.secret:}") String secret,
            @Value("${app.wecom.archive.private-key-path:}") String privateKeyPath,
            @Value("${app.wecom.archive.public-key-version:1}") int publicKeyVersion,
            @Value("${app.wecom.archive.sdk-library-path:}") String sdkLibraryPath,
            @Value("${app.wecom.archive.proxy:}") String proxy,
            @Value("${app.wecom.archive.proxy-username:}") String proxyUsername,
            @Value("${app.wecom.archive.proxy-password:}") String proxyPassword,
            @Value("${app.wecom.archive.poll-interval-ms:5000}") long pollIntervalMs,
            @Value("${app.wecom.archive.page-size:200}") int pageSize,
            @Value("${app.wecom.archive.max-pages-per-run:10}") int maxPagesPerRun,
            @Value("${app.wecom.archive.timeout-seconds:20}") int timeoutSeconds,
            @Value("${app.wecom.archive.room-ids:}") String roomIds,
            @Value("${app.wecom.archive.include-direct:false}") boolean includeDirect,
            @Value("${app.wecom.archive.target-group-names:}") String targetGroupNames,
            @Value("${app.wecom.archive.form-api-base-url:http://127.0.0.1:8000}") String formApiBaseUrl,
            @Value("${app.wecom.archive.file-dir:runtime/archive-files}") String fileDir,
            @Value("${app.wecom.archive.file-parse-enabled:false}") boolean fileParseEnabled,
            @Value("${app.wecom.archive.notify-enabled:false}") boolean notifyEnabled
    ) {
        this.enabled = enabled;
        this.corpId = clean(corpId);
        this.secret = clean(secret);
        this.privateKeyPath = clean(privateKeyPath);
        this.publicKeyVersion = Math.max(1, publicKeyVersion);
        this.sdkLibraryPath = clean(sdkLibraryPath);
        this.proxy = clean(proxy);
        this.proxyUsername = clean(proxyUsername);
        this.proxyPassword = proxyPassword == null ? "" : proxyPassword.trim();
        this.pollIntervalMs = Math.max(1000L, pollIntervalMs);
        this.pageSize = Math.max(1, Math.min(1000, pageSize));
        this.maxPagesPerRun = Math.max(1, Math.min(100, maxPagesPerRun));
        this.timeoutSeconds = Math.max(5, Math.min(120, timeoutSeconds));
        this.roomIds = parseRoomIds(roomIds);
        this.includeDirect = includeDirect;
        // .env 是 properties 语义，中文值会被按 ISO-8859-1 读成 mojibake；这里按 UTF-8 还原一次。
        this.targetGroupNames = parseRoomIds(repairLatin1Utf8(targetGroupNames));
        this.formApiBaseUrl = clean(formApiBaseUrl).isEmpty()
                ? "http://127.0.0.1:8000" : clean(formApiBaseUrl).replaceAll("/+$", "");
        this.fileDir = clean(fileDir).isEmpty() ? "runtime/archive-files" : clean(fileDir);
        this.fileParseEnabled = fileParseEnabled;
        this.notifyEnabled = notifyEnabled;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static Set<String> parseRoomIds(String text) {
        if (text == null || text.isBlank()) return Set.of();
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        String cleaned = text.replace("[", "").replace("]", "")
                .replace("\"", "").replace("'", "");
        for (String item : cleaned.split("[,;\\s]+")) {
            String value = item.trim();
            if (!value.isEmpty()) ids.add(value);
        }
        return Collections.unmodifiableSet(ids);
    }

    private static String repairLatin1Utf8(String value) {
        if (value == null || value.isEmpty()) return "";
        boolean hasLatin1High = value.chars().anyMatch(c -> c >= 0x80 && c <= 0xFF);
        if (!hasLatin1High) return value;
        String decoded = new String(value.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        return decoded.indexOf('\uFFFD') >= 0 ? value : decoded;
    }

    public boolean enabled() {
        return enabled;
    }

    public String corpId() {
        return corpId;
    }

    public String secret() {
        return secret;
    }

    public String privateKeyPath() {
        return privateKeyPath;
    }

    public int publicKeyVersion() {
        return publicKeyVersion;
    }

    public String sdkLibraryPath() {
        return sdkLibraryPath;
    }

    public String proxy() {
        return proxy;
    }

    public String proxyUsername() {
        return proxyUsername;
    }

    public String proxyPassword() {
        return proxyPassword;
    }

    /** SDK 的 passwd 参数格式：user_name:passwd。SSH 隧道没有认证时返回空字符串。 */
    public String proxyPasswd() {
        if (proxyUsername.isBlank()) return "";
        return proxyUsername + ":" + proxyPassword;
    }

    public long pollIntervalMs() {
        return pollIntervalMs;
    }

    public int pageSize() {
        return pageSize;
    }

    public int maxPagesPerRun() {
        return maxPagesPerRun;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    public Set<String> roomIds() {
        return roomIds;
    }

    public boolean includeDirect() {
        return includeDirect;
    }

    public Set<String> targetGroupNames() {
        return targetGroupNames;
    }

    public String formApiBaseUrl() {
        return formApiBaseUrl;
    }

    public String fileDir() {
        return fileDir;
    }

    public Path fileDirPath() {
        return Path.of(fileDir).toAbsolutePath().normalize();
    }

    public boolean fileParseEnabled() {
        return fileParseEnabled;
    }

    public boolean notifyEnabled() {
        return notifyEnabled;
    }

    public boolean proxyConfigured() {
        return !proxy.isBlank();
    }

    /** 本地 SDK 正常拉取所需的关键配置是否齐全。 */
    public boolean configured() {
        return enabled && !corpId.isBlank() && !secret.isBlank()
                && !privateKeyPath.isBlank() && !sdkLibraryPath.isBlank();
    }
}
