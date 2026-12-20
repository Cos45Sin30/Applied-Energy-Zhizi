---
navigation:
  parent: passive-dispatch/index.md
  title: 搭建第一个子网
  icon: zhizi:dispatch_panel_part
  position: 1
---

# 搭建第一个子网

准备 ME 调配器、逻辑调配面板、两个逻辑接口、ME 线缆和两个容器。先准备一个正常供电的 AE2 主网，再给子网独立供能。图中创造能源单元仅用于演示，生存中可用正常 AE 供能。

## 1 · 两套网络接不同面

![A 主网；B 子网；C 调配器，外部线缆互不相连](zhizi:passive-dispatch/tutorial/network.png)

把 **A 主网**接调配器一面，另一面拉出 **B 子网**。主网要有控制器、驱动器或终端等实际 ME 设备；只有能源和线缆不能作为主网依据。

**成功时：** 两边有电，且线缆没有绕过调配器短接。

## 2 · 接口贴住容器

![A 来源箱子，B 目标木桶，C 贴住箱子的逻辑接口](zhizi:passive-dispatch/tutorial/interface.png)

在子网线缆朝向容器的一面装逻辑接口。**A** 放圆石作为来源，**B** 保持空容器作为目标。**C** 标出接口接触机器的位置，默认访问这个面。

## 3 · 装面板并检查

![A 接线设置入口，B 诊断入口](zhizi:passive-dispatch/tutorial/diagnostics.png)

把逻辑调配面板装在主网或子网线缆上，右键打开「管理与诊断」。有多台调配器时先选对设备。在 **A** 查看主网和子网接线，点 **B** 检查网络状态与供能。

**下一步：** [设置第一条物品搬运](first-transfer.md)。
