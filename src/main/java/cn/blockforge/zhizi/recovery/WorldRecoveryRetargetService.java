package cn.blockforge.zhizi.recovery;

import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.logic.Evaluator;
import cn.blockforge.zhizi.membership.MembershipRuntime;
import cn.blockforge.zhizi.transfer.WorldTransferService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Menu/session/anchor admission is the caller's responsibility; identity/owner/target are live world checks. */
public final class WorldRecoveryRetargetService implements RecoveryRetargetService {
    @Override public WorldTransferService.RecoveredDelivery deliverBoundedTo(ServerPlayer owner,DispatcherBlockEntity host,
                                                                            Request request,Evaluator.Budget budget) {
        if(host==null||owner==null||request==null||!(host.getLevel() instanceof ServerLevel level))
            return new WorldTransferService.RecoveredDelivery("NOT_AUTHORIZED",null);
        if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");
        if(owner.serverLevel()!=level||!owner.isAlive()||owner.isSpectator()||host.isRemoved()
            ||!level.isLoaded(host.getBlockPos())||level.getBlockEntity(host.getBlockPos())!=host
            ||!host.ownerId().filter(owner.getUUID()::equals).isPresent()||!MembershipRuntime.certified(host))
            return new WorldTransferService.RecoveredDelivery("NOT_AUTHORIZED",null);
        try(var world=new WorldTransferService(level,host,()->host.programs().revision())) {
            return world.deliverRecovered(owner.getUUID(),request.operation(),request.action(),request.expectedPending(),request.target(),budget);
        }
    }
}
