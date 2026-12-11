package io.github.jieaccount.taskwidget.data

/** 主入口与任务分类分开；沿用旧选择值，保证既有快照及JSON可继续往返。 */
enum class OverviewMode(val label: String, val storedView: TaskView) {
    PENDING("未完成", TaskView.DATED), DONE("已完成", TaskView.DONE);

    companion object {
        fun from(view: TaskView): OverviewMode = if (view == TaskView.DONE) DONE else PENDING
    }
}

enum class PendingGroup(val view: TaskView, val headerId: Long) {
    DATED(TaskView.DATED, -1L), UNDATED(TaskView.UNDATED, -2L)
}

/** 两个分组独立折叠；默认均展开，状态只影响列表呈现。 */
data class CollapsedGroups(val dated: Boolean = false, val undated: Boolean = false) {
    fun contains(group: PendingGroup): Boolean = if (group == PendingGroup.DATED) dated else undated
    fun toggled(group: PendingGroup): CollapsedGroups = when (group) {
        PendingGroup.DATED -> copy(dated = !dated)
        PendingGroup.UNDATED -> copy(undated = !undated)
    }
}

sealed interface OverviewRow {
    val stableId: Long
    data class Header(val group: PendingGroup, val collapsed: Boolean) : OverviewRow {
        override val stableId: Long get() = group.headerId
        val label: String get() = "${if (collapsed) "▸" else "▾"} ${group.view.label}"
        val description: String get() = "${if (collapsed) "展开" else "折叠"}${group.view.label}分组"
    }
    data class Task(val item: TaskItem) : OverviewRow {
        override val stableId: Long get() = item.id
    }
}

object TaskOverview {
    /** 单一列表容纳分组标题与任务；空分组隐藏，折叠后仍保留标题供展开。 */
    fun rows(tasks: List<TaskItem>, tableId: Long, mode: OverviewMode, collapsed: CollapsedGroups): List<OverviewRow> =
        if (mode == OverviewMode.DONE) TaskRules.visible(tasks, tableId, TaskView.DONE).map { OverviewRow.Task(it) }
        else buildList {
            PendingGroup.entries.forEach { group ->
                val items = TaskRules.visible(tasks, tableId, group.view)
                if (items.isNotEmpty()) {
                    add(OverviewRow.Header(group, collapsed.contains(group)))
                    if (!collapsed.contains(group)) addAll(items.map { OverviewRow.Task(it) })
                }
            }
        }
}
