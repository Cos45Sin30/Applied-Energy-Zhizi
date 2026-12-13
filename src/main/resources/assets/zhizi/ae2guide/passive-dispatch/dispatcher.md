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

When the main network is connected, the **Main ME Network** row lets you use its storage as a source or destination for items and fluids. Chemical storage requires Applied Mekanistics. The main network can also be selected when a rule needs a storage reading.

Use **Management and Diagnostics** on the dispatch panel to check the cable faces, network roles, power, and channel status. The dispatcher must be available and the program enabled before the settings can run.

## Source and mana

On Minecraft 1.21.1, install Ars Nouveau for Source Jar transfers or Botania for normal Mana Pool transfers. Place Logic Interfaces against the source and destination blocks. Create the matching channel, choose Extract and Insert on the corresponding device cells, then set the amount, unit, retention and interval. The channel palette uses a purple icon for Source and a cyan icon for mana. Hover over a disabled icon to see its dependency.

Ars Energistique lets the **Main ME Network** row insert and extract Source from ME cells. Bigger AE2's Source cells use that same Source type. Applied Botanics enables the main-network row for mana with a Mana Cell installed in an ME Drive. A Fluix Mana Pool moves mana through its own AE connection.

The tested combinations are Applied Botanics 1.6.0-alpha.1 with Botania 451, and 1.6.0-alpha.3 with Botania 454-SNAPSHOT (build `454-20260621.181850-47`). Alpha.3 uses the older API from Botania 454. Botania 457 changed that API.

## FE output

Once the main grid is active and confirmed, the dispatcher provides FE on its other eligible faces using AE2's configured power conversion. Use FE cables or connect an energy receiver directly. The output faces share a 1000 FE per tick limit.

### Wireless subnet

Pair an ExtendedAE Plus master and slave on the same frequency. Wire the master to the dispatcher subnet side and the slave to the remote logic interfaces. Use different frequencies for the main network and subnet so the slave connects to the intended master. Hover over a remote device to check its dispatcher association, then verify a transfer. Keep the networks separate when using an ExtendedAE wireless hub and connector as well.
