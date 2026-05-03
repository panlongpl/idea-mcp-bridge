package com.example.ideaproblemsmcp

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.compiler.CompileContext
import com.intellij.openapi.compiler.CompileStatusNotification
import com.intellij.openapi.compiler.CompilerManager
import com.intellij.openapi.compiler.CompilerMessageCategory
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ProblemCollector {
    private val codeFileExtensions = setOf(
        "java",
        "kt",
        "kts",
        "scala",
        "groovy",
        "js",
        "jsx",
        "ts",
        "tsx",
        "py",
        "go",
        "rs",
        "c",
        "cc",
        "cpp",
        "cxx",
        "h",
        "hpp",
        "cs",
        "swift",
        "m",
        "mm",
        "php",
        "rb"
    )

    fun collectOpenFiles(project: Project): List<IdeOpenFile> {
        return invokeOnIdeThread {
            FileEditorManager.getInstance(project).openFiles.map { file ->
                IdeOpenFile(projectName = project.name, file = file.path)
            }
        }
    }

    fun collectProblems(project: Project): List<IdeProblem> {
        return invokeOnIdeThread {
            DumbService.getInstance(project).runReadActionInSmartMode<List<IdeProblem>> {
                FileEditorManager.getInstance(project).openFiles.flatMap { file ->
                    collectFileProblems(project, file)
                }
            }
        }
    }

    fun collectProjectProblems(project: Project): List<IdeProblem> {
        return invokeOnIdeThread {
            DumbService.getInstance(project).runReadActionInSmartMode<List<IdeProblem>> {
                val problems = mutableListOf<IdeProblem>()
                val fileIndex = ProjectFileIndex.getInstance(project)

                fileIndex.iterateContent { file ->
                    if (!file.isDirectory && fileIndex.isInSourceContent(file) && file.isCodeFile()) {
                        problems += collectPsiSyntaxProblems(project, file)
                    }
                    true
                }

                problems
            }
        }
    }

    fun collectBuildProblems(project: Project): List<IdeProblem> {
        val problems = mutableListOf<IdeProblem>()
        val latch = CountDownLatch(1)

        ApplicationManager.getApplication().invokeLater {
            FileDocumentManager.getInstance().saveAllDocuments()
            CompilerManager.getInstance(project).make(object : CompileStatusNotification {
                override fun finished(
                    aborted: Boolean,
                    errors: Int,
                    warnings: Int,
                    compileContext: CompileContext
                ) {
                    if (!aborted) {
                        problems += compileContext.getMessages(CompilerMessageCategory.ERROR)
                            .map { message -> message.toIdeProblem(project, "ERROR") }
                        problems += compileContext.getMessages(CompilerMessageCategory.WARNING)
                            .map { message -> message.toIdeProblem(project, "WARNING") }
                    }
                    latch.countDown()
                }
            })
        }

        if (!latch.await(5, TimeUnit.MINUTES)) {
            return listOf(
                IdeProblem(
                    projectName = project.name,
                    file = "",
                    line = 0,
                    column = 0,
                    severity = "ERROR",
                    message = "Project build timed out after 5 minutes"
                )
            )
        }

        return problems
    }

    private fun VirtualFile.isCodeFile(): Boolean {
        return extension?.lowercase() in codeFileExtensions
    }

    private fun com.intellij.openapi.compiler.CompilerMessage.toIdeProblem(
        project: Project,
        severity: String
    ): IdeProblem {
        val descriptor = navigatable as? OpenFileDescriptor
        return IdeProblem(
            projectName = project.name,
            file = virtualFile?.path ?: descriptor?.file?.path ?: "",
            line = descriptor?.line?.plus(1) ?: 0,
            column = descriptor?.column?.plus(1) ?: 0,
            severity = severity,
            message = message
        )
    }

    private fun collectFileProblems(project: Project, file: VirtualFile): List<IdeProblem> {
        val document = FileDocumentManager.getInstance().getDocument(file) ?: return emptyList()
        val markupModel = DocumentMarkupModel.forDocument(document, project, false)

        return markupModel.allHighlighters.mapNotNull { highlighter ->
            val info = highlighter.errorStripeTooltip as? HighlightInfo ?: return@mapNotNull null
            if (info.severity != HighlightSeverity.ERROR) return@mapNotNull null

            val offset = info.startOffset.coerceIn(0, document.textLength)
            val line = document.getLineNumber(offset)
            val column = offset - document.getLineStartOffsetSafe(line)

            IdeProblem(
                projectName = project.name,
                file = file.path,
                line = line + 1,
                column = column + 1,
                severity = "ERROR",
                message = info.description ?: info.text ?: "Unknown IDEA error"
            )
        }
    }

    private fun collectPsiSyntaxProblems(project: Project, file: VirtualFile): List<IdeProblem> {
        val psiFile = PsiManager.getInstance(project).findFile(file) ?: return emptyList()
        val document = PsiDocumentManager.getInstance(project).getDocument(psiFile)
            ?: FileDocumentManager.getInstance().getDocument(file)
            ?: return emptyList()
        val problems = mutableListOf<IdeProblem>()

        fun visit(element: PsiElement) {
            if (element is PsiErrorElement) {
                val offset = element.textRange.startOffset.coerceIn(0, document.textLength)
                val line = document.getLineNumber(offset)
                val column = offset - document.getLineStartOffsetSafe(line)

                problems += IdeProblem(
                    projectName = project.name,
                    file = file.path,
                    line = line + 1,
                    column = column + 1,
                    severity = "ERROR",
                    message = element.errorDescription.ifBlank { "Syntax error" }
                )
            }

            element.children.forEach(::visit)
        }

        visit(psiFile)
        return problems
    }

    private fun Document.getLineStartOffsetSafe(line: Int): Int {
        return if (line in 0 until lineCount) getLineStartOffset(line) else 0
    }

    private fun <T> invokeOnIdeThread(action: () -> T): T {
        val app = ApplicationManager.getApplication()
        if (app.isDispatchThread) return action()

        val future = CompletableFuture<T>()
        app.invokeLater {
            try {
                future.complete(action())
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return future.get(30, TimeUnit.SECONDS)
    }
}
