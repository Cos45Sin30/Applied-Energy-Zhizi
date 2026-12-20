---
navigation:
  parent: passive-dispatch/index.md
  title: 逻辑接口
  icon: zhizi:logic_interface
  position: 20
item_ids:
  - zhizi:logic_interface
---

# 逻辑接口

接口把调配子网连到机器的实际输入输出面。

## 1 · 接口贴在哪里

![A 来源箱子，B 目标木桶，C 逻辑接口](zhizi:passive-dispatch/tutorial/interface.png)

把逻辑接口 **C** 装在线缆朝向设备的一面。接口默认访问它接触的设备面。也可以先装接口再放设备。详见[搭建例子](subnet-setup.md)。

## 2 · 选机器开放的面

![A 来源设备及接触面，B 抽取模式，C 抽取量与保留量](zhizi:passive-dispatch/tutorial/extract.png)

在面板点击设备图标可检查方向，按需添加方向行。设置使用的是**目标机器的面**。机器仍需在自己的 UI 中开放该面的物品、流体或能源能力。

MekMM 大型设备必须贴实际输入/输出口；识别到图标不等于该外壳面支持资源传输。输入与输出口要分别连接。

## 3 · 定位与标签

![设备列表与频道格](zhizi:passive-dispatch/tutorial/matrix.png)

双击设备图标可在个人聊天栏获得设备 ID、维度与坐标，并短暂高亮目标。设备标签用于命名和脚本匹配，操作见[代码与标签](scripts.md)。红石输出始终朝接口接触的方块发出。
