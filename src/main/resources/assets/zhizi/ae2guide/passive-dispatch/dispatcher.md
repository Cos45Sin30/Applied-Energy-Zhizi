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

The ME Dispatcher runs the channel and rule settings you configure through a [Passive Dispatch Panel](dispatch-panel.md). All six faces can connect to ME cables. The dispatcher identifies each connected network by its devices.

**Keep the main network and the dispatch subnet separated during use.** Connect them to different faces of the dispatcher and power the subnet separately. The subnet is on the left and the main network is on the right in the example below.

![Dispatch subnet on the left, main network on the right](zhizi:passive-dispatch/network-separation.png)

When the main network is connected, the **Main ME Network** row lets you use its storage as a source or destination for items and fluids. The 26.x branch does not have a chemical runtime adapter. The main network can also be selected when a rule needs a storage reading.

Use **Management and Diagnostics** on the dispatch panel to check the cable faces, network roles, power, and channel status. The dispatcher must be available and the program enabled before the settings can run.

## Source and mana

Source channels require a version of Ars Nouveau that supplies the supported Source Jar API. Mana channels require a version of Botania that supplies the supported Mana Pool API. If the channel is available, place Logic Interfaces against the source and destination, choose **Extract** and **Insert** in the matching channel, then set the amount, unit, retention, and interval. Hover over a disabled channel icon to check which integration it needs.

Using the **Main ME Network** row for either resource also requires an AE2 addon that exposes the corresponding storage type. Ars Energistique supplies Source storage, and Applied Botanics supplies mana storage. The mod and addon builds must match your Minecraft and NeoForge versions. Working 26.x addon combinations are still to be verified.

## FE output

Once the main grid is active and confirmed, the dispatcher provides FE on its other eligible faces using AE2's configured power conversion. Use FE cables or connect an energy receiver directly. The output faces share a 1000 FE per tick limit.

### Wireless subnet

Pair an ExtendedAE Plus master and slave on the same frequency. Wire the master to the dispatcher subnet side and the slave to the remote logic interfaces. Use different frequencies for the main network and subnet so the slave connects to the intended master. Hover over a remote device to check its dispatcher association, then verify a transfer. Keep the networks separate when using an ExtendedAE wireless hub and connector as well.
