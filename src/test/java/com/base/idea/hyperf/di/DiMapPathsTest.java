package com.base.idea.hyperf.di;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * {@link DiMapPaths#localize} 路径本地化测试。
 * 覆盖 listener 两种产出格式（WSL 绝对路径 / 相对 BASE_PATH）与两类项目布局
 * （Windows 盘符应用根 / WSL 文件系统 UNC 应用根）。
 */
public class DiMapPathsTest {

    private static final String WIN_ROOT = "D:/java/hyperf-skeleton-3.2";
    private static final String UNC_ROOT = "//wsl.localhost/Ubuntu-24.04/home/tw/hyperf";
    private static final String LINUX_ROOT = "/home/tw/hyperf";

    @Test
    public void wslMountPathToWindowsDrive() {
        assertEquals("D:/java/hyperf-skeleton-3.2/app/Service/UserService2.php",
                DiMapPaths.localize("/mnt/d/java/hyperf-skeleton-3.2/app/Service/UserService2.php", WIN_ROOT));
        assertEquals("C:/", DiMapPaths.localize("/mnt/c", WIN_ROOT));
        assertEquals("D:/", DiMapPaths.localize("/mnt/d/", WIN_ROOT));
        // 应用根是 UNC 时 /mnt 规则仍优先（文件在 Windows 侧挂载盘上）
        assertEquals("D:/java/x.php", DiMapPaths.localize("/mnt/d/java/x.php", UNC_ROOT));
    }

    @Test
    public void wslMountPathOnLinuxRootStaysUnix() {
        assertEquals("/mnt/d/java/proj/app/Foo.php",
                DiMapPaths.localize("/mnt/d/java/proj/app/Foo.php", "/mnt/d/java/proj"));
        assertEquals("/mnt/d/java/proj/app/Foo.php",
                DiMapPaths.localize("/mnt/d/java/proj/app/Foo.php", LINUX_ROOT));
    }

    @Test
    public void uppercaseWslMountPathToWindowsDrive() {
        assertEquals("D:/java/x.php", DiMapPaths.localize("/mnt/D/java/x.php", WIN_ROOT));
        assertEquals("I:/java/x.php", DiMapPaths.localize("/mnt/i/java/x.php", WIN_ROOT));
    }

    @Test
    public void alreadyUncPathIsNotPrefixedAgain() {
        String localhost = "//wsl.localhost/Ubuntu-24.04/home/tw/hyperf/app/Foo.php";
        assertEquals(localhost, DiMapPaths.localize(localhost, UNC_ROOT));
        assertEquals("//wsl$/Ubuntu/home/tw/x.php",
                DiMapPaths.localize("\\\\wsl$\\Ubuntu\\home\\tw\\x.php", UNC_ROOT));
    }

    @Test
    public void relativePathJoinsAppRoot() {
        assertEquals("D:/java/hyperf-skeleton-3.2/app/Service/UserService2.php",
                DiMapPaths.localize("app/Service/UserService2.php", WIN_ROOT));
        assertEquals("//wsl.localhost/Ubuntu-24.04/home/tw/hyperf/app/Foo.php",
                DiMapPaths.localize("app/Foo.php", UNC_ROOT));
    }

    @Test
    public void windowsAbsolutePathAsIs() {
        assertEquals("D:/a/b.php", DiMapPaths.localize("D:\\a\\b.php", WIN_ROOT));
        assertEquals("D:/a/b.php", DiMapPaths.localize("D:/a/b.php", LINUX_ROOT));
    }

    @Test
    public void unixPathWithUncRoot() {
        // 项目在 WSL 文件系统：补 UNC 前缀（两种前缀形态）
        assertEquals("//wsl.localhost/Ubuntu-24.04/home/tw/hyperf/app/Foo.php",
                DiMapPaths.localize("/home/tw/hyperf/app/Foo.php", UNC_ROOT));
        assertEquals("//wsl$/Ubuntu/home/tw/hyperf/app/Foo.php",
                DiMapPaths.localize("/home/tw/hyperf/app/Foo.php", "//wsl$/Ubuntu/home/tw/hyperf"));
        // 应用根即发行版根（无更深路径）
        assertEquals("//wsl.localhost/Ubuntu/home/tw/x.php",
                DiMapPaths.localize("/home/tw/x.php", "//wsl.localhost/Ubuntu"));
    }

    @Test
    public void unixPathWithLinuxRootAsIs() {
        assertEquals("/home/tw/hyperf/app/Foo.php",
                DiMapPaths.localize("/home/tw/hyperf/app/Foo.php", LINUX_ROOT));
    }

    @Test
    public void emptyInputReturnsNull() {
        assertNull(DiMapPaths.localize(null, WIN_ROOT));
        assertNull(DiMapPaths.localize("", WIN_ROOT));
    }
}
