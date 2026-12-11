package io.github.jieaccount.taskwidget.data

import android.content.Context

/** 按入口和表保存本机折叠偏好，独立于业务快照及JSON备份。 */
object OverviewPreferences {
    private fun preferences(context: Context) = context.applicationContext
        .getSharedPreferences("overview_preferences_v1", Context.MODE_PRIVATE)

    fun read(context: Context, entranceId: Int, tableId: Long): CollapsedGroups {
        val prefs = preferences(context)
        val key = "$entranceId/$tableId"
        return CollapsedGroups(prefs.getBoolean("$key/dated", false), prefs.getBoolean("$key/undated", false))
    }

    @Synchronized
    fun toggle(context: Context, entranceId: Int, tableId: Long, group: PendingGroup): CollapsedGroups {
        val next = read(context, entranceId, tableId).toggled(group)
        preferences(context).edit().putBoolean("$entranceId/$tableId/dated", next.dated)
            .putBoolean("$entranceId/$tableId/undated", next.undated).apply()
        return next
    }
}
