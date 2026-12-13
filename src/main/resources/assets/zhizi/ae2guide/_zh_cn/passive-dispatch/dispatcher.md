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

ME 调配器运行你在 [逻辑调配面板](dispatch-panel.md) 中配置的频道和规则。六面均可接 ME 线缆。它会根据网络上的设备识别主网与子网。

**使用时，主网和子网要分割开。** 将两套网线接到调配器的不同面，子网单独供电。下图左侧是子网，右侧是主网。

![左侧是调配子网，右侧是主网](zhizi:passive-dispatch/network-separation.png)

连接主网后，可在「ME 主网」行中把主网库存设为物品或流体的源和目标。化学品存储需要 Applied Mekanistics。规则需要库存数量时，也可以选择读取主网。

通过面板的「管理与诊断」查看接线面、网络角色、供能和频道状态。调配器可用且程序启用后，配置才会执行。

## 魔源与魔力

1.21.1 中，安装 Ars Nouveau 可在魔源罐之间调配魔源，安装 Botania 可在普通魔力池之间调配魔力。用逻辑接口贴住源和目标，创建对应频道，并为两个设备格设置提取与插入。主频道的紫色图标是魔源，青色图标是魔力。图标不可选时，悬停可查看所需联动。可设置每次搬运量、单位、保留量和周期。

如果主网安装了 Ars Energistique，可以通过「ME 主网」行向魔源存储元件双向搬运。Bigger AE2 的魔源元件使用同一个魔源类型。安装 Applied Botanics 并在 ME 驱动器插入魔力元件后，魔力频道也可使用主网行。Fluix 魔力池通过自己的 AE 连接读写其网络的魔力。

已验证的魔力搭配是 Applied Botanics 1.6.0-alpha.1 配 Botania 451，以及 1.6.0-alpha.3 配 Botania 454-SNAPSHOT（构建 `454-20260621.181850-47`）。alpha.3 依赖 Botania 454 的旧接口，Botania 457 已更换该接口。

## FE 输出

主网确定并在线后，调配器在其余安全接线面提供 FE，按 AE2 的配置换算。可以用 FE 线缆提取，或者把接收能源的设备紧贴调配器。所有输出面合用每刻 1000 FE 的上限。

### 无线子网

ExtendedAE Plus 的无线收发器用同频率的主模式和从模式配对。把调配器子网面接主机，把远端逻辑接口所在的线缆接从机。主网和子网用不同频率，避免从机连到另一台同频主机。远端设备有图标时，也可悬停查看接口归属，再确认实际搬运。ExtendedAE 的无线集线器与连接器也应保持主网和子网分离。
