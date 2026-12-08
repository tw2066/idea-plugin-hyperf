package com.base.idea.hyperf.apidoc;

import com.base.idea.hyperf.HyperfSettings;
import com.base.idea.hyperf.util.HyperfRootUtil;
import com.base.idea.hyperf.util.IdeHelper;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.jetbrains.php.lang.psi.elements.Method;
import com.jetbrains.php.lang.psi.elements.PhpClass;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * apidocs 组件生成的 http.json(openapi 3.0)读取服务。
 *
 * <p>读文件走 java.nio 而非 VFS:框架运行时刚写的文件 VFS 可能从未见过,
 * Path + mtime 双键缓存彻底规避刷新问题,设置项变更也因路径不同自然失效。
 */
public final class ApiDocService {

    private static final String DEFAULT_DIR = HyperfSettings.DEFAULT_JSON_PATH_DIR;
    private static final String HTTP_JSON_FILE = "http.json";
    private static final Set<String> HTTP_METHODS = Set.of("get", "post", "put", "patch", "delete", "options", "head");
    private static final long RECHECK_INTERVAL_NANOS = 1_000_000_000L;

    private Path cachedPath;
    private FileTime cachedStamp;
    private ApiDocModel cachedModel = ApiDocModel.EMPTY;
    private long lastCheckNanos;
    /** 同一路径同一 stamp 连续失败第二次才告警，规避启动时半写文件 */
    private Path failedPath;
    private FileTime failedStamp;
    private Path warnedPath;
    private FileTime warnedStamp;

    public static ApiDocService getInstance(@NotNull Project project) {
        return project.getService(ApiDocService.class);
    }

    /**
     * 解析 apidocs JSON 目录:设置项 jsonPathDir 缺省/留空 → 应用根 runtime/container;
     * 绝对路径原样使用;否则相对 Hyperf 应用根解析。
     * di-map.json 等同目录文件的解析共用此方法（见 DiMapService）。
     */
    public @Nullable Path resolveJsonPathDir(@NotNull Project project) {
        VirtualFile appRoot = HyperfRootUtil.resolve(project);
        if (appRoot == null) {
            return null;
        }
        String value = HyperfSettings.getInstance(project).jsonPathDir;
        String configured = value == null ? "" : value.trim();
        if (configured.isEmpty()) {
            return Paths.get(appRoot.getPath(), DEFAULT_DIR.split("/"));
        }
        try {
            Path dir = Paths.get(configured);
            if (dir.isAbsolute()) {
                return dir;
            }
            return Paths.get(appRoot.getPath()).resolve(dir).normalize();
        } catch (InvalidPathException e) {
            // 非法设置不冒泡到行标记/悬停；回退默认目录，设置页同时提供输入校验
            return Paths.get(appRoot.getPath(), DEFAULT_DIR.split("/"));
        }
    }

    /** http.json 路径 = JSON 目录 + http.json */
    public @Nullable Path resolveHttpJsonPath(@NotNull Project project) {
        Path dir = resolveJsonPathDir(project);
        return dir == null ? null : dir.resolve(HTTP_JSON_FILE);
    }

    /** 读取并缓存解析结果；文件不存在或尚无可用模型时返回 EMPTY */
    public synchronized @NotNull ApiDocModel getModel(@NotNull Project project) {
        // 路径解析只读设置和 CachedValue；放在闸门前可让设置变更立即绕开旧路径缓存
        Path path = resolveHttpJsonPath(project);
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
            return cache(path, null, ApiDocModel.EMPTY);
        } catch (IOException e) {
            return keepLastGood(path);
        }
        if (path.equals(cachedPath) && stamp.equals(cachedStamp)) {
            return cachedModel;
        }
        try {
            ApiDocModel model = parse(Files.readString(path));
            failedPath = null;
            failedStamp = null;
            return cache(path, stamp, model);
        } catch (Exception e) {
            warnOnRepeatedFailure(project, path, stamp, e);
            return keepLastGood(path);
        }
    }

    public @NotNull List<ApiRoute> findByCodePath(@NotNull Project project, @NotNull String codePath) {
        return getModel(project).findByCodePath(codePath);
    }

    /** 查 PHP 方法对应的所有路由(由 Method 拼 codePath 反查) */
    public @NotNull List<ApiRoute> findRoutesForMethod(@NotNull Method method) {
        PhpClass containingClass = method.getContainingClass();
        if (containingClass == null) {
            return List.of();
        }
        String codePath = StringUtil.trimStart(containingClass.getFQN(), "\\") + "::" + method.getName();
        return findByCodePath(method.getProject(), codePath);
    }

    public @Nullable String getBaseUrl(@NotNull Project project) {
        return getModel(project).baseUrl;
    }

    /** 同一路径失败时保留最后有效模型；切到新路径后不使用旧路径模型 */
    private ApiDocModel keepLastGood(@NotNull Path path) {
        if (!path.equals(cachedPath)) {
            return cache(path, null, ApiDocModel.EMPTY);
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

    private ApiDocModel cache(@Nullable Path path, @Nullable FileTime stamp, @NotNull ApiDocModel model) {
        cachedPath = path;
        cachedStamp = stamp;
        cachedModel = model;
        return model;
    }

    private static @NotNull ApiDocModel parse(@NotNull String content) {
        JsonObject root = JsonParser.parseString(content).getAsJsonObject();
        String baseUrl = parseBaseUrl(root);
        JsonElement paths = root.get("paths");
        if (paths == null || !paths.isJsonObject()) {
            return new ApiDocModel(baseUrl, List.of());
        }
        List<ApiRoute> routes = new ArrayList<>();
        for (Map.Entry<String, JsonElement> pathEntry : paths.getAsJsonObject().entrySet()) {
            if (!pathEntry.getValue().isJsonObject()) {
                continue;
            }
            String apiPath = pathEntry.getKey();
            for (Map.Entry<String, JsonElement> methodEntry : pathEntry.getValue().getAsJsonObject().entrySet()) {
                String httpMethod = methodEntry.getKey().toLowerCase(Locale.ROOT);
                if (!HTTP_METHODS.contains(httpMethod) || !methodEntry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject operation = methodEntry.getValue().getAsJsonObject();
                JsonElement codePath = operation.get("x-code-path");
                if (codePath == null || !codePath.isJsonPrimitive()) {
                    continue;
                }
                String codePathValue = codePath.getAsString();
                int idx = codePathValue.indexOf("::");
                if (idx <= 0 || idx >= codePathValue.length() - 2) {
                    continue;
                }
                String jsonBody = ApiRequestTemplate.buildJsonBody(operation, root);
                List<ApiParam> pathParams = new ArrayList<>();
                List<ApiParam> queryParams = new ArrayList<>();
                JsonElement parameters = operation.get("parameters");
                if (parameters != null && parameters.isJsonArray()) {
                    for (JsonElement paramElement : parameters.getAsJsonArray()) {
                        if (!paramElement.isJsonObject()) {
                            continue;
                        }
                        JsonObject param = paramElement.getAsJsonObject();
                        JsonElement in = param.get("in");
                        JsonElement name = param.get("name");
                        if (in == null || !in.isJsonPrimitive() || name == null || !name.isJsonPrimitive()) {
                            continue;
                        }
                        // header/cookie 参数不生成
                        String inValue = in.getAsString();
                        if (!"path".equals(inValue) && !"query".equals(inValue)) {
                            continue;
                        }
                        ApiParam apiParam = new ApiParam(name.getAsString(), ApiRequestTemplate.sampleValue(param.get("schema"), root));
                        if ("path".equals(inValue)) {
                            pathParams.add(apiParam);
                        } else {
                            queryParams.add(apiParam);
                        }
                    }
                }
                routes.add(new ApiRoute(httpMethod.toUpperCase(Locale.ROOT), apiPath, codePathValue, jsonBody, pathParams, queryParams));
            }
        }
        return new ApiDocModel(baseUrl, routes);
    }

    private static @Nullable String parseBaseUrl(@NotNull JsonObject root) {
        JsonElement servers = root.get("servers");
        if (servers == null || !servers.isJsonArray() || servers.getAsJsonArray().size() == 0) {
            return null;
        }
        JsonElement first = servers.getAsJsonArray().get(0);
        if (!first.isJsonObject()) {
            return null;
        }
        JsonElement url = first.getAsJsonObject().get("url");
        if (url == null || !url.isJsonPrimitive()) {
            return null;
        }
        String baseUrl = url.getAsString();
        return StringUtil.trimEnd(baseUrl, "/");
    }
}
