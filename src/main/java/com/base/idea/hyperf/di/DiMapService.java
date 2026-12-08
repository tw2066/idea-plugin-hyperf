package com.base.idea.hyperf.di;

import com.base.idea.hyperf.apidoc.ApiDocService;
import com.base.idea.hyperf.util.IdeHelper;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Hyperf 启动时由 DiMapGenerateListener 生成的 di-map.json（运行时真实容器映射）读取服务。
 *
 * <p>读文件走 java.nio 而非 VFS：框架运行时刚写的文件 VFS 可能从未见过，
 * Path + mtime 双键缓存规避刷新问题。1s 复查使用单调时钟且按路径隔离；
 * 临时读取/解析失败保留同路径的最后有效模型，只有成功解析才发布新 stamp。
 */
public final class DiMapService {

    private static final long RECHECK_INTERVAL_NANOS = 1_000_000_000L;

    private Path cachedPath;
    private FileTime cachedStamp;
    private DiMapModel cachedModel = DiMapModel.EMPTY;
    private long lastCheckNanos;
    /** 同一路径同一 stamp 连续失败第二次才告警，规避启动时半写文件 */
    private Path failedPath;
    private FileTime failedStamp;
    private Path warnedPath;
    private FileTime warnedStamp;

    public static DiMapService getInstance(@NotNull Project project) {
        return project.getService(DiMapService.class);
    }

    /** di-map.json 路径 = apidocs JSON 目录 + di-map.json；应用根定位不到返回 null */
    public @Nullable Path resolveDiMapPath(@NotNull Project project) {
        Path dir = ApiDocService.getInstance(project).resolveJsonPathDir(project);
        return dir == null ? null : dir.resolve("di-map.json");
    }

    /** 读取并缓存解析结果；文件不存在或尚无可用模型时返回 EMPTY */
    public synchronized @NotNull DiMapModel getModel(@NotNull Project project) {
        // 路径解析只读设置和 CachedValue；放在闸门前可让设置变更立即绕开旧路径缓存
        Path path = resolveDiMapPath(project);
        if (path == null) {
            return cachedModel;
        }
        long now = System.nanoTime();
        if (path.equals(cachedPath) && now - lastCheckNanos < RECHECK_INTERVAL_NANOS) {
            return cachedModel;
        }
        lastCheckNanos = now;

        FileTime stamp;
        try {
            stamp = Files.getLastModifiedTime(path);
        } catch (NoSuchFileException e) {
            failedPath = null;
            failedStamp = null;
            return cache(path, null, DiMapModel.EMPTY);
        } catch (IOException e) {
            return keepLastGood(path);
        }
        if (path.equals(cachedPath) && stamp.equals(cachedStamp)) {
            return cachedModel;
        }
        try {
            DiMapModel model = parse(Files.readString(path));
            failedPath = null;
            failedStamp = null;
            return cache(path, stamp, model);
        } catch (Exception e) {
            warnOnRepeatedFailure(project, path, stamp, e);
            return keepLastGood(path);
        }
    }

    /** 查接口/服务名映射（resolved 优先）；无 di-map.json 或无此 key 返回 null */
    public @Nullable DiMapModel.Entry find(@NotNull Project project, @NotNull String fqn) {
        return getModel(project).find(fqn);
    }

    /** 同一路径失败时保留最后有效模型；切到新路径后不使用旧路径模型 */
    private DiMapModel keepLastGood(@NotNull Path path) {
        if (!path.equals(cachedPath)) {
            return cache(path, null, DiMapModel.EMPTY);
        }
        return cachedModel;
    }

    private void warnOnRepeatedFailure(@NotNull Project project, @NotNull Path path,
                                       @NotNull FileTime stamp, @NotNull Exception error) {
        boolean repeated = path.equals(failedPath) && Objects.equals(failedStamp, stamp);
        if (repeated && (!path.equals(warnedPath) || !Objects.equals(warnedStamp, stamp))) {
            warnedPath = path;
            warnedStamp = stamp;
            IdeHelper.notifyWarning(project, "Failed to parse " + path + ": " + error.getMessage());
        }
        failedPath = path;
        failedStamp = stamp;
    }

    private DiMapModel cache(@Nullable Path path, @Nullable FileTime stamp, @NotNull DiMapModel model) {
        cachedPath = path;
        cachedStamp = stamp;
        cachedModel = model;
        return model;
    }

    /** 包级静态纯函数供单测。宽容解析：顶层只认 definitions/resolved，其余字段忽略；
     *  缺字段→null，非对象条目跳过 */
    static @NotNull DiMapModel parse(@NotNull String content) {
        JsonObject root = JsonParser.parseString(content).getAsJsonObject();
        return new DiMapModel(parseTable(root.get("definitions")), parseTable(root.get("resolved")));
    }

    private static @NotNull Map<String, DiMapModel.Entry> parseTable(@Nullable JsonElement table) {
        Map<String, DiMapModel.Entry> result = new HashMap<>();
        if (table == null || !table.isJsonObject()) {
            return result;
        }
        for (Map.Entry<String, JsonElement> item : table.getAsJsonObject().entrySet()) {
            if (!item.getValue().isJsonObject()) {
                continue;
            }
            JsonObject value = item.getValue().getAsJsonObject();
            result.put(DiMapModel.normalizeKey(item.getKey()), new DiMapModel.Entry(
                    stringOrNull(value.get("type")),
                    stringOrNull(value.get("class")),
                    stringOrNull(value.get("path"))));
        }
        return result;
    }

    private static @Nullable String stringOrNull(@Nullable JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return null;
        }
        String value = element.getAsString();
        return value.isEmpty() ? null : value;
    }
}
