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

## FE 输出

主网确定并在线后，调配器在其余安全接线面提供 FE，按 AE2 的配置换算。可以用 FE 线缆提取，或者把接收能源的设备紧贴调配器。所有输出面合用每刻 1000 FE 的上限。

### 无线子网

ExtendedAE Plus 的无线收发器用同频率的主模式和从模式配对。把调配器子网面接主机，把远端逻辑接口所在的线缆接从机。主网和子网用不同频率，避免从机连到另一台同频主机。远端设备有图标时，也可悬停查看接口归属，再确认实际搬运。ExtendedAE 的无线集线器与连接器也应保持主网和子网分离。
