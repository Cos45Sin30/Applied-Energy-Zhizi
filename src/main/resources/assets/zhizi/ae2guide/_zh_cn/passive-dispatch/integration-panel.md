---
navigation:
  parent: passive-dispatch/index.md
  title: 逻辑集成面板：变量卡
  icon: zhizi:logic_integration_panel
  position: 90
item_ids:
  - zhizi:logic_integration_panel
  - integrateddynamics:variable
---

# 逻辑集成面板：变量卡

本功能需要 Integrated Dynamics。没有安装时，普通频道搬运不受影响。[先完成普通搬运](first-transfer.md)。

## 1 · 做一个常量卡

在逻辑集成面板打开「变量」，选常量类型。数值常量直接填值，资源常量拖入对应资源。把一张 Integrated Dynamics 变量卡放进编码槽，点击编码。

## 2 · 将卡交给调配器

![A 频道，B 设备行，C 需要引用变量卡的设备格位置](zhizi:passive-dispatch/tutorial/matrix.png)

先把编码后的实体卡放进所选调配器的共享变量卡区。按频道 **A** 和设备行 **B** 找到交叉格 **C**，把卡拖到该格的卡槽。取走被引用的卡会暂停对应逻辑，放回同一张卡即可恢复。

## 3 · 条件与排错

在逻辑频道打开要控制的设备格。触发条件选布尔卡，数值比较选数值卡。若该格暂停，悬停查看是否缺卡、设备不可读或类型不符。请按 Minecraft 版本安装匹配的 Integrated Dynamics 及依赖。
