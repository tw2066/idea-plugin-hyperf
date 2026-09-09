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
 * Path + mtime 双键缓存彻底规避刷新问题（ApiDocService 同款模式）。
 * 文件不存在/损坏时返回 EMPTY，DI 功能静默回退到静态分析（{@link DiBindingResolver}）。
 */
public final class DiMapService {

    private Path cachedPath;
    private FileTime cachedStamp;
    private DiMapModel cachedModel = DiMapModel.EMPTY;
    /** 已警告过的 stamp，损坏 JSON 按版本只提示一次 */
    private FileTime warnedStamp;

    public static DiMapService getInstance(@NotNull Project project) {
        return project.getService(DiMapService.class);
    }

    /** di-map.json 路径：复用 http.json 的解析逻辑取其所在目录（listener 与 http.json 同写到
     *  api_docs 的 output_dir）；http.json 配了自定义路径时自动跟随。应用根定位不到返回 null */
    public @Nullable Path resolveDiMapPath(@NotNull Project project) {
        Path httpJsonPath = ApiDocService.getInstance(project).resolveHttpJsonPath(project);
        if (httpJsonPath == null) {
            return null;
        }
        Path dir = httpJsonPath.getParent();
        return dir == null ? null : dir.resolve("di-map.json");
    }

    /** 读取并缓存解析结果；文件不存在/损坏时返回 EMPTY */
    public synchronized @NotNull DiMapModel getModel(@NotNull Project project) {
        Path path = resolveDiMapPath(project);
        if (path == null) {
            return DiMapModel.EMPTY;
        }
        FileTime stamp;
        try {
            stamp = Files.getLastModifiedTime(path);
        } catch (NoSuchFileException e) {
            return cache(path, null, DiMapModel.EMPTY);
        } catch (IOException e) {
            return cache(path, null, DiMapModel.EMPTY);
        }
        if (path.equals(cachedPath) && stamp.equals(cachedStamp)) {
            return cachedModel;
        }
        DiMapModel model;
        try {
            model = parse(Files.readString(path));
        } catch (Exception e) {
            model = DiMapModel.EMPTY;
            if (!Objects.equals(warnedStamp, stamp)) {
                warnedStamp = stamp;
                IdeHelper.notifyWarning(project, "Failed to parse " + path + ": " + e.getMessage());
            }
        }
        return cache(path, stamp, model);
    }

    /** 查接口/服务名映射（resolved 优先）；无 di-map.json 或无此 key 返回 null */
    public @Nullable DiMapModel.Entry find(@NotNull Project project, @NotNull String fqn) {
        return getModel(project).find(fqn);
    }

    private DiMapModel cache(@NotNull Path path, @Nullable FileTime stamp, @NotNull DiMapModel model) {
        cachedPath = path;
        cachedStamp = stamp;
        cachedModel = model;
        return model;
    }

    /** 私有静态纯函数，单测反射调用。宽容解析：顶层只认 definitions/resolved，其余字段忽略；
     *  缺字段→null，非对象条目跳过 */
    private static @NotNull DiMapModel parse(@NotNull String content) {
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
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }
}
