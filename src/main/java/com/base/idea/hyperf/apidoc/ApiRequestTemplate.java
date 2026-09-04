package com.base.idea.hyperf.apidoc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 把 http.json 中 operation 的 OpenAPI 参数定义转成 HTTP Client 请求骨架。
 *
 * <p>纯静态、零 IDE 依赖,供 JUnit 直接覆盖。值采样优先级:example > default > enum[0] > 类型占位。
 */
public final class ApiRequestTemplate {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ApiRequestTemplate() {
    }

    /**
     * 从 operation 提取 JSON body 骨架(pretty JSON)。
     * content 无 json 类媒体类型(如仅 multipart/form-data)→ null,调用方回退裸请求行。
     */
    public static @Nullable String buildJsonBody(@NotNull JsonObject operation, @NotNull JsonObject root) {
        JsonObject requestBody = getObject(operation, "requestBody");
        JsonObject content = requestBody == null ? null : getObject(requestBody, "content");
        if (content == null) {
            return null;
        }
        String contentType = null;
        for (String key : content.keySet()) {
            if ("application/json".equals(key)) {
                contentType = key;
                break;
            }
            if (contentType == null && key.toLowerCase(Locale.ROOT).contains("json")) {
                contentType = key;
            }
        }
        if (contentType == null) {
            return null;
        }
        JsonObject media = getObject(content, contentType);
        JsonElement schema = media == null ? null : media.get("schema");
        if (schema == null || !schema.isJsonObject()) {
            return null;
        }
        return GSON.toJson(resolveSchema(schema, root, new HashSet<>()));
    }

    /** 路径参数替换({id}→样例值) + query 串拼接(?a=0&b=x) */
    public static @NotNull String applyParams(@NotNull String path, @NotNull List<ApiParam> pathParams, @NotNull List<ApiParam> queryParams) {
        String resolved = path;
        for (ApiParam param : pathParams) {
            // 样例值为空串时回退参数名,避免 /user/ 破路径
            String value = param.sampleValue.isEmpty() ? param.name : param.sampleValue;
            resolved = resolved.replace("{" + param.name + "}", URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
        if (queryParams.isEmpty()) {
            return resolved;
        }
        StringBuilder sb = new StringBuilder(resolved);
        sb.append(resolved.contains("?") ? '&' : '?');
        for (int i = 0; i < queryParams.size(); i++) {
            if (i > 0) {
                sb.append('&');
            }
            ApiParam param = queryParams.get(i);
            sb.append(URLEncoder.encode(param.name, StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(param.sampleValue, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    /** 拼装完整请求文本:请求行 + Content-Type 头 + 空行 + body;无 body 原样返回请求行 */
    public static @NotNull String buildRequestText(@NotNull String requestLine, @Nullable String jsonBody) {
        if (jsonBody == null) {
            return requestLine;
        }
        return requestLine + "\nContent-Type: application/json\n\n" + jsonBody;
    }

    /** 参数样例值:example > default > enum[0] > 类型占位;非标量 → "" */
    public static @NotNull String sampleValue(@Nullable JsonElement schema, @NotNull JsonObject root) {
        if (schema == null || !schema.isJsonObject()) {
            return "";
        }
        JsonElement resolved = resolveSchema(schema, root, new HashSet<>());
        return resolved.isJsonPrimitive() ? resolved.getAsString() : "";
    }

    /**
     * schema → 骨架值。$ref 相对 components/schemas 解析,visited 按路径防环;
     * 环点/缺失 schema/未知类型一律输出 {}(容忍损坏数据,不抛异常)。
     */
    private static @NotNull JsonElement resolveSchema(@NotNull JsonElement schema, @NotNull JsonObject root, @NotNull Set<String> visited) {
        if (!schema.isJsonObject()) {
            return new JsonObject();
        }
        JsonObject obj = schema.getAsJsonObject();
        JsonElement ref = obj.get("$ref");
        if (ref != null && ref.isJsonPrimitive()) {
            String name = ref.getAsString();
            name = name.substring(name.lastIndexOf('/') + 1);
            if (!visited.add(name)) {
                return new JsonObject();
            }
            JsonObject target = lookupSchema(root, name);
            JsonElement resolved = target == null ? new JsonObject() : resolveSchema(target, root, visited);
            visited.remove(name);
            return resolved;
        }
        JsonElement example = obj.get("example");
        if (example != null && !example.isJsonNull()) {
            return example;
        }
        JsonElement defaultValue = obj.get("default");
        if (defaultValue != null && !defaultValue.isJsonNull()) {
            return defaultValue;
        }
        JsonElement enumValues = obj.get("enum");
        if (enumValues != null && enumValues.isJsonArray() && enumValues.getAsJsonArray().size() > 0) {
            return enumValues.getAsJsonArray().get(0);
        }
        String type = getString(obj, "type");
        JsonElement properties = obj.get("properties");
        if ("object".equals(type) || (properties != null && properties.isJsonObject())) {
            JsonObject out = new JsonObject();
            if (properties != null && properties.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : properties.getAsJsonObject().entrySet()) {
                    out.add(entry.getKey(), resolveSchema(entry.getValue(), root, visited));
                }
            }
            return out;
        }
        if ("array".equals(type)) {
            JsonArray out = new JsonArray();
            JsonElement items = obj.get("items");
            if (items != null && items.isJsonObject()) {
                JsonElement item = resolveSchema(items, root, visited);
                // items 解析不出实质内容(type:null / 空对象) → 空数组
                if (!item.isJsonNull() && !(item.isJsonObject() && item.getAsJsonObject().size() == 0)) {
                    out.add(item);
                }
            }
            return out;
        }
        if ("string".equals(type)) {
            return new JsonPrimitive("");
        }
        if ("integer".equals(type) || "number".equals(type)) {
            return new JsonPrimitive(1);
        }
        if ("boolean".equals(type)) {
            return new JsonPrimitive(false);
        }
        if ("null".equals(type)) {
            return JsonNull.INSTANCE;
        }
        return new JsonObject();
    }

    private static @Nullable JsonObject lookupSchema(@NotNull JsonObject root, @NotNull String name) {
        JsonObject components = getObject(root, "components");
        JsonObject schemas = components == null ? null : getObject(components, "schemas");
        return schemas == null ? null : getObject(schemas, name);
    }

    private static @Nullable JsonObject getObject(@NotNull JsonObject obj, @NotNull String key) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static @Nullable String getString(@NotNull JsonObject obj, @NotNull String key) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() ? el.getAsString() : null;
    }
}
