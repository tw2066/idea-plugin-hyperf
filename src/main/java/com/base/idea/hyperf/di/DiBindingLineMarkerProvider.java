package com.base.idea.hyperf.di;

import com.base.idea.hyperf.HyperfIcons;
import com.base.idea.hyperf.HyperfStartupActivity;
import com.intellij.codeInsight.daemon.GutterIconNavigationHandler;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProvider;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.ui.awt.RelativePoint;
import com.jetbrains.php.lang.psi.elements.ClassReference;
import com.jetbrains.php.lang.psi.elements.Field;
import com.jetbrains.php.lang.psi.elements.ParameterList;
import com.jetbrains.php.lang.psi.elements.PhpClass;
import com.jetbrains.php.lang.psi.elements.PhpTypeDeclaration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * DI 绑定的 gutter 图标（hyperf-di-mark.svg），点击跳到 Dependencies 映射的实现类。
 *
 * <p>两类位置：接口声明名旁；类型声明处（{@link PhpTypeDeclaration} 内的类引用，
 * 如 {@code #[Inject] private FooInterface $x}、构造器参数）解析目标是接口且存在生效绑定。
 * 同一行有多个绑定时只在首个绑定上显示一个图标，点击弹列表选择。
 * 类型声明在 {@link #collectSlowLineMarkers} 中按容器/行批量收集，并在本轮按 FQN 复用结果。
 * 静态解析走索引，故不做 DumbAware。
 */
public class DiBindingLineMarkerProvider implements LineMarkerProvider {

    /** 行内一个绑定目标：用于选择标记锚点的引用元素 + 展示名 + 生效绑定 */
    private static class Target {
        final PsiElement ref;
        final String label;
        final DiBindingTarget value;

        Target(PsiElement ref, String label, DiBindingTarget value) {
            this.ref = ref;
            this.label = label;
            this.value = value;
        }
    }

    @Override
    public @Nullable LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        if (!(element instanceof PhpClass)) {
            return null;
        }
        PhpClass phpClass = (PhpClass) element;
        if (!phpClass.isInterface() || phpClass.getNameIdentifier() == null || phpClass.getFQN() == null
                || !HyperfStartupActivity.isEnabled(element.getProject())) {
            return null;
        }
        DiBindingTarget winner = resolveBinding(element.getProject(), phpClass.getFQN());
        if (winner == null) {
            return null;
        }
        return createMarker(phpClass.getNameIdentifier(),
                Collections.singletonList(new Target(phpClass.getNameIdentifier(), phpClass.getName(), winner)));
    }

    /** 批量处理类型声明，避免逐 ClassReference 回调时反复扫描同一行并重复解析相同绑定。 */
    @Override
    public void collectSlowLineMarkers(@NotNull List<? extends PsiElement> elements,
                                       @NotNull Collection<? super LineMarkerInfo<?>> result) {
        if (elements.isEmpty()) {
            return;
        }
        Project project = elements.get(0).getProject();
        if (!HyperfStartupActivity.isEnabled(project)) {
            return;
        }

        // LinkedHashMap 保持文档序；内层按行分组，每行最终只产出一个 marker
        Map<PsiElement, Map<Integer, List<ClassReference>>> groups = new LinkedHashMap<>();
        PsiDocumentManager documentManager = PsiDocumentManager.getInstance(project);
        for (PsiElement element : elements) {
            if (!(element instanceof ClassReference)
                    || PsiTreeUtil.getParentOfType(element, PhpTypeDeclaration.class) == null) {
                continue;
            }
            PsiElement container = PsiTreeUtil.getParentOfType(element, ParameterList.class, Field.class);
            if (container == null || container.getContainingFile() == null) {
                addUngrouped(groups, (ClassReference) element);
                continue;
            }
            Document document = documentManager.getDocument(container.getContainingFile());
            if (document == null) {
                addUngrouped(groups, (ClassReference) element);
                continue;
            }
            int line = document.getLineNumber(element.getTextOffset());
            groups.computeIfAbsent(container, ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(line, ignored -> new ArrayList<>())
                    .add((ClassReference) element);
        }

        // Optional 让未命中也参与本轮缓存；项目服务/索引结果在下一轮自然重新判定
        Map<String, Optional<DiBindingTarget>> bindings = new HashMap<>();
        for (Map<Integer, List<ClassReference>> lines : groups.values()) {
            for (List<ClassReference> references : lines.values()) {
                List<Target> targets = new ArrayList<>();
                for (ClassReference ref : references) {
                    PsiElement resolved = ref.resolve();
                    if (!(resolved instanceof PhpClass) || !((PhpClass) resolved).isInterface()
                            || ((PhpClass) resolved).getFQN() == null) {
                        continue;
                    }
                    String fqn = StringUtil.trimStart(((PhpClass) resolved).getFQN(), "\\");
                    DiBindingTarget winner = bindings.computeIfAbsent(fqn,
                            key -> Optional.ofNullable(resolveBinding(project, key))).orElse(null);
                    if (winner != null) {
                        targets.add(new Target(ref, ref.getText(), winner));
                    }
                }
                if (!targets.isEmpty()) {
                    PsiElement first = targets.get(0).ref;
                    PsiElement anchor = first.getFirstChild() != null ? first.getFirstChild() : first;
                    result.add(createMarker(anchor, targets));
                }
            }
        }
    }

    private static void addUngrouped(Map<PsiElement, Map<Integer, List<ClassReference>>> groups,
                                     @NotNull ClassReference ref) {
        groups.computeIfAbsent(ref, ignored -> new LinkedHashMap<>())
                .computeIfAbsent(0, ignored -> new ArrayList<>())
                .add(ref);
    }

    @Nullable
    private static DiBindingTarget resolveBinding(@NotNull Project project, @NotNull String interfaceFqn) {
        return DiBindingResolver.resolveTarget(project, StringUtil.trimStart(interfaceFqn, "\\"));
    }

    @NotNull
    private static LineMarkerInfo<?> createMarker(@NotNull PsiElement anchor, @NotNull List<Target> targets) {
        Project project = anchor.getProject();
        String tooltip = targets.size() == 1
                ? "Dependencies: " + targets.get(0).value.displayText()
                : "Dependencies: " + targets.size() + " bindings";
        return new LineMarkerInfo<>(
                anchor,
                anchor.getTextRange(),
                HyperfIcons.DI,
                e -> tooltip,
                (GutterIconNavigationHandler<PsiElement>) (event, elt) -> onGutterClick(project, targets, event),
                GutterIconRenderer.Alignment.RIGHT,
                () -> tooltip
        );
    }

    private static void onGutterClick(@NotNull Project project, @NotNull List<Target> targets,
                                      @NotNull MouseEvent event) {
        if (targets.size() == 1) {
            DiBindingNavigator.navigateTo(project, targets.get(0).value);
            return;
        }
        JBPopupFactory.getInstance().createListPopup(new BaseListPopupStep<Target>("Dependencies", targets) {
            @Override
            public @NotNull String getTextFor(Target value) {
                return value.label + " → " + value.value.displayText();
            }

            @Override
            public PopupStep<?> onChosen(Target selectedValue, boolean finalChoice) {
                DiBindingNavigator.navigateTo(project, selectedValue.value);
                return FINAL_CHOICE;
            }
        }).show(new RelativePoint(event));
    }
}
