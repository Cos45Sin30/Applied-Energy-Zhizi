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
    private static final net.minecraft.world.level.saveddata.SavedDataType<ZhiziMembershipSavedData> DATA_TYPE =
        cn.blockforge.zhizi.persistence.SavedDataCodec.create("zhizi_membership", ZhiziMembershipSavedData::new, ZhiziMembershipSavedData::load, ZhiziMembershipSavedData::save);
    private MembershipStore core;
    private CompoundTag preserved;
    private String unavailableReason="";
    public ZhiziMembershipSavedData() { core=new MembershipStore(this::setDirty); }
    public static ZhiziMembershipSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(DATA_TYPE);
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
            if(tag.getIntOr("schema", 0)!=MembershipStore.SCHEMA)throw new IllegalArgumentException("UNSUPPORTED_MEMBERSHIP_SCHEMA");
            if(!cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "devices", Tag.TAG_LIST) || !cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "revisions", Tag.TAG_LIST) || !cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "acl", Tag.TAG_LIST))
                throw new IllegalArgumentException("INCOMPLETE_MEMBERSHIP_SCHEMA");
            var devices=tag.getListOrEmpty("devices");
            var revisions=tag.getListOrEmpty("revisions");
            var acl=tag.getListOrEmpty("acl");
            if(devices.size()>MembershipStore.MAX_DEVICES || revisions.size()>MembershipStore.MAX_DEVICES || acl.size()>MembershipStore.MAX_TOTAL_ACL)
                throw new IllegalArgumentException("MEMBERSHIP_DATA_LIMIT");
            var entries=new ArrayList<MembershipStore.DeviceRecord>();
            for(int i=0;i<devices.size();i++) {
                var d=devices.getCompoundOrEmpty(i);
                requireUUID(d,"instance");requireUUID(d,"device");
                String dimension=d.getStringOr("dimension", ""),kind=d.getStringOr("kind", "");
                if(kind.length()>32)throw new IllegalArgumentException("INVALID_KIND");
                entries.add(new MembershipStore.DeviceRecord(d.read("instance", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),d.read("device", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),
                    DeviceRegistry.Kind.valueOf(kind),dimension,d.getIntOr("x", 0),d.getIntOr("y", 0),d.getIntOr("z", 0),
                    optionalUUID(d,"owner"),optionalUUID(d,"claim"),d.getBooleanOr("removed", false),d.getBooleanOr("quarantined", false),d.contains("mountSide")?net.minecraft.core.Direction.valueOf(d.getStringOr("mountSide", "")):null));
            }
            var revisionMap=new HashMap<UUID,Long>();
            for(int i=0;i<revisions.size();i++) {
                var d=revisions.getCompoundOrEmpty(i);requireUUID(d,"dispatcher");
                if(revisionMap.putIfAbsent(d.read("dispatcher", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),d.getLongOr("value", 0L))!=null)
                    throw new IllegalArgumentException("DUPLICATE_REVISION");
            }
            var grants=new HashMap<UUID,Map<UUID,AccessPolicy.Permission>>();
            for(int i=0;i<acl.size();i++) {
                var d=acl.getCompoundOrEmpty(i);requireUUID(d,"instance");requireUUID(d,"actor");
                String permission=d.getStringOr("permission", "");
                if(permission.length()>16)throw new IllegalArgumentException("INVALID_PERMISSION");
                var values=grants.computeIfAbsent(d.read("instance", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),key->new HashMap<>());
                if(values.size()>=MembershipStore.MAX_ACL || values.putIfAbsent(d.read("actor", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),AccessPolicy.Permission.valueOf(permission))!=null)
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
        if(!tag.read(key, net.minecraft.core.UUIDUtil.CODEC).isPresent())throw new IllegalArgumentException("MISSING_UUID_"+key);
    }
    private static UUID optionalUUID(CompoundTag tag,String key) {
        if(!tag.contains(key))return null;
        requireUUID(tag,key);return tag.read(key, net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
    }
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        if(preserved!=null)return tag.merge(preserved.copy());
        var state=core.state();tag.putInt("schema",state.schema());
        var devices=new ListTag();
        for(var d:state.devices()) {
            var row=new CompoundTag();row.store("instance", net.minecraft.core.UUIDUtil.CODEC, d.instanceId());row.store("device", net.minecraft.core.UUIDUtil.CODEC, d.deviceId());
            if(d.mountSide()!=null)row.putString("mountSide",d.mountSide().name());
            row.putString("kind",d.kind().name());row.putString("dimension",d.dimension());
            row.putInt("x",d.x());row.putInt("y",d.y());row.putInt("z",d.z());
            if(d.owner()!=null)row.store("owner", net.minecraft.core.UUIDUtil.CODEC, d.owner());if(d.claim()!=null)row.store("claim", net.minecraft.core.UUIDUtil.CODEC, d.claim());
            row.putBoolean("removed",d.removed());row.putBoolean("quarantined",d.quarantined());devices.add(row);
        }
        var revisions=new ListTag();state.revisions().forEach((id,value)->{
            var row=new CompoundTag();row.store("dispatcher", net.minecraft.core.UUIDUtil.CODEC, id);row.putLong("value",value);revisions.add(row);
        });
        var acl=new ListTag();state.grants().forEach((instance,values)->values.forEach((actor,permission)->{
            var row=new CompoundTag();row.store("instance", net.minecraft.core.UUIDUtil.CODEC, instance);row.store("actor", net.minecraft.core.UUIDUtil.CODEC, actor);
            row.putString("permission",permission.name());acl.add(row);
        }));
        tag.put("devices",devices);tag.put("revisions",revisions);tag.put("acl",acl);return tag;
    }
}
