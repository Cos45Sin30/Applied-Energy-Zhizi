---
navigation:
  parent: passive-dispatch/index.md
  title: "Logic Integration Panel: Variable Cards"
  icon: zhizi:logic_integration_panel
  position: 90
item_ids:
  - zhizi:logic_integration_panel
  - integrateddynamics:variable
---

# Logic Integration Panel: Variable Cards

Integrated Dynamics is required. Without it, ordinary channels still transfer resources. [Complete a basic transfer first](first-transfer.md).

## 1 · Encode a constant card

Open **Variable** in the Logic Integration Panel and choose a constant type. Enter a number or drag in a resource, as appropriate. Insert an Integrated Dynamics variable card into the encoding slot and encode it.

## 2 · Give the card to the dispatcher

![A channel, B device rows, C cells where you can reference a card](zhizi:passive-dispatch/tutorial/matrix.png)

Put the encoded card in the selected dispatcher’s shared card inventory. Match channel **A** with device row **B** and open cell **C**. Drag the card to the slot in that cell. Removing the card pauses its logic. Returning the same card resumes it.

## 3 · Conditions and troubleshooting

Open the device cell in a logic channel. Use a Boolean card as a trigger or a numeric card as a comparison input. If the cell pauses, hover over its status to check for a missing card, an unavailable device reading, or a type mismatch. Install Integrated Dynamics and its dependencies for your Minecraft version.
