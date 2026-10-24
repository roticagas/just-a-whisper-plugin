package ai.roticagas.justawhisper.breadcrumb

import ai.roticagas.justawhisper.model.How
import com.intellij.find.FindManager
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.time.Duration

class SearchActionListenerTest : BasePlatformTestCase() {
    private fun eventFor(): AnActionEvent {
        val dataContext = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.EDITOR, myFixture.editor)
            .build()
        return AnActionEvent.createFromDataContext("test", null, dataContext)
    }

    // BreadcrumbLog is a service of the shared light test project, so its breadcrumbs persist
    // across test methods (and even other test classes) run in this fixture — these assertions
    // look for their own distinctive find rather than an exact count of everything recorded.

    fun testFindUsagesActionEmitsFindPerformedImmediately() {
        myFixture.configureByText("A.kt", "val docNo<caret> = 1")
        val action = ActionManager.getInstance().getAction("FindUsages")

        SearchActionListener().beforeActionPerformed(action, eventFor())

        val finds = BreadcrumbLog.getInstance(project).recent(Duration.ofMinutes(1))
            .filterIsInstance<Breadcrumb.FindPerformed>()
        assertTrue(finds.any { it.how == How.FIND_USAGES && it.query == "docNo" })
    }

    fun testFindActionBeginsPendingFindFinalizedOnNavigation() {
        myFixture.configureByText("A.kt", "x\ny\n")
        val action = ActionManager.getInstance().getAction("Find")

        SearchActionListener().beforeActionPerformed(action, eventFor())
        FindManager.getInstance(project).findInFileModel.stringToFind = "ttl"
        BreadcrumbLog.getInstance(project).pendingFind.onNavigation()

        val finds = BreadcrumbLog.getInstance(project).recent(Duration.ofMinutes(1))
            .filterIsInstance<Breadcrumb.FindPerformed>()
        assertTrue(finds.any { it.how == How.FIND_TEXT && it.query == "ttl" })
    }
}
