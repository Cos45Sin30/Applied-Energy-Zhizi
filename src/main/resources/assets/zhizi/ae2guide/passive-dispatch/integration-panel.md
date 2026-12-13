---
navigation:
  parent: passive-dispatch/index.md
  title: Logic Integration Panel
  icon: zhizi:logic_integration_panel
  position: 40
item_ids:
  - zhizi:logic_integration_panel
  - integrateddynamics:variable
---

# Logic Integration Panel

## Quick start

Mount the panel on a dispatch subnet cable. Right-click and choose **Variable** or **Rule**. Search the left-hand list for a value type, device read, or operator. The right pane shows the corresponding inputs. Type numbers directly or drag an item, fluid, or chemical from your inventory or JEI into a matching marking slot.

Put a blank Integrated Dynamics variable card in the top encoding slot and select **Encode variable card**. The panel writes the Zhizi variable or rule onto the card. To edit a card, place it in the top read slot, change its values or condition, then encode it again. When a dispatcher loads, it converts the old dispatch cards in storage and keeps their channel bindings.

![Integration panel with a card in the reader, two comparison inputs, and shared storage](zhizi:passive-dispatch/zhizi-integration-panel.png)

## Details

| Logic | Use |
| --- | --- |
| Constant | Enter a number, toggle a Boolean, or drop a resource to set its value. |
| Device read | Choose a device and face. Filter items, fluids, or chemicals with a mark, or read FE or redstone strength. |
| Comparison | Compare two values of the same type. For example, test whether a barrel contains more than 32 cobblestone. |
| Boolean operators | AND requires both conditions, OR requires either condition, and NOT reverses one condition. |
| Arithmetic | Add, subtract, multiply, or divide numeric values for a comparison or reference. |
| Variable reference | Store a variable card in the selected dispatcher's variable card inventory and choose it as an input. |

A rule card or Boolean variable card can control one or more device/channel cells. Place it in the [Passive Dispatch Panel](dispatch-panel.md) variable card inventory and drag it to each cell's variable card slot. A cell runs while the condition is true. Keep the cards it references in storage too. A cell pauses if a required card or device read becomes unavailable.

The recipe is available with Integrated Dynamics installed. Zhizi can read Boolean, integer, long, decimal, text, and nonempty item or fluid stack constants. Both panels share the 4 × 4 variable card inventory when they select the same ME Dispatcher.

Place a logic processor, a dispatch panel, and a calculation processor across the middle row. Place lime dye in the upper and lower middle slots.

Hover over a card to see its Integrated Dynamics constant or Zhizi logic. Reopening the same panel restores the last variable or rule category and search position.
