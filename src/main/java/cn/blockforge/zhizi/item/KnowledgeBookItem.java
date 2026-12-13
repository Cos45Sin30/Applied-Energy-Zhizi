package cn.blockforge.zhizi.item;

import cn.blockforge.zhizi.computer.books.BookCatalogParser;
import cn.blockforge.zhizi.computer.books.CatalogBookProvider;
import java.io.IOException;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

public final class KnowledgeBookItem extends Item {
    public static final List<BookCatalogParser.Descriptor> BOOKS = loadBooks();

    private final BookCatalogParser.Descriptor book;

    public KnowledgeBookItem(BookCatalogParser.Descriptor book) {
        super(cn.blockforge.zhizi.registry.ZhiziRegistries.itemProperties(
            net.minecraft.resources.Identifier.parse(book.item()).getPath()).stacksTo(16));
        this.book = book;
    }

    private static List<BookCatalogParser.Descriptor> loadBooks() {
        try {
            var adapter = BookCatalogParser.adapter(resource("/data/zhizi/computer/book_adapters/zhizi.json"));
            var sources = CatalogBookProvider.zhiziSources();
            var catalog = BookCatalogParser.parse(adapter,
                sources.read(net.minecraft.resources.Identifier.parse(adapter.catalog())).orElseThrow(),
                sources.read(net.minecraft.resources.Identifier.parse(adapter.assets())).orElseThrow(), id -> true);
            return catalog.books().values().stream().sorted(java.util.Comparator.comparing(BookCatalogParser.Descriptor::item)).toList();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read Zhizi book catalog", failure);
        }
    }

    private static byte[] resource(String path) throws IOException {
        try (var stream = KnowledgeBookItem.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException(path);
            return stream.readAllBytes();
        }
    }

    public record SubjectBadge(Component label, int background) implements TooltipComponent {}

    public Component subjectLabel() {
        return Component.translatable("tooltip.zhizi.book." + book.subject().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public java.util.Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        boolean information = book.subject().equals("INFORMATION_THEORY");
        return java.util.Optional.of(new SubjectBadge(subjectLabel(),
            information ? 0xFF0B5339 : 0xFF693C90));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
            java.util.function.Consumer<Component> tooltip, TooltipFlag flag) {
        String prefix = book.nameKey() + ".";
        tooltip.accept(Component.translatable(prefix + "epigraph").withStyle(ChatFormatting.WHITE));
        tooltip.accept(Component.translatable("tooltip.zhizi.book.attribution",
            Component.translatable(prefix + "author")).withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.translatable(prefix + "summary").withStyle(ChatFormatting.GRAY));
        if (book.series().equals("cryptography_solution"))
            tooltip.accept(Component.translatable("tooltip.zhizi.book.solution").withStyle(ChatFormatting.DARK_GRAY));
    }
}
