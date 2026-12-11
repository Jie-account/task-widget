package io.github.jieaccount.taskwidget.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.github.jieaccount.taskwidget.data.*
import io.github.jieaccount.taskwidget.widget.TaskWidgetProvider
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    private var backupBusy by mutableStateOf(false)
    private var pendingImport by mutableStateOf<TaskSnapshot?>(null)
    private var importError by mutableStateOf("")
    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) lifecycleScope.launch {
            backupBusy = true
            val result = runCatching { withContext(Dispatchers.IO) {
                val raw = BackupCodec.encode(TaskStore.load(this@MainActivity))
                val stream = contentResolver.openOutputStream(uri, "wt") ?: error("无法打开文件")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(raw) }
            } }
            backupBusy = false
            Toast.makeText(this@MainActivity, if (result.isSuccess) "已导出JSON" else "导出失败，请检查保存位置后重试。", Toast.LENGTH_LONG).show()
        }
    }
    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            backupBusy = true
            val result = runCatching { withContext(Dispatchers.IO) {
                val stream = contentResolver.openInputStream(uri) ?: error("无法打开文件")
                stream.bufferedReader(Charsets.UTF_8).use { BackupCodec.decode(it.readText()) }
            } }
            backupBusy = false
            result.onSuccess { importError = ""; pendingImport = it }.onFailure {
                Toast.makeText(this@MainActivity, "无法导入，请选择任务组件导出的有效JSON备份文件。", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** 只有用户确认候选文件后才原子替换当前数据。 */
    private fun confirmImport(snapshot: TaskSnapshot) {
        if (backupBusy) return
        lifecycleScope.launch {
            backupBusy = true
            val result = runCatching { withContext(Dispatchers.IO) { TaskStore.restoreBackup(this@MainActivity, snapshot) } }
            backupBusy = false
            result.onSuccess {
                pendingImport = null; revision++
                runCatching { TaskWidgetProvider.refreshAll(this@MainActivity) }
                Toast.makeText(this@MainActivity, "已导入JSON", Toast.LENGTH_SHORT).show()
            }.onFailure { importError = "导入失败，当前数据未替换，请重试。" }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enablePrototypeEdgeToEdge()
        setContent { PrototypeTheme { Home(revision) } }
    }
    override fun onResume() {
        super.onResume(); revision++
        runCatching { TaskWidgetProvider.refreshAll(this) }.onFailure { android.util.Log.e("TaskWidget", "首页刷新失败", it) }
    }

    private fun addWidget() {
        val manager = AppWidgetManager.getInstance(this)
        if (manager.isRequestPinAppWidgetSupported) {
            manager.requestPinAppWidget(ComponentName(this, TaskWidgetProvider::class.java), null, null)
        } else Toast.makeText(this, "请从桌面的小组件列表添加“任务组件”", Toast.LENGTH_LONG).show()
    }

    @Composable
    private fun Home(version: Int) {
        DisposableEffect(Unit) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { revision++ }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(this@MainActivity, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { unregisterReceiver(receiver) }
        }
        val loaded = remember(version) { runCatching { TaskStore.load(this) }.onFailure { android.util.Log.e("TaskWidget", "读取任务失败", it) } }
        val state = loaded.getOrNull()
        if (state == null) { DataReadError({ finish() }, { revision++ }); return }
        var dateMode by remember { mutableStateOf(DateDisplayPreferences.read(this)) }
        DisposableEffect(Unit) {
            val unsubscribe = DateDisplayPreferences.observe(this@MainActivity) { dateMode = it }
            onDispose { unsubscribe() }
        }
        var selected by remember(version) { mutableStateOf(state.selections[TaskRepository.APP_ENTRANCE] ?: WidgetSelection(state.tables.first().id)) }
        val tableId = selected.tableId
        val view = selected.view
        val mode = OverviewMode.from(view)
        val page = selected.page
        var collapsed by remember(version, tableId) {
            mutableStateOf(OverviewPreferences.read(this, TaskRepository.APP_ENTRANCE, tableId))
        }
        fun choose(next: WidgetSelection) {
            runCatching { TaskStore.select(this, TaskRepository.APP_ENTRANCE, next) }
                .onSuccess { selected = next }
                .onFailure { Toast.makeText(this, "选择保存失败，请重试", Toast.LENGTH_SHORT).show() }
        }
        var now by remember { mutableStateOf(LocalDateTime.now()) }
        LaunchedEffect(version, state.tasks, dateMode) {
            while (true) {
                val current = ZonedDateTime.now()
                now = current.toLocalDateTime()
                val boundary = RefreshRules.nextBoundary(state.tasks, current, relativeDates = dateMode == DateDisplayMode.RELATIVE) ?: break
                delay(Duration.between(current.toInstant(), boundary).toMillis().coerceAtLeast(1))
            }
        }
        val rows = TaskOverview.rows(state.tasks, tableId, mode, collapsed)
        var appMenu by remember { mutableStateOf(false) }
        var subtableMenu by remember(tableId, view) { mutableStateOf(false) }
        val listState = rememberLazyListState()
        LaunchedEffect(tableId, view) { listState.scrollToItem(0) }
        fun open(action: String, taskId: Long = 0) = startActivity(FlowActivity.intent(this, action, tableId, view, taskId))
        fun toggleDateDisplay() {
            DateDisplayPreferences.toggle(this)
            runCatching { TaskWidgetProvider.refreshAll(this) }
                .onFailure { android.util.Log.e("TaskWidget", "切换日期显示后刷新失败", it) }
        }
        Scaffold(topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                Box {
                    SymbolButton("⋯", "App 功能菜单", { appMenu = true }, Modifier.width(40.dp))
                    DropdownMenu(expanded = appMenu, onDismissRequest = { appMenu = false },
                        containerColor = Color(0xFF1C1C1C), properties = PopupProperties(focusable = true)) {
                        DropdownMenuItem(text = { Text("表管理") }, onClick = {
                            appMenu = false
                            startActivity(Intent(this@MainActivity, TableManagementActivity::class.java))
                        })
                        DropdownMenuItem(text = { Text("添加组件") }, onClick = { appMenu = false; addWidget() })
                        DropdownMenuItem(text = { Text("导入 JSON") }, enabled = !backupBusy, onClick = {
                            appMenu = false
                            importFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        })
                        DropdownMenuItem(text = { Text("导出 JSON") }, enabled = !backupBusy, onClick = {
                            appMenu = false
                            exportFile.launch("task-widget-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.json")
                        })
                    }
                }
            }
        }) { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                Column(Modifier.weight(1f).fillMaxWidth().background(Color.Black).padding(horizontal = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SymbolButton("‹", "上一页表标签", { choose(selected.copy(page = page - 1)) }, Modifier.width(32.dp), enabled = page > 0)
                        state.tables.drop(page * 3).take(3).forEach { table ->
                            TextButton(onClick = { choose(selected.copy(tableId = table.id)) }, modifier = Modifier.weight(1f)) {
                                Text(table.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (table.id == tableId) Color.White else Color.Gray)
                            }
                        }
                        SymbolButton("›", "下一页表标签", { choose(selected.copy(page = page + 1)) }, Modifier.width(32.dp), enabled = page < TaskRules.pageCount(state.tables.size) - 1)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OverviewMode.entries.forEach { target ->
                            TextButton(onClick = { choose(selected.copy(view = target.storedView)) }, contentPadding = PaddingValues(6.dp)) {
                                Text(target.label, color = if (target == mode) Color.White else Color.Gray)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (view != TaskView.DONE) SymbolButton("＋", "添加任务", { open("add") }, Modifier.width(40.dp))
                        Box {
                            SymbolButton("⋯", "当前子表菜单", { subtableMenu = true }, Modifier.width(40.dp))
                            DropdownMenu(expanded = subtableMenu, onDismissRequest = { subtableMenu = false },
                                containerColor = Color(0xFF1C1C1C), properties = PopupProperties(focusable = true)) {
                                SubtableMenuItems(view) { subtableMenu = false; open("sort") }
                            }
                        }
                    }
                    if (rows.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text(if (view == TaskView.DONE) "当前没有已完成任务" else "点击右上方+添加任务", color = Color.Gray)
                        }
                    } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                        items(rows, key = { it.stableId }) { row ->
                            if (row is OverviewRow.Header) {
                                Text(row.label, color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                        collapsed = OverviewPreferences.toggle(this@MainActivity, TaskRepository.APP_ENTRANCE, tableId, row.group)
                                    }.semantics { contentDescription = row.description }.padding(horizontal = 12.dp, vertical = 12.dp))
                                return@items
                            }
                            val task = (row as OverviewRow.Task).item
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                SymbolButton(if (task.done) "☑" else "☐", if (task.done) "恢复未完成：${task.title}" else "完成任务：${task.title}",
                                    { open(if (task.done) "restore" else "complete", task.id) }, Modifier.width(40.dp))
                                Text(task.title.replace('\n', ' '), Modifier.weight(1f).clickable { open("edit", task.id) }.padding(vertical = 16.dp),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (TaskRules.overdue(task, now)) Color(0xFFFF8585) else Color.White)
                                if (!task.done && task.date != null) Text(DateDisplay.label(task.date, now.toLocalDate(), dateMode),
                                    Modifier.width(100.dp).clickable { toggleDateDisplay() }.padding(vertical = 16.dp)
                                        .semantics { contentDescription = "${dateMode.toggleDescription}：${task.title}" },
                                    color = Color(0xFFFFB366), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                SymbolButton("×", "删除任务：${task.title}", { open("delete", task.id) }, Modifier.width(36.dp), color = Color.Gray)
                            }
                            HorizontalDivider(color = Color(0xFF232323))
                        }
                    }
                }
            }
        }
        pendingImport?.let { imported ->
            OperationDialog("导入JSON并覆盖当前数据？",
                "备份包含 ${imported.tables.size} 张表、${imported.tasks.size} 项任务。\n确认后整体替换当前 ${state.tables.size} 张表、${state.tasks.size} 项任务，并恢复备份中的排序。${if (importError.isEmpty()) "" else "\n$importError"}",
                { confirmImport(imported) }, { pendingImport = null }, busy = backupBusy)
        }
    }
}
