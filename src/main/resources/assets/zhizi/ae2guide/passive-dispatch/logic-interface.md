---
navigation:
  parent: passive-dispatch/index.md
  title: Logic Interface
  icon: zhizi:logic_interface
  position: 20
item_ids:
  - zhizi:logic_interface
---

# Logic Interface

An interface connects a dispatch subnet to a machine's actual input or output face.

## 1 · Place the interface

![A source chest, B destination barrel, C Logic Interface](zhizi:passive-dispatch/tutorial/interface.png)

Mount the Logic Interface **C** on the cable facing the machine. It accesses the face it touches by default. You can place the interface before placing the machine. See [the setup example](subnet-setup.md).

## 2 · Choose an available machine face

![A source and contact face, B extraction mode, C amount and retained stock](zhizi:passive-dispatch/tutorial/extract.png)

Select the device icon in the panel to check direction or add face rows. Direction settings refer to the **target machine's faces**. Enable the corresponding item, fluid, or energy capability in that machine's own UI.

MekMM multiblocks require their actual input/output ports. A visible machine icon does not prove that a casing face can transfer resources. Connect input and output ports separately.

## 3 · Locate and label

![Device list and channel cells](zhizi:passive-dispatch/tutorial/matrix.png)

Double-click an icon to receive its ID, dimension, and coordinates in your private chat and briefly highlight the target. See [scripts and labels](scripts.md) for label binding. Redstone output points at the block touched by the interface.
