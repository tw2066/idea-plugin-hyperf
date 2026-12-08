package com.base.idea.hyperf.di;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** DI 文档文件链接的编码/解码测试。 */
public class DiBindingDocumentationProviderTest {

    @Test
    public void fileLinkPathRoundTrip() {
        String[] paths = {
                "D:/java/proj/app/Foo.php",
                "//wsl.localhost/Ubuntu-24.04/home/tw/hyperf/app/Foo.php",
                "//wsl$/Ubuntu/home/tw/a+b/100%.php",
                "/home/tw/proj/a b/#c&\"中.php"
        };
        for (String path : paths) {
            assertEquals(path, DiBindingDocumentationProvider.decodeFileLinkPath(
                    DiBindingDocumentationProvider.encodeFileLinkPath(path)));
        }
    }

    @Test
    public void encodedFilePathDoesNotExposeAnchorOrHtmlDelimiters() {
        String encoded = DiBindingDocumentationProvider.encodeFileLinkPath("D:/a b/#c&\"中.php");
        assertFalse(encoded.contains("#"));
        assertFalse(encoded.contains("&"));
        assertFalse(encoded.contains("\""));
    }
}
