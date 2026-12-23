package com.ragmonitor.wecom.archive;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 加载企业微信会话存档本地 SDK。
 *
 * <p>Windows 上只设置 {@code java.library.path} 时，JVM 能找到
 * {@code WeWorkFinanceSdk.dll}，但找不到它依赖的 OpenSSL/curl DLL，会报
 * “Can't find dependent libraries”。这里先按绝对路径加载依赖 DLL，再加载主 DLL。</p>
 */
public final class ArchiveNativeLoader {
    private static volatile String configuredDir = "";
    private static volatile boolean loaded;

    private ArchiveNativeLoader() {
    }

    public static synchronized void load(String sdkDir) {
        if (sdkDir != null && !sdkDir.isBlank()) configuredDir = sdkDir.trim();
        load();
    }

    public static synchronized void load() {
        if (loaded) return;
        String dir = configuredDir;
        if (dir.isBlank()) dir = System.getProperty("wecom.archive.sdk-path", "");
        if (dir.isBlank()) dir = System.getenv("WECOM_SDK_LIBRARY_PATH");
        if (dir == null || dir.isBlank()) {
            throw new IllegalStateException("未配置会话存档 SDK 目录（WECOM_SDK_LIBRARY_PATH）");
        }
        Path root = Path.of(dir).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("会话存档 SDK 目录不存在: " + root);
        }
        try {
            if (isWindows()) {
                // 依赖必须先于主 DLL 加载；文件名来自 SDK v2.0 Windows 发行包。
                for (String dep : List.of("libcrypto-1_1-x64.dll", "libssl-1_1-x64.dll", "libcurl-x64.dll")) {
                    Path p = root.resolve(dep);
                    if (Files.isRegularFile(p)) System.load(p.toString());
                }
                Path main = root.resolve("WeWorkFinanceSdk.dll");
                if (!Files.isRegularFile(main)) {
                    throw new IllegalStateException("SDK 目录缺少 WeWorkFinanceSdk.dll: " + root);
                }
                System.load(main.toString());
            } else {
                // 当前部署在 Windows；如以后迁到 Linux，需要换成对应平台的官方 SDK 并适配依赖库。
                Path main = root.resolve("libWeWorkFinanceSdk.so");
                if (!Files.isRegularFile(main)) {
                    throw new IllegalStateException("SDK 目录缺少 libWeWorkFinanceSdk.so: " + root);
                }
                System.load(main.toString());
            }
            loaded = true;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("加载会话存档 SDK 失败: " + e.getMessage(), e);
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
