# T-014 未完成总览与分组折叠：离线结果

- 执行：S-002，2026-12-11；规则：[需求v0.16／R79](../requirements.md)、[交互v0.9](../wireframes.md)。
- 用户最终确认：两个主入口“未完成／已完成”，未完成内的有日期、无日期分组可独立折叠；不提供日期筛选菜单。
- 本页保留离线阶段条件；后续已完成覆盖安装、必要实测及原数据恢复，见[P60结果](t014-p60.md)。

## 1. 实现与兼容

App与组件共用TaskOverview生成一个滚动列表：先按日期顺序展示有日期组，再按人工顺序展示无日期组。空组隐藏；默认展开，两组均折叠时仍保留标题，方便恢复。标题整行可点，箭头区分展开／折叠；菜单保留无日期排序。未完成新增默认不设日期，已完成保持平铺且隐藏日期。

折叠状态按入口和表存入独立的本机偏好，App与组件互不影响，返回及重载后读取原值。组件使用第二种集合行布局，标题经透明流程立即处理；折叠参数进入集合URI并固定在Factory上下文。沿用黑色空白加载占位。

业务仓储、TaskView及快照v2／JSON备份v1沿用：旧DATED／UNDATED入口选择在新版呈现同一未完成总览，DONE仍为已完成。备份字段及旧值可原样往返；折叠偏好独立保存，导入时沿用本机状态。

## 2. 必要自动检查

| 测试类 | 项数 | 范围 |
|---|---:|---|
| TaskOverviewTest | 7 | 两组排序、完成与表隔离、空组、全部折叠、独立切换与恢复、稳定行ID、旧选择与备份往返、日期及完成状态变化 |
| TaskRulesTest | 13 | 原归类、日期／人工／完成排序和过期规则 |
| BackupAndTableOrderTest | 6 | 全字段JSON与App选择、整体恢复、失败保留、表顺序 |
| DateDraftSaveTest | 4 | 日期清空及共同保存、失败保留、完成状态 |
| TableCreationFromWidgetTest | 4 | 新建表及组件入口选择、名称校验、失败保留 |

共34项，0失败／0错误。assembleRelease、lintRelease通过，lint为0错误／29警告。APK签名和非debuggable属性、版本及编译后的分组标题布局／两个主标签均已核对。实际桌面绑定、点击返回与SharedPreferences持久化由连机阶段验证。

```powershell
.\tools\build.ps1 -JavaHome $env:JAVA_HOME -Tasks @(
    'testDebugUnitTest', '--tests', '*TaskOverviewTest', '--tests', '*TaskRulesTest',
    '--tests', '*BackupAndTableOrderTest', '--tests', '*DateDraftSaveTest',
    '--tests', '*TableCreationFromWidgetTest', 'assembleRelease', 'lintRelease', '--offline'
)
```

## 3. 候选包

| 项目 | 值 |
|---|---|
| 留存 | `dist/task-widget-0.4.0-local/task-widget-0.4.0-local.apk`，附SHA256SUMS.txt |
| 版本 | 0.4.0-local／code13，release变体，非debuggable |
| 大小 | 6,945,822字节 |
| APK SHA256 | `b81a472da6e86637bfba0153a10fb9362b05c9e6551dfe4b44bb3fc94c983bbd` |
| 签名证书SHA256 | `41fa9c0bb358a98cd2a73915000607865532cbe641a57b930a6aee0fba54341d` |

## 4. 连机范围

离线工作完成后再连接：先导出手机当时最新JSON、保存组件状态，核对同签名覆盖和数据保留；使用独立样例检查总览、两个分组及全部折叠、切表与返回记忆、App／组件入口隔离、已完成无日期、排序入口和必要行内点击。结束后恢复当轮基线并逐字段核对，清理样例，将测试表的折叠状态恢复默认以免ID重用影响后续新表。

原用电验收与E15–E17状态保持，实际自然跨日不在本次重复范围内。

离线工作完成后已读取ADB连接状态，当前未识别手机，已请求用户连接。候选尚未安装，本轮未操作手机数据。
