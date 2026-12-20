---
navigation:
  parent: passive-dispatch/index.md
  title: Timing, Redstone, and Logic
  icon: zhizi:dispatch_panel_part
  position: 60
---

# Timing, Redstone, and Logic

Make the ordinary transfer work first. Add one condition at a time so you can identify what blocks execution.

## 1 · Ordinary transfer period

![Channel period and enabled state](zhizi:passive-dispatch/tutorial/channel.png)

The channel period controls transfer rounds in game ticks. At normal speed, 20 ticks are about one second. Lag changes real elapsed time. Imported routes may retain their own EVERY periods.

## 2 · Pulse-controlled transfers

Open the resource cell and enable redstone dispatch. Send an external redstone signal to the **dispatcher**. A rising edge runs one batch. Turn the signal off before triggering it again. Leave this setting off for ordinary transfers.

## 3 · Detect and trigger

Select a 0/1 logic channel. Create a detector in one cell to read ME stock, a device, a block, or the environment. Set that output as the trigger in another cell. Compare samples of the same type in the same channel. See [variable cards](integration-panel.md) for more expressions.

## 4 · World actions and ticks

Choose place, dispense, drop, or break in the action cell. Set a trigger and delay using the table below. The first three actions need a resource supplier in the same channel. For dispense and drop, also set the quantity per action. Actions can run continuously when no trigger output is available.

| Setting | Result |
| --- | --- |
| Delay 0 | Attempt every game tick |
| Delay 1–1200 | Attempt at that interval while allowed |
| Redstone controls tick enabled | Freeze the interval; attempt once per rising edge |
| Detector output 0 ticks | Maintain output with the condition |
| Detector output 1 tick | One-game-tick pulse |

Placing a physical fluid source uses 1 B. Dispense follows vanilla dispenser behavior; drop creates item entities. Broken-block drops remain in the world. Later actions observe the world left by earlier actions.
