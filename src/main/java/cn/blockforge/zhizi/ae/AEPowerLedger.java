package cn.blockforge.zhizi.ae;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Overworld SavedData is the ONLY spendable raw-AE balance. BEs persist only its UUID.
 * No claim/program/resource ledger is duplicated here. C4 recovery may attach a sealed record by ID.
 */
public final class AEPowerLedger extends SavedData {
    private static final String NAME="zhizi_ae_power";
    private static final net.minecraft.world.level.saveddata.SavedDataType<AEPowerLedger> DATA_TYPE =
        cn.blockforge.zhizi.persistence.SavedDataCodec.create("zhizi_ae_power", AEPowerLedger::new, AEPowerLedger::load, AEPowerLedger::save);
    private final Map<UUID,Entry> entries=new HashMap<>();
    private static final class Entry {
        UUID dispatcher,instance,owner,operation=UUID.randomUUID();
        appeng.api.networking.IGrid refundSource;
        long primaryEpoch;
        final SecondaryPowerLedger balance=new SecondaryPowerLedger();
        boolean busy,sealed,fault,refundTrusted;
    }
    public record View(UUID ledgerId,UUID dispatcherId,UUID instanceId,UUID operationId,long sourcePrimaryEpoch,
        double extracted,double accepted,double refunded,double pending,boolean sealed,boolean fault) { }
    public static AEPowerLedger get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(DATA_TYPE);
    }
    public UUID create(DispatcherBlockEntity dispatcher) {
        UUID id=UUID.randomUUID(); var entry=new Entry();
        entry.dispatcher=dispatcher.dispatcherId();entry.instance=dispatcher.instanceId();
        entry.owner=dispatcher.ownerId().orElse(null); entries.put(id,entry);setDirty();return id;
    }
    public View view(UUID id) {
        var e=entries.get(id);if(e==null)return null;
        return new View(id,e.dispatcher,e.instance,e.operation,e.primaryEpoch,e.balance.extracted(),
            e.balance.accepted(),e.balance.refunded(),e.balance.pending(),e.sealed,e.fault);
    }
    /** Metadata only, never a second raw-AE balance. Used by WorldRecoveryService. */
    public record Binding(UUID dispatcher,UUID instance,UUID owner,boolean sealed,boolean busy) { }
    public record HostBinding(UUID dispatcher,UUID instance,UUID owner) {
        public HostBinding {
            if(dispatcher==null||instance==null||owner==null)throw new IllegalArgumentException("MISSING_POWER_HOST_BINDING");
        }
    }
    public Binding binding(UUID id) {
        var e=entries.get(id);return e==null?null:new Binding(e.dispatcher,e.instance,e.owner,e.sealed,e.busy);
    }
    public boolean canSeal(UUID id,UUID owner,UUID dispatcher,UUID instance) {
        var e=entries.get(id);return e!=null&&owner!=null&&owner.equals(e.owner)
            &&e.dispatcher.equals(dispatcher)&&e.instance.equals(instance);
    }
    public boolean canClaim(UUID id,UUID owner,UUID oldDispatcher,UUID oldInstance) {
        var e=entries.get(id);return e!=null&&e.sealed&&!e.busy&&owner!=null&&owner.equals(e.owner)
            &&e.dispatcher.equals(oldDispatcher)&&e.instance.equals(oldInstance);
    }
    /** Trusted server-thread in-memory binding assignment after BOTH world-ledger preflights.
     * Preserves all amounts, operation, original epoch and fault. Old source refund trust is revoked. */
    public boolean claim(UUID id,UUID owner,UUID oldDispatcher,UUID oldInstance,HostBinding newHost) {
        if(newHost==null||!newHost.owner().equals(owner)||newHost.dispatcher().equals(oldDispatcher)
            ||newHost.instance().equals(oldInstance)||!canClaim(id,owner,oldDispatcher,oldInstance))return false;
        var e=entries.get(id);e.dispatcher=newHost.dispatcher();e.instance=newHost.instance();
        e.sealed=false;e.refundTrusted=false;setDirty();return true;
    }
    public boolean emptyForHost(UUID id,UUID dispatcher,UUID instance,UUID owner) {
        var e=entries.get(id);return e!=null&&!e.sealed&&!e.busy&&!e.fault&&owner!=null&&owner.equals(e.owner)
            &&e.dispatcher.equals(dispatcher)&&e.instance.equals(instance)&&e.balance.extracted()==0
            &&e.balance.accepted()==0&&e.balance.refunded()==0&&e.balance.pending()==0;
    }
    public void seal(UUID id,DispatcherBlockEntity host) {
        var e=entries.get(id);if(matches(e,host)){e.sealed=true;setDirty();}
    }
    private static boolean matches(Entry e,DispatcherBlockEntity host) {
        return e!=null && e.dispatcher.equals(host.dispatcherId()) && e.instance.equals(host.instanceId());
    }
    /** Legacy API retained for callers, but pumping is permanently disabled by the channel-only contract. */
    @Deprecated public void pump(UUID id,DispatcherBlockEntity host) {refundOnly(id,host);}
    public String refundStatus(UUID id) {
        var e=entries.get(id);
        if(e==null)return "NO_LEDGER";
        if(e.fault)return "POWER_RECEIPT_INVALID";
        if(e.balance.pending()==0)return "SETTLED";
        return e.refundTrusted && e.refundSource!=null?"PROVEN_SOURCE_REFUND_PENDING":"PENDING_ORIGINAL_SOURCE_UNPROVEN";
    }
    /** Never extracts or injects into a child. Persisted epochs alone are insufficient source evidence. */
    public void refundOnly(UUID id,DispatcherBlockEntity host) {
        var e=entries.get(id);
        if(!matches(e,host)||e.busy||e.sealed||e.fault)return;
        e.busy=true;
        try {refund(e,host,SecondaryPowerLedger.PER_TICK);}
        catch(IllegalArgumentException invalid){e.fault=true;setDirty();}
        finally {e.busy=false;}
    }
    private void refund(Entry e,DispatcherBlockEntity host,double limit) {
        if(e.balance.pending()<=0 || !e.refundTrusted || e.refundSource==null || e.primaryEpoch!=host.primaryEpoch())return;
        var source=e.refundSource;
        if(!host.donorGrids().contains(source) || host.isSecondaryGrid(source))return;
        double offer=Math.min(limit,e.balance.pending());
        double rejected=source.getEnergyService().injectPower(offer,Actionable.MODULATE);
        e.balance.refunded(SecondaryPowerLedger.rejection(offer,rejected));setDirty();
    }
    private static AEPowerLedger load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new AEPowerLedger();
        ListTag rows=tag.getListOrEmpty("entries");
        for(int i=0;i<rows.size();i++) {
            CompoundTag row=rows.getCompoundOrEmpty(i);var e=new Entry();
            UUID id=row.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();e.dispatcher=row.read("dispatcher", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();e.instance=row.read("instance", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
            e.owner=row.read("owner", net.minecraft.core.UUIDUtil.CODEC).isPresent()?row.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;e.operation=row.read("operation", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
            e.primaryEpoch=row.getLongOr("primaryEpoch", 0L);e.sealed=row.getBooleanOr("sealed", false);e.fault=row.getBooleanOr("fault", false);
            e.balance.restore(row.getDoubleOr("extracted", 0.0),row.getDoubleOr("accepted", 0.0),row.getDoubleOr("refunded", 0.0));
            // Persisted epochs alone cannot authenticate an old IGrid after reload. Never infer refund identity.
            e.refundTrusted=false;data.entries.put(id,e);
        }
        return data;
    }
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        var rows=new ListTag();
        entries.forEach((id,e)->{
            var row=new CompoundTag();row.store("id", net.minecraft.core.UUIDUtil.CODEC, id);row.store("dispatcher", net.minecraft.core.UUIDUtil.CODEC, e.dispatcher);
            row.store("instance", net.minecraft.core.UUIDUtil.CODEC, e.instance);if(e.owner!=null)row.store("owner", net.minecraft.core.UUIDUtil.CODEC, e.owner);
            row.store("operation", net.minecraft.core.UUIDUtil.CODEC, e.operation);row.putLong("primaryEpoch",e.primaryEpoch);
            row.putBoolean("sealed",e.sealed);row.putBoolean("fault",e.fault);
            row.putDouble("extracted",e.balance.extracted());row.putDouble("accepted",e.balance.accepted());
            row.putDouble("refunded",e.balance.refunded());rows.add(row);
        });
        tag.put("entries",rows);return tag;
    }
}
