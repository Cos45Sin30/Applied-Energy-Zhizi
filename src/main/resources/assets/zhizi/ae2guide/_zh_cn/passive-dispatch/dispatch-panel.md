---
navigation:
  parent: passive-dispatch/index.md
  title: 逻辑调配面板
  icon: zhizi:dispatch_panel_part
  position: 30
item_ids:
  - zhizi:dispatch_panel_part
  - zhizi:dispatch_panel
---

# 逻辑调配面板

把面板装在主网或调配子网的线缆上，右键打开。面板免占 AE 频道和待机能耗。[第一次搬运](first-transfer.md)。

## 1 · 读懂行与列

![A 频道列，B 设备行，C 设备与频道的交叉格](zhizi:passive-dispatch/tutorial/matrix.png)

先选顶部的频道 **A**，再从左侧 **B** 找到设备。点击交叉格 **C**，设置这台设备在该频道执行的任务。同一台设备可以在不同频道执行不同任务。

## 2 · 找到与管理频道

![A 物品类型，B 规则与程序开关，C 频道周期](zhizi:passive-dispatch/tutorial/channel.png)

点已设置的频道，只显示相关设备；点空频道会显示全部设备。**∞** 随时恢复全频道。设备搜索支持名称、脚本标签、拼音和首字母；搜索记忆按钮决定下次是否保留查询。

频道可改名、选类型、设周期或暂停。复制后只能粘贴到完全空白的频道；删除需要确认，会移除整列配置。有效设置自动保存。

## 3 · 按任务查功能

- [资源筛选、保留量与主网调用上限](resource-settings.md)
- [周期、红石、检测与世界动作](logic-automation.md)
- [脚本、设备标签与关联槽](scripts.md)
- [集成动力变量卡](integration-panel.md)
- [无线连接与不搬运排查](wireless-diagnostics.md)

窗口较小时会减少同时显示的行列，拖动滑块查看其余内容。重新打开恢复上次有效页面和位置。
