package com.base.idea.hyperf.apidoc;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * http.json 中的一条路由:HTTP 方法 + 路径 + x-code-path(FQN::method) + 参数骨架数据。
 */
public class ApiRoute {

    /** HTTP 方法(大写,如 POST) */
    public final String httpMethod;
    /** 路由路径(如 /rpc/user,可能含 {id} 路径参数占位) */
    public final String path;
    /** x-code-path 原值(如 App\Controller\IndexController::index) */
    public final String codePath;
    /** JSON body 骨架(pretty JSON);无 requestBody 或非 json content 时为 null */
    public final @Nullable String jsonBody;
    /** 路径参数(对应 path 中的 {name} 占位) */
    public final List<ApiParam> pathParams;
    /** query 参数 */
    public final List<ApiParam> queryParams;

    public ApiRoute(@NotNull String httpMethod, @NotNull String path, @NotNull String codePath,
                    @Nullable String jsonBody, @NotNull List<ApiParam> pathParams, @NotNull List<ApiParam> queryParams) {
        this.httpMethod = httpMethod;
        this.path = path;
        this.codePath = codePath;
        this.jsonBody = jsonBody;
        this.pathParams = pathParams;
        this.queryParams = queryParams;
    }

    /** 控制器 FQN(不带前导反斜杠) */
    public @NotNull String getClassFqn() {
        int idx = codePath.indexOf("::");
        return idx > 0 ? codePath.substring(0, idx) : codePath;
    }

    /** 方法名 */
    public @NotNull String getMethodName() {
        int idx = codePath.indexOf("::");
        return idx >= 0 ? codePath.substring(idx + 2) : "";
    }

    /** 生成 HTTP Client 请求行,如 POST http://127.0.0.1:9501/rpc/user */
    public @NotNull String getRequestLine(@NotNull String baseUrl) {
        return getRequestLine(baseUrl, path);
    }

    /** 用参数替换后的路径生成请求行 */
    public @NotNull String getRequestLine(@NotNull String baseUrl, @NotNull String resolvedPath) {
        return httpMethod + " " + baseUrl + resolvedPath;
    }
}
