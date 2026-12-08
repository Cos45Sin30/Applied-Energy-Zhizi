package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.access.ResourceKeys;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Overworld SavedData is the ONLY spendable item/fluid/FE balance. Corrupt data stays verbatim and closed. */
public final class RecoverySavedData extends SavedData {
    private static final String NAME="zhizi_resource_recovery";
    private static final Factory<RecoverySavedData> FACTORY=new Factory<>(RecoverySavedData::new,RecoverySavedData::load,null);
    private RecoveryStore core;private CompoundTag preserved;private String unavailable="";
    private final SerialTargetArbiter arbiter=new SerialTargetArbiter();
    public RecoverySavedData(){core=new RecoveryStore();core.onChange(this::setDirty);}
    public static RecoverySavedData get(ServerLevel level){return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,NAME);}
    public boolean writable(){return preserved==null;}
    public RecoveryStore core(){if(!writable())throw new IllegalStateException(unavailable);return core;}
    public TargetArbiter arbiter(){return arbiter;}
    public String unavailableReason(){return unavailable;}
    private static UUID uuid(CompoundTag tag,String key){if(!tag.hasUUID(key))throw new IllegalArgumentException("MISSING_UUID_"+key);return tag.getUUID(key);}
    private static UUID optional(CompoundTag tag,String key){return tag.contains(key)?uuid(tag,key):null;}
    private static long number(CompoundTag tag,String key){if(!tag.contains(key,Tag.TAG_LONG))throw new IllegalArgumentException("MISSING_LONG_"+key);return tag.getLong(key);}
    private static ListTag list(CompoundTag tag,String key,int max) {
        if(!(tag.get(key) instanceof ListTag list)||list.size()>max||!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND)throw new IllegalArgumentException("INVALID_LIST_"+key);
        return list;
    }
    public static RecoverySavedData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new RecoverySavedData();
        try {
            if(tag.getInt("schema")!=RecoveryStore.SCHEMA||!tag.contains("ledgers",Tag.TAG_LIST))throw new IllegalArgumentException("UNSUPPORTED_OR_INCOMPLETE_RECOVERY_SCHEMA");
            var list=list(tag,"ledgers",RecoveryStore.MAX_LEDGERS);
            var states=new ArrayList<RecoveryStore.LedgerState>();
            for(int i=0;i<list.size();i++) {
                var row=list.getCompound(i);if(!row.contains("operations",Tag.TAG_LIST)||!row.contains("sealed",Tag.TAG_BYTE)||!row.contains("fault",Tag.TAG_STRING))throw new IllegalArgumentException("INCOMPLETE_LEDGER");
                var operations=list(row,"operations",RecoveryStore.MAX_OPERATIONS);
                var ops=new ArrayList<RecoveryStore.Operation>();
                for(int j=0;j<operations.size();j++) {var operation=operations.getCompound(j);if(!operation.contains("delay",Tag.TAG_INT))throw new IllegalArgumentException("MISSING_RETRY_DELAY");ops.add(new RecoveryStore.Operation(readReceipt(operation.getCompound("receipt"),registries),operation.getInt("delay"),number(operation,"next")));}
                var quarantined=list(row,"obligations",16);var obligations=new ArrayList<RecoveryStore.Obligation>();
                for(int j=0;j<quarantined.size();j++){var o=quarantined.getCompound(j);obligations.add(new RecoveryStore.Obligation(uuid(o,"operation"),ResourceKeys.load(o.getCompound("key"),registries),number(o,"amount"),o.getString("diagnostic")));}
                states.add(new RecoveryStore.LedgerState(uuid(row,"id"),uuid(row,"dispatcher"),uuid(row,"instance"),optional(row,"owner"),row.getBoolean("sealed"),optional(row,"nonce"),row.getString("fault"),Map.of(),ops,optional(row,"powerLedger"),obligations));
            }
            data.core=RecoveryStore.restore(new RecoveryStore.State(RecoveryStore.SCHEMA,states));data.core.onChange(data::setDirty);
        }catch(RuntimeException ex){data.preserved=tag.copy();data.unavailable="RECOVERY_DISABLED:"+ex.getClass().getSimpleName()+":"+ex.getMessage();}
        return data;
    }
    private static TransferReceipt readReceipt(CompoundTag r,HolderLookup.Provider registries) {
        if(!r.contains("key",Tag.TAG_COMPOUND)||!r.contains("error",Tag.TAG_STRING))throw new IllegalArgumentException("INCOMPLETE_RECEIPT");
        var proof=r.contains("proof",Tag.TAG_COMPOUND)?readProof(r.getCompound("proof")):null;
        return new TransferReceipt(uuid(r,"op"),uuid(r,"rule"),uuid(r,"action"),uuid(r,"source"),uuid(r,"target"),ResourceKeys.load(r.getCompound("key"),registries),
            number(r,"requested"),number(r,"extracted"),number(r,"delivered"),number(r,"returned"),number(r,"pending"),number(r,"time"),number(r,"program"),number(r,"membership"),number(r,"primary"),r.getString("error"),proof);
    }
    private static TransferReceipt.Proof readProof(CompoundTag p) {
        String dimension=p.getString("dimension"),mode=p.getString("mode");
        if(dimension.length()>256||!dimension.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")||!Set.of("ME_PRIMARY","DELEGATED","DIRECT_COUNTED").contains(mode)||!p.contains("me",Tag.TAG_BYTE)
            ||!p.contains("x",Tag.TAG_INT)||!p.contains("y",Tag.TAG_INT)||!p.contains("z",Tag.TAG_INT)
            ||Math.abs((long)p.getInt("x"))>30000000||Math.abs((long)p.getInt("z"))>30000000)throw new IllegalArgumentException("INVALID_SOURCE_PROOF");
        var side=net.minecraft.core.Direction.byName(p.getString("face"));
        if(p.contains("face")&&side==null)throw new IllegalArgumentException("INVALID_SOURCE_FACE");
        return new TransferReceipt.Proof(uuid(p,"dispatcher"),uuid(p,"dispatcherInstance"),optional(p,"owner"),uuid(p,"sourceInstance"),uuid(p,"targetInstance"),optional(p,"claim"),
            number(p,"secondary"),number(p,"policy"),number(p,"sourceMode"),number(p,"targetMode"),mode,p.getBoolean("me"),dimension,p.getInt("x"),p.getInt("y"),p.getInt("z"),side);
    }
    private static void optional(CompoundTag tag,String key,UUID value){if(value!=null)tag.putUUID(key,value);}
    private static CompoundTag saveReceipt(TransferReceipt r,HolderLookup.Provider registries) {
        var t=new CompoundTag();t.putUUID("op",r.opId());t.putUUID("rule",r.ruleId());t.putUUID("action",r.actionId());t.putUUID("source",r.sourceEndpoint());t.putUUID("target",r.targetEndpoint());t.put("key",ResourceKeys.save(r.key(),registries));
        t.putLong("requested",r.requested());t.putLong("extracted",r.extracted());t.putLong("delivered",r.delivered());t.putLong("returned",r.returned());t.putLong("pending",r.pending());
        t.putLong("time",r.gameTime());t.putLong("program",r.programRevision());t.putLong("membership",r.membershipRevision());t.putLong("primary",r.gridEpoch());t.putString("error",r.errorCode());
        var p=r.proof();if(p!=null) {
            var tag=new CompoundTag();tag.putUUID("dispatcher",p.dispatcherId());tag.putUUID("dispatcherInstance",p.dispatcherInstance());optional(tag,"owner",p.owner());tag.putUUID("sourceInstance",p.sourceInstance());tag.putUUID("targetInstance",p.targetInstance());optional(tag,"claim",p.sourceClaim());
            tag.putLong("secondary",p.secondaryEpoch());tag.putLong("policy",p.policyRevision());tag.putLong("sourceMode",p.sourceModeRevision());tag.putLong("targetMode",p.targetModeRevision());tag.putString("mode",p.sourceMode());tag.putBoolean("me",p.sourceMe());tag.putString("dimension",p.dimension());tag.putInt("x",p.sourceX());tag.putInt("y",p.sourceY());tag.putInt("z",p.sourceZ());
            if(p.sourceFace()!=null)tag.putString("face",p.sourceFace().getName());
            t.put("proof",tag);
        }return t;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        if(preserved!=null)return tag.merge(preserved.copy());tag.putInt("schema",RecoveryStore.SCHEMA);var list=new ListTag();
        for(var e:core.state().ledgers()) {
            var r=new CompoundTag();r.putUUID("id",e.id());r.putUUID("dispatcher",e.dispatcher());r.putUUID("instance",e.instance());optional(r,"owner",e.owner());r.putBoolean("sealed",e.sealed());optional(r,"nonce",e.nonce());r.putString("fault",e.fault());optional(r,"powerLedger",e.powerLedgerId());
            var obligations=new ListTag();for(var obligation:e.obligations()){var o=new CompoundTag();o.putUUID("operation",obligation.operation());o.put("key",ResourceKeys.save(obligation.key(),registries));o.putLong("amount",obligation.amount());o.putString("diagnostic",obligation.diagnostic());obligations.add(o);}r.put("obligations",obligations);
            var operations=new ListTag();for(var operation:e.operations()) {var o=new CompoundTag();o.put("receipt",saveReceipt(operation.receipt(),registries));o.putInt("delay",operation.delay());o.putLong("next",operation.nextAttempt());operations.add(o);}r.put("operations",operations);list.add(r);
        }tag.put("ledgers",list);return tag;
    }
}
