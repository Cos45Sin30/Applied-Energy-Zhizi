package cn.blockforge.zhizi.membership;
import java.util.UUID;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

public interface WorldDevice {
    UUID instanceId();
    Optional<UUID> ownerId();
    BlockPos getBlockPos();
    Level getLevel();
    boolean isRemoved();
    default Direction mountSide() { return null; }
}
