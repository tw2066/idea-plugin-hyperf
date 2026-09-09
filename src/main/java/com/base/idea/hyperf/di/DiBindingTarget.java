package com.base.idea.hyperf.di;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * DI 绑定的跳转目标：实现类 FQN（可空，闭包工厂等无产物类时）+ 本地化文件路径（可空）。
 *
 * <p>独立于 {@link DiBindingValue}：后者绑定 stub 索引存储格式（implFqn|priority|isPD）
 * 与 PriorityDefinition 合并语义；di-map 条目是运行时合并完毕的事实，无 priority 概念。
 * 两个来源分别经 {@link #fromDiMap} / {@link #fromStatic} 构造。
 */
public final class DiBindingTarget {

    /** 实现/产物类 FQN（无前导 \）；闭包工厂等为 null */
    public final @Nullable String implFqn;
    /** 本地化后文件路径（/ 分隔）；静态来源为 null */
    public final @Nullable String localPath;
    /** di-map type=="factory"，UI 标注用 */
    public final boolean factory;
    /** 来源标记：true=di-map.json 运行时快照，false=静态索引分析 */
    public final boolean fromDiMap;

    private DiBindingTarget(@Nullable String implFqn, @Nullable String localPath, boolean factory, boolean fromDiMap) {
        this.implFqn = implFqn;
        this.localPath = localPath;
        this.factory = factory;
        this.fromDiMap = fromDiMap;
    }

    public static @NotNull DiBindingTarget fromDiMap(@NotNull DiMapModel.Entry entry, @Nullable String localPath) {
        String className = entry.className;
        if (className != null && className.startsWith("\\")) {
            className = className.substring(1);
        }
        return new DiBindingTarget(className, localPath, "factory".equals(entry.type), true);
    }

    public static @NotNull DiBindingTarget fromStatic(@NotNull DiBindingValue value) {
        return new DiBindingTarget(value.implFqn, null, false, false);
    }

    /** 展示文案：类名优先；无类名时用文件名，factory 加标注 */
    public @NotNull String displayText() {
        if (implFqn != null) {
            return "\\" + implFqn;
        }
        if (localPath == null) {
            return "?";
        }
        String fileName = localPath.substring(localPath.lastIndexOf('/') + 1);
        return factory ? fileName + " (factory)" : fileName;
    }
}
