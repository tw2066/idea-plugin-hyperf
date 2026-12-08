package com.base.idea.hyperf.di;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.PsiTreeUtil;
import com.jetbrains.php.PhpIndex;
import com.jetbrains.php.lang.psi.elements.PhpClass;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** DI 目标的统一导航与文件文档元素选择。 */
final class DiBindingNavigator {

    private DiBindingNavigator() {
    }

    /** FQN 可解析时跳实现类，否则按本地化路径打开文件。 */
    static void navigateTo(@NotNull Project project, @NotNull DiBindingTarget target) {
        if (target.implFqn != null) {
            for (PhpClass phpClass : PhpIndex.getInstance(project).getAnyByFQN("\\" + target.implFqn)) {
                phpClass.navigate(true);
                return;
            }
        }
        if (target.localPath != null) {
            openFile(project, target.localPath);
        }
    }

    /**
     * 文档链接需要同步返回 PSI；VFS 未见过文件时不能在这里同步刷新，
     * 改为后台刷新，成功后直接打开该文件。
     */
    static @Nullable PsiElement findDocumentationElement(@NotNull PsiManager psiManager, @NotNull String path) {
        VirtualFile virtualFile = findFile(path);
        if (virtualFile == null) {
            refreshAndNavigate(psiManager.getProject(), path);
            return null;
        }
        PsiFile psiFile = psiManager.findFile(virtualFile);
        return psiFile == null ? null : selectDocumentationElement(psiFile);
    }

    /** 同名命名类优先，其次首个命名类；避免把文件中靠前的匿名类当成目标。 */
    private static @NotNull PsiElement selectDocumentationElement(@NotNull PsiFile psiFile) {
        String fileName = psiFile.getName();
        int extension = fileName.lastIndexOf('.');
        String expectedClass = extension > 0 ? fileName.substring(0, extension) : fileName;
        PhpClass firstNamed = null;
        for (PhpClass phpClass : PsiTreeUtil.findChildrenOfType(psiFile, PhpClass.class)) {
            if (phpClass.isAnonymous()) {
                continue;
            }
            if (expectedClass.equals(phpClass.getName())) {
                return phpClass;
            }
            if (firstNamed == null) {
                firstNamed = phpClass;
            }
        }
        return firstNamed != null ? firstNamed : psiFile;
    }

    private static void openFile(@NotNull Project project, @NotNull String path) {
        VirtualFile virtualFile = findFile(path);
        if (virtualFile != null) {
            navigateOnEdt(project, virtualFile);
        } else {
            refreshAndNavigate(project, path);
        }
    }

    private static @Nullable VirtualFile findFile(@NotNull String path) {
        return LocalFileSystem.getInstance().findFileByPath(path);
    }

    /** 同步磁盘刷新只在线程池执行；导航始终回 EDT。 */
    private static void refreshAndNavigate(@NotNull Project project, @NotNull String path) {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            VirtualFile virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByPath(path);
            if (virtualFile != null) {
                navigateOnEdt(project, virtualFile);
            }
        });
    }

    private static void navigateOnEdt(@NotNull Project project, @NotNull VirtualFile virtualFile) {
        Application application = ApplicationManager.getApplication();
        Runnable navigate = () -> {
            if (!project.isDisposed() && virtualFile.isValid()) {
                new OpenFileDescriptor(project, virtualFile).navigate(true);
            }
        };
        if (application.isDispatchThread()) {
            navigate.run();
        } else {
            application.invokeLater(navigate);
        }
    }
}
