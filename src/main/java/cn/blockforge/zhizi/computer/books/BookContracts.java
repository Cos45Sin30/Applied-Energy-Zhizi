package cn.blockforge.zhizi.computer.books;

import cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import java.util.*;
import net.minecraft.resources.Identifier;

/** Adapter contracts. C2 supplies mod-file access, registry checks and component normalization. */
public final class BookContracts {
    private BookContracts() {}
    public record BookDescriptor(Identifier itemId, DataTypeId typeId, String nameKey,
            String subject, String tier, String series, Identifier motifSource, Identifier componentPolicy,
            String fallbackTitle, Crop motifCrop, int coverSize, String coverTextureField) {
        public BookDescriptor(Identifier itemId, DataTypeId typeId, String nameKey, String subject,
                String tier, String series, Identifier motifSource, Identifier componentPolicy) {
            this(itemId, typeId, nameKey, subject, tier, series, motifSource, componentPolicy,
                    nameKey, new Crop(12,12,40,40), 64, "cover");
        }
    }
    public record DescriptorSnapshot(long epoch, Map<Identifier, BookDescriptor> byItem, List<String> diagnostics) {
        public DescriptorSnapshot { byItem = Map.copyOf(byItem); diagnostics = List.copyOf(diagnostics); }
    }
    public record BookStackSnapshot(Identifier itemId, String componentFingerprint) {}
    public record BookResolution(ResultCode code, Optional<BookDescriptor> descriptor, String fingerprint) {}
    public interface SourceView { Optional<byte[]> read(Identifier source); }
    public interface RegistryView { boolean containsItem(Identifier item); }
    public interface BookDescriptorProvider { DescriptorSnapshot load(SourceView sources, RegistryView registry); }
    public interface BookResolver { BookResolution resolve(BookStackSnapshot stack, DescriptorSnapshot descriptors); }
    public record Crop(int x, int y, int width, int height) {}
    public record IconDescriptor(Identifier texture, Crop motifCrop, Optional<Identifier> mask, long epoch,
            int textureWidth, int textureHeight) {
        public IconDescriptor(Identifier texture, Crop crop, Optional<Identifier> mask, long epoch) { this(texture,crop,mask,epoch,64,64); }
    }
    public interface ResourceView { Optional<byte[]> read(Identifier source); }
    public interface CoverMotifResolver { Result<IconDescriptor> resolve(BookDescriptor descriptor, ResourceView resources); }
}
