---
navigation:
  title: 认识调配网络
  icon: zhizi:dispatch_panel_part
  position: 70
---

# 认识调配网络

第一次使用？按下面三页依次操作，先把圆石从一个容器送到另一个容器。

## 1 · 认清三个部件

![A 主网；B 独立供能的子网；C ME 调配器](zhizi:passive-dispatch/tutorial/network.png)

**A 主网**负责正常 ME 存储；**B 子网**把接口连到机器；**C 调配器**运行搬运设置。两套线缆接调配器的不同面，不要从外部接成同一张网。

## 2 · 接好设备

[照图搭建第一个子网](subnet-setup.md)。逻辑接口贴住容器，调配面板用来编辑任务。

## 3 · 搬运第一批物品

[用一个物品频道搬运圆石](first-transfer.md)。先做最小例子，再按下面的入口学习其他功能。

面板中的**调配频道**表示一组任务；AE 线缆频道表示 ME 网络的设备连接额度。它们分别设置。

<SubPages />
