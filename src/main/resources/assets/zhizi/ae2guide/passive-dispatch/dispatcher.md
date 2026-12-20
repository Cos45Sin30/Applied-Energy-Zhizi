---
navigation:
  parent: passive-dispatch/index.md
  title: ME Dispatcher
  icon: zhizi:dispatcher
  position: 10
item_ids:
  - zhizi:dispatcher
---

# ME Dispatcher

The dispatcher stores and runs channel settings. Start with [the three-page introduction](index.md).

## 1 · Place and connect

![A main network; B subnet; C dispatcher](zhizi:passive-dispatch/tutorial/network.png)

Each of the dispatcher's six faces has a separate node. Connect **A** and **B** to different faces of **C**, power the subnet separately, and keep external cables apart. [Wiring steps](subnet-setup.md).

## 2 · Use ME storage

![A channel, B device list, C device cells](zhizi:passive-dispatch/tutorial/matrix.png)

Find **ME Main Network** in the device list **B**. Check that the network can store the resource. Choose channel **A** and set extraction or insertion in the corresponding cell of that row. **C** shows example cells for a chest and barrel. See [per-group limits](resource-settings.md).

## 3 · Power and diagnostics

![A wiring setup, B diagnostics](zhizi:passive-dispatch/tutorial/diagnostics.png)

Once the main network is online, other safe connection faces can supply FE using AE2's conversion setting. All output faces share a 1000 FE/t limit. This is separate from device-to-device FE channels. Check [diagnostics](wireless-diagnostics.md) for connection problems.
