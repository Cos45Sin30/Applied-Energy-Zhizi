package cn.blockforge.zhizi.recovery;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.logic.Evaluator;
import cn.blockforge.zhizi.transfer.WorldTransferService;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** Explicit owner intent; no source proof or token can substitute for the fresh world target gate. */
public interface RecoveryRetargetService {
    record Request(UUID operation,UUID action,long expectedPending,EndpointRef target) { }
    WorldTransferService.RecoveredDelivery deliverBoundedTo(ServerPlayer owner,DispatcherBlockEntity host,
                                                           Request request,Evaluator.Budget budget);
}
