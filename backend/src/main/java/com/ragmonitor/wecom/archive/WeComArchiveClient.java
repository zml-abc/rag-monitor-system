package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.config.WeComArchiveSettings;
import com.tencent.wework.Finance;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 企业微信会话存档 SDK 的本地封装。
 *
 * <p>只在本机运行：通过配置的 SOCKS5/HTTP 代理访问企业微信，私钥只用于
 * 解开每条消息的 {@code encrypt_random_key}，随后交给 SDK 的 DecryptData 解密正文。</p>
 */
@Slf4j
@Component
public class WeComArchiveClient {
    private final WeComArchiveSettings settings;
    private final ObjectMapper json;
    private final Object sdkLock = new Object();

    private volatile long sdk;
    private volatile PrivateKey privateKey;

    public WeComArchiveClient(WeComArchiveSettings settings, ObjectMapper json) {
        this.settings = settings;
        this.json = json;
    }

    public record EncryptedRecord(
            long seq,
            String msgId,
            int publicKeyVersion,
            String encryptRandomKey,
            String encryptChatMsg
    ) {
    }

    public record ChatPage(List<EncryptedRecord> records) {
        public boolean isEmpty() {
            return records.isEmpty();
        }

        public long maxSeq() {
            return records.stream().mapToLong(EncryptedRecord::seq).max().orElse(0L);
        }
    }

    /**
     * 拉取一页加密消息。返回数据中的 errcode 不为 0 时抛异常，调用方不得推进游标。
     */
    public ChatPage pull(long seq, int limit) {
        long handle = ensureSdk();
        int safeLimit = Math.max(1, Math.min(1000, limit));
        long slice = Finance.NewSlice();
        String raw;
        try {
            synchronized (sdkLock) {
                int rc = Finance.GetChatData(handle, seq, safeLimit,
                        settings.proxy(), settings.proxyPasswd(), settings.timeoutSeconds(), slice);
                if (rc != 0) {
                    throw new WeComArchiveException(rc,
                            "Finance.GetChatData 调用失败 rc=" + rc + " seq=" + seq + " limit=" + safeLimit);
                }
                raw = Finance.GetContentFromSlice(slice);
            }
        } finally {
            Finance.FreeSlice(slice);
        }
        if (raw == null) {
            throw new WeComArchiveException(-1, "Finance.GetChatData 返回空内容 seq=" + seq);
        }

        JsonNode root;
        try {
            root = json.readTree(raw);
        } catch (Exception e) {
            throw new WeComArchiveException(-1, "GetChatData 返回不是合法 JSON: " + e.getMessage(), e);
        }
        int errcode = root.path("errcode").asInt(-1);
        if (errcode != 0) {
            String errmsg = root.path("errmsg").asText("");
            throw new WeComArchiveException(errcode, "GetChatData errcode=" + errcode + " errmsg=" + errmsg);
        }

        List<EncryptedRecord> records = new ArrayList<>();
        JsonNode chatdata = root.path("chatdata");
        if (chatdata.isArray()) {
            for (JsonNode item : chatdata) {
                records.add(new EncryptedRecord(
                        item.path("seq").asLong(0L),
                        item.path("msgid").asText(""),
                        item.path("publickey_ver").asInt(0),
                        item.path("encrypt_random_key").asText(""),
                        item.path("encrypt_chat_msg").asText("")
                ));
            }
        }
        return new ChatPage(List.copyOf(records));
    }

    /**
     * 用本地 RSA 私钥解开 encrypt_random_key，再调用 SDK DecryptData 得到消息明文 JSON。
     */
    public String decrypt(EncryptedRecord record) {
        if (record.publicKeyVersion() != settings.publicKeyVersion()) {
            throw new WeComArchiveException(-1,
                    "消息 publickey_ver=" + record.publicKeyVersion()
                            + " 与本地 WECOM_PUBLIC_KEY_VERSION=" + settings.publicKeyVersion() + " 不一致 seq=" + record.seq());
        }
        long handle = ensureSdk();
        PrivateKey key = privateKey();

        byte[] encryptedKey;
        try {
            encryptedKey = Base64.getDecoder().decode(record.encryptRandomKey());
        } catch (IllegalArgumentException e) {
            throw new WeComArchiveException(-1, "encrypt_random_key 不是合法 base64 seq=" + record.seq(), e);
        }

        String encryptKey;
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.DECRYPT_MODE, key);
            encryptKey = new String(cipher.doFinal(encryptedKey), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new WeComArchiveException(-1,
                    "RSA 解密 encrypt_random_key 失败 seq=" + record.seq() + "：" + e.getMessage(), e);
        }

        long slice = Finance.NewSlice();
        String plain;
        try {
            synchronized (sdkLock) {
                int rc = Finance.DecryptData(handle, encryptKey, record.encryptChatMsg(), slice);
                if (rc != 0) {
                    throw new WeComArchiveException(rc,
                            "Finance.DecryptData 失败 rc=" + rc + " seq=" + record.seq());
                }
                plain = Finance.GetContentFromSlice(slice);
            }
        } finally {
            Finance.FreeSlice(slice);
        }
        if (plain == null) {
            throw new WeComArchiveException(-1, "Finance.DecryptData 返回空内容 seq=" + record.seq());
        }
        return plain;
    }

    /**
     * 下载一条文件/图片等媒体消息，按 SDK 分片（每片最大 512KB）写入 out。
     *
     * @return 写入的总字节数
     */
    public long downloadMedia(String sdkFileId, OutputStream out) throws IOException {
        if (sdkFileId == null || sdkFileId.isBlank()) {
            throw new WeComArchiveException(-1, "sdkfileid 为空，无法下载媒体");
        }
        long handle = ensureSdk();
        String indexBuf = "";
        long total = 0L;
        int chunks = 0;
        while (true) {
            long media = Finance.NewMediaData();
            try {
                int rc;
                synchronized (sdkLock) {
                    rc = Finance.GetMediaData(handle, indexBuf, sdkFileId,
                            settings.proxy(), settings.proxyPasswd(), settings.timeoutSeconds(), media);
                }
                if (rc != 0) {
                    throw new WeComArchiveException(rc,
                            "Finance.GetMediaData 调用失败 rc=" + rc + " chunk=" + chunks);
                }
                byte[] data = Finance.GetData(media);
                if (data != null && data.length > 0) {
                    out.write(data);
                    total += data.length;
                }
                chunks++;
                if (Finance.IsMediaDataFinish(media) == 1) break;
                String next = Finance.GetOutIndexBuf(media);
                indexBuf = next == null ? "" : next;
                if (chunks > 100000) {
                    throw new WeComArchiveException(-1, "媒体下载分片数量异常 chunk=" + chunks);
                }
            } finally {
                Finance.FreeMediaData(media);
            }
        }
        return total;
    }

    private long ensureSdk() {
        long current = sdk;
        if (current != 0) return current;
        synchronized (sdkLock) {
            if (sdk != 0) return sdk;
            if (settings.corpId().isBlank() || settings.secret().isBlank()) {
                throw new WeComArchiveException(-1, "未配置 WECOM_CORP_ID 或 WECOM_ARCHIVE_SECRET");
            }
            try {
                privateKey();
                ArchiveNativeLoader.load(settings.sdkLibraryPath());
                long handle = Finance.NewSdk();
                if (handle == 0) {
                    throw new WeComArchiveException(-1, "Finance.NewSdk 返回 0");
                }
                int rc = Finance.Init(handle, settings.corpId(), settings.secret());
                if (rc != 0) {
                    Finance.DestroySdk(handle);
                    throw new WeComArchiveException(rc, "Finance.Init 失败 rc=" + rc);
                }
                sdk = handle;
                log.info("[wecom-archive] SDK 初始化成功 proxy={} timeout={}s",
                        settings.proxy().isBlank() ? "不使用" : settings.proxy(), settings.timeoutSeconds());
                return handle;
            } catch (WeComArchiveException e) {
                throw e;
            } catch (Throwable e) {
                throw new WeComArchiveException(-1, "初始化会话存档 SDK 失败：" + e.getMessage(), e);
            }
        }
    }

    private PrivateKey privateKey() {
        PrivateKey current = privateKey;
        if (current != null) return current;
        synchronized (sdkLock) {
            if (privateKey != null) return privateKey;
            boolean inline = !settings.privateKeyPemBase64().isBlank();
            if (!inline && settings.privateKeyPath().isBlank()) {
                throw new WeComArchiveException(-1,
                        "未配置 WECOM_PRIVATE_KEY_PEM_BASE64 或 WECOM_PRIVATE_KEY_PATH");
            }
            String source = inline ? "WECOM_PRIVATE_KEY_PEM_BASE64" : settings.privateKeyPath();
            try {
                String pem;
                if (inline) {
                    byte[] decoded = Base64.getDecoder().decode(settings.privateKeyPemBase64());
                    pem = new String(decoded, StandardCharsets.UTF_8);
                } else {
                    pem = Files.readString(Path.of(settings.privateKeyPath()), StandardCharsets.UTF_8);
                }
                String body = pem.replaceAll("-----BEGIN [^-]+-----", "")
                        .replaceAll("-----END [^-]+-----", "")
                        .replaceAll("\\s", "");
                byte[] der = Base64.getDecoder().decode(body);
                privateKey = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(der));
                return privateKey;
            } catch (Exception e) {
                throw new WeComArchiveException(-1,
                        "读取会话存档私钥失败 " + source + "：" + e.getMessage(), e);
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        synchronized (sdkLock) {
            if (sdk != 0) {
                try {
                    Finance.DestroySdk(sdk);
                } catch (Throwable e) {
                    log.debug("[wecom-archive] DestroySdk 失败：{}", e.getMessage());
                }
                sdk = 0;
            }
        }
    }
}
