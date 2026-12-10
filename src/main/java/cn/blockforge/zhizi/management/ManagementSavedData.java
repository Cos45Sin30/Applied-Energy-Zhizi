package cn.blockforge.zhizi.management;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-lifetime names/config CAS and transient per-player request budgets. No owner ledger copy. */
public final class ManagementSavedData extends SavedData {
    private static final net.minecraft.world.level.saveddata.SavedDataType<ManagementSavedData> DATA_TYPE =
        cn.blockforge.zhizi.persistence.SavedDataCodec.create("zhizi_management", ManagementSavedData::new, ManagementSavedData::load, ManagementSavedData::save);
    private final Map<UUID,String> names=new HashMap<>();
    private final Map<ServerPlayer,ManagementRateLimit> rates=new WeakHashMap<>();
    // Transient server-owned queue, never serialized and never held in a static cross-server map.
    final LinkedHashMap<UUID,ManagementRequests.Pending> pendingRequests=new LinkedHashMap<>();
    final Map<ServerLevel,Map<UUID,java.lang.ref.WeakReference<cn.blockforge.zhizi.blockentity.DispatcherBlockEntity>>>
        pendingSfmRefreshes=new WeakHashMap<>();
    private record PlayerPanel(UUID player,UUID panel) {}
    private final LinkedHashMap<PlayerPanel,UUID> selections=new LinkedHashMap<>();
    public UUID lastSelected(UUID player,UUID panel) { return selections.get(new PlayerPanel(player,panel)); }
    public void remember(UUID player,UUID panel,UUID dispatcher) {
        if(!writable())return;
        var key=new PlayerPanel(player,panel);
        if(dispatcher.equals(selections.get(key)))return;
        if(!selections.containsKey(key) && selections.size()>=65536)selections.pollFirstEntry();
        selections.put(key,dispatcher);setDirty();
    }
    private long revision;
    private CompoundTag preserved;
    public static ManagementSavedData get(ServerLevel level){return level.getServer().overworld().getDataStorage().computeIfAbsent(DATA_TYPE);}
    public boolean writable(){return preserved==null;}
    public long revision(){return revision;}
    public String name(UUID instance,String fallback){return names.getOrDefault(instance,fallback);}
    public ManagementRateLimit rate(ServerPlayer player){return rates.computeIfAbsent(player,p->new ManagementRateLimit());}
    public static boolean validName(String name){return ManagementNames.valid(name);}
    public boolean rename(UUID instance,String name,long expected){
        if(!writable() || revision!=expected || revision==Long.MAX_VALUE || !validName(name)
            || (!names.containsKey(instance)&&names.size()>=65536))return false;
        names.put(instance,name);revision++;setDirty();return true;
    }
    public boolean canAdvance(long expected){return writable() && expected==revision && revision<Long.MAX_VALUE;}
    /** Invoke only following one prevalidated successful atomic ACL mutation. */
    public void advance(){if(!canAdvance(revision))throw new IllegalStateException("CONFIG_DISABLED");revision++;setDirty();}
    public static ManagementSavedData load(CompoundTag tag,HolderLookup.Provider registries){
        var result=new ManagementSavedData();try{
            if(tag.getIntOr("schema", 0)!=1 || !cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "names", Tag.TAG_LIST) || tag.getLongOr("revision", 0L)<0)throw new IllegalArgumentException();
            result.revision=tag.getLongOr("revision", 0L);var list=tag.getListOrEmpty("names");
            if(list.size()>65536)throw new IllegalArgumentException();
            for(int i=0;i<list.size();i++){var row=list.getCompoundOrEmpty(i);String name=row.getStringOr("name", "");
                if(!row.read("instance", net.minecraft.core.UUIDUtil.CODEC).isPresent()||!validName(name)||result.names.putIfAbsent(row.read("instance", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),name)!=null)throw new IllegalArgumentException();}
            var preferences=tag.getListOrEmpty("panelSelections");
            if(preferences.size()>65536)throw new IllegalArgumentException();
            for(int i=0;i<preferences.size();i++){
                var row=preferences.getCompoundOrEmpty(i);
                if(row.read("player", net.minecraft.core.UUIDUtil.CODEC).isPresent()&&row.read("panel", net.minecraft.core.UUIDUtil.CODEC).isPresent()&&row.read("dispatcher", net.minecraft.core.UUIDUtil.CODEC).isPresent())
                    result.selections.put(new PlayerPanel(row.read("player", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),row.read("panel", net.minecraft.core.UUIDUtil.CODEC).orElseThrow()),row.read("dispatcher", net.minecraft.core.UUIDUtil.CODEC).orElseThrow());
            }
        }catch(RuntimeException invalid){result.names.clear();result.preserved=tag.copy();}return result;
    }
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        if(preserved!=null)return tag.merge(preserved.copy());
        tag.putInt("schema",1);tag.putLong("revision",revision);var list=new ListTag();
        names.forEach((id,name)->{var row=new CompoundTag();row.store("instance", net.minecraft.core.UUIDUtil.CODEC, id);row.putString("name",name);list.add(row);});tag.put("names",list);
        var preferences=new ListTag();
        selections.forEach((key,id)->{var row=new CompoundTag();row.store("player", net.minecraft.core.UUIDUtil.CODEC, key.player());row.store("panel", net.minecraft.core.UUIDUtil.CODEC, key.panel());
            row.store("dispatcher", net.minecraft.core.UUIDUtil.CODEC, id);preferences.add(row);});
        tag.put("panelSelections",preferences);return tag;
    }
}
