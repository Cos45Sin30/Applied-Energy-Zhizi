---
navigation:
  parent: passive-dispatch/index.md
  title: 资源、筛选与数量
  icon: zhizi:dispatch_panel_part
  position: 50
---

# 资源、筛选与数量

先完成[首次搬运](first-transfer.md)。下列设置均在设备与频道交叉格中编辑。

## 1 · 先选资源类型

![频道资源类型图标](zhizi:passive-dispatch/tutorial/channel.png)

频道一次处理一种资源类型。物品、流体、FE 可用于基础调配；化学品、魔源和魔力取决于[版本与联动](versions.md)。FE 不需要物品标记。

## 2 · 全输出或按标记筛选

打开来源设备格。要搬运该类型的全部可用资源，选「全输出」。要限定种类，选「标签输出」展开筛选。物品、流体和化学品各有五组独立标记。拖入背包中的资源，或输入注册 ID 或 `#Tag`。白栏允许匹配，黑栏排除匹配。

标记是筛选样本，不消耗背包物品。Tag 匹配多个资源时会轮换预览。**设备脚本标签**用于找机器，**资源 ID/Tag**用于筛物资，两者分别填写。

## 3 · 数量、单位与保留

![A 来源设备，B 抽取模式，C 每轮抽取量与设备内保留量](zhizi:passive-dispatch/tutorial/extract.png)

在「单位选择」中先选单位，再填 **C** 的两个数。图中每轮最多抽取 8 个，设备内保留 0 个。能源可用 FE、kFE 或 MFE。保存主频道单位后，新设备格会继承该单位。

## 4 · 主网每组调用上限

在「ME 主网」行打开对应频道的设备格，找到目标标记组，在组下方填写「每轮最大调用量」。留空允许调用该组全部匹配物资。若同一资源匹配多组，采用从上往下第一组的上限。

## 5 · 魔源与魔力

![紫色魔源和青色魔力频道图标](zhizi:passive-dispatch/tutorial/channel.png)

兼容的 Ars Nouveau 魔源罐或 Botania 魔力池旁各贴一个接口，再按普通频道设置来源与目标。主网魔源存储需要 Ars Energistique，魔力存储需要 Applied Botanics；Bigger AE2 魔源元件沿用 Ars Energistique 类型。灰色不可选时悬停看依赖提示。
