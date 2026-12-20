---
navigation:
  parent: passive-dispatch/index.md
  title: 首次搬运：一个频道连两台设备
  icon: zhizi:dispatch_panel_part
  position: 2
---

# 首次搬运：一个频道连两台设备

先完成[子网搭建](subnet-setup.md)，在来源容器放入圆石。第一次不需要脚本、标签枪或变量卡。

## 1 · 选物品频道

![A 物品类型，B 规则与程序开关，C 频道周期](zhizi:passive-dispatch/tutorial/channel.png)

点击一个空频道的编号，选择物品图标 **A**。查看 **B** 的两个按钮。显示「暂停频道规则」和「禁用程序」时，规则和程序都已启用。**C** 设置每轮的间隔，图中为 20 游戏刻。

## 2 · 来源设为提取

![A 来源箱子，B 从设备抽取，C 每轮抽取量与保留量](zhizi:passive-dispatch/tutorial/extract.png)

在该频道下点来源设备格，核对顶部 **A** 是箱子。点向上箭头 **B** 选择「从设备抽取」。箱子里只放圆石，使用全输出。图中 **C** 设为每轮抽取 8 个、保留 0 个。

## 3 · 目标设为输入

![A 目标木桶，B 向设备输入，C 红石调配关闭](zhizi:passive-dispatch/tutorial/insert.png)

点**同一列**的目标设备格，确认顶部 **A** 是木桶。点向下箭头 **B** 选择「向设备输入」。保持红石调配 **C** 关闭，暂不绑定条件卡。有效改动自动保存。

## 4 · 检查收到物品

![A 目标容器中收到的圆石](zhizi:passive-dispatch/tutorial/result.png)

打开目标容器，**A** 出现圆石即完成。若不搬运，先看[检查顺序](wireless-diagnostics.md)，不要反复重建频道。

**接下来：** [资源筛选与数量](resource-settings.md)，或[认识面板](dispatch-panel.md)。
