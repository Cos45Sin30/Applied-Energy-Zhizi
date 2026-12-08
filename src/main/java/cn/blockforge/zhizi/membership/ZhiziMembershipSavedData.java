package cn.blockforge.zhizi.membership;

import cn.blockforge.zhizi.management.AccessPolicy;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Overworld authority for identity, ownership, ACL and revisions. No loaded BE or Grid is serialized.
 * Unknown/corrupt states are retained verbatim and disabled rather than silently replaced. */
public final class ZhiziMembershipSavedData extends SavedData {
    private static final String NAME="zhizi_membership";
    private static final Factory<ZhiziMembershipSavedData> FACTORY=
        new Factory<>(ZhiziMembershipSavedData::new,ZhiziMembershipSavedData::load,null);
    private MembershipStore core;
    private CompoundTag preserved;
    private String unavailableReason="";
    public ZhiziMembershipSavedData() { core=new MembershipStore(this::setDirty); }
    public static ZhiziMembershipSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,NAME);
    }
    public boolean writable() {return preserved==null;}
    public String unavailableReason() {return unavailableReason;}
    public MembershipStore core() {
        if(!writable())throw new IllegalStateException(unavailableReason);
        return core;
    }
    public DeviceRegistry devices() {return core();}
    public AccessPolicy access() {return core();}
    public void markChanged() {if(writable())setDirty();}
    public static ZhiziMembershipSavedData load(CompoundTag tag,HolderLookup.Provider registries) {
        var result=new ZhiziMembershipSavedData();
        try {
            if(tag.getInt("schema")!=MembershipStore.SCHEMA)throw new IllegalArgumentException("UNSUPPORTED_MEMBERSHIP_SCHEMA");
            if(!tag.contains("devices",Tag.TAG_LIST) || !tag.contains("revisions",Tag.TAG_LIST) || !tag.contains("acl",Tag.TAG_LIST))
                throw new IllegalArgumentException("INCOMPLETE_MEMBERSHIP_SCHEMA");
            var devices=tag.getList("devices",Tag.TAG_COMPOUND);
            var revisions=tag.getList("revisions",Tag.TAG_COMPOUND);
            var acl=tag.getList("acl",Tag.TAG_COMPOUND);
            if(devices.size()>MembershipStore.MAX_DEVICES || revisions.size()>MembershipStore.MAX_DEVICES || acl.size()>MembershipStore.MAX_TOTAL_ACL)
                throw new IllegalArgumentException("MEMBERSHIP_DATA_LIMIT");
            var entries=new ArrayList<MembershipStore.DeviceRecord>();
            for(int i=0;i<devices.size();i++) {
                var d=devices.getCompound(i);
                requireUUID(d,"instance");requireUUID(d,"device");
                String dimension=d.getString("dimension"),kind=d.getString("kind");
                if(kind.length()>32)throw new IllegalArgumentException("INVALID_KIND");
                entries.add(new MembershipStore.DeviceRecord(d.getUUID("instance"),d.getUUID("device"),
                    DeviceRegistry.Kind.valueOf(kind),dimension,d.getInt("x"),d.getInt("y"),d.getInt("z"),
                    optionalUUID(d,"owner"),optionalUUID(d,"claim"),d.getBoolean("removed"),d.getBoolean("quarantined"),d.contains("mountSide")?net.minecraft.core.Direction.valueOf(d.getString("mountSide")):null));
            }
            var revisionMap=new HashMap<UUID,Long>();
            for(int i=0;i<revisions.size();i++) {
                var d=revisions.getCompound(i);requireUUID(d,"dispatcher");
                if(revisionMap.putIfAbsent(d.getUUID("dispatcher"),d.getLong("value"))!=null)
                    throw new IllegalArgumentException("DUPLICATE_REVISION");
            }
            var grants=new HashMap<UUID,Map<UUID,AccessPolicy.Permission>>();
            for(int i=0;i<acl.size();i++) {
                var d=acl.getCompound(i);requireUUID(d,"instance");requireUUID(d,"actor");
                String permission=d.getString("permission");
                if(permission.length()>16)throw new IllegalArgumentException("INVALID_PERMISSION");
                var values=grants.computeIfAbsent(d.getUUID("instance"),key->new HashMap<>());
                if(values.size()>=MembershipStore.MAX_ACL || values.putIfAbsent(d.getUUID("actor"),AccessPolicy.Permission.valueOf(permission))!=null)
                    throw new IllegalArgumentException("ACL_LIMIT_OR_DUPLICATE");
            }
            result.core=MembershipStore.restore(new MembershipStore.State(MembershipStore.SCHEMA,entries,revisionMap,grants));
            result.core.onChange(result::setDirty);
        } catch(IllegalArgumentException exception) {
            result.preserved=tag.copy();result.unavailableReason="MEMBERSHIP_DISABLED: "+exception.getMessage();
        }
        return result;
    }
    private static void requireUUID(CompoundTag tag,String key) {
        if(!tag.hasUUID(key))throw new IllegalArgumentException("MISSING_UUID_"+key);
    }
    private static UUID optionalUUID(CompoundTag tag,String key) {
        if(!tag.contains(key))return null;
        requireUUID(tag,key);return tag.getUUID(key);
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        if(preserved!=null)return tag.merge(preserved.copy());
        var state=core.state();tag.putInt("schema",state.schema());
        var devices=new ListTag();
        for(var d:state.devices()) {
            var row=new CompoundTag();row.putUUID("instance",d.instanceId());row.putUUID("device",d.deviceId());
            if(d.mountSide()!=null)row.putString("mountSide",d.mountSide().name());
            row.putString("kind",d.kind().name());row.putString("dimension",d.dimension());
            row.putInt("x",d.x());row.putInt("y",d.y());row.putInt("z",d.z());
            if(d.owner()!=null)row.putUUID("owner",d.owner());if(d.claim()!=null)row.putUUID("claim",d.claim());
            row.putBoolean("removed",d.removed());row.putBoolean("quarantined",d.quarantined());devices.add(row);
        }
        var revisions=new ListTag();state.revisions().forEach((id,value)->{
            var row=new CompoundTag();row.putUUID("dispatcher",id);row.putLong("value",value);revisions.add(row);
        });
        var acl=new ListTag();state.grants().forEach((instance,values)->values.forEach((actor,permission)->{
            var row=new CompoundTag();row.putUUID("instance",instance);row.putUUID("actor",actor);
            row.putString("permission",permission.name());acl.add(row);
        }));
        tag.put("devices",devices);tag.put("revisions",revisions);tag.put("acl",acl);return tag;
    }
}
