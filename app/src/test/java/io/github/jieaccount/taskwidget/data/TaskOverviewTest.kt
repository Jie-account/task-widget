package io.github.jieaccount.taskwidget.data

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class TaskOverviewTest {
    private val day = LocalDate.of(2026, 12, 11)
    private fun task(id: Long, date: LocalDate? = null, time: LocalTime? = null, manual: Long = 0,
                     done: Boolean = false, table: Long = 1, completed: Long? = null) =
        TaskItem(id, table, "示例$id", date = date, time = time, manualOrder = manual,
            done = done, completedOrder = completed, createdOrder = id)
    private fun rows(tasks: List<TaskItem>, collapsed: CollapsedGroups = CollapsedGroups(), mode: OverviewMode = OverviewMode.PENDING) =
        TaskOverview.rows(tasks, 1, mode, collapsed)
    private fun taskIds(rows: List<OverviewRow>) = rows.filterIsInstance<OverviewRow.Task>().map { it.item.id }

    @Test fun overviewPreservesBothSortsAndExcludesCompletedAndOtherTables() {
        val items = listOf(task(1, day.plusDays(2)), task(2, day), task(3, day, LocalTime.NOON),
            task(4, day, LocalTime.NOON), task(5, manual = 3), task(6, manual = -1),
            task(7, done = true, completed = 9), task(8, table = 2))
        val result = rows(items)
        assertEquals(listOf(4L, 3L, 2L, 1L, 6L, 5L), taskIds(result))
        assertEquals(listOf(PendingGroup.DATED, PendingGroup.UNDATED), result.filterIsInstance<OverviewRow.Header>().map { it.group })
        assertEquals(result.size, result.map { it.stableId }.distinct().size)
    }

    @Test fun emptyGroupsDoNotAddHeadersAndAllCollapsedKeepsExpandTargets() {
        assertTrue(rows(emptyList()).isEmpty())
        val items = listOf(task(1, day), task(2))
        val result = rows(items, CollapsedGroups(true, true))
        assertEquals(2, result.size)
        assertTrue(result.all { it is OverviewRow.Header && it.collapsed })
        assertEquals(listOf(-1L, -2L), result.map { it.stableId })
        assertEquals(PendingGroup.UNDATED, (rows(listOf(task(2))).first() as OverviewRow.Header).group)
        assertEquals(PendingGroup.DATED, (rows(listOf(task(1, day))).first() as OverviewRow.Header).group)
    }

    @Test fun groupsToggleIndependentlyAndExpandInTheirOriginalOrder() {
        val initial = CollapsedGroups()
        val dated = initial.toggled(PendingGroup.DATED)
        assertEquals(CollapsedGroups(true, false), dated)
        val items = listOf(task(1, day), task(2, manual = 1), task(3, manual = -1))
        assertEquals(listOf(3L, 2L), taskIds(rows(items, dated)))
        assertEquals(CollapsedGroups(true, true), dated.toggled(PendingGroup.UNDATED))
        assertEquals(initial, dated.toggled(PendingGroup.DATED))
        assertEquals(taskIds(rows(items)), taskIds(rows(items, dated.toggled(PendingGroup.DATED))))
    }

    @Test fun completedListRemainsFlatAndIgnoresPendingCollapse() {
        val items = listOf(task(1, day, done = true, completed = 10), task(2, done = true, completed = 11), task(3, day))
        val result = rows(items, CollapsedGroups(true, true), OverviewMode.DONE)
        assertEquals(listOf(2L, 1L), taskIds(result))
        assertTrue(result.none { it is OverviewRow.Header })
    }

    @Test fun oldEntranceSelectionsKeepTheirCodecValuesAndOpenTheOverview() {
        for (view in TaskView.entries) {
            val state = TaskSnapshot(listOf(TaskTable(1, "示例表")), listOf(task(2, day), task(3)), 3,
                mapOf(-1 to WidgetSelection(1, view)))
            val restored = BackupCodec.decode(BackupCodec.encode(state))
            assertEquals(state, restored)
            val mode = OverviewMode.from(restored.selections.getValue(-1).view)
            assertEquals(if (view == TaskView.DONE) OverviewMode.DONE else OverviewMode.PENDING, mode)
            if (mode == OverviewMode.PENDING) assertEquals(listOf(2L, 3L), taskIds(rows(restored.tasks, mode = mode)))
        }
    }

    @Test fun headerAndTaskIdsStayStableWhenOneGroupDisappears() {
        val items = listOf(task(1, day), task(2))
        val before = rows(items)
        val after = rows(items.drop(1))
        assertEquals(before.last(), after.last())
        assertEquals(before.filterIsInstance<OverviewRow.Header>().last().stableId, after.first().stableId)
    }

    @Test fun dateEditsAndCompletionMoveRowsToTheirCurrentGroup() {
        val item = task(1, day)
        assertEquals(PendingGroup.DATED, (rows(listOf(item)).first() as OverviewRow.Header).group)
        val undated = item.copy(date = null, time = null)
        assertEquals(PendingGroup.UNDATED, (rows(listOf(undated)).first() as OverviewRow.Header).group)
        val done = undated.copy(done = true, completedOrder = 2)
        assertTrue(rows(listOf(done)).isEmpty())
        assertEquals(listOf(1L), taskIds(rows(listOf(done), mode = OverviewMode.DONE)))
    }
}
