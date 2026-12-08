package cn.blockforge.zhizi.computer.storage;

import cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;

/** Item component is only this reference, never a copy of the catalog or a writable lease. */
public record VolumeReference(VolumeId volumeId, ProfileId profileId, long generation) {
    private static final Codec<VolumeId> ID_CODEC = Codec.STRING.comapFlatMap(value -> {
        try { return com.mojang.serialization.DataResult.success(new VolumeId(UUID.fromString(value))); }
        catch (IllegalArgumentException invalid) { return com.mojang.serialization.DataResult.error(() -> "invalid volume UUID"); }
    }, value -> value.value().toString());
    public static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, VolumeReference> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buffer, ref) -> {
                buffer.writeUUID(ref.volumeId().value()); buffer.writeResourceLocation(ref.profileId().value()); buffer.writeVarLong(ref.generation());
            }, buffer -> new VolumeReference(new VolumeId(buffer.readUUID()), new ProfileId(buffer.readResourceLocation()), buffer.readVarLong()));
    public static final Codec<VolumeReference> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        ID_CODEC.fieldOf("volumeId").forGetter(VolumeReference::volumeId),
        ProfileId.CODEC.fieldOf("profileId").forGetter(VolumeReference::profileId),
        Codec.LONG.validate(value -> value >= 0
            ? com.mojang.serialization.DataResult.success(value)
            : com.mojang.serialization.DataResult.error(() -> "negative generation"))
            .fieldOf("generation").forGetter(VolumeReference::generation)
    ).apply(instance, VolumeReference::new));
    public VolumeReference {
        Objects.requireNonNull(volumeId); Objects.requireNonNull(profileId);
        if (generation < 0) throw new IllegalArgumentException("negative generation");
    }
}
