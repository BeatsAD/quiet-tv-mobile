package home.quiet.mobile

import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.ui.*
import org.junit.Assert.*
import org.junit.Test

class ConfirmationTest {
    private fun device() = DeviceSnapshot("a".repeat(64), "qa", "受控设备", 28, "9", "arm64-v8a", 0, Endpoint.parse("127.0.0.1", "5555"), 1, true)
    private val content = ConfirmationContent("删除这个文件？", emptyList(), "删除后无法恢复。", "删除文件")

    @Test fun onlyTheConfirmedSessionCanRunOnce() {
        val original = AssistantState(device = device(), operationRevision = 7)
        val controller = ConfirmationController()
        var executions = 0
        controller.ask(content, { it.matchesConfirmation(original) }) { executions++ }
        val pending = controller.pending!!
        assertEquals(0, executions)
        controller.accept(pending, original)
        controller.accept(pending, original)
        assertEquals(1, executions)
        assertNull(controller.pending)
    }

    @Test fun aReconnectToTheSameIdentityDoesNotReuseConsent() {
        val original = AssistantState(device = device(), operationRevision = 7)
        assertFalse(original.copy(device = original.device!!.copy()).matchesConfirmation(original))
        assertFalse(original.copy(operationRevision = 8).matchesConfirmation(original))
        assertFalse(original.copy(device = original.device!!.copy(user = 10)).matchesConfirmation(original))
    }

    @Test fun finishedOrReplacedTasksInvalidateStopConfirmation() {
        val running = AssistantState(device = device(), operationRevision = 9, busy = true, activeTask = "INSTALL_APK")
        val controller = ConfirmationController()
        var executions = 0
        controller.ask(content, { it.matchesConfirmation(running) }) { executions++ }
        controller.accept(controller.pending!!, running.copy(busy = false))
        controller.ask(content, { it.matchesConfirmation(running) }) { executions++ }
        controller.accept(controller.pending!!, running.copy(operationRevision = 10))
        assertEquals(0, executions)
    }

    @Test fun cancellationAndOldButtonsNeverRunAnotherRequest() {
        val controller = ConfirmationController()
        var first = 0; var second = 0
        controller.ask(content) { first++ }
        val old = controller.pending!!
        controller.dismiss()
        controller.ask(content) { second++ }
        val next = controller.pending!!
        controller.accept(old, AssistantState())
        assertSame(next, controller.pending)
        controller.dismiss(old)
        assertSame(next, controller.pending)
        controller.accept(next, AssistantState())
        assertEquals(0, first); assertEquals(1, second)
    }

    @Test fun leavingAnEditedPageWaitsForAnExplicitChoice() {
        val controller = ConfirmationController()
        val guard = EditorExitGuard()
        var dirty = true; var navigations = 0
        guard.editor = EditorExit("模型配置") { dirty }
        guard.leave(controller) { navigations++ }
        assertEquals(0, navigations)
        controller.dismiss()
        assertTrue(guard.editor!!.dirty())
        assertEquals(0, navigations)
        guard.leave(controller) { navigations++ }
        controller.accept(controller.pending!!, AssistantState())
        assertEquals(1, navigations)
        assertNull(guard.editor)
        dirty = false
        guard.editor = EditorExit("模型配置") { dirty }
        guard.leave(controller) { navigations++ }
        assertEquals(2, navigations)
        assertNull(controller.pending)
    }
}
