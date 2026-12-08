package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.access.ResourcePort;
import java.util.UUID;
import net.minecraft.core.Direction;

/** Actual totals. Persisted proofs are evidence, never a live network authorization. */
public record TransferReceipt(UUID opId,UUID ruleId,UUID actionId,UUID sourceEndpoint,
    UUID targetEndpoint,ResourcePort.Key key,long requested,long extracted,long delivered,long returned,long pending,
    long gameTime,long programRevision,long membershipRevision,long gridEpoch,String errorCode,Proof proof) {
    public TransferReceipt(UUID op,UUID rule,UUID action,UUID source,UUID target,ResourcePort.Key key,long requested,
        long extracted,long delivered,long returned,long pending,long tick,long program,long membership,long epoch,String error) {
        this(op,rule,action,source,target,key,requested,extracted,delivered,returned,pending,tick,program,membership,epoch,error,null);
    }
    public TransferReceipt amounts(ResourcePort.Key actual,long extracted,long delivered,long returned,String error) {
        long pending=Math.subtractExact(Math.subtractExact(extracted,delivered),returned);
        if(extracted<0||delivered<0||returned<0||pending<0)throw new IllegalArgumentException("INVALID_RECEIPT");
        return new TransferReceipt(opId,ruleId,actionId,sourceEndpoint,targetEndpoint,actual,requested,extracted,delivered,returned,pending,
            gameTime,programRevision,membershipRevision,gridEpoch,error,proof);
    }
    public record Proof(UUID dispatcherId,UUID dispatcherInstance,UUID owner,UUID sourceInstance,UUID targetInstance,
        UUID sourceClaim,long secondaryEpoch,long policyRevision,long sourceModeRevision,long targetModeRevision,
        String sourceMode,boolean sourceMe,String dimension,int sourceX,int sourceY,int sourceZ,Direction sourceFace) {
        public Proof(UUID dispatcherId,UUID dispatcherInstance,UUID owner,UUID sourceInstance,UUID targetInstance,
            UUID sourceClaim,long secondaryEpoch,long policyRevision,long sourceModeRevision,long targetModeRevision,
            String sourceMode,boolean sourceMe,String dimension,int sourceX,int sourceY,int sourceZ) {
            this(dispatcherId,dispatcherInstance,owner,sourceInstance,targetInstance,sourceClaim,secondaryEpoch,policyRevision,
                sourceModeRevision,targetModeRevision,sourceMode,sourceMe,dimension,sourceX,sourceY,sourceZ,null);
        }
    }
}
