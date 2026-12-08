package cn.blockforge.zhizi.client;

import cn.blockforge.zhizi.search.PinyinSearch;
import com.ibm.icu.text.Transliterator;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;

/** Supplies search aliases without placing index text in player-visible tooltips. */
public final class PinyinItemSearch {
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATOR = Pattern.compile("[^a-z0-9]+");
    private static final ThreadLocal<Transliterator> PINYIN =
        ThreadLocal.withInitial(() -> Transliterator.getInstance("Han-Latin"));
    private static ResourceManager indexedResources;
    private static Language indexedLanguage;
    private static Map<String, List<String>> localizedNames = Map.of();
    private static final Map<String, Map<String, String>> chineseTranslations = new HashMap<>();

    private PinyinItemSearch() {}

    public static boolean matchesLabel(PinyinSearch.Query query, Component label) {
        return query.matches(label.getString()) || query.matches(chineseLabel(label));
    }

    private static String chineseLabel(Component label) {
        if (!(label.getContents() instanceof TranslatableContents translated)) return label.getString();
        String key = translated.getKey();
        int first = key.indexOf('.'), second = key.indexOf('.', first + 1);
        if (first < 0 || second < 0) return label.getString();
        String namespace = key.substring(first + 1, second);
        if (!ResourceLocation.isValidNamespace(namespace)) return label.getString();
        String format = translations(Minecraft.getInstance().getResourceManager(), namespace).get(key);
        if (format == null) return label.getString();
        var args = translated.getArgs().clone();
        for (int i = 0; i < args.length; i++) if (args[i] instanceof Component arg) args[i] = chineseLabel(arg);
        try {
            return String.format(Locale.ROOT, format, args);
        } catch (java.util.IllegalFormatException invalid) {
            return label.getString();
        }
    }

    public static List<String> itemAliases(ItemStack stack) {
        var namespace = BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace();
        if (!namespace.equals("zhizi")) {
            return List.of();
        }
        var names = new LinkedHashSet<>(names(Minecraft.getInstance().getResourceManager())
            .getOrDefault(stack.getDescriptionId(), List.of()));
        names.addAll(romanizations(stack.getHoverName().getString()));
        return List.copyOf(names);
    }

    public static List<String> romanizations(String text) {
        if (!HAN.matcher(text).find()) return List.of();
        String pinyin = Normalizer.normalize(PINYIN.get().transliterate(text), Normalizer.Form.NFD);
        pinyin = DIACRITICS.matcher(pinyin).replaceAll("").toLowerCase(Locale.ROOT);
        String[] syllables = SEPARATOR.split(pinyin.trim());
        var words = new ArrayList<String>(syllables.length);
        var initials = new StringBuilder(syllables.length);
        for (String syllable : syllables) {
            if (syllable.isEmpty()) continue;
            words.add(syllable);
            initials.append(syllable.charAt(0));
        }
        if (words.isEmpty()) return List.of();
        var result = new LinkedHashSet<String>();
        result.add(String.join("", words));
        result.add(String.join(" ", words));
        result.add(initials.toString());
        return List.copyOf(result);
    }

    private static synchronized Map<String, List<String>> names(ResourceManager resources) {
        var translations = translations(resources, "zhizi");
        if (!localizedNames.isEmpty()) return localizedNames;
        var aliases = new HashMap<String, List<String>>();
        translations.forEach((key, name) -> {
            if (key.startsWith("item.zhizi.") || key.startsWith("block.zhizi.")) aliases.put(key, romanizations(name));
        });
        localizedNames = Map.copyOf(aliases);
        return localizedNames;
    }

    private static synchronized Map<String, String> translations(ResourceManager resources, String namespace) {
        Language language = Language.getInstance();
        if (indexedResources != resources || indexedLanguage != language) {
            chineseTranslations.clear();
            localizedNames = Map.of();
            indexedResources = resources;
            indexedLanguage = language;
        }
        return chineseTranslations.computeIfAbsent(namespace, id -> {
            var names = new HashMap<String, String>();
            for (var resource : resources.getResourceStack(ResourceLocation.fromNamespaceAndPath(id, "lang/zh_cn.json"))) {
                try (var stream = resource.open()) {
                    Language.loadFromJson(stream, names::put);
                } catch (IOException | RuntimeException error) {
                    System.getLogger("zhizi.search").log(System.Logger.Level.WARNING,
                        "Unable to index Chinese names from " + resource.sourcePackId(), error);
                }
            }
            return Map.copyOf(names);
        });
    }
}
