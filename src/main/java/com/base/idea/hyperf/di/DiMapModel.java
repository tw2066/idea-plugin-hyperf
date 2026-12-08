package com.base.idea.hyperf.di;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;

/**
 * di-map.json 的解析结果：definitions（容器定义全集）+ resolved（已解析实例快照）两表。
 * key 为小写 FQN、去前导 \（PHP 类名不区分大小写，与 ApiDocModel 小写键先例一致）。
 * Entry 各字段存 JSON 原样（路径本地化见 {@link DiMapPaths}，保持解析为纯函数）。
 */
public final class DiMapModel {

    public static final DiMapModel EMPTY = new DiMapModel(Collections.emptyMap(), Collections.emptyMap());

    private final Map<String, Entry> definitions;
    private final Map<String, Entry> resolved;

    public DiMapModel(@NotNull Map<String, Entry> definitions, @NotNull Map<String, Entry> resolved) {
        this.definitions = definitions;
        this.resolved = resolved;
    }

    /** 查接口/服务名映射：resolved 优先；其 class/path 双空时整项回退 definitions，不做字段级混合 */
    public @Nullable Entry find(@NotNull String fqn) {
        String key = normalizeKey(fqn);
        Entry entry = resolved.get(key);
        if (entry != null && entry.hasTarget()) {
            return entry;
        }
        Entry definition = definitions.get(key);
        return definition != null ? definition : entry;
    }

    public int definitionCount() {
        return definitions.size();
    }

    /** key 归一化：去前导 \ + 小写（PHP 类名不区分大小写） */
    static @NotNull String normalizeKey(@NotNull String name) {
        String trimmed = name.startsWith("\\") ? name.substring(1) : name;
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public static final class Entry {
        /** "object" / "factory" / 其他定义类基名，原样保留 */
        public final @Nullable String type;
        /** 实现/产物类 FQN；闭包工厂等为 null */
        public final @Nullable String className;
        /** 类文件或工厂定义文件，JSON 原样（可能为 WSL 绝对路径或相对 BASE_PATH） */
        public final @Nullable String path;

        public Entry(@Nullable String type, @Nullable String className, @Nullable String path) {
            this.type = type;
            this.className = emptyToNull(className);
            this.path = emptyToNull(path);
        }

        private boolean hasTarget() {
            return className != null || path != null;
        }

        private static @Nullable String emptyToNull(@Nullable String value) {
            return value == null || value.isEmpty() ? null : value;
        }
    }
}
