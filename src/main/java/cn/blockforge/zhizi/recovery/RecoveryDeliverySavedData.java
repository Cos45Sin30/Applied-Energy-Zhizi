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
    private static final Factory<RecoveryDeliverySavedData> FACTORY=new Factory<>(RecoveryDeliverySavedData::new,RecoveryDeliverySavedData::load,null);
    public static final int MAX_ACTIONS=65536;
    public record Audit(UUID action,UUID owner,UUID ledger,UUID operation,UUID target,boolean me,long tick,
                        long before,long accepted,String status) { }
    private final Map<UUID,Audit> actions=new LinkedHashMap<>();
    private CompoundTag preserved;
    public static RecoveryDeliverySavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,NAME);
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
    private static UUID uuid(CompoundTag t,String key){if(!t.hasUUID(key))throw new IllegalArgumentException("AUDIT_UUID");return t.getUUID(key);}
    public static RecoveryDeliverySavedData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new RecoveryDeliverySavedData();
        try {
            if(!tag.getAllKeys().equals(Set.of("schema","actions"))||!tag.contains("schema",Tag.TAG_INT)||tag.getInt("schema")!=1
                ||!(tag.get("actions") instanceof ListTag rows)||rows.size()>MAX_ACTIONS
                ||!rows.isEmpty()&&rows.getElementType()!=Tag.TAG_COMPOUND)throw new IllegalArgumentException("AUDIT_SCHEMA");
            for(int i=0;i<rows.size();i++) {
                var t=rows.getCompound(i);
                if(!t.getAllKeys().equals(Set.of("action","owner","ledger","operation","target","me","tick","before","accepted","status"))
                    ||!t.contains("me",Tag.TAG_BYTE)||!t.contains("tick",Tag.TAG_LONG)||!t.contains("before",Tag.TAG_LONG)
                    ||!t.contains("accepted",Tag.TAG_LONG)||!t.contains("status",Tag.TAG_STRING))throw new IllegalArgumentException("AUDIT_FIELDS");
                var a=new Audit(uuid(t,"action"),uuid(t,"owner"),uuid(t,"ledger"),uuid(t,"operation"),uuid(t,"target"),t.getBoolean("me"),
                    t.getLong("tick"),t.getLong("before"),t.getLong("accepted"),t.getString("status"));
                if(a.before()<=0||a.accepted()<0||a.accepted()>a.before()||a.status().isEmpty()||a.status().length()>64
                    ||data.actions.putIfAbsent(a.action(),a)!=null)throw new IllegalArgumentException("AUDIT_ROW");
            }
        }catch(RuntimeException invalid){data.actions.clear();data.preserved=tag.copy();}
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        if(preserved!=null)return tag.merge(preserved.copy());tag.putInt("schema",1);var rows=new ListTag();
        for(var a:actions.values()) {
            var t=new CompoundTag();t.putUUID("action",a.action());t.putUUID("owner",a.owner());t.putUUID("ledger",a.ledger());
            t.putUUID("operation",a.operation());t.putUUID("target",a.target());t.putBoolean("me",a.me());t.putLong("tick",a.tick());
            t.putLong("before",a.before());t.putLong("accepted",a.accepted());t.putString("status",a.status());rows.add(t);
        }
        tag.put("actions",rows);return tag;
    }
}
