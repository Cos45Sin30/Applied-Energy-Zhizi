package cn.blockforge.zhizi.client.computer;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.core.ComputerComposition;
import cn.blockforge.zhizi.computer.core.TypedDocumentCodec;
import cn.blockforge.zhizi.computer.menu.*;
import cn.blockforge.zhizi.computer.payload.ComputerPayloads;
import com.google.gson.*;
import java.util.*;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;

/** Real menu widgets. Wire commands carry typed scalars and owned references, never item stacks or source code. */
public final class ComputerScreen extends AbstractContainerScreen<ComputerMenu> {
    private static long requestSequence;
    private ComputerDraftModel editor=new ComputerDraftModel();private final ComputerMotifCache motifs=new ComputerMotifCache();
    private final ComputerSaveJournal saves=new ComputerSaveJournal();private ComputerSaveJournal.Route documentRoute;
    private final Map<String,AbstractWidget> widgets=new LinkedHashMap<>();private final List<AbstractWidget> networkButtons=new ArrayList<>();

    private final Map<String, ProgrammingDraft> programmingDrafts = new HashMap<>();
    private JsonObject[] programming = new JsonObject[ComputerComposition.CELL_COUNT];
    private record ProgrammingDraft(ComputerDraftModel model, ComputerSaveJournal.Route route, JsonObject[] inputs) {}

    private final ComputerCatalogView catalog = new ComputerCatalogView();
    private JsonObject snapshot=new JsonObject(),selected;
    private String search="",status="",pendingCommand="",selectedTask="";
    private long view,pendingRequest=-1,pendingAt,sentEditorVersion;
    private int recipeScroll,activeGhost=4;
    private record TerminalView(String host, String query, int row, String selection, int recipeRow, String task) {}
    private static final Map<java.util.UUID, TerminalView> LAST_VIEWS = new LinkedHashMap<>();
    private TerminalView resumeView;
    private boolean restoreRequested;
    private boolean editing, dragCatalogScrollbar, catalogNeedsRead, catalogPress;
    private int catalogThumbGrab, recipePageDirection;
    private DataDrag dataDrag;
    private record DataDrag(JsonObject row, String host, long selection, long draft) {}
    private static final Identifier AE_TERMINAL=Identifier.parse("ae2:textures/guis/terminal.png");
    private static final int INK=0xff303030,MUTED=0xff505050;
    private final List<Paint> labels=new ArrayList<>();
    private final Map<AbstractWidget,ActionIcon> actionIcons=new LinkedHashMap<>();
    private enum ActionIcon { SEARCH, HOST, OPEN, PREVIEW, START, STOP }
    private record Paint(String text,int x,int y,int color,int max){}
    private boolean terminal(){return menu.openData().kind().exposesCatalog();}
    private boolean inference(){return menu.openData().kind()==ComputerMachineKind.OVERCLOCK_INFERENCE;}
    private int catalogColumns(){return inference()?ComputerUiLayout.INFERENCE_COLUMNS:ComputerUiLayout.DISPLAY_COLUMNS;}
    private int catalogRows(){return inference()?ComputerUiLayout.INFERENCE_ROWS:ComputerUiLayout.DISPLAY_ROWS;}
    private int catalogX(int cell){return leftPos+ComputerUiLayout.dataX(cell,catalogColumns());}
    private int catalogY(int cell){return topPos+ComputerUiLayout.dataY(cell,catalogColumns());}
    private int catalogHeight(){return catalogRows()*ComputerUiLayout.SLOT;}
    private int catalogScrollX(){return leftPos+ComputerUiLayout.scrollX(catalogColumns());}
    private void dimensions(){inventoryLabelX=8;inventoryLabelY=terminal()?ComputerUiLayout.INVENTORY_LABEL_Y:130;}
    public ComputerScreen(ComputerMenu menu,Inventory inventory,Component title){
        super(menu, inventory, title,
            menu.openData().kind().exposesCatalog() ? ComputerUiLayout.TERMINAL_WIDTH : ComputerUiLayout.MACHINE_WIDTH,
            menu.openData().kind().exposesCatalog() ? ComputerUiLayout.HEIGHT : ComputerUiLayout.MACHINE_HEIGHT);
        dimensions();
        resumeView = LAST_VIEWS.get(menu.openData().instance());
        if (resumeView != null) search = resumeView.query();
    }

    @Override public void removed() {
        if (terminal() && !value("host").isEmpty()) {
            LAST_VIEWS.put(menu.openData().instance(), new TerminalView(value("host"), search, catalog.row(),
                selected == null ? "" : selected.get("type").getAsString(), recipeScroll, selectedTask));
            if (LAST_VIEWS.size() > 128) LAST_VIEWS.remove(LAST_VIEWS.keySet().iterator().next());
        }
        super.removed();
    }
    public AbstractWidget widget(String id){return widgets.get(id);}
    public boolean requestPending(){return waiting();}
    public String statusCode(){return status;}
    public JsonObject snapshot(){return snapshot.deepCopy();}
    public Optional<String> catalogType(int cell) {
        if(cell<0||cell>=catalogColumns()*catalogRows())return Optional.empty();
        return Optional.ofNullable(catalog.at(cell,catalogColumns())).map(row->row.get("type").getAsString());
    }
    public Optional<String> recipeChoice(int row) {
        var recipes = recipes();
        int index = recipeScroll + row;
        return index < recipes.size() ? Optional.of(recipes.get(index).getAsString()) : Optional.empty();
    }
    public ComputerDraftModel editorModel(){return editor;}
    public Optional<ComputerSaveJournal.Intent> saveIntent(){return saves.intent();}
    public static void installInbox(){ComputerPayloads.installClientReply(reply->{var c=Minecraft.getInstance();if(cn.blockforge.zhizi.client.ClientScreens.current(c) instanceof ComputerScreen screen)screen.receive(reply);});}
    private Component text(String key,String fallback){return Component.translatable("menu.zhizi.computer."+key);}
    private String tr(String key,Object...args){return Component.translatable("menu.zhizi.computer."+key,args).getString();}
    private String translatedCode(String raw){if(raw==null||raw.isBlank())return tr("state.unknown");int split=raw.indexOf(':');String code=(split<0?raw:raw.substring(0,split)).trim();String translated=codeText(code);if(split<0)return translated;String detail=raw.substring(split+1).trim();String detailKey="menu.zhizi.computer.state."+detail.toLowerCase(Locale.ROOT);String detailText=Component.translatable(detailKey).getString();return detailText.equals(detailKey)?translated:translated+" · "+detailText;}
    private String codeText(String code){for(String prefix:List.of("RANGE_","NUMBER_","INTEGER_","STRING_","ARRAY_"))if(code.startsWith(prefix)){String field=code.substring(prefix.length());String key="menu.zhizi.computer.field."+field;String name=Component.translatable(key).getString();return tr(prefix.equals("RANGE_")?"field_range":"field_invalid",name.equals(key)?tr("field_value"):name);}String key="menu.zhizi.computer.state."+code.toLowerCase(Locale.ROOT);String translated=Component.translatable(key).getString();return translated.equals(key)?tr("state.validation_error"):translated;}
    private boolean waiting(){return pendingRequest>=0;}
    private long number(String key){return snapshot.has(key)?snapshot.get(key).getAsLong():0;}
    private String value(String key){return snapshot.has(key)?snapshot.get(key).getAsString():"";}
    private int right(){return leftPos+8;}
    private int contentWidth(){return (terminal()?ComputerUiLayout.MAIN_WIDTH:imageWidth)-16;}
    private Button button(String id,Component label,int x,int y,int w,Runnable action,boolean network){
        return button(id,label,label,x,y,w,action,network);
    }
    private Button button(String id,Component label,Component narration,int x,int y,int w,Runnable action,boolean network){
        var builder=Button.builder(label,pressed->{
            try{action.run();}
            catch(RuntimeException bad){status=bad.getMessage()==null?"INVALID_FIELD":bad.getMessage();}
        }).bounds(x,y,w,18);
        if(narration!=label)builder.createNarration(ignored->Component.translatable("gui.narrate.button",narration));
        var button=builder.build();
        widgets.put(id,button);
        addRenderableWidget(button);
        if(network){networkButtons.add(button);button.active=!waiting();}
        return button;
    }
    private void label(String text,int x,int y,int color,int max){labels.add(new Paint(text,x,y,color,max));}
    @Override protected void init(){
        dimensions();
        super.init();

        dataDrag=null;
        catalogPress=false;
        dragCatalogScrollbar=false;
        if(terminal()&&!inference()&&editor.document()==null&&!waiting())newDocument("SOFTWARE");
        else rebuild();
        if(snapshot.size()==0&&!waiting())send(ComputerWire.command("refresh"));
    }
    private void lock(){
        networkButtons.forEach(widget->widget.active=!waiting());
        var output=widgets.get("editor_save");
        if(output!=null)output.active=!waiting()&&canCompose();
        if(widgets.get("document_name") instanceof EditBox name)name.setEditable(!saves.unresolved());
    }
    private ComputerSaveJournal.Route currentRoute(){
        if(!value("network").equals("OK")||value("domain").isEmpty())throw new IllegalStateException("WAIT_FOR_REFRESH");
        return new ComputerSaveJournal.Route(UUID.fromString(value("domain")),UUID.fromString(value("host")),number("selection"));
    }
    private boolean sameDocumentHost(ComputerSaveJournal.Route route){return documentRoute==null||documentRoute.domain().equals(route.domain())&&documentRoute.host().equals(route.host());}
    private void saveEditor(){
        if(waiting())return;
        if(!saves.unresolved()){
            var route=currentRoute();if(!sameDocumentHost(route))throw new IllegalStateException("SAVE_ROUTE_CHANGED");
            saves.prepare(editor.document(),editor.entryRevision(),editor.version(),route);documentRoute=route;
        }
        if(!saves.routeMatches(currentRoute()))throw new IllegalStateException("SAVE_ROUTE_CHANGED");
        send(saves.command());
    }
    public void send(JsonObject command){if(waiting())return;try{
        byte[] body=ComputerJson.bytes(command,16000);ComputerWire.decode(body);String operation=command.get("command").getAsString();
        if(operation.equals("save")&&(!saves.commandMatches(command)||!saves.routeMatches(currentRoute())))throw new IllegalArgumentException("SAVE_INTENT_REQUIRED");
        if(operation.equals("select_host")&&saves.unresolved()&&!command.get("host").getAsString().equals(saves.intent().orElseThrow().route().host().toString()))throw new IllegalArgumentException("RECONCILE_SAVE_BEFORE_HOST_CHANGE");
        pendingCommand=operation;sentEditorVersion=operation.equals("save")?saves.intent().orElseThrow().editorVersion():editor.version();pendingRequest=++requestSequence;view++;pendingAt=Util.getMillis();
        if(operation.equals("save"))saves.attempt(view,pendingRequest);
        ComputerPayloads.send(new ComputerPayloads.Request(menu.containerId,menu.openData().nonce(),view,pendingRequest,number("revision"),body));status="PENDING";lock();
    }catch(RuntimeException bad){pendingRequest=-1;if(saves.unresolved())saves.timeout();status=bad.getMessage()==null?"INVALID_COMMAND":bad.getMessage();lock();}}
    public void receive(ComputerPayloads.Reply reply){var w=menu.openData();
        if(minecraft==null||minecraft.player==null||minecraft.player.containerMenu!=menu
            ||!ComputerSessionBudget.accepts(menu.containerId,w.nonce(),w.registration(),w.instance(),reply.view(),reply.requestId(),reply.containerId(),reply.nonce(),reply.registration(),reply.instance(),reply.view(),reply.requestId()))return;
        boolean active=waiting()&&view==reply.view()&&pendingRequest==reply.requestId();
        boolean saved=saves.matchesAttempt(reply.view(),reply.requestId());if(!active&&!saved)return;
        String command=saved?"save":pendingCommand;long savedVersion=saved?saves.intent().orElseThrow().editorVersion():sentEditorVersion;
        if(active)pendingRequest=-1;boolean reconciled=false;status=reply.code().name();
        try{var incoming=ComputerJson.parse(reply.body(),24576);
            boolean sameHost=incoming.has("domain")&&incoming.has("host")&&incoming.get("domain").getAsString().equals(value("domain"))&&incoming.get("host").getAsString().equals(value("host"));
            boolean merge=active||!waiting()&&sameHost&&incoming.has("revision")&&incoming.get("revision").getAsLong()>=number("revision");
            if(merge&&incoming.size()>0){
                if(incoming.has("network")&&!incoming.get("network").getAsString().equals("OK")||incoming.has("host")&&!incoming.get("host").getAsString().equals(value("host"))){
                    catalog.clear();
                    selected=null;
                    selectedTask="";
                    dataDrag=null;
                    recipeScroll=0;
                    catalogNeedsRead=false;
                    for (String key : List.of("rows","catalogSize","catalogOffset","catalogSearch","next","pageCode",
                            "tasks","preview","recipes","draft","draftRows","draftRevision","recipe","moreRecipes")) snapshot.remove(key);
                }
                if(incoming.has("recipes")&&!incoming.has("moreRecipes"))snapshot.remove("moreRecipes");
                for(var entry:incoming.entrySet())snapshot.add(entry.getKey(),entry.getValue());
                if(incoming.has("catalogSize")){
                    if(catalog.accept(incoming,catalogColumns(),catalogRows())){selected=null;dataDrag=null;}
                    catalogNeedsRead = !incoming.getAsJsonArray("rows").isEmpty();
                    if (resumeView != null && value("host").equals(resumeView.host())) {
                        if (catalog.search().equals(resumeView.query())) {
                            catalog.moveTo(resumeView.row(), catalogColumns(), catalogRows());
                            selectedTask = resumeView.task();
                            recipeScroll = Math.min(resumeView.recipeRow(), maxRecipeScroll());
                            if (!resumeView.selection().isEmpty()) {
                                for (var row : incoming.getAsJsonArray("rows")) {
                                    if (row.getAsJsonObject().get("type").getAsString().equals(resumeView.selection()))
                                        selected = row.getAsJsonObject();
                                }
                            }
                            if (selected != null || resumeView.selection().isEmpty()
                                || catalog.missingCursor(catalogColumns(), catalogRows()).isEmpty()) resumeView = null;
                        } else if (!restoreRequested) {
                            restoreRequested = true;
                            readCatalog(resumeView.query(), "");
                        }
                    }
                }
                if(command.equals("recipes")&&incoming.has("recipes")){
                    recipeScroll=recipePageDirection<0?maxRecipeScroll():0;
                    recipePageDirection=0;
                }
            }
            if(saved){
                if(reply.code()==ResultCode.OK||reply.code()==ResultCode.ALREADY_OWNED){
                    if(!incoming.has("document"))throw new IllegalArgumentException("SAVE_ACK_MISSING");
                    reconciled=saves.committed(incoming.getAsJsonObject("document"),editor);
                    if(!reconciled)throw new IllegalArgumentException("SAVE_ACK_MISMATCH");
                    editing=true;if(!editor.dirty())Arrays.fill(programming,null);
                    // An older successful ACK can settle a retry; keep that transport pending until its final reply.
                    if(waiting()&&pendingCommand.equals("save"))pendingCommand="save_reconciled";
                    status="SAVE_RECONCILED";
                }else{
                    boolean definitive=saves.refusal(incoming.has("saveOutcome")?incoming.getAsJsonObject("saveOutcome"):null,reply.view(),reply.requestId());
                    if(definitive)status=reply.code().name()+": "+incoming.getAsJsonObject("saveOutcome").get("reason").getAsString();
                    else {saves.timeout();status="SAVE_RETRY_REQUIRED: "+reply.code().name();}
                }
            }else if(command.equals("read_document")&&incoming.has("document")&&reply.code()==ResultCode.OK){
                if(editor.receive(incoming.getAsJsonObject("document"),sentEditorVersion,true)){documentRoute=currentRoute();editing=true;Arrays.fill(programming,null);}
            }
            else if(command.equals("compose")&&reply.code()==ResultCode.OK&&incoming.has("document")){
                if(editor.acceptComposition(incoming.getAsJsonObject("document"),sentEditorVersion))saveEditor();
                else status="COMPOSITION_DRAFT_CHANGED";
            }
        }catch(RuntimeException bad){if(saved)saves.timeout();status=bad.getMessage()==null?"INVALID_REPLY":bad.getMessage();}
        rebuild();
    }
    @Override protected void containerTick(){
        if(waiting()&&Util.getMillis()-pendingAt>2500){
            if(pendingCommand.equals("save")){saves.timeout();status="SAVE_RETRY_REQUIRED";}else status=pendingCommand.equals("save_reconciled")?"SAVE_RECONCILED":"REQUEST_TIMEOUT";
            pendingRequest=-1;recipePageDirection=0;lock();
        }
        if (!waiting() && catalogNeedsRead) {
            catalogNeedsRead = false;
            String cursor = catalog.missingCursor(catalogColumns(),catalogRows());
            if(!cursor.isEmpty())readCatalog(catalog.search(),cursor);
        }
    }
    private Button iconAction(String id,String key,int x,int y,int height,ActionIcon icon,Runnable action){
        var caption=text(key,id);
        var control=button(id,Component.empty(),caption,x,y,18,action,true);
        control.setHeight(height);
        control.setTooltip(Tooltip.create(caption));
        actionIcons.put(control,icon);
        return control;
    }
    private Button compact(String id,Component text,int x,int y,int width,Runnable action,boolean network){var b=button(id,text,x,y,width,action,network);b.setHeight(12);return b;}
    private void readCatalog(String query, String cursor) {
        var command=ComputerWire.command("page");
        command.addProperty("search",query);
        command.addProperty("cursor",cursor);
        command.addProperty("limit",28);
        send(command);
    }
    private void rebuild(){
        if(font==null)return;
        String focusId=null;int focusCursor=0;for(var entry:widgets.entrySet())if(entry.getValue()==getFocused()){focusId=entry.getKey();if(entry.getValue() instanceof EditBox box)focusCursor=box.getCursorPosition();break;}
        clearWidgets();widgets.clear();networkButtons.clear();labels.clear();actionIcons.clear();
        compact("refresh",Component.literal("↻"),leftPos+imageWidth-30,topPos+2,12,()->send(ComputerWire.command("refresh")),true).setTooltip(Tooltip.create(text("refresh","Refresh")));
        compact("close",Component.literal("×"),leftPos+imageWidth-15,topPos+2,12,this::onClose,false);
        if(!terminal()){buildMachine();return;}
        buildCatalog();buildHardware();buildTasks();
        if(inference())buildInference();
        else {buildModeBar();if(editing&&editor.document()!=null)buildEditor();}
        if(focusId!=null&&widgets.get(focusId) instanceof EditBox box){setFocused(box);box.setFocused(true);box.setCursorPosition(Math.min(focusCursor,box.getValue().length()));}
    }
    private void selectHost(){var hosts=snapshot.has("hosts")?snapshot.getAsJsonArray("hosts"):new JsonArray();if(hosts.isEmpty())throw new IllegalArgumentException("NO_HOST");String current=value("host");int idx=0;for(int i=0;i<hosts.size();i++)if(hosts.get(i).getAsString().equals(current))idx=(i+1)%hosts.size();var o=ComputerWire.command("select_host");o.addProperty("host",saves.unresolved()?saves.intent().orElseThrow().route().host().toString():hosts.get(idx).getAsString());o.addProperty("selection",number("selection"));send(o);}
    private void buildHardware(){int x=leftPos+ComputerUiLayout.SIDEBAR_X,w=ComputerUiLayout.SIDEBAR_WIDTH;iconAction("select_host","host",x,topPos+18,12,ActionIcon.HOST,this::selectHost).setTooltip(Tooltip.create(Component.literal(tr("host_detail",value("host")))));String[] lines={tr("cpu",number("cpu")),tr("memory",number("ruUsed"),number("ruMax")),tr("types",number("typesUsed"),number("typesMax")),tr("host_short",value("host").isEmpty()?tr("state.no_host"):value("host").substring(0,Math.min(8,value("host").length())))};for(int i=0;i<lines.length;i++)label(lines[i],x,topPos+34+i*12,INK,w);}
    private void buildMachine(){var kind=menu.openData().kind();if(kind==ComputerMachineKind.BOOK_INGESTOR){iconAction("select_host","host",right(),topPos+18,12,ActionIcon.HOST,this::selectHost).setTooltip(Tooltip.create(Component.literal(tr("host_detail",value("host")))));label(tr("host_short",value("host").isEmpty()?tr("state.no_host"):value("host").substring(0,8)),leftPos+31,topPos+20,INK,120);label(tr("input"),leftPos+8,topPos+56,INK,34);label(tr("return"),leftPos+44,topPos+56,INK,70);label(tr("return_take_only"),right(),topPos+70,MUTED,contentWidth());label(tr("ingest",translatedCode(value("ingest"))),right(),topPos+84,INK,contentWidth());return;}
        if(kind.fixedHardware()){String stage=kind.stage().orElseThrow().name();String[] names={"cpu","disk","ram","gpu","sound","fan"};for(int i=0;i<names.length;i++)label(tr("hardware_locked",tr("hardware."+names[i]),stage),right(),topPos+30+i*12,INK,contentWidth());}
        else {String[] names={"cpu","disk","disk","ram","ram","gpu","sound","fan","fan"};for(int i=0;i<names.length;i++)label((i+1)+" "+tr("hardware."+names[i]),leftPos+70,topPos+34+i*9,INK,imageWidth-78);}}
    private String rowName(JsonObject row){return row.has("fallback")?Component.translatableWithFallback(row.get("name").getAsString(),row.get("fallback").getAsString()).getString():Component.translatableWithFallback(row.get("name").getAsString(),row.get("name").getAsString()).getString();}
    private void buildCatalog(){
        var field=new EditBox(font,right(),topPos+18,155,18,text("search","Search"));
        field.setMaxLength(128);
        field.setValue(search);
        field.setResponder(value->search=value);
        widgets.put("catalog_search",field);
        addRenderableWidget(field);
        iconAction("catalog_search_submit","search",leftPos+167,topPos+18,18,ActionIcon.SEARCH,()->{
            moveCatalog(0);
            readCatalog(search,"");
        });
        for(int cell=0;cell<catalogColumns()*catalogRows();cell++){
            int index=cell;
            button("catalog_row_"+index,Component.empty(),catalogX(index),catalogY(index),18,()->{},false);
        }
        updateCatalogWidgets();
    }
    private void updateCatalogWidgets(){
        for(int cell=0;cell<catalogColumns()*catalogRows();cell++){
            var widget=widgets.get("catalog_row_"+cell);
            if(widget!=null)widget.active=catalog.at(cell,catalogColumns())!=null;
        }
    }
    private JsonObject selectedRef(){
        if(selected==null)throw new IllegalArgumentException("SELECT_DATA");
        return reference(selected);
    }
    private JsonObject reference(JsonObject row){
        var result=new JsonObject();
        result.add("type",row.get("type"));
        result.add("revision",row.get("revision"));
        return result;
    }
    private void setRef(int pos,JsonObject row,long revision){
        var command=ComputerWire.command(row==null?"clear_ref":"set_ref");
        command.addProperty("position",pos);
        command.addProperty("draft",revision);
        if(row!=null)command.add("ref",reference(row));
        send(command);
    }
    private int gx(int index){return leftPos+ComputerUiLayout.ghostX(index);}private int gy(int index){return topPos+ComputerUiLayout.ghostY(index);}
    private void startInference(){var o=ComputerWire.command("start_inference");o.addProperty("draft",number("draftRevision"));o.addProperty("operation",UUID.randomUUID().toString());send(o);}
    private JsonArray recipes(){return snapshot.has("recipes")?snapshot.getAsJsonArray("recipes"):new JsonArray();}
    private int maxRecipeScroll(){return Math.max(0,recipes().size()-ComputerUiLayout.RECIPE_ROWS);}
    private int recipeX(){return leftPos+ComputerUiLayout.RECIPE_X;}
    private int resultX(){return leftPos+ComputerUiLayout.RESULT_X;}
    private int resultY(){return topPos+ComputerUiLayout.RESULT_Y;}
    private void chooseRecipe(String recipe){
        var command=ComputerWire.command("recipe");
        command.addProperty("recipe",recipe);
        command.addProperty("draft",number("draftRevision"));
        send(command);
    }
    private void buildInference(){
        int x=recipeX();
        recipeScroll=Math.clamp(recipeScroll,0,maxRecipeScroll());
        for(int row=0;row<ComputerUiLayout.RECIPE_ROWS;row++){
            var recipe=recipeChoice(row);
            if(row>0&&recipe.isEmpty())break;
            String caption=recipe.map(Identifier::parse).map(Identifier::getPath).orElse(tr("no_recipe"));
            if(recipe.filter(value("recipe")::equals).isPresent())caption="✓ "+caption;
            var button=compact(row==0?"recipe_select":"recipe_row_"+row,
                Component.literal(font.plainSubstrByWidth(caption,ComputerUiLayout.RECIPE_WIDTH-10)),
                x,topPos+ComputerUiLayout.RECIPE_Y+row*ComputerUiLayout.RECIPE_STRIDE,
                ComputerUiLayout.RECIPE_WIDTH,()->recipe.ifPresent(this::chooseRecipe),true);
            button.active=recipe.isPresent()&&!waiting();
            button.setTooltip(Tooltip.create(Component.literal(recipe.orElse(tr("no_recipe")))));
        }
        for(int i=0;i<9;i++){
            int pos=i;
            var slot=button("ghost_"+i,Component.empty(),gx(i),gy(i),18,()->activeGhost=pos,true);
            slot.setTooltip(Tooltip.create(text("ghost_hint","Owned data reference")));
        }
        label(tr("result"),leftPos+92,topPos+169,INK,44);
        button("result_preview",Component.empty(),resultX(),resultY(),18,()->{},false);
        button("clear_selected",Component.literal("×"),leftPos+92,topPos+205,18,
            ()->setRef(activeGhost,null,number("draftRevision")),true).setTooltip(Tooltip.create(text("clear","Clear input")));
        if(snapshot.has("preview")){
            var preview=snapshot.getAsJsonObject("preview");
            label(tr("preview_cost",preview.get("cpu").getAsString(),preview.get("ru").getAsString()),leftPos+119,topPos+204,INK,67);
        }
        iconAction("preview","preview",leftPos+140,topPos+169,12,ActionIcon.PREVIEW,()->send(ComputerWire.command("preview")));
        iconAction("start_inference","start",leftPos+164,topPos+169,12,ActionIcon.START,this::startInference);
    }
    private static final List<String> MODES=List.of("SOFTWARE","SCORE","LOGIC");
    private static String modeKey(String mode){return mode.toLowerCase(Locale.ROOT);}
    private void newDocument(String mode){
        if(saves.unresolved()||waiting())throw new IllegalStateException("RECONCILE_SAVE_FIRST");
        if(editor.document()!=null){
            String previous=editor.document().get("mode").getAsString();
            if(previous.equals(mode)&&editor.dirty()&&(editor.entryRevision()>0||Arrays.stream(programming).anyMatch(Objects::nonNull)))return;
            if(editor.dirty()&&!previous.equals(mode))programmingDrafts.put(previous,new ProgrammingDraft(editor,documentRoute,programming));
        }
        var previousDraft=programmingDrafts.remove(mode);
        if(previousDraft!=null){
            editor=previousDraft.model();
            documentRoute=previousDraft.route();
            programming=previousDraft.inputs();
        }else{
            editor=new ComputerDraftModel();
            editor.newDocument(mode,minecraft.player.getUUID());
            editor.document().addProperty("name",tr("untitled."+modeKey(mode)));
            documentRoute=value("network").equals("OK")&&!value("domain").isEmpty()?currentRoute():null;
            programming=new JsonObject[ComputerComposition.CELL_COUNT];
        }
        editing=true;
        rebuild();
    }
    private void buildModeBar(){
        for(int i=0;i<MODES.size();i++){
            String mode=MODES.get(i),key=modeKey(mode);
            var button=button("new_"+key,Component.empty(),text(key,mode),leftPos+ComputerUiLayout.MODEBAR_X,
                topPos+ComputerUiLayout.PROGRAM_Y+i*23,18,()->newDocument(mode),false);
            button.setTooltip(Tooltip.create(text(key,mode)));
        }
    }
    private boolean canCompose(){
        return editing&&editor.document()!=null&&"OK".equals(value("network"))
            &&(saves.unresolved()||editor.dirty()&&!editor.document().get("name").getAsString().isBlank()
                &&(editor.entryRevision()>0||Arrays.stream(programming).anyMatch(Objects::nonNull)));
    }
    private void compose(){
        if(!canCompose()||waiting())return;
        if(saves.unresolved()){
            saveEditor();
            return;
        }
        var route=currentRoute();
        if(!sameDocumentHost(route))throw new IllegalStateException("SAVE_ROUTE_CHANGED");
        if(documentRoute==null)documentRoute=route;
        var document=editor.document();
        var command=ComputerWire.command("compose");
        for(String key:List.of("mode","type","name"))command.add(key,document.get(key));
        command.addProperty("entryRevision",editor.entryRevision());
        var inputs=new JsonArray();
        for(var input:programming)inputs.add(input==null?JsonNull.INSTANCE:reference(input));
        command.add("inputs",inputs);
        send(command);
    }
    private void editSelected(){if(selected==null||selected.get("category").getAsString().equals("KNOWLEDGE"))throw new IllegalArgumentException("SELECT_TYPED_DOCUMENT");if(saves.unresolved())throw new IllegalStateException("RECONCILE_SAVE_FIRST");if(editor.dirty()&&(editor.entryRevision()>0||Arrays.stream(programming).anyMatch(Objects::nonNull)))throw new IllegalArgumentException("UNSAVED_DRAFT");editor.allowRead();var o=ComputerWire.command("read_document");o.add("type",selected.get("type"));send(o);}
    private void stopFirstTask(){var tasks=visibleTasks();if(tasks.isEmpty())throw new IllegalArgumentException("NO_ACTIVE_TASK");var chosen=tasks.stream().filter(t->t.get("id").getAsString().equals(selectedTask)).findFirst();if(chosen.isEmpty())throw new IllegalArgumentException("SELECT_TASK");var o=ComputerWire.command("stop_task");o.add("task",chosen.get().get("id"));send(o);}
    private List<JsonObject> visibleTasks(){var list=new ArrayList<JsonObject>();if(snapshot.has("tasks"))for(var e:snapshot.getAsJsonArray("tasks")){var t=e.getAsJsonObject();if(menu.openData().kind()!=ComputerMachineKind.OVERCLOCK_INFERENCE||t.has("inference")&&t.get("inference").getAsBoolean())list.add(t);}return list;}
    private void taskSelector(){var tasks=visibleTasks();var chosen=tasks.stream().filter(t->t.get("id").getAsString().equals(selectedTask)).findFirst();String caption=chosen.map(t->translatedCode(t.get("state").getAsString())+" "+t.get("id").getAsString().substring(0,8)).orElse(tr("select_task"));var b=button("task_select",Component.literal(font.plainSubstrByWidth(caption,75)),leftPos+ComputerUiLayout.SIDEBAR_X,topPos+98,ComputerUiLayout.SIDEBAR_WIDTH,()->{if(tasks.isEmpty())return;int next=0;for(int i=0;i<tasks.size();i++)if(tasks.get(i).get("id").getAsString().equals(selectedTask))next=(i+1)%tasks.size();selectedTask=tasks.get(next).get("id").getAsString();rebuild();},false);b.active=!tasks.isEmpty();b.setTooltip(Tooltip.create(Component.literal(tr("task_select_hint",tasks.size()))));}
    private String behavior(String raw){if(raw.startsWith("finite_counter="))return tr("behavior.counter",raw.substring(15));if(raw.startsWith("boolean="))return tr("behavior.boolean",tr(raw.substring(8).equals("true")?"boolean_true":"boolean_false"));if(raw.startsWith("score events="))return tr("behavior.score",raw.substring(13));return tr("behavior.unavailable");}
    private void buildTasks(){int x=leftPos+ComputerUiLayout.SIDEBAR_X,w=ComputerUiLayout.SIDEBAR_WIDTH;label(tr("tasks"),x,topPos+84,INK,w);taskSelector();var chosen=visibleTasks().stream().filter(t->t.get("id").getAsString().equals(selectedTask)).findFirst();if(chosen.isPresent()){var t=chosen.get();String[] lines={tr("task_state",translatedCode(t.get("state").getAsString())),tr("task_ru",t.get("ru").getAsString()),tr("task_work",t.get("work").getAsString()),behavior(t.get("behavior").getAsString()),tr("task_type")};for(int i=0;i<lines.length;i++)label(lines[i],x,topPos+122+i*12,INK,w);String type=t.get("type").getAsString();JsonObject row=null;for(int i=0;i<catalogColumns()*catalogRows();i++){var entry=catalog.at(i,catalogColumns());if(entry!=null&&type.equals(entry.get("type").getAsString())){row=entry;break;}}label(row==null?tr("typed_document"):rowName(row),x,topPos+182,INK,w);}else label(tr("select_task"),x,topPos+122,MUTED,w);
        if(menu.openData().kind()==ComputerMachineKind.DISPLAY_PANEL){iconAction("edit_selected","read_document",x,topPos+204,12,ActionIcon.OPEN,this::editSelected);iconAction("start_task","start",x+23,topPos+204,12,ActionIcon.START,()->{var o=ComputerWire.command("start_task");o.add("type",selectedRef().get("type"));o.addProperty("operation",UUID.randomUUID().toString());send(o);});iconAction("stop_task","stop",x+46,topPos+204,12,ActionIcon.STOP,this::stopFirstTask);}else iconAction("cancel_inference","stop",x,topPos+204,12,ActionIcon.STOP,this::stopFirstTask);label(tr("task_details_hint"),x,topPos+264,MUTED,w);if(snapshot.has("moreTasks")&&snapshot.get("moreTasks").getAsBoolean())label(tr("tasks_truncated"),x,topPos+278,MUTED,w);}
    private int programX(int index){return leftPos+ComputerUiLayout.programX(index);}
    private int programY(int index){return topPos+ComputerUiLayout.programY(index);}
    private int programResultX(){return leftPos+ComputerUiLayout.PROGRAM_RESULT_X;}
    private int programResultY(){return topPos+ComputerUiLayout.PROGRAM_RESULT_Y;}
    private void buildEditor(){
        var document=editor.document();
        label(tr("name"),leftPos+31,topPos+138,INK,42);
        var name=new EditBox(font,leftPos+76,topPos+134,110,16,text("name","Name"));
        name.setMaxLength(80);
        name.setEditable(!saves.unresolved());
        name.setValue(document.get("name").getAsString());
        name.setResponder(value->{
            editor.text(document,"name",value,80);
            lock();
        });
        widgets.put("document_name",name);
        addRenderableWidget(name);
        for(int i=0;i<programming.length;i++){
            var input=button("program_cell_"+i,Component.empty(),programX(i),programY(i),18,()->{},false);
            input.setTooltip(Tooltip.create(text("program_input","Drag data into the grid. Right-click to clear.")));
        }
        var outputCaption=text(saves.unresolved()?"save_retry":"compose_output","Encode into the data network");
        var output=button("editor_save",Component.empty(),outputCaption,programResultX(),programResultY(),18,this::compose,true);
        output.setTooltip(Tooltip.create(outputCaption));
        output.active=!waiting()&&canCompose();
    }
    private void aeStrip(GuiGraphicsExtractor g,int y,int v,int h){int w=terminal()?ComputerUiLayout.MAIN_WIDTH:imageWidth;if(w==195)g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_TERMINAL,leftPos,topPos+y,0F,(float)v,195,h,256,256);else{g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_TERMINAL,leftPos,topPos+y,0F,(float)v,w-8,h,256,256);g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_TERMINAL,leftPos+w-8,topPos+y,187F,(float)v,8,h,256,256);}}
    private void slotFrame(GuiGraphicsExtractor g,int x,int y){g.fill(x,y,x+18,y+18,0xfff3f3f3);g.fill(x,y,x+17,y+1,0xff373737);g.fill(x,y,x+1,y+17,0xff373737);g.fill(x+1,y+1,x+17,y+17,0xff8b8b8b);}
    @Override public void extractBackground(GuiGraphicsExtractor g,int mouseX,int mouseY,float partialTick){
        aeStrip(g,0,0,17);
        if(terminal()){
            for(int y=17;y<ComputerUiLayout.HEIGHT-18;y+=18)aeStrip(g,y,35,18);
            aeStrip(g,ComputerUiLayout.HEIGHT-18,152,18);
            panel(g,6,18,189,131);
            panel(g,6,132,189,229);
            panel(g,6,246,189,ComputerUiLayout.HEIGHT-6);
            g.fill(leftPos+195,topPos,leftPos+285,topPos+ComputerUiLayout.HEIGHT,0xff373737);
            g.fill(leftPos+196,topPos+1,leftPos+284,topPos+ComputerUiLayout.HEIGHT-1,0xffd0d1d5);
            panel(g,198,17,278,80);
            panel(g,198,81,278,ComputerUiLayout.HEIGHT-6);
        }else{
            aeStrip(g,17,17,18);
            for(int y=35;y<107;y+=18)aeStrip(g,y,35,18);
            aeStrip(g,107,53,18);
            aeStrip(g,125,71,99);
            panel(g,7,18,imageWidth-8,124);
            panel(g,7,132,imageWidth-8,218);
        }
        for(var slot:menu.slots)slotFrame(g,leftPos+slot.x-1,topPos+slot.y-1);
    }
    private void panel(GuiGraphicsExtractor graphics,int x,int y,int right,int bottom){
        graphics.fill(leftPos+x,topPos+y,leftPos+right,topPos+bottom,0xff777986);
        graphics.fill(leftPos+x+1,topPos+y+1,leftPos+right-1,topPos+bottom-1,0xffa2a5b7);
    }
    @Override protected void extractLabels(GuiGraphicsExtractor g,int mouseX,int mouseY){g.text(font,Component.literal(font.plainSubstrByWidth(title.getString(),(terminal()?195:imageWidth)-42)),8,5,INK,false);g.text(font,playerInventoryTitle,8,inventoryLabelY,INK,false);}
    private boolean contains(double mx,double my,int x,int y,int w,int h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    private void dataIcon(GuiGraphicsExtractor graphics, JsonObject row, int x, int y) {
        if (row == null) return;
        if (row.has("book")) {
            var icon = motifs.get(row, number("definitionEpoch"));
            if (icon.isPresent()) {
                var image = icon.get();
                var crop = image.motifCrop();
                graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, image.texture(), x + 1, y + 1, (float) crop.x(), (float) crop.y(), 16, 16,
                    crop.width(), crop.height(), image.textureWidth(), image.textureHeight());
            } else {
                graphics.text(font, "?", x + 5, y + 4, 0xFFFFE0A0, true);
            }
        } else if (row.has("icon")) {
            try {
                var texture = Identifier.parse(row.get("icon").getAsString());
                if (minecraft.getResourceManager().getResource(texture).isPresent()) {
                    graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, texture, x + 1, y + 1, 0F, 0F, 16, 16, 32, 32, 32, 32);
                }
            } catch (RuntimeException ignored) {
                graphics.text(font, "?", x + 5, y + 4, 0xFFFFE0A0, true);
            }
        }
    }
    private void dataTooltip(GuiGraphicsExtractor g,JsonObject row,int mx,int my){var lines=new ArrayList<Component>();lines.add(Component.literal(rowName(row)));lines.add(Component.literal(row.get("type").getAsString()));lines.add(text("infinite_reference","Owned data reference"));g.setComponentTooltipForNextFrame(font,lines,mx,my);}
    private static final int SCROLLBAR_WIDTH=9;
    private int maxCatalogRow(){return catalog.maxRow(catalogColumns(),catalogRows());}
    private int thumbHeight(){
        int totalRows=catalogRows()+maxCatalogRow();
        return Math.max(8,(catalogHeight()-2)*catalogRows()/totalRows);
    }
    private int thumbY(){
        int travel=catalogHeight()-2-thumbHeight();
        return catalogY(0)+1+(maxCatalogRow()==0?0:travel*catalog.row()/maxCatalogRow());
    }
    private void renderCatalogScrollbar(GuiGraphicsExtractor g){
        int x=catalogScrollX(),y=catalogY(0),handle=thumbY();
        g.fill(x,y,x+SCROLLBAR_WIDTH,y+catalogHeight(),0xff4d505b);
        g.fill(x+1,y+1,x+SCROLLBAR_WIDTH-1,y+catalogHeight()-1,0xff797c89);
        int color=maxCatalogRow()==0?0xff989aa4:dragCatalogScrollbar?0xffe1e3f3:0xffc5c8d9;
        g.fill(x+1,handle,x+SCROLLBAR_WIDTH-1,handle+thumbHeight(),color);
        g.fill(x+1,handle,x+SCROLLBAR_WIDTH-1,handle+1,0xffe8e9ee);
    }
    private void renderCells(GuiGraphicsExtractor g,int mx,int my){
        if(!terminal())return;
        for(int cell=0;cell<catalogColumns()*catalogRows();cell++){
            int x=catalogX(cell),y=catalogY(cell);
            slotFrame(g,x,y);
            var row=catalog.at(cell,catalogColumns());
            if(row==null)continue;
            dataIcon(g,row,x,y);
            if(selected!=null&&selected.get("type").equals(row.get("type"))){
                g.fill(x,y,x+18,y+1,0xffb9a6e0);
                g.fill(x,y,x+1,y+18,0xffb9a6e0);
            }
            if(contains(mx,my,x,y,18,18))g.fill(x+1,y+1,x+17,y+17,0x40ffffff);
        }
        renderCatalogScrollbar(g);
        if(!inference()){
            renderProgramming(g,mx,my);
            return;
        }
        var entries=snapshot.has("draftRows")?snapshot.getAsJsonArray("draftRows"):new JsonArray();
        for(int i=0;i<9;i++){
            int x=gx(i),y=gy(i);
            slotFrame(g,x,y);
            if(i<entries.size()&&!entries.get(i).isJsonNull())dataIcon(g,entries.get(i).getAsJsonObject(),x,y);
            else if(i==4)g.text(font,"◎",x+4,y+4,INK,false);
            if(i==activeGhost)g.fill(x,y,x+18,y+1,0xffb9a6e0);
            if(dataDrag!=null&&contains(mx,my,x,y,18,18))g.fill(x+1,y+1,x+17,y+17,0x60b9a6e0);
        }
        slotFrame(g,resultX(),resultY());
        if(snapshot.has("preview")&&snapshot.getAsJsonObject("preview").has("row"))
            dataIcon(g,snapshot.getAsJsonObject("preview").getAsJsonObject("row"),resultX(),resultY());
    }
    private void renderProgramming(GuiGraphicsExtractor graphics,int mouseX,int mouseY){
        for(int index=0;index<MODES.size();index++){
            String mode=MODES.get(index);
            var widget=widgets.get("new_"+modeKey(mode));
            modeIcon(graphics,mode,widget.getX(),widget.getY());
            if(editing&&editor.document()!=null&&editor.document().get("mode").getAsString().equals(mode)){
                graphics.fill(widget.getX()+1,widget.getY()+1,widget.getX()+17,widget.getY()+2,0xff8f75bd);
            }
        }
        if(!editing||editor.document()==null)return;
        for(int index=0;index<programming.length;index++){
            int x=programX(index),y=programY(index);
            slotFrame(graphics,x,y);
            if(programming[index]!=null)dataIcon(graphics,programming[index],x,y);
            if(contains(mouseX,mouseY,x,y,18,18))graphics.fill(x+1,y+1,x+17,y+17,0x50ffffff);
        }
        graphics.fill(leftPos+110,programResultY()+8,leftPos+126,programResultY()+10,0xff696476);
        graphics.fill(leftPos+122,programResultY()+5,leftPos+124,programResultY()+13,0xff696476);
        slotFrame(graphics,programResultX(),programResultY());
        if(canCompose())modeIcon(graphics,editor.document().get("mode").getAsString(),programResultX(),programResultY());
        if(contains(mouseX,mouseY,programResultX(),programResultY(),18,18)&&canCompose())
            graphics.fill(programResultX()+1,programResultY()+1,programResultX()+17,programResultY()+17,0x50ffffff);
    }
    private void modeIcon(GuiGraphicsExtractor graphics,String mode,int x,int y){
        String item=switch(mode){case "SCORE"->"sound_card_np";case "LOGIC"->"cpu_np";default->"ram_np";};
        var texture=Identifier.parse("zhizi:textures/item/computer/"+item+".png");
        graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, texture,x+1,y+1,0F, 0F, 16, 16,32,32,32,32);
    }
    private void drawActionIcon(GuiGraphicsExtractor graphics,AbstractWidget widget,ActionIcon icon){
        int x=widget.getX()+5,y=widget.getY()+(widget.getHeight()-8)/2;
        int ink=widget.active?0xffe6e9f1:0xff9b9ba0;
        switch(icon){
            case SEARCH -> {
                graphics.outline(x,y,6,6,ink);
                graphics.fill(x+5,y+5,x+7,y+7,ink);
                graphics.fill(x+6,y+6,x+8,y+8,ink);
            }
            case HOST -> {
                graphics.outline(x,y,8,8,ink);
                graphics.fill(x+1,y+3,x+7,y+4,ink);
                graphics.fill(x+5,y+5,x+6,y+6,ink);
            }
            case OPEN -> {
                graphics.outline(x,y,8,8,ink);
                graphics.fill(x+4,y+1,x+5,y+7,ink);
                graphics.fill(x+1,y+2,x+3,y+3,ink);
                graphics.fill(x+5,y+2,x+7,y+3,ink);
            }
            case PREVIEW -> {
                graphics.fill(x+2,y+1,x+6,y+2,ink);
                graphics.fill(x+2,y+6,x+6,y+7,ink);
                graphics.fill(x+1,y+2,x+2,y+6,ink);
                graphics.fill(x+6,y+2,x+7,y+6,ink);
                graphics.fill(x+3,y+3,x+5,y+5,ink);
            }
            case START -> {
                for(int column=0;column<4;column++)graphics.fill(x+2+column,y+column,x+3+column,y+8-column,ink);
            }
            case STOP -> graphics.fill(x+1,y+1,x+7,y+7,ink);
        }
    }
    private void taskTooltip(GuiGraphicsExtractor g,int mx,int my){var chosen=visibleTasks().stream().filter(t->t.get("id").getAsString().equals(selectedTask)).findFirst();if(chosen.isEmpty())return;var t=chosen.get();var lines=new ArrayList<Component>();lines.add(Component.literal(tr("task_state",translatedCode(t.get("state").getAsString()))));lines.add(Component.literal(tr("task_ru",t.get("ru").getAsString())));lines.add(Component.literal(tr("task_work",t.get("work").getAsString())));lines.add(Component.literal(behavior(t.get("behavior").getAsString())));lines.add(Component.literal(tr("task_id",t.get("id").getAsString())));lines.add(Component.literal(tr("task_type_id",t.get("type").getAsString())));g.setComponentTooltipForNextFrame(font,lines,mx,my);}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float partial){
        super.extractRenderState(g,mx,my,partial);
        for(var paint:labels)g.text(font,font.plainSubstrByWidth(paint.text,paint.max),paint.x,paint.y,paint.color,false);
        actionIcons.forEach((widget,icon)->drawActionIcon(g,widget,icon));
        renderCells(g,mx,my);
        int statusY=terminal()?ComputerUiLayout.STATUS_Y:119;
        String network=translatedCode(value("connection").isEmpty()?value("network"):value("connection"));
        String state=status.isEmpty()||status.equals(value("network"))?network:network+" · "+translatedCode(status);
        g.text(font,font.plainSubstrByWidth(state,contentWidth()),leftPos+8,topPos+statusY,INK,false);
        if(height<imageHeight||width<imageWidth)g.text(font,tr("gui_scale_hint",imageHeight),2,2,0xffff6666,true);
        if(dataDrag!=null){
            g.pose().pushMatrix();
            try{

                dataIcon(g,dataDrag.row(),mx-9,my-9);
            }finally{g.pose().popMatrix();}
            return;
        }

        if(terminal()){
            int cell=catalogCellAt(mx,my);
            if(cell>=0){
                var row=catalog.at(cell,catalogColumns());
                if(row!=null)dataTooltip(g,row,mx,my);
            }
            if(contains(mx,my,leftPos+ComputerUiLayout.SIDEBAR_X,topPos+120,ComputerUiLayout.SIDEBAR_WIDTH,74))taskTooltip(g,mx,my);
        }
        if(!inference()&&editing){
            int pos=ghostAt(mx,my);
            if(pos>=0&&programming[pos]!=null)dataTooltip(g,programming[pos],mx,my);
        }
        if(inference()){
            int pos=ghostAt(mx,my);
            var entries=snapshot.getAsJsonArray("draftRows");
            if(entries!=null&&pos>=0&&pos<entries.size()&&!entries.get(pos).isJsonNull())
                dataTooltip(g,entries.get(pos).getAsJsonObject(),mx,my);
            if(snapshot.has("preview")&&snapshot.getAsJsonObject("preview").has("row")&&contains(mx,my,resultX(),resultY(),18,18))
                dataTooltip(g,snapshot.getAsJsonObject("preview").getAsJsonObject("row"),mx,my);
        }
        if(contains(mx,my,leftPos+8,topPos+statusY,contentWidth(),9))g.setTooltipForNextFrame(font,Component.literal(state),mx,my);
    }
    private int catalogCellAt(double x,double y){
        if(!contains(x,y,catalogX(0),catalogY(0),catalogColumns()*ComputerUiLayout.SLOT,catalogHeight()))return -1;
        int column=(int)(x-catalogX(0))/ComputerUiLayout.SLOT;
        int row=(int)(y-catalogY(0))/ComputerUiLayout.SLOT;
        return row*catalogColumns()+column;
    }
    private int ghostAt(double x,double y){
        if(inference()){
            for(int i=0;i<9;i++)if(contains(x,y,gx(i),gy(i),18,18))return i;
        }else if(editing){
            for(int i=0;i<programming.length;i++)if(contains(x,y,programX(i),programY(i),18,18))return i;
        }
        return -1;
    }
    private void moveCatalog(int row){
        if(catalog.moveTo(row,catalogColumns(),catalogRows())){
            updateCatalogWidgets();
            catalogNeedsRead=true;
        }
    }
    private void dragCatalogThumb(double y){
        int span=catalogHeight()-2-thumbHeight();
        if(span>0)moveCatalog((int)Math.round((y-catalogY(0)-1-catalogThumbGrab)*maxCatalogRow()/span));
    }
    private void scrollRecipe(int direction){
        int next=recipeScroll+direction;
        if(next>=0&&next<=maxRecipeScroll()){
            recipeScroll=next;
            rebuild();
        }else if(!waiting()&&(next<0?number("recipePage")>0:snapshot.has("moreRecipes")&&snapshot.get("moreRecipes").getAsBoolean())){
            var command=ComputerWire.command("recipes");
            command.addProperty("page",number("recipePage")+direction);
            recipePageDirection=direction;
            send(command);
        }
    }
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if(terminal()&&button==0&&contains(x,y,catalogScrollX(),catalogY(0),SCROLLBAR_WIDTH,catalogHeight())){
            if(maxCatalogRow()>0){
                dragCatalogScrollbar=true;
                catalogThumbGrab=y>=thumbY()&&y<thumbY()+thumbHeight()?(int)(y-thumbY()):thumbHeight()/2;
                dragCatalogThumb(y);
            }
            return true;
        }
        if(terminal()){
            int ghost=ghostAt(x,y);
            if(button==1&&ghost>=0){
                if(!waiting()){
                    if(inference())setRef(ghost,null,number("draftRevision"));
                    else if(!saves.unresolved()&&programming[ghost]!=null){
                        programming[ghost]=null;
                        editor.changed();
                        lock();
                    }
                }
                return true;
            }
            int cell=catalogCellAt(x,y);
            if(button==0&&cell>=0){
                catalogPress=true;
                var row=catalog.at(cell,catalogColumns());
                if(row!=null&&!waiting()&&"OK".equals(value("network"))){
                    dataDrag=new DataDrag(row,value("host"),number("selection"),
                        inference()?number("draftRevision"):editor.version());
                }
                return true;
            }
        }
        return super.mouseClicked(new MouseButtonEvent(x, y, event.buttonInfo()), doubleClick);
    }
    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if(button==0){
            if(catalogPress)return true;
            if(dragCatalogScrollbar){
                dragCatalogThumb(y);
                return true;
            }
        }
        return super.mouseDragged(new MouseButtonEvent(x, y, event.buttonInfo()),dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if(button==0&&dragCatalogScrollbar){
            dragCatalogScrollbar=false;
            return true;
        }
        if(button==0&&catalogPress){
            catalogPress=false;
            var picked=dataDrag;
            dataDrag=null;
            int ghost=ghostAt(x,y);
            long currentDraft=inference()?number("draftRevision"):editor.version();
            if(picked!=null&&!waiting()&&picked.host().equals(value("host"))&&picked.selection()==number("selection")
                    &&picked.draft()==currentDraft&&"OK".equals(value("network"))){
                if(ghost>=0){
                    if(inference()){
                        activeGhost=ghost;
                        setRef(ghost,picked.row(),picked.draft());
                    }else if(!saves.unresolved()){
                        if(documentRoute==null)documentRoute=currentRoute();
                        if(sameDocumentHost(currentRoute())){
                            programming[ghost]=picked.row();
                            editor.changed();
                            lock();
                        }
                    }
                }else if(!inference()&&catalogCellAt(x,y)>=0){
                    selected=picked.row();
                    status="DATA_SELECTED";
                }
            }
            return true;
        }
        return super.mouseReleased(new MouseButtonEvent(x, y, event.buttonInfo()));
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(terminal()&&vertical!=0){
            int direction=vertical>0?-1:1;
            if(contains(x,y,catalogX(0),catalogY(0),catalogScrollX()+SCROLLBAR_WIDTH-catalogX(0),catalogHeight())){
                if(dataDrag==null)moveCatalog(catalog.row()+direction);
                return true;
            }
            if(inference()&&contains(x,y,recipeX(),topPos+ComputerUiLayout.RECIPE_Y,ComputerUiLayout.RECIPE_WIDTH,
                    ComputerUiLayout.RECIPE_ROWS*ComputerUiLayout.RECIPE_STRIDE)){
                if(dataDrag==null)scrollRecipe(direction);
                return true;
            }
        }
        return super.mouseScrolled(x,y,horizontal,vertical);
    }
}
