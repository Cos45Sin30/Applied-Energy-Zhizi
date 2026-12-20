---
navigation:
  parent: passive-dispatch/index.md
  title: 无线连接与不搬运排查
  icon: zhizi:dispatch_panel_part
  position: 80
---

# 无线连接与不搬运排查

已经看到设备图标但不搬运？按下面的顺序检查，图标只能证明设备被识别。

## 1 · 先看网络

![A 接线设置入口，B 诊断入口](zhizi:passive-dispatch/tutorial/diagnostics.png)

进入「管理与诊断」。依次确认：选对调配器 → 主网在线 → 子网供能正常 → 两网没有短接。断开错误连线后，等待网络稳定再看状态。

## 2 · 再看设备格

![A 目标木桶，B 输入模式，C 红石调配关闭](zhizi:passive-dispatch/tutorial/insert.png)

确认同频道至少一处提取和一处输入，频道及程序启用。悬停故障格看原因：**红框**为不能输入，**橙框**为不能提取。检查机器端口、筛选、剩余容量、保留量、条件卡和红石。

图中带 A、B、C 的红框是教学标记。游戏中的故障框以悬停提示为准。

## 3 · 无线主从配对

![主网与子网仍需保持独立，远端接在子网一侧](zhizi:passive-dispatch/tutorial/network.png)

ExtendedAE Plus 收发器使用**同频主模式与从模式**配对：调配器子网面接主机，远端接口线缆接从机。主网和子网用不同频率。连接器、集线器也不能把两套网合在一起。

**最后验收：** 在来源放少量物品或 FE，观察目标实际增加。仅出现图标、名称或坐标不足以证明无线传输成功。

## 4 · 定位与恢复

![B 为设备图标列表，双击图标可定位设备](zhizi:passive-dispatch/tutorial/matrix.png)

双击图标得到坐标并高亮目标。资源恢复在「资源与恢复」内操作，先核对恢复投递目标；若有待恢复资源，按界面提示处理后再修改线路。
