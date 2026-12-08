package cn.blockforge.zhizi.computer.runtime;
import appeng.api.networking.IGridNode;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
/** Physical endpoint: fresh object registration, persisted instance, and exact world anchor. */
public interface ComputerEndpoint {
 UUID registration();
 UUID instanceId();
 Optional<UUID> ownerId();
 ComputerMachineKind machineKind();
 Optional<UUID> selectedHost();
 Optional<UUID> selectedComputer();
 long selectionRevision();
 void selectHost(UUID computer, UUID host);
 long nodeEpoch();
 long topologyEpoch();
 IGridNode gridNode();
 boolean physicallyOnline();
 boolean actual();
 Level getLevel();
 BlockPos getBlockPos();
 default Direction partSide() { return null; }
 default boolean physicallyConnected() {
  var node=gridNode();
  return actual()&&node!=null&&!node.getInWorldConnections().isEmpty();
 }
 /** Display-only diagnostics; authorization still uses the fresh proof and physicallyOnline(). */
 default String networkStatus() {
  var node=gridNode();
  if(node==null||!actual()||!physicallyConnected())return "DISCONNECTED";
  if(!node.hasGridBooted())return "BOOTING";
  if(!node.isPowered())return "NO_POWER";
  if(!node.meetsChannelRequirements())return "NO_CHANNEL";
  return "ONLINE";
 }
}
