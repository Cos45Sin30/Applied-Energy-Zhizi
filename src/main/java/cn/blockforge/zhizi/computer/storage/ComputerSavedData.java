package cn.blockforge.zhizi.computer.storage;

import cn.blockforge.zhizi.computer.core.ComputerStore;
import com.google.gson.Gson;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The one Overworld authority. Unsupported/corrupt schemas round-trip unchanged and remain disabled. */
public final class ComputerSavedData extends SavedData {
    public static final int SCHEMA = 1, MAX_JSON = 64 * 1024 * 1024;
    public static final int MAX_JOB_BYTES = 8 * 1024 * 1024, MAX_DOCUMENT_BYTES = 8 * 1024 * 1024;
    private static final Gson JSON = new Gson();
    private static final net.minecraft.world.level.saveddata.SavedDataType<ComputerSavedData> DATA_TYPE =
        cn.blockforge.zhizi.persistence.SavedDataCodec.create("zhizi_computers", ComputerSavedData::new, ComputerSavedData::load, ComputerSavedData::save);
    private CompoundTag preserved = new CompoundTag();
    private boolean writable = true;
    private ComputerStore store = new ComputerStore(this::setDirty);
    private cn.blockforge.zhizi.computer.core.ComputerJobStore jobs = new cn.blockforge.zhizi.computer.core.ComputerJobStore(this::setDirty);
    private cn.blockforge.zhizi.computer.core.StoredTypedDocuments documents = new cn.blockforge.zhizi.computer.core.StoredTypedDocuments(this::setDirty);
    public cn.blockforge.zhizi.computer.core.StoredTypedDocuments documents() {
        if (!writable) throw new IllegalStateException("unsupported computer saved schema"); return documents;
    }
    private record JobEnvelope(int schema, java.util.List<cn.blockforge.zhizi.computer.core.ComputerJobStore.Job> jobs) {}
    public static ComputerSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(DATA_TYPE);
    }
    /** Schema 1 historically used TAG_String. All new saves use TAG_Byte_Array to avoid writeUTF's 65535-byte limit. */
    private static String readJson(CompoundTag tag, String key, int maximumBytes, boolean optional) {
        if (!tag.contains(key)) {
            if (optional) return null;
            throw new IllegalArgumentException("missing computer field " + key);
        }
        if (cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, key, 7)) {
            byte[] encoded = tag.getByteArray(key).orElseGet(() -> new byte[0]);
            if (encoded.length > maximumBytes) throw new IllegalArgumentException(key + " UTF-8 byte bound");
            try {
                return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(encoded)).toString();
            } catch (CharacterCodingException invalid) {
                throw new IllegalArgumentException(key + " malformed UTF-8", invalid);
            }
        }
        if (cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, key, 8)) {
            String legacy = tag.getStringOr(key, "");
            // Every valid UTF-8 scalar occupies at least as many bytes as UTF-16 code units.
            if (legacy.length() > maximumBytes) throw new IllegalArgumentException(key + " legacy character bound");
            encodeJson(legacy, key, maximumBytes); // Also checks actual bytes and rejects malformed surrogate input.
            return legacy;
        }
        throw new IllegalArgumentException("unsupported computer field type " + key);
    }
    private static byte[] encodeJson(String raw, String key, int maximumBytes) {
        if (raw.length() > maximumBytes) throw new IllegalArgumentException(key + " character bound");
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(raw));
            if (encoded.remaining() > maximumBytes) throw new IllegalArgumentException(key + " UTF-8 byte bound");
            byte[] bytes = new byte[encoded.remaining()]; encoded.get(bytes); return bytes;
        } catch (CharacterCodingException invalid) {
            throw new IllegalArgumentException(key + " malformed Unicode", invalid);
        }
    }
    public static ComputerSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new ComputerSavedData(); result.preserved = tag.copy();
        if (tag.isEmpty()) return result;
        result.writable = false;
        if (tag.getIntOr("schema", 0) != SCHEMA) return result;
        try {
            String state = readJson(tag, "state", MAX_JSON, false);
            String jobJson = readJson(tag, "inferenceJobs", MAX_JOB_BYTES, true);
            String documentJson = readJson(tag, "typedDocuments", MAX_DOCUMENT_BYTES, true);
            result.store = ComputerStore.restore(JSON.fromJson(state, ComputerStore.Snapshot.class), result::setDirty);
            if (jobJson != null) {
                var envelope = JSON.fromJson(jobJson, JobEnvelope.class);
                if (envelope == null || envelope.schema() != 1 || envelope.jobs() == null) throw new IllegalArgumentException("job schema");
                result.jobs = cn.blockforge.zhizi.computer.core.ComputerJobStore.restore(envelope.jobs(), result.store, result::setDirty);
            }
            if (documentJson != null)
                result.documents = cn.blockforge.zhizi.computer.core.StoredTypedDocuments.restore(documentJson, result.store, result::setDirty);
            result.writable = true;
        } catch (RuntimeException invalid) {
            // Keep the entire original tag disabled, including malformed bytes and unknown field types.
        }
        return result;
    }
    public boolean writable() { return writable; }
    public ComputerStore store() {
        if (!writable) throw new IllegalStateException("unsupported computer saved schema");
        return store;
    }
    public cn.blockforge.zhizi.computer.core.ComputerJobStore jobs() {
        if (!writable) throw new IllegalStateException("unsupported computer saved schema"); return jobs;
    }
    public CompoundTag preservedSnapshot() { return preserved.copy(); }
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (!writable) return tag.merge(preserved.copy());
        // Encode/validate all three fields before changing the destination tag. Limits are encoded bytes, not String.length().
        byte[] state = encodeJson(JSON.toJson(store.snapshot()), "state", MAX_JSON);
        byte[] jobJson = encodeJson(JSON.toJson(new JobEnvelope(1, jobs.snapshot())), "inferenceJobs", MAX_JOB_BYTES);
        byte[] documentJson = encodeJson(documents.serialize(), "typedDocuments", MAX_DOCUMENT_BYTES);
        tag.merge(preserved.copy()); tag.putInt("schema", SCHEMA);
        tag.putByteArray("state", state); tag.putByteArray("inferenceJobs", jobJson); tag.putByteArray("typedDocuments", documentJson);
        return tag;
    }
}
