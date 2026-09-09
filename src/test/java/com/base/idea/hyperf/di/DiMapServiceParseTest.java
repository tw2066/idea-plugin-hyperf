package com.base.idea.hyperf.di;

import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * DiMapService.parse（私有静态，纯 String 进 DiMapModel 出）的解析链路测试：
 * definitions/resolved 两表、find 优先级、key 归一化与宽容解析。
 */
public class DiMapServiceParseTest {

    private static DiMapModel parse(String content) throws Exception {
        Method m = DiMapService.class.getDeclaredMethod("parse", String.class);
        m.setAccessible(true);
        return (DiMapModel) m.invoke(null, content);
    }

    @Test
    public void parse_definitionsAndResolved() throws Exception {
        String content = "{"
                + "\"definitions\":{"
                + "\"App\\\\Service\\\\UserServiceInterface\":{\"type\":\"object\",\"class\":\"App\\\\Service\\\\UserService2\",\"path\":\"app/Service/UserService2.php\"},"
                + "\"Hyperf\\\\Contract\\\\ConfigInterface\":{\"type\":\"factory\",\"class\":null,\"path\":\"vendor/hyperf/config/src/ConfigFactory.php\"}"
                + "},"
                + "\"resolved\":{"
                + "\"Hyperf\\\\Contract\\\\ConfigInterface\":{\"type\":\"object\",\"class\":\"Hyperf\\\\Config\\\\Config\",\"path\":\"vendor/hyperf/config/src/Config.php\"}"
                + "}"
                + "}";
        DiMapModel model = parse(content);

        assertEquals(2, model.definitionCount());

        // resolved 优先：同 key 时 resolved 赢 definitions（factory 的真实产物类）
        DiMapModel.Entry config = model.find("Hyperf\\Contract\\ConfigInterface");
        assertEquals("Hyperf\\Config\\Config", config.className);
        assertEquals("object", config.type);

        // 仅 definitions 有的 key 走 definitions
        DiMapModel.Entry userService = model.find("App\\Service\\UserServiceInterface");
        assertEquals("App\\Service\\UserService2", userService.className);
        assertEquals("app/Service/UserService2.php", userService.path);
    }

    @Test
    public void parse_keyNormalization() throws Exception {
        String content = "{\"definitions\":{\"App\\\\Foo\\\\Bar\":{\"type\":\"object\",\"class\":\"App\\\\Foo\\\\BarImpl\",\"path\":null}}}";
        DiMapModel model = parse(content);

        // 前导 \ 与大小写不敏感
        assertEquals("App\\Foo\\BarImpl", model.find("\\App\\Foo\\Bar").className);
        assertEquals("App\\Foo\\BarImpl", model.find("app\\foo\\bar").className);
    }

    @Test
    public void parse_toleratesMalformedEntries() throws Exception {
        String content = "{"
                + "\"base_path\":\"/mnt/d/proj\"," // 顶层 meta 字段被忽略
                + "\"definitions\":{"
                + "\"App\\\\A\":{\"type\":\"object\"}," // 缺 class/path → null
                + "\"App\\\\B\":\"not-an-object\"," // 非对象条目跳过
                + "\"db.connector.mysql\":{\"type\":\"object\",\"class\":\"Hyperf\\\\DB\\\\MySQLConnection\",\"path\":null}" // 非类名 key 原样入表
                + "}"
                + "}"; // 缺整个 resolved 表
        DiMapModel model = parse(content);

        assertEquals(2, model.definitionCount());
        DiMapModel.Entry a = model.find("App\\A");
        assertEquals("object", a.type);
        assertNull(a.className);
        assertNull(a.path);
        assertNull(model.find("App\\B"));
        assertEquals("Hyperf\\DB\\MySQLConnection", model.find("db.connector.mysql").className);
    }

    @Test
    public void emptyModel_findReturnsNull() {
        assertNull(DiMapModel.EMPTY.find("App\\A"));
        assertEquals(0, DiMapModel.EMPTY.definitionCount());
    }

    @Test
    public void target_displayText() {
        // 类名优先
        DiBindingTarget byClass = DiBindingTarget.fromDiMap(
                new DiMapModel.Entry("object", "App\\Foo", "app/Foo.php"), "D:/proj/app/Foo.php");
        assertEquals("\\App\\Foo", byClass.displayText());
        assertTrue(byClass.fromDiMap);

        // 无类名：文件名 + factory 标注
        DiBindingTarget factory = DiBindingTarget.fromDiMap(
                new DiMapModel.Entry("factory", null, "vendor/x/ConfigFactory.php"), "D:/proj/vendor/x/ConfigFactory.php");
        assertEquals("ConfigFactory.php (factory)", factory.displayText());
        assertTrue(factory.factory);

        // 静态来源包装
        DiBindingTarget fromStatic = DiBindingTarget.fromStatic(new DiBindingValue("App\\Bar", 0, false));
        assertEquals("\\App\\Bar", fromStatic.displayText());
        assertTrue(!fromStatic.fromDiMap);
        assertNull(fromStatic.localPath);
    }
}
