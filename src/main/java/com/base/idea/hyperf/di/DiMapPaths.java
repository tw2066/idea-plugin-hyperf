package com.base.idea.hyperf.di;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * di-map.json 里的 path 本地化为 IDE 可用路径（纯函数，包级可见供单测）。
 *
 * <p>listener 与 PHP 运行环境可能在 WSL（path 为 {@code /mnt/d/...}），listener 优化后
 * 也可能写相对 BASE_PATH 的路径；应用根则可能是 Windows 盘符路径或 WSL UNC
 * （{@code //wsl.localhost/<发行版>/...}）。按序匹配下列规则：
 * Windows 绝对路径原样 → 已 UNC 原样 → 相对路径拼应用根 → Windows/UNC 应用根下
 * /mnt/x/ 反解为 X:/ → Unix 路径 + UNC 应用根补 UNC 前缀 → 原样（Linux 宿主）。
 */
final class DiMapPaths {

    private static final Pattern WINDOWS_ABSOLUTE = Pattern.compile("^[A-Za-z]:/");
    private static final Pattern WSL_MOUNT = Pattern.compile("^/mnt/([a-zA-Z])(/|$)");
    private static final String[] WSL_UNC_PREFIXES = {"//wsl.localhost/", "//wsl$/"};

    private DiMapPaths() {
    }

    /** 输入 JSON 原样 path 与应用根（{@code VirtualFile.getPath()} 形态，恒 / 分隔）；空输入返回 null */
    static @Nullable String localize(@Nullable String rawPath, @NotNull String appRootPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return null;
        }
        String path = rawPath.replace('\\', '/');
        // Windows 绝对路径（listener 或 PHP 跑在 Windows）
        if (WINDOWS_ABSOLUTE.matcher(path).find()) {
            return path;
        }
        // 已经是 UNC（含 WSL UNC），不能在后面再次拼接 UNC 根
        if (path.startsWith("//")) {
            return path;
        }
        // 相对路径（listener 新格式：相对 BASE_PATH）
        if (!path.startsWith("/")) {
            return appRootPath + "/" + path;
        }
        // 仅 Windows/UNC 应用根做反向映射；Linux 宿主的 /mnt/x 是真实本地路径
        Matcher mount = WSL_MOUNT.matcher(path);
        if (mount.find() && isWindowsLikeRoot(appRootPath)) {
            char drive = Character.toUpperCase(mount.group(1).charAt(0));
            String rest = path.substring(mount.start(2)); // group(2) 是盘符后的 "/" 或空串
            return drive + ":" + (rest.isEmpty() ? "/" : rest);
        }
        // 项目在 WSL 文件系统（UNC 应用根）：补 UNC 前缀
        for (String prefix : WSL_UNC_PREFIXES) {
            if (appRootPath.startsWith(prefix)) {
                int rest = appRootPath.indexOf('/', prefix.length());
                String uncRoot = rest >= 0 ? appRootPath.substring(0, rest) : appRootPath;
                return uncRoot + path;
            }
        }
        // Linux 宿主直开 Linux 项目
        return path;
    }

    /** VirtualFile 路径在 Windows 本地 IDE 上表现为盘符或 UNC；Linux 的 /mnt/x 根不做反解 */
    private static boolean isWindowsLikeRoot(@NotNull String appRootPath) {
        return WINDOWS_ABSOLUTE.matcher(appRootPath).find() || appRootPath.startsWith("//");
    }
}
