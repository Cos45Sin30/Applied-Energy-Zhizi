package cn.blockforge.zhizi.recovery;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Persistent action tombstones/audit only. All spendable amounts remain in RecoverySavedData.
 * Entries are never evicted to make room: at the bounded limit new actions fail closed. */
public final class RecoveryDeliverySavedData extends SavedData {
    private static final String NAME="zhizi_recovery_deliveries";
    private static final net.minecraft.world.level.saveddata.SavedDataType<RecoveryDeliverySavedData> DATA_TYPE =
        cn.blockforge.zhizi.persistence.SavedDataCodec.create("zhizi_recovery_deliveries", RecoveryDeliverySavedData::new, RecoveryDeliverySavedData::load, RecoveryDeliverySavedData::save);
    public static final int MAX_ACTIONS=65536;
    public record Audit(UUID action,UUID owner,UUID ledger,UUID operation,UUID target,boolean me,long tick,
                        long before,long accepted,String status) { }
    private final Map<UUID,Audit> actions=new LinkedHashMap<>();
    private CompoundTag preserved;
    public static RecoveryDeliverySavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(DATA_TYPE);
    }
    public boolean writable(){return preserved==null;}
    public boolean seen(UUID action){return actions.containsKey(action);}
    public boolean begin(UUID action,UUID owner,UUID ledger,UUID operation,UUID target,boolean me,long tick,long before) {
        if(!writable()||action==null||owner==null||ledger==null||operation==null||target==null||before<=0
            ||actions.size()>=MAX_ACTIONS||seen(action))return false;
        actions.put(action,new Audit(action,owner,ledger,operation,target,me,tick,before,0,"STARTED_UNCERTAIN"));setDirty();return true;
    }
    public void finish(UUID action,long accepted,String status) {
        var a=actions.get(action);
        if(!writable()||a==null||accepted<0||accepted>a.before()||status==null||status.length()>64)
            throw new IllegalArgumentException("INVALID_RECOVERY_AUDIT");
        actions.put(action,new Audit(a.action(),a.owner(),a.ledger(),a.operation(),a.target(),a.me(),a.tick(),a.before(),accepted,status));setDirty();
    }
    public List<Audit> recent(UUID owner,UUID ledger) {
        var result=new ArrayList<Audit>();
        for(var a:actions.values())if(a.owner().equals(owner)&&a.ledger().equals(ledger)) {
            if(result.size()==256)result.removeFirst();result.add(a);
        }
        return List.copyOf(result);
    }
    private static UUID uuid(CompoundTag t,String key){if(!t.read(key, net.minecraft.core.UUIDUtil.CODEC).isPresent())throw new IllegalArgumentException("AUDIT_UUID");return t.read(key, net.minecraft.core.UUIDUtil.CODEC).orElseThrow();}
    public static RecoveryDeliverySavedData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new RecoveryDeliverySavedData();
        try {
            if(!tag.keySet().equals(Set.of("schema","actions"))||!cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "schema", Tag.TAG_INT)||tag.getIntOr("schema", 0)!=1
                ||!(tag.get("actions") instanceof ListTag rows)||rows.size()>MAX_ACTIONS
                ||rows.stream().anyMatch(value -> !(value instanceof CompoundTag)))throw new IllegalArgumentException("AUDIT_SCHEMA");
            for(int i=0;i<rows.size();i++) {
                var t=rows.getCompoundOrEmpty(i);
                if(!t.keySet().equals(Set.of("action","owner","ledger","operation","target","me","tick","before","accepted","status"))
                    ||!cn.blockforge.zhizi.persistence.CompoundTags.contains(t, "me", Tag.TAG_BYTE)||!cn.blockforge.zhizi.persistence.CompoundTags.contains(t, "tick", Tag.TAG_LONG)||!cn.blockforge.zhizi.persistence.CompoundTags.contains(t, "before", Tag.TAG_LONG)
                    ||!cn.blockforge.zhizi.persistence.CompoundTags.contains(t, "accepted", Tag.TAG_LONG)||!cn.blockforge.zhizi.persistence.CompoundTags.contains(t, "status", Tag.TAG_STRING))throw new IllegalArgumentException("AUDIT_FIELDS");
                var a=new Audit(uuid(t,"action"),uuid(t,"owner"),uuid(t,"ledger"),uuid(t,"operation"),uuid(t,"target"),t.getBooleanOr("me", false),
                    t.getLongOr("tick", 0L),t.getLongOr("before", 0L),t.getLongOr("accepted", 0L),t.getStringOr("status", ""));
                if(a.before()<=0||a.accepted()<0||a.accepted()>a.before()||a.status().isEmpty()||a.status().length()>64
                    ||data.actions.putIfAbsent(a.action(),a)!=null)throw new IllegalArgumentException("AUDIT_ROW");
            }
        }catch(RuntimeException invalid){data.actions.clear();data.preserved=tag.copy();}
        return data;
    }
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        if(preserved!=null)return tag.merge(preserved.copy());tag.putInt("schema",1);var rows=new ListTag();
        for(var a:actions.values()) {
            var t=new CompoundTag();t.store("action", net.minecraft.core.UUIDUtil.CODEC, a.action());t.store("owner", net.minecraft.core.UUIDUtil.CODEC, a.owner());t.store("ledger", net.minecraft.core.UUIDUtil.CODEC, a.ledger());
            t.store("operation", net.minecraft.core.UUIDUtil.CODEC, a.operation());t.store("target", net.minecraft.core.UUIDUtil.CODEC, a.target());t.putBoolean("me",a.me());t.putLong("tick",a.tick());
            t.putLong("before",a.before());t.putLong("accepted",a.accepted());t.putString("status",a.status());rows.add(t);
        }
        tag.put("actions",rows);return tag;
    }
}
