---
navigation:
  parent: passive-dispatch/index.md
  title: ME 调配器
  icon: zhizi:dispatcher
  position: 10
item_ids:
  - zhizi:dispatcher
---

# ME 调配器

调配器保存并运行各频道。第一次请先走[三步入门](index.md)。

## 1 · 摆放与接线

![A 主网；B 调配子网；C 调配器](zhizi:passive-dispatch/tutorial/network.png)

调配器六面可接线，各面为独立节点。把 **A** 和 **B** 接在 **C** 的不同面，子网独立供能，外部不能短接。[接线步骤](subnet-setup.md)。

## 2 · 使用主网库存

![A 频道，B 设备列表，C 设备格](zhizi:passive-dispatch/tutorial/matrix.png)

在设备列表 **B** 找到「ME 主网」行，确认主网能存储这种资源。选择频道 **A**，在该行与频道的交叉格中设置提取或输入。图中 **C** 以箱子和木桶的设备格为例。详见[每组调用上限](resource-settings.md)。

## 3 · 供能与诊断

![A 接线设置入口，B 诊断入口](zhizi:passive-dispatch/tutorial/diagnostics.png)

主网在线后，其余安全接线面可提供 FE，按 AE2 配置换算，各输出面合用每刻 1000 FE 上限。这项供能与设备间 FE 频道分别设置。连接异常时先查[网络诊断](wireless-diagnostics.md)。
