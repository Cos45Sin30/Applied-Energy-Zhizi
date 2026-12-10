package cn.blockforge.zhizi.recovery;

import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The sole world authority for sealed record IDs, original program bytes and consumed nonces.
 * Resource and raw-AE balances are referenced, NEVER serialized or copied into these records.
 * Future/corrupt data is saved verbatim with the entire authority disabled.
 */
public final class RecoveryRecordSavedData extends SavedData {
    private static final String NAME = "zhizi_recovery_records";
    private static final net.minecraft.world.level.saveddata.SavedDataType<RecoveryRecordSavedData> DATA_TYPE =
        cn.blockforge.zhizi.persistence.SavedDataCodec.create("zhizi_recovery_records", RecoveryRecordSavedData::new, RecoveryRecordSavedData::load, RecoveryRecordSavedData::save);
    private static final Set<String> ROOT_KEYS = Set.of("schema", "records");
    private static final Set<String> ROW_KEYS = Set.of("id", "owner", "nonce", "resource", "ae", "oldDispatcher",
        "oldInstance", "raw", "revision", "programEnabled", "consumed", "claimedDispatcher", "claimedInstance");
    private CoreRecordStore core;
    private CompoundTag preserved;
    private String unavailable = "";
    public RecoveryRecordSavedData() { core = new CoreRecordStore(); core.onChange(this::setDirty); }
    public static RecoveryRecordSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(DATA_TYPE);
    }
    public boolean writable() { return preserved == null; }
    public String unavailableReason() { return unavailable; }
    public CoreRecordStore core() {
        if (!writable()) throw new IllegalStateException(unavailable);
        return core;
    }
    private static UUID uuid(CompoundTag row, String name) {
        if (!row.read(name, net.minecraft.core.UUIDUtil.CODEC).isPresent()) throw new IllegalArgumentException("MISSING_RECOVERY_UUID_" + name);
        return row.read(name, net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
    }
    private static void require(CompoundTag row, String name, int type) {
        if (!cn.blockforge.zhizi.persistence.CompoundTags.contains(row, name, type)) throw new IllegalArgumentException("MISSING_RECOVERY_FIELD_" + name);
    }
    public static RecoveryRecordSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new RecoveryRecordSavedData();
        try {
            require(tag, "schema", Tag.TAG_INT); require(tag, "records", Tag.TAG_LIST);
            if (tag.getIntOr("schema", 0) != CoreRecordStore.SCHEMA || !ROOT_KEYS.containsAll(tag.keySet()))
                throw new IllegalArgumentException("UNSUPPORTED_RECOVERY_RECORD_SCHEMA");
            if (!(tag.get("records") instanceof ListTag list) || list.size() > CoreRecordStore.MAX_RECORDS
                || list.stream().anyMatch(value -> !(value instanceof CompoundTag)))
                throw new IllegalArgumentException("INVALID_RECOVERY_RECORD_LIST");
            var rows = new ArrayList<CoreRecordStore.Record>();
            for (int i = 0; i < list.size(); i++) {
                var row = list.getCompoundOrEmpty(i);
                if (!ROW_KEYS.containsAll(row.keySet())) throw new IllegalArgumentException("UNKNOWN_RECOVERY_RECORD_FIELD");
                require(row, "raw", Tag.TAG_BYTE_ARRAY); require(row, "revision", Tag.TAG_LONG);
                require(row, "programEnabled", Tag.TAG_BYTE); require(row, "consumed", Tag.TAG_BYTE);
                if (row.getBooleanOr("programEnabled", false)) throw new IllegalArgumentException("RECOVERY_PROGRAM_MUST_BE_DISABLED");
                byte[] raw = row.getByteArray("raw").orElseGet(() -> new byte[0]);
                if (raw.length > CoreRecordStore.MAX_RAW_BYTES) throw new IllegalArgumentException("RECOVERY_RAW_LIMIT");
                boolean consumed = row.getBooleanOr("consumed", false);
                if (!consumed && (row.contains("claimedDispatcher") || row.contains("claimedInstance")))
                    throw new IllegalArgumentException("INVALID_RECOVERY_TOMBSTONE");
                rows.add(new CoreRecordStore.Record(uuid(row, "id"), uuid(row, "owner"), uuid(row, "nonce"),
                    uuid(row, "resource"), uuid(row, "ae"), uuid(row, "oldDispatcher"), uuid(row, "oldInstance"),
                    raw, row.getLongOr("revision", 0L), consumed, consumed ? uuid(row, "claimedDispatcher") : null,
                    consumed ? uuid(row, "claimedInstance") : null));
            }
            data.core = CoreRecordStore.restore(new CoreRecordStore.State(CoreRecordStore.SCHEMA, rows));
            data.core.onChange(data::setDirty);
        } catch (RuntimeException ex) {
            data.preserved = tag.copy();
            data.unavailable = "RECOVERY_RECORDS_DISABLED:" + ex.getClass().getSimpleName() + ":" + ex.getMessage();
        }
        return data;
    }
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (preserved != null) return tag.merge(preserved.copy());
        tag.putInt("schema", CoreRecordStore.SCHEMA); var list = new ListTag();
        for (var row : core.state().records()) {
            var saved = new CompoundTag();
            saved.store("id", net.minecraft.core.UUIDUtil.CODEC, row.id()); saved.store("owner", net.minecraft.core.UUIDUtil.CODEC, row.owner()); saved.store("nonce", net.minecraft.core.UUIDUtil.CODEC, row.nonce());
            saved.store("resource", net.minecraft.core.UUIDUtil.CODEC, row.resourceLedgerId()); saved.store("ae", net.minecraft.core.UUIDUtil.CODEC, row.aeLedgerId());
            saved.store("oldDispatcher", net.minecraft.core.UUIDUtil.CODEC, row.oldDispatcher()); saved.store("oldInstance", net.minecraft.core.UUIDUtil.CODEC, row.oldInstance());
            saved.putByteArray("raw", row.originalRaw()); saved.putLong("revision", row.programRevision());
            saved.putBoolean("programEnabled", false); saved.putBoolean("consumed", row.consumed());
            if (row.consumed()) {
                saved.store("claimedDispatcher", net.minecraft.core.UUIDUtil.CODEC, row.claimedDispatcher()); saved.store("claimedInstance", net.minecraft.core.UUIDUtil.CODEC, row.claimedInstance());
            }
            list.add(saved);
        }
        tag.put("records", list); return tag;
    }
}
