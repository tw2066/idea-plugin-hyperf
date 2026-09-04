package com.base.idea.hyperf.apidoc;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * ApiDocService.parse(私有静态,纯 String 进 ApiDocModel 出)的解析链路测试:
 * requestBody/parameters 从 http.json 一路接到 ApiRoute。
 */
public class ApiDocServiceParseTest {

    private static ApiDocModel parse(String content) throws Exception {
        Method m = ApiDocService.class.getDeclaredMethod("parse", String.class);
        m.setAccessible(true);
        return (ApiDocModel) m.invoke(null, content);
    }

    @Test
    public void parse_extractsBodyAndParams() throws Exception {
        String content = "{"
                + "\"servers\":[{\"url\":\"http://127.0.0.1:9501\"}],"
                + "\"paths\":{\"/test/{id}\":{\"post\":{"
                + "\"parameters\":["
                + "{\"name\":\"id\",\"in\":\"path\",\"schema\":{\"type\":\"integer\"}},"
                + "{\"name\":\"kw\",\"in\":\"query\",\"schema\":{\"type\":\"string\",\"default\":\"hello\"}},"
                + "{\"name\":\"X-Token\",\"in\":\"header\",\"schema\":{\"type\":\"string\"}}"
                + "],"
                + "\"requestBody\":{\"content\":{\"application/json\":{\"schema\":{\"$ref\":\"#/components/schemas/TestRequest\"}}}},"
                + "\"x-code-path\":\"App\\\\Controller\\\\TestController::index\""
                + "}}},"
                + "\"components\":{\"schemas\":{\"TestRequest\":{\"properties\":{\"name\":{\"type\":\"string\",\"example\":\"tom\"}}}}}"
                + "}";
        ApiDocModel model = parse(content);

        assertEquals("http://127.0.0.1:9501", model.baseUrl);
        List<ApiRoute> routes = model.findByCodePath("App\\Controller\\TestController::index");
        assertEquals(1, routes.size());
        ApiRoute route = routes.get(0);
        assertEquals("POST", route.httpMethod);
        assertEquals("/test/{id}", route.path);

        // path 参数采样 + header 参数被忽略
        assertEquals(1, route.pathParams.size());
        assertEquals("id", route.pathParams.get(0).name);
        assertEquals("1", route.pathParams.get(0).sampleValue);
        assertEquals(1, route.queryParams.size());
        assertEquals("kw", route.queryParams.get(0).name);
        assertEquals("hello", route.queryParams.get(0).sampleValue);

        // body 骨架 + 完整请求文本
        assertNotNull(route.jsonBody);
        assertEquals("{\n  \"name\": \"tom\"\n}", route.jsonBody);
        String resolvedPath = ApiRequestTemplate.applyParams(route.path, route.pathParams, route.queryParams);
        assertEquals("POST http://127.0.0.1:9501/test/1?kw=hello\nContent-Type: application/json\n\n{\n  \"name\": \"tom\"\n}",
                ApiRequestTemplate.buildRequestText(route.getRequestLine(model.baseUrl, resolvedPath), route.jsonBody));
    }

    @Test
    public void parse_noParamsGivesEmptyListsAndNullBody() throws Exception {
        String content = "{"
                + "\"servers\":[{\"url\":\"http://127.0.0.1:9501\"}],"
                + "\"paths\":{\"/\":{\"get\":{\"x-code-path\":\"App\\\\Controller\\\\IndexController::index\"}}}"
                + "}";
        ApiDocModel model = parse(content);
        List<ApiRoute> routes = model.findByCodePath("App\\Controller\\IndexController::index");
        assertEquals(1, routes.size());
        ApiRoute route = routes.get(0);
        assertEquals(null, route.jsonBody);
        assertEquals(0, route.pathParams.size());
        assertEquals(0, route.queryParams.size());
        // 低版本分支文本不受影响
        assertEquals("GET http://127.0.0.1:9501/", route.getRequestLine(model.baseUrl));
    }
}
