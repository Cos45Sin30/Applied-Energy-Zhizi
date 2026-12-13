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

Mount a logic interface on the cable face adjacent to a machine or container. The machine can be placed before or after the interface. Wait for the interface to appear in the [Passive Dispatch Panel](dispatch-panel.md), then choose its device and channel cell.

The device starts on the contact face. You can choose another machine face or add rows for more faces. Each face can use the capabilities that the machine exposes there. A furnace, for example, accepts ingredients through the top and fuel through the sides. Check the side settings of a configurable machine if a transfer stalls.

Redstone output is emitted from the contact face. A direct redstone channel relays the input strength from 0 to 15. If several sources provide a value, the strongest is used. An explicit rule can also produce a pulse.

## SFM labels

Right-click a logic interface with an empty hand to view, search, add, or remove its labels. With compatible SFM installed, use the Label Gun on an interface to store its active label. If the gun already holds the same label for that position, the entry moves into the interface. You can also select saved script labels in the panel's device editor.
