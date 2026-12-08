package cn.blockforge.zhizi.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerPlayerGameMode.class)
public interface ServerPlayerGameModeMiningAccess {
    @Accessor("isDestroyingBlock") boolean zhizi$isDestroyingBlock();
    @Accessor("destroyPos") BlockPos zhizi$destroyPos();
    @Accessor("hasDelayedDestroy") boolean zhizi$hasDelayedDestroy();
    @Accessor("delayedDestroyPos") BlockPos zhizi$delayedDestroyPos();
}
