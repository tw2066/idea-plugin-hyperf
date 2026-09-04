package com.base.idea.hyperf.apidoc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ApiRequestTemplateTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    // ---------- buildJsonBody ----------

    @Test
    public void buildJsonBody_dtoRef() {
        JsonObject root = json("{"
                + "\"components\":{\"schemas\":{\"UserRequest\":{\"properties\":{"
                + "\"name\":{\"type\":\"string\",\"example\":\"tom\"},"
                + "\"age\":{\"type\":\"integer\"},"
                + "\"admin\":{\"type\":\"boolean\",\"default\":true},"
                + "\"role\":{\"type\":\"string\",\"enum\":[\"a\",\"b\"]}"
                + "}}}}}");
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"application/json\":{\"schema\":{\"$ref\":\"#/components/schemas/UserRequest\"}}}}}");
        assertEquals("{\n"
                + "  \"name\": \"tom\",\n"
                + "  \"age\": 1,\n"
                + "  \"admin\": true,\n"
                + "  \"role\": \"a\"\n"
                + "}", ApiRequestTemplate.buildJsonBody(operation, root));
    }

    @Test
    public void buildJsonBody_nestedDtoAndArrays() {
        JsonObject root = json("{"
                + "\"components\":{\"schemas\":{"
                + "\"Item\":{\"properties\":{\"id\":{\"type\":\"integer\"}}},"
                + "\"OrderRequest\":{\"properties\":{"
                + "\"item\":{\"$ref\":\"#/components/schemas/Item\"},"
                + "\"items\":{\"type\":\"array\",\"items\":{\"$ref\":\"#/components/schemas/Item\"}},"
                + "\"tags\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},"
                + "\"raw\":{\"type\":\"array\",\"items\":{\"type\":\"null\"}}"
                + "}}}}}");
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"application/json\":{\"schema\":{\"$ref\":\"#/components/schemas/OrderRequest\"}}}}}");
        assertEquals("{\n"
                + "  \"item\": {\n"
                + "    \"id\": 1\n"
                + "  },\n"
                + "  \"items\": [\n"
                + "    {\n"
                + "      \"id\": 1\n"
                + "    }\n"
                + "  ],\n"
                + "  \"tags\": [\n"
                + "    \"\"\n"
                + "  ],\n"
                + "  \"raw\": []\n"
                + "}", ApiRequestTemplate.buildJsonBody(operation, root));
    }

    @Test
    public void buildJsonBody_arrayBody() {
        JsonObject root = json("{\"components\":{\"schemas\":{\"Item\":{\"properties\":{\"id\":{\"type\":\"integer\"}}}}}}");
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"application/json\":{\"schema\":{\"type\":\"array\",\"items\":{\"$ref\":\"#/components/schemas/Item\"}}}}}}");
        assertEquals("[\n"
                + "  {\n"
                + "    \"id\": 1\n"
                + "  }\n"
                + "]", ApiRequestTemplate.buildJsonBody(operation, root));
    }

    @Test
    public void buildJsonBody_cycleRefTolerated() {
        JsonObject root = json("{\"components\":{\"schemas\":{"
                + "\"A\":{\"properties\":{\"b\":{\"$ref\":\"#/components/schemas/B\"}}},"
                + "\"B\":{\"properties\":{\"a\":{\"$ref\":\"#/components/schemas/A\"}}}"
                + "}}}");
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"application/json\":{\"schema\":{\"$ref\":\"#/components/schemas/A\"}}}}}");
        assertEquals("{\n"
                + "  \"b\": {\n"
                + "    \"a\": {}\n"
                + "  }\n"
                + "}", ApiRequestTemplate.buildJsonBody(operation, root));
    }

    @Test
    public void buildJsonBody_missingSchemaTolerated() {
        JsonObject root = json("{}");
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"application/json\":{\"schema\":{\"$ref\":\"#/components/schemas/Gone\"}}}}}");
        assertEquals("{}", ApiRequestTemplate.buildJsonBody(operation, root));
    }

    @Test
    public void buildJsonBody_noRequestBody() {
        assertNull(ApiRequestTemplate.buildJsonBody(json("{}"), json("{}")));
    }

    @Test
    public void buildJsonBody_onlyMultipart() {
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"multipart/form-data\":{\"schema\":{\"type\":\"object\"}}}}}");
        assertNull(ApiRequestTemplate.buildJsonBody(operation, json("{}")));
    }

    @Test
    public void buildJsonBody_vendorJsonFallback() {
        JsonObject operation = json("{\"requestBody\":{\"content\":{\"application/vnd.api+json\":{\"schema\":{\"type\":\"object\",\"properties\":{\"a\":{\"type\":\"integer\"}}}}}}}");
        assertEquals("{\n  \"a\": 1\n}", ApiRequestTemplate.buildJsonBody(operation, json("{}")));
    }

    // ---------- applyParams ----------

    @Test
    public void applyParams_pathAndQuery() {
        List<ApiParam> pathParams = List.of(new ApiParam("id", "1"));
        List<ApiParam> queryParams = List.of(new ApiParam("kw", "value"), new ApiParam("page", "1"));
        assertEquals("/user/1?kw=value&page=1",
                ApiRequestTemplate.applyParams("/user/{id}", pathParams, queryParams));
    }

    @Test
    public void applyParams_emptyPathSampleFallsBackToName() {
        assertEquals("/user/id",
                ApiRequestTemplate.applyParams("/user/{id}", List.of(new ApiParam("id", "")), List.of()));
    }

    @Test
    public void applyParams_queryEncoded() {
        List<ApiParam> queryParams = List.of(new ApiParam("kw", "中文 a&b"));
        assertEquals("/search?kw=%E4%B8%AD%E6%96%87+a%26b",
                ApiRequestTemplate.applyParams("/search", List.of(), queryParams));
    }

    @Test
    public void applyParams_noParams() {
        assertEquals("/index", ApiRequestTemplate.applyParams("/index", List.of(), List.of()));
    }

    // ---------- buildRequestText ----------

    @Test
    public void buildRequestText_withBody() {
        assertEquals("POST http://127.0.0.1:9501/index\nContent-Type: application/json\n\n{\n  \"a\": 1\n}",
                ApiRequestTemplate.buildRequestText("POST http://127.0.0.1:9501/index", "{\n  \"a\": 1\n}"));
    }

    @Test
    public void buildRequestText_withoutBody() {
        assertEquals("GET http://127.0.0.1:9501/index",
                ApiRequestTemplate.buildRequestText("GET http://127.0.0.1:9501/index", null));
    }

    // ---------- sampleValue ----------

    @Test
    public void sampleValue_priority() {
        JsonObject root = json("{}");
        assertEquals("e", ApiRequestTemplate.sampleValue(json("{\"type\":\"string\",\"example\":\"e\",\"default\":\"d\"}"), root));
        assertEquals("d", ApiRequestTemplate.sampleValue(json("{\"type\":\"string\",\"default\":\"d\",\"enum\":[\"x\"]}"), root));
        assertEquals("x", ApiRequestTemplate.sampleValue(json("{\"type\":\"string\",\"enum\":[\"x\",\"y\"]}"), root));
        assertEquals("", ApiRequestTemplate.sampleValue(json("{\"type\":\"string\"}"), root));
        assertEquals("1", ApiRequestTemplate.sampleValue(json("{\"type\":\"integer\"}"), root));
        assertEquals("false", ApiRequestTemplate.sampleValue(json("{\"type\":\"boolean\"}"), root));
        assertEquals("", ApiRequestTemplate.sampleValue(null, root));
        assertEquals("", ApiRequestTemplate.sampleValue(json("{\"type\":\"object\"}"), root));
    }
}
