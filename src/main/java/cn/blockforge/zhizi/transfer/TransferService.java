package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.logic.*;
import java.util.*;

/** Server-only ready-action boundary. A raw compiled program does not authorize any action. */
public interface TransferService {
    @Deprecated TransferReceipt execute(ProgramValidator.CompiledPlan plan,Context context);
    List<TransferReceipt> execute(RuleScheduler.ReadyRule ready,Context context,Evaluator.Budget budget);
    TransferReceipt transferSingle(UUID ruleId,RuleScheduler.ReadyTransfer ready,Evaluator.Snapshot snapshot,Context context,Evaluator.Budget budget);
    record Context(UUID dispatcherId,UUID dispatcherInstance,UUID actor,long programRevision,long membershipRevision,
        long primaryEpoch,long secondaryEpoch,long policyRevision,long gameTime,Map<UUID,UUID> endpointInstances,
        Map<UUID,Long> endpointModeRevisions,Map<UUID,Long> endpointPolicyRevisions) {
        public Context {endpointInstances=Map.copyOf(endpointInstances);endpointModeRevisions=Map.copyOf(endpointModeRevisions);endpointPolicyRevisions=Map.copyOf(endpointPolicyRevisions);}
        /** Legacy values deliberately lack sufficient world proof and are rejected by production. */
        public Context(UUID dispatcher,long program,long membership,long epoch,long tick,Map<UUID,UUID> instances) {
            this(dispatcher,null,null,program,membership,epoch,epoch,0,tick,instances,Map.of(),Map.of());
        }
        @Deprecated public long gridEpoch(){return primaryEpoch;}
    }
}
