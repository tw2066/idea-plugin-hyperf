package com.base.idea.hyperf.di;

import com.base.idea.hyperf.HyperfStartupActivity;
import com.intellij.lang.LanguageDocumentation;
import com.intellij.lang.documentation.AbstractDocumentationProvider;
import com.intellij.lang.documentation.DocumentationMarkup;
import com.intellij.lang.documentation.DocumentationProvider;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiManager;
import com.jetbrains.php.PhpIndex;
import com.jetbrains.php.lang.PhpLanguage;
import com.jetbrains.php.lang.psi.elements.PhpClass;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * DI 接口绑定的悬停文档追加。
 *
 * <p>鼠标悬停（或 Ctrl+Q）在接口上时，先链式调用 PHP 原生文档提供者拿到原生弹窗内容，
 * 再把生效实现（di-map.json 运行时映射优先，否则按权重静态裁决，见 {@link DiBindingResolver}）以
 * {@code Dependencies: \App\Foo\Impl} 追加到内容区末尾；实现类是可点击链接
 * （{@code psi_element://} 协议，经 {@link #getDocumentationElementForLink} 解析跳转）。
 * FQN 不可解析但 path 有效时使用文件链接；class 为空时也只显示文件。非接口或无绑定时返回 null。
 */
public class DiBindingDocumentationProvider extends AbstractDocumentationProvider {

    /** 平台文档弹窗只对 psi_element:// 协议的链接走 provider 解析（其他 scheme 会被当浏览器 URL） */
    private static final String LINK_PREFIX = "psi_element://";
    /** 文件链接编码为 psi_element://file/<URL 编码路径>，与 FQN 分支区分 */
    private static final String FILE_LINK_PREFIX = "file/";

    @Override
    public @Nullable String generateDoc(PsiElement element, @Nullable PsiElement originalElement) {
        if (!(element instanceof PhpClass) || !((PhpClass) element).isInterface()) {
            return null;
        }
        if (!HyperfStartupActivity.isEnabled(element)) {
            return null;
        }

        String fqn = StringUtil.trimStart(((PhpClass) element).getFQN(), "\\");
        DiBindingTarget target = DiBindingResolver.resolveTarget(element.getProject(), fqn);
        if (target == null) {
            return null;
        }

        // FQN 未收录时与行标记保持一致，使用 localPath 兜底；两者都不可用则只显示文本
        boolean classResolvable = target.implFqn != null && !PhpIndex.getInstance(element.getProject())
                .getAnyByFQN("\\" + target.implFqn).isEmpty();
        String text = StringUtil.escapeXmlEntities(target.displayText());
        String link;
        if (classResolvable) {
            String href = StringUtil.escapeXmlEntities(LINK_PREFIX + target.implFqn);
            link = "<a href=\"" + href + "\">" + text + "</a>";
        } else if (target.localPath != null) {
            String href = StringUtil.escapeXmlEntities(
                    LINK_PREFIX + FILE_LINK_PREFIX + encodeFileLinkPath(target.localPath));
            link = "<a href=\"" + href + "\">" + text + "</a>";
        } else {
            link = text;
        }
        String extra = "<br/>" + DocumentationMarkup.GRAYED_START + "Dependencies: " + DocumentationMarkup.GRAYED_END + link;

        // 链式取原生文档（order="first" 使我们先于 PHP 原生提供者被调用，需自行委托）
        String baseDoc = null;
        for (DocumentationProvider provider : LanguageDocumentation.INSTANCE.allForLanguage(PhpLanguage.INSTANCE)) {
            if (provider instanceof DiBindingDocumentationProvider) {
                continue;
            }
            baseDoc = provider.generateDoc(element, originalElement);
            if (baseDoc != null) {
                break;
            }
        }
        if (baseDoc == null) {
            return extra;
        }
        // 插进内容区（CONTENT_END 之前），保持与原生文档一致的字体和颜色
        int contentEnd = baseDoc.lastIndexOf(DocumentationMarkup.CONTENT_END);
        if (contentEnd >= 0) {
            return baseDoc.substring(0, contentEnd) + extra + baseDoc.substring(contentEnd);
        }
        return baseDoc + extra;
    }

    /** 平台已剥掉 psi_element:// 和 ### 锚点；trimStart 同时兼容带前缀的直接调用。 */
    @Override
    public @Nullable PsiElement getDocumentationElementForLink(PsiManager psiManager, String link, PsiElement context) {
        if (link == null || context == null || !HyperfStartupActivity.isEnabled(context)) {
            return null;
        }
        String body = StringUtil.trimStart(link, LINK_PREFIX);
        if (body.startsWith(FILE_LINK_PREFIX)) {
            String path;
            try {
                path = decodeFileLinkPath(body.substring(FILE_LINK_PREFIX.length()));
            } catch (IllegalArgumentException e) {
                return null;
            }
            return DiBindingNavigator.findDocumentationElement(psiManager, path);
        }
        String fqn = StringUtil.trimStart(body, "\\");
        for (PhpClass phpClass : PhpIndex.getInstance(context.getProject()).getAnyByFQN("\\" + fqn)) {
            return phpClass;
        }
        return null;
    }

    /** 包级可见供纯逻辑往返测试；编码后不含 #、引号或 &，不会干扰 ### 锚点和 HTML 属性。 */
    static @NotNull String encodeFileLinkPath(@NotNull String path) {
        return URLEncoder.encode(path, StandardCharsets.UTF_8);
    }

    static @NotNull String decodeFileLinkPath(@NotNull String path) {
        return URLDecoder.decode(path, StandardCharsets.UTF_8);
    }
}
