package com.ragmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 企业微信「会话内容存档」配置。
 *
 * <p>这些配置来自项目根目录 {@code .env}，经 {@code application.yml} 的
 * {@code app.wecom.archive.*} 注入。SDK、私钥和 Secret 都只留在本地，
 * 云端服务器只作为 SOCKS5 转发出口。</p>
 */
@Component
public class WeComArchiveSettings {
    private final boolean enabled;
    private final String corpId;
    private final String secret;
    private final String privateKeyPath;
    private final String privateKeyPemBase64;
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
    private final int notifyMaxAgeMinutes;
    private final int notifyDedupMinutes;

    public WeComArchiveSettings(
            @Value("${app.wecom.archive.enabled:false}") boolean enabled,
            @Value("${app.wecom.archive.corp-id:}") String corpId,
            @Value("${app.wecom.archive.secret:}") String secret,
            @Value("${app.wecom.archive.private-key-path:}") String privateKeyPath,
            @Value("${app.wecom.archive.private-key-pem-base64:}") String privateKeyPemBase64,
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
            @Value("${app.wecom.archive.file-dir:backend/runtime/archive-files}") String fileDir,
            @Value("${app.wecom.archive.file-parse-enabled:false}") boolean fileParseEnabled,
            @Value("${app.wecom.archive.notify-enabled:false}") boolean notifyEnabled,
            @Value("${app.wecom.archive.notify-max-age-minutes:10}") int notifyMaxAgeMinutes,
            @Value("${app.wecom.archive.notify-dedup-minutes:30}") int notifyDedupMinutes
    ) {
        this.enabled = enabled;
        this.corpId = clean(corpId);
        this.secret = clean(secret);
        this.privateKeyPath = resolveProjectPath(clean(privateKeyPath));
        this.privateKeyPemBase64 = clean(privateKeyPemBase64);
        this.publicKeyVersion = Math.max(1, publicKeyVersion);
        this.sdkLibraryPath = resolveProjectPath(clean(sdkLibraryPath));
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
        this.fileDir = resolveProjectPath(clean(fileDir).isEmpty() ? "backend/runtime/archive-files" : clean(fileDir));
        this.fileParseEnabled = fileParseEnabled;
        this.notifyEnabled = notifyEnabled;
        this.notifyMaxAgeMinutes = Math.max(0, notifyMaxAgeMinutes);
        this.notifyDedupMinutes = Math.max(0, notifyDedupMinutes);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    /** 配置中的相对路径统一相对项目根目录解析（支持从项目根目录或 backend 目录启动）。 */
    private static String resolveProjectPath(String value) {
        if (value == null || value.isBlank()) return "";
        Path path = Path.of(value);
        if (path.isAbsolute()) return path.normalize().toString();
        Path dir = Path.of("").toAbsolutePath().normalize();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("backend").resolve("pom.xml"))
                    && Files.isDirectory(p.resolve("backend-python"))) {
                return p.resolve(path).normalize().toString();
            }
        }
        return dir.resolve(path).normalize().toString();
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

    public String privateKeyPemBase64() {
        return privateKeyPemBase64;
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

    /** 群提示保护：原文消息时间超过该分钟数只解析不提醒；0 表示不按时间过滤。 */
    public int notifyMaxAgeMinutes() {
        return notifyMaxAgeMinutes;
    }

    /** 群提示保护：同群同 MD5 文件的重复提醒判重窗口；0 表示不做重复提醒过滤。 */
    public int notifyDedupMinutes() {
        return notifyDedupMinutes;
    }

    public boolean proxyConfigured() {
        return !proxy.isBlank();
    }

    /** 本地 SDK 正常拉取所需的关键配置是否齐全。 */
    public boolean configured() {
        return enabled && !corpId.isBlank() && !secret.isBlank()
                && (!privateKeyPath.isBlank() || !privateKeyPemBase64.isBlank())
                && !sdkLibraryPath.isBlank();
    }
}
