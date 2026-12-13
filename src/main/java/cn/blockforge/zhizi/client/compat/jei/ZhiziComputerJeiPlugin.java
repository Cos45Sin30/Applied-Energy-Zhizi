package cn.blockforge.zhizi.client.compat.jei;

import cn.blockforge.zhizi.client.PinyinItemSearch;
import cn.blockforge.zhizi.compat.IntegrationItems;
import cn.blockforge.zhizi.client.screen.DispatcherManagementScreen;
import cn.blockforge.zhizi.memo.MemoScreen;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGuiProperties;
import cn.blockforge.zhizi.computer.books.*;
import cn.blockforge.zhizi.computer.payload.*;
import com.google.gson.*;
import java.util.*;
import mezz.jei.api.*;
import mezz.jei.api.ingredients.*;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.registration.*;
import mezz.jei.api.recipe.*;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.constants.VanillaTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.*;
import net.minecraft.core.registries.BuiltInRegistries;

/** JEI alone discovers this optional class. Ingredients are knowledge definitions, never book ItemStacks. */
@JeiPlugin
public final class ZhiziComputerJeiPlugin implements IModPlugin {
    public record KnowledgeRef(String id) { }
    public record InferencePage(String id,List<Input> inputs,String result,int compute,int ru,int ticks) { }
    public record Input(int position,String type) { }
    public static final IIngredientType<KnowledgeRef> KNOWLEDGE=new IIngredientType<>(){
        public Class<? extends KnowledgeRef> getIngredientClass(){return KnowledgeRef.class;}
        public String getUid(){return "zhizi:knowledge";}
    };
    public static final RecipeType<InferencePage> INFERENCE=RecipeType.create("zhizi","knowledge_inference",InferencePage.class);
    private static ZhiziComputerJeiPlugin active;
    private IJeiRuntime runtime;private long epoch=-1,lastRequest;private final PublicComputerDefinitionView.Assembler assembler=new PublicComputerDefinitionView.Assembler();
    private final Map<String,JsonObject> types=new LinkedHashMap<>();private List<KnowledgeRef> ingredients=List.of();private List<InferencePage> pages=List.of();
    private final Map<String,Optional<cn.blockforge.zhizi.computer.books.BookContracts.IconDescriptor>> icons=new HashMap<>();
    public static Optional<ZhiziComputerJeiPlugin> active(){return Optional.ofNullable(active);}
    public IJeiRuntime runtime(){return runtime;}
    public long definitionEpoch(){return epoch;}
    public List<InferencePage> recipes(){return List.copyOf(pages);}
    public List<KnowledgeRef> ingredients(){return List.copyOf(ingredients);}
    public Identifier getPluginUid(){return Identifier.parse("zhizi:computer_jei");}
    @Override public void registerIngredientAliases(IIngredientAliasRegistration registration) {
        var hidden = IntegrationItems.hiddenFromJei().stream().map(ItemStack::getItem).collect(java.util.stream.Collectors.toSet());
        for (var item : BuiltInRegistries.ITEM) {
            if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("zhizi")) continue;
            if (hidden.contains(item)) continue;
            var aliases = PinyinItemSearch.itemAliases(item.getDefaultInstance());
            if (item instanceof cn.blockforge.zhizi.item.KnowledgeBookItem book) {
                var terms = new ArrayList<>(aliases);
                terms.add(book.subjectLabel().getString());
                aliases = terms;
            }
            if (!aliases.isEmpty()) registration.addAliases(item, aliases);
        }
    }
    private Component title(KnowledgeRef ref){var t=types.get(ref.id());return t==null?Component.literal(ref.id()):Component.translatableWithFallback(t.get("name").getAsString(),t.has("fallback")?t.get("fallback").getAsString():t.get("name").getAsString());}
    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(DispatcherManagementScreen.class, new DispatcherGhostHandler());
        registration.addGuiScreenHandler(DispatcherManagementScreen.class, screen -> new IGuiProperties() {
            private final net.minecraft.client.renderer.Rect2i area = screen.panelArea();
            @Override public Class<DispatcherManagementScreen> screenClass() { return DispatcherManagementScreen.class; }
            @Override public int guiLeft() { return area.getX(); }
            @Override public int guiTop() { return area.getY(); }
            @Override public int guiXSize() { return area.getWidth(); }
            @Override public int guiYSize() { return area.getHeight(); }
            @Override public int screenWidth() { return screen.width; }
            @Override public int screenHeight() { return screen.height; }
        });
        registration.addGuiScreenHandler(MemoScreen.class, screen -> new IGuiProperties() {
            private final net.minecraft.client.renderer.Rect2i area = screen.panelArea();
            @Override public Class<MemoScreen> screenClass() { return MemoScreen.class; }
            @Override public int guiLeft() { return area.getX(); }
            @Override public int guiTop() { return area.getY(); }
            @Override public int guiXSize() { return area.getWidth(); }
            @Override public int guiYSize() { return area.getHeight(); }
            @Override public int screenWidth() { return screen.width; }
            @Override public int screenHeight() { return screen.height; }
        });
        registration.addGhostIngredientHandler(MemoScreen.class,
            new IGhostIngredientHandler<MemoScreen>() {
                @Override
                public <I> List<Target<I>> getTargetsTyped(MemoScreen screen,
                        mezz.jei.api.ingredients.ITypedIngredient<I> ingredient, boolean doStart) {
                    if (!screen.canSetIcon() || !(ingredient.getIngredient() instanceof ItemStack)) return List.of();
                    return List.of(new Target<>() {
                        @Override public net.minecraft.client.renderer.Rect2i getArea() { return screen.iconArea(); }
                        @Override public void accept(I value) {
                            if (value instanceof ItemStack stack) screen.setIcon(stack);
                        }
                    });
                }
                @Override public void onComplete() {}
            });
    }
    @Override public void registerIngredients(IModIngredientRegistration registration){registration.register(KNOWLEDGE,List.of(),new Helper(),new Renderer(),PublicKnowledgeIdCodec.CODEC.xmap(KnowledgeRef::new,KnowledgeRef::id));}
    @Override public void registerCategories(IRecipeCategoryRegistration registration){
        if (!IntegrationItems.knowledgeAvailable()) return;
        var gui=registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(new Category(gui.createDrawableItemStack(new ItemStack(
            BuiltInRegistries.ITEM.getValue(Identifier.parse("zhizi:overclock_inference"))))));
    }
    @Override public void registerRecipeCatalysts(IRecipeCatalystRegistration registration){
        if (IntegrationItems.knowledgeAvailable())
            registration.addRecipeCatalysts(INFERENCE,BuiltInRegistries.ITEM.getValue(Identifier.parse("zhizi:overclock_inference")));
    }
    @Override public void onRuntimeAvailable(IJeiRuntime r){
        var hidden = IntegrationItems.hiddenFromJei();
        if (!hidden.isEmpty()) r.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hidden);
        if (IntegrationItems.knowledgeAvailable()) {
            runtime=r;active=this;epoch=-1;lastRequest=0;types.clear();pages=List.of();ingredients=List.of();icons.clear();assembler.clear();
            PublicComputerDefinitionsPayloads.receiveWith(this::receive);
            PublicDefinitionClientEvents.updateWith(this::poll);
            poll();
        }
    }
    @Override public void onRuntimeUnavailable(){PublicDefinitionClientEvents.updateWith(()->{});PublicComputerDefinitionsPayloads.receiveWith(p->{});assembler.clear();icons.clear();types.clear();pages=List.of();ingredients=List.of();runtime=null;if(active==this)active=null;}
    private void poll(){var client=Minecraft.getInstance();if(runtime==null||client.level==null||client.getConnection()==null)return;long now=System.nanoTime();if(lastRequest==0||now-lastRequest>=5_000_000_000L){lastRequest=now;PublicComputerDefinitionsPayloads.request(epoch);}}
    private void receive(PublicComputerDefinitionsPayloads.Page p){if(runtime==null||Minecraft.getInstance().level==null||p.epoch()<epoch)return;try{assembler.accept(p.generation(),p.epoch(),p.index(),p.count(),p.body()).ifPresent(this::install);}catch(RuntimeException invalid){assembler.clear();System.getLogger("zhizi.jei").log(System.Logger.Level.WARNING,"Rejected public definition page: "+invalid.getMessage());}}
    private void install(PublicComputerDefinitionView.Snapshot snapshot){
        var newTypes=new LinkedHashMap<String,JsonObject>();snapshot.types().forEach(t->newTypes.put(t.get("id").getAsString(),t.deepCopy()));
        var nextPages=new ArrayList<InferencePage>();for(var row:snapshot.recipes()){var inputs=new ArrayList<Input>();for(var element:row.getAsJsonArray("inputs")){var in=element.getAsJsonObject();inputs.add(new Input(in.get("position").getAsInt(),in.get("type").getAsString()));}nextPages.add(new InferencePage(row.get("id").getAsString(),List.copyOf(inputs),row.get("result").getAsString(),row.get("cpu").getAsInt(),row.get("ru").getAsInt(),row.get("ticks").getAsInt()));}
        if(!pages.isEmpty())runtime.getRecipeManager().hideRecipes(INFERENCE,pages);
        if(!ingredients.isEmpty())runtime.getIngredientManager().removeIngredientsAtRuntime(KNOWLEDGE,ingredients);
        types.clear();types.putAll(newTypes);icons.clear();pages=List.copyOf(nextPages);ingredients=types.keySet().stream().map(KnowledgeRef::new).toList();epoch=snapshot.epoch();
        if(!ingredients.isEmpty())runtime.getIngredientManager().addIngredientsAtRuntime(KNOWLEDGE,ingredients);
        if(!pages.isEmpty())runtime.getRecipeManager().addRecipes(INFERENCE,pages);
        System.getLogger("zhizi.jei").log(System.Logger.Level.INFO,"Public knowledge definitions ready: types="+ingredients.size()+", recipes="+pages.size()+", epoch="+epoch);
    }
    private Optional<cn.blockforge.zhizi.computer.books.BookContracts.IconDescriptor> icon(KnowledgeRef ref){
        if(icons.containsKey(ref.id()))return icons.get(ref.id());var row=types.get(ref.id());if(row==null||!row.has("model"))return Optional.empty();
        try{
            var crop=new BookCatalogParser.Crop(row.get("x").getAsInt(),row.get("y").getAsInt(),row.get("w").getAsInt(),row.get("h").getAsInt());
            var view=ModelCoverMotifResolver.resolveModel(row.get("model").getAsString(),row.get("field").getAsString(),crop,row.get("size").getAsInt(),key->{try{var resource=Minecraft.getInstance().getResourceManager().getResource(Identifier.parse(key));if(resource.isEmpty())return Optional.empty();try(var in=resource.get().open()){byte[] bytes=in.readNBytes(65537);return bytes.length>65536?Optional.empty():Optional.of(bytes);}}catch(java.io.IOException bad){return Optional.empty();}});
            var texture=Identifier.parse(view.texture());var actual=Identifier.fromNamespaceAndPath(texture.getNamespace(),"textures/"+texture.getPath()+".png");
            if(Minecraft.getInstance().getResourceManager().getResource(actual).isEmpty())throw new IllegalArgumentException("missing texture");
            var result=Optional.of(new cn.blockforge.zhizi.computer.books.BookContracts.IconDescriptor(actual,new cn.blockforge.zhizi.computer.books.BookContracts.Crop(crop.x(),crop.y(),crop.width(),crop.height()),Optional.empty(),epoch,view.size(),view.size()));icons.put(ref.id(),result);return result;
        }catch(RuntimeException bad){icons.put(ref.id(),Optional.empty());return Optional.empty();}
    }
    private final class Helper implements IIngredientHelper<KnowledgeRef>{
        public IIngredientType<KnowledgeRef> getIngredientType(){return KNOWLEDGE;}
        public String getDisplayName(KnowledgeRef value){return title(value).getString();}
        public String getUid(KnowledgeRef value,UidContext context){return value.id();}
        public Identifier getIdentifier(KnowledgeRef value){return Identifier.parse(value.id());}
        public KnowledgeRef copyIngredient(KnowledgeRef value){return value;}
        public ItemStack getCheatItemStack(KnowledgeRef value){return ItemStack.EMPTY;}
        public String getErrorInfo(KnowledgeRef value){return "KnowledgeDefinition["+value.id()+"]";}
    }
    private final class Renderer implements IIngredientRenderer<KnowledgeRef>{
        public void render(GuiGraphicsExtractor graphics,KnowledgeRef value){var icon=icon(value);if(icon.isPresent()){var v=icon.get();var c=v.motifCrop();graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, v.texture(),0,0,(float)c.x(),(float)c.y(),16,16,c.width(),c.height(),v.textureWidth(),v.textureHeight());}else{graphics.fill(1,1,15,15,0xff8353ac);graphics.text(Minecraft.getInstance().font,"D",4,3,0xffffffff,false);}}
        public List<Component> getTooltip(KnowledgeRef value,TooltipFlag flags){return List.of(title(value),Component.translatableWithFallback("jei.zhizi.definition","Knowledge definition; does not indicate ownership"),Component.literal(value.id()));}
    }
    private final class Category implements IRecipeCategory<InferencePage>{
        private final IDrawable icon;Category(IDrawable icon){this.icon=icon;}
        public RecipeType<InferencePage> getRecipeType(){return INFERENCE;}
        public Component getTitle(){return Component.translatableWithFallback("jei.zhizi.inference","Knowledge Inference");}
        public IDrawable getIcon(){return icon;}
        public int getWidth(){return 170;}public int getHeight(){return 110;}
        public Identifier getRegistryName(InferencePage r){return Identifier.parse(r.id());}
        public List<Identifier> getSourceRecipeIds(InferencePage r){return List.of();}
        public void setRecipe(IRecipeLayoutBuilder builder,InferencePage r,IFocusGroup focuses){for(var in:r.inputs())builder.addInputSlot(6+in.position()%3*18,5+in.position()/3*18).setStandardSlotBackground().addIngredient(KNOWLEDGE,new KnowledgeRef(in.type()));builder.addOutputSlot(125,23).setStandardSlotBackground().addIngredient(KNOWLEDGE,new KnowledgeRef(r.result()));}
        public void draw(InferencePage r,IRecipeSlotsView slots,GuiGraphicsExtractor g,double mx,double my){var f=Minecraft.getInstance().font;g.text(f,"→",84,28,0xff434052,false);g.text(f,"CPU ≥ "+r.compute(),6,65,0xff434052,false);g.text(f,"RU "+r.ru()+" · "+r.ticks()+" ticks",6,80,0xff434052,false);g.text(f,Component.translatableWithFallback("jei.zhizi.infinite","Data references are not consumed"),6,96,0xff434052,false);}
    }
}
