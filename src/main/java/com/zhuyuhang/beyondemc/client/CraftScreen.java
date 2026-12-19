package com.zhuyuhang.beyondemc.client;

import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.craft.Plan;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import static com.zhuyuhang.beyondemc.craft.CraftPackets.*;

public final class CraftScreen extends Screen {
    static final int INK=0xff0d1925, PANEL=0xff162b3c, LINE=0xff304b5d, TEXT=0xffe8f4f7,
            DIM=0xffa6c1ce, TEAL=0xff66e9c5, GOLD=0xffffce73, RED=0xffff938c;
    int x,y,w,h;
    private int netId,side,mode,seq,delay,age,scroll,offset,searchOffset,amount=1,threshold=0;
    private boolean manager,bag,auto,searching,panning;
    private ItemStack target=ItemStack.EMPTY;
    private CompoundTag pins=new CompoundTag(),plan;
    private ListTag jobs=new ListTag();
    private String notice="",query="",selected="",tooltip="";
    private EditBox search,number,low;
    private final List<ItemStack> all=new ArrayList<>(),matches=new ArrayList<>();
    private final List<Hotspot> hits=new ArrayList<>();
    private final CraftTree tree=new CraftTree();
    private record Hotspot(int x,int y,int w,int h,Runnable action) {
        boolean has(double mx,double my){return mx>=x && my>=y && mx<x+w && my<y+h;}
    }
    public CraftScreen(){ super(Component.literal("维度网络 · 自动合成")); }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {}
    @Override public void onClose(){ minecraft.popGuiLayer(); }

    @Override protected void init() {
        var cache=ClientKnowledgeCache.get();
        if(cache!=null){netId=cache.netId();manager=cache.manager;}
        boolean jei=net.neoforged.fml.ModList.get().isLoaded("jei");
        w=Math.min(526,jei && width>=380?width-100:width-8);
        h=Math.min(332,height-8);
        x=(width-w)/2;y=(height-h)/2;side=w-Math.min(152,Math.max(106,w/3));
        search=input(9,30,side-18,query,"搜索物品、ID 或 @模组",false);
        search.setResponder(s->{query=s;find();searching=true;});
        number=input(side+42,30,w-side-51,""+amount,"数量",true);
        number.setResponder(s->{amount=parse(s);changed();});
        low=input(side+48,h-66,w-side-57,threshold==0?"":""+threshold,"同目标",true);
        low.setResponder(s->{threshold=parse(s);changed();});
        low.visible=false;
        if(all.isEmpty()) {
            Set<ItemStackKey> seen=new HashSet<>();
            if(minecraft.level!=null) {
                for(var holder:minecraft.level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)){
                    var r=holder.value();
                    if(!(r instanceof ShapedRecipe || r instanceof ShapelessRecipe) || r.isSpecial())continue;
                    var out=r.getResultItem(minecraft.level.registryAccess());
                    if(!out.isEmpty() && seen.add(new ItemStackKey(out)))all.add(out.copyWithCount(1));
                }
            }
            if(all.isEmpty())for(var item:BuiltInRegistries.ITEM)if(item!=Items.AIR)all.add(item.getDefaultInstance());
        }
        find();
        if(!target.isEmpty())changed();
        if(mode==1)send(VIEW,new CompoundTag());
    }
    private EditBox input(int l,int t,int size,String value,String hint,boolean numeric) {
        var box=new EditBox(font,x+l,y+t,size,16,Component.literal(hint));
        box.setHint(Component.literal(hint));
        box.setMaxLength(numeric?5:96);
        if(numeric) box.setFilter(s->s.matches("[0-9]*"));
        box.setValue(value);
        return addRenderableWidget(box);
    }
    private static int parse(String s){return s.isEmpty()?0:Integer.parseInt(s);}
    static String id(ItemStack s){return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();}
    static String name(ItemStack s){return s.getHoverName().getString();}
    static ItemStack item(String id) {
        var key=ResourceLocation.tryParse(id);
        return key==null?ItemStack.EMPTY:BuiltInRegistries.ITEM.get(key).getDefaultInstance();
    }
    static ItemStack nodeItem(CompoundTag tag) {
        var level=Minecraft.getInstance().level;
        if(level!=null && tag.contains("stack"))
            return ItemStack.parseOptional(level.registryAccess(),tag.getCompound("stack"));
        return item(tag.getString("key"));
    }
    private void find() {
        matches.clear();searchOffset=0;
        String text=query.strip().toLowerCase(Locale.ROOT);
        for(var stack:all) {
            var key=BuiltInRegistries.ITEM.getKey(stack.getItem());
            if(!text.isEmpty() && (key.toString().equals(text) || key.getPath().equals(text) || name(stack).equalsIgnoreCase(text))) {
                matches.addFirst(stack);
            } else if(text.isEmpty() || (text.startsWith("@")?key.getNamespace().contains(text.substring(1)):
                    key.toString().contains(text) || name(stack).toLowerCase(Locale.ROOT).contains(text)))matches.add(stack);
        }
    }
    void choose(ItemStack stack) {
        if(stack.isEmpty())return;
        mode=0;target=stack.copyWithCount(1);pins=new CompoundTag();
        selected="";offset=0;tree.reset();searching=false;setFocused(null);changed();
    }
    private void changed(){
        seq++;plan=null;notice="";delay=4;
    }
    @Override public void tick(){
        super.tick();
        if(minecraft.player==null)return;
        var data=ClientKnowledgeCache.get();
        if(data==null || data.netId()!=netId){onClose();return;}
        manager=data.manager;
        age++;
        if(mode==1){if(age%15==0)send(VIEW,new CompoundTag());}
        else if(!target.isEmpty() && ((delay>0 && --delay==0) || age%80==0))request(PREVIEW,amount);
    }
    private void send(int action,CompoundTag data){
        if(minecraft.player==null)return;
        data.putInt("seq",seq);
        PacketDistributor.sendToServer(new Request(netId,action,data));
    }
    private void request(int action,int count) {
        int mark=threshold==0?count:threshold;
        if((action==ORDER || action==SUPPLY) && plan==null)return;
        if(target.isEmpty() || count<1 || count>Plan.LIMIT || (auto && mark>count)){
            notice=auto && mark>count?"触发线不能超过目标":"数量范围 1–65536";return;
        }
        if(minecraft.player==null)return;
        var args=new CompoundTag();
        args.put("item",target.save(minecraft.player.registryAccess()));
        args.put("pins",pins.copy());args.putInt("n",count);args.putInt("low",mark);
        args.putBoolean("auto",auto);args.putBoolean("bag",bag);
        send(action,args);
        if(action!=PREVIEW){seq++;plan=null;}
    }
    static void actionId(CompoundTag data,CompoundTag job){data.putUUID("id",job.getUUID("id"));}
    private void job(int op,CompoundTag j){
        CompoundTag t=new CompoundTag();actionId(t,j);send(op,t);
    }
    public static void accept(Reply reply) {
        if(Minecraft.getInstance().screen instanceof CraftScreen s && s.netId==reply.net())s.update(reply.data());
    }
    void update(CompoundTag msg) {
        if(msg.contains("jobs")) {
            jobs=msg.getList("jobs",10);manager=msg.getBoolean("manager");
            if(msg.contains("notice")){mode=1;scroll=0;setFocused(null);}
        }
        if(msg.contains("notice"))notice=msg.getString("notice");
        if(msg.contains("edit")){
            var edit=msg.getCompound("edit");
            choose(ItemStack.parseOptional(minecraft.player.registryAccess(),edit.getCompound("item")));
            pins=edit.getCompound("pins");auto=true;
            number.setValue(""+edit.getInt("n"));low.setValue(""+edit.getInt("low"));
            changed();
        }
        if(msg.contains("plan") && msg.getInt("seq")==seq) {
            plan=msg.getCompound("plan");notice="";
            tree.layout(plan.getList("rows",10));
        }
    }

    void text(GuiGraphics g,String s,int l,int t,int max,int color) {
        if(max<=0)return;
        g.drawString(font,font.plainSubstrByWidth(s,max),x+l,y+t,color,false);
    }
    void fill(GuiGraphics g,int l,int t,int width,int height,int color) {
        g.fill(x+l,y+t,x+l+width,y+t+height,color);
    }
    void hit(int l,int t,int width,int height,Runnable fn){ hits.add(new Hotspot(l,t,width,height,fn)); }
    private void btn(GuiGraphics g,String s,int l,int t,int size,boolean active,Runnable fn) {
        fill(g,l,t,size,17,active?0xff176457:LINE);
        text(g,s,l+Math.max(2,(size-font.width(s))/2),t+5,size-3,active?TEAL:TEXT);
        hit(l,t,size,17,fn);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        int px=mx-x,py=my-y;
        hits.clear();tooltip="";
        g.fill(0,0,width,height,0xa0050d18);
        fill(g,-1,-1,w+2,h+2,0xff648297);
        fill(g,0,0,w,h,INK);fill(g,0,0,w,24,PANEL);
        btn(g,"合成树",6,4,48,mode==0,()->{mode=0;notice="";changed();});
        btn(g,"任务队列",57,4,56,mode==1,()->{mode=1;notice="";scroll=0;send(VIEW,new CompoundTag());});
        text(g,"维度网络  /  自动合成",120,9,w-152,DIM);
        btn(g,"×",w-24,4,18,false,this::onClose);
        number.visible=search.visible=mode==0;
        low.visible=auto && mode==0;
        if(mode==1) queue(g,px,py);
        else {
            fill(g,side,24,w-side,h-24,PANEL);
            text(g,auto?"目标":"数量",side+8,35,32,TEXT);
            fill(g,5,51,side-10,h-80,0xff112331);
            if(!target.isEmpty()) {
                g.renderItem(target,x+10,y+55);
                text(g,name(target),31,59,side-(pins.isEmpty()?86:138),TEAL);
                if(!pins.isEmpty())btn(g,"自动选路",side-102,55,49,false,()->{
                    pins=new CompoundTag();select("");tree.reset();changed();
                });
                btn(g,"复位",side-50,55,42,false,tree::reset);
            }
            if(plan!=null) {
                tree.draw(this,g,side,h,selected);
                panel(g,px,py);
            } else {
                text(g,target.isEmpty()?"拖入 JEI 收藏或物品":notice.isEmpty()?"等待配方预览":notice,14,85,side-25,DIM);
                if(target.isEmpty())text(g,"也可在上方搜索",14,101,side-25,DIM);
            }
            if(auto) text(g,"低于",side+9,h-61,38,DIM);
            else btn(g,bag?"送入背包":"存入网络",side+7,h-46,w-side-14,bag,()->bag=!bag);
            if(manager)btn(g,auto?"定量补货":"手动订单",side+7,53,w-side-14,auto,()->{auto=!auto;selected="";changed();});
            if(plan!=null) {
                int max=plan.getInt("max");
                if(!auto && max>0 && max<amount)
                    btn(g,"先做 "+max,side+7,h-67,w-side-14,false,()->request(ORDER,max));
                btn(g,auto?"保存补货":plan.getBoolean("ok")?"合成":"排队等料",side+7,h-24,w-side-14,true,
                        ()->request(auto?SUPPLY:ORDER,amount));
            }
            btn(g,"−",6,h-23,19,false,()->tree.zoom(-1));
            btn(g,"+",28,h-23,19,false,()->tree.zoom(1));
            text(g,notice.isEmpty()?"拖动平移 · 滚轮缩放 · 右键折叠":notice,52,h-18,side-57,notice.isEmpty()?DIM:GOLD);
        }
        super.render(g,mx,my,delta);
        if(mode==0 && searching) {
            g.pose().pushPose();
            g.pose().translate(0,0,240);
            results(g,px,py);
            g.pose().popPose();
        }
        if(!tooltip.isEmpty()) g.renderTooltip(font,Component.literal(tooltip),mx,my);
    }

    private int searchRows(){return Math.max(1,(h-80)/20);}
    private void results(GuiGraphics g,int px,int py){
        int n=searchRows();
        fill(g,6,50,side-12,n*20+20,INK);
        for(int i=0;i<n && searchOffset+i<matches.size();i++){
            int top=51+20*i;
            var stack=matches.get(i+searchOffset);
            boolean hover=px>=7 && px<side-7 && py>=top && py<top+19;
            fill(g,7,top,side-14,19,hover?0xff186357:PANEL);
            g.renderItem(stack,x+10,y+top+1);
            text(g,name(stack),30,top+5,side-41,TEXT);
            if(hover)tooltip=id(stack);
            hit(7,top,side-14,19,()->choose(stack));
        }
        text(g,"匹配 "+matches.size()+" 项 · 滚轮翻页",10,53+20*n,side-20,DIM);
    }

    private record Line(String label,String tip,int color,Runnable action) {}
    private List<Line> details=List.of();
    private void panel(GuiGraphics g,int px,int py){
        int left=side+7,wide=w-side-14,base=manager?75:53;
        var rows=plan.getList("rows",10);
        var lines=new ArrayList<Line>();
        text(g,(auto?"目标试算 ":"")+plan.getLong("cost")+" EMC",left,base,wide,GOLD);
        text(g,"可做 "+plan.getInt("max")+" / "+amount,left,base+13,wide,plan.getBoolean("ok")?TEAL:RED);
        if(auto)lines.add(new Line("现有实物 "+plan.getLong("inventory"),"执行时按实际缺口补货",DIM,null));
        var focus=tree.get(selected);
        if(focus==null) {
            var summary=new LinkedHashMap<ItemStackKey,long[]>();
            for(var tag:rows) {
                var row=(CompoundTag)tag;
                var totals=summary.computeIfAbsent(new ItemStackKey(nodeItem(row)),k->new long[3]);
                totals[0]+=row.getLong("stock");totals[1]+=row.getLong("buy");totals[2]+=row.getLong("miss");
            }
            for(int i:new int[]{2,1,0})for(var entry:summary.entrySet()) {
                long n=entry.getValue()[i]; if(n==0)continue;
                String label=(i==0?"存 ":i==1?"换 ":"缺 ")+n+" "+name(entry.getKey().getReadOnlyStack());
                lines.add(new Line(label,label,i==0?TEXT:i==1?GOLD:RED,null));
            }
        } else {
            String path=selected.split("~",2)[0];
            lines.add(new Line("‹ 材料汇总","返回汇总",TEAL,()->select("")));
            lines.add(new Line(name(nodeItem(focus)),focus.getString("key"),TEXT,null));
            if(!path.equals(selected)){
                lines.add(new Line("选择这组材料","同组物品共同选材",GOLD,()->select(path)));
            } else for(String kind:List.of("recipes","choices")){
                var list=focus.getList(kind,8);
                if(list.isEmpty())continue;
                boolean recipe=kind.equals("recipes");
                String lock=(recipe?"r":"i")+path;
                String current=pins.getString(lock);
                lines.add(new Line((current.isEmpty()?"✓ ":"")+(recipe?"自动配方":"自动选材"),"恢复自动",GOLD,()->pin(lock,"")));
                for(int i=0;i<list.size();i++){
                    var key=list.getString(i);
                    String label=recipe?key.substring(key.indexOf(':')+1):name(item(key));
                    boolean chosen=current.equals(key);
                    String prefix=chosen?"✓ ":recipe && key.equals(focus.getString("recipe"))?"› ":"  ";
                    lines.add(new Line(prefix+label,key,chosen?TEAL:TEXT,()->pin(lock,key)));
                }
            }
        }
        details=lines;
        int end=auto || plan.getInt("max")<amount && plan.getInt("max")>0?h-70:h-49;
        int visible=Math.max(1,(end-base-26)/14);
        offset=Math.clamp(offset,0,Math.max(0,lines.size()-visible));
        for(int i=0;i<visible && offset+i<lines.size();i++) {
            var line=lines.get(i+offset);
            int top=base+26+i*14;
            if(px>=left && py>=top && py<top+14 && px<left+wide) {
                fill(g,left,top,wide,14,LINE);tooltip=line.tip;
            }
            text(g,line.label,left,top+3,wide-2,line.color);
            if(line.action!=null) hit(left,top,wide,14,line.action);
        }
        if(lines.size()>visible)fill(g,w-4,base+26+offset*visible*14/lines.size(),2,Math.max(3,visible*visible*14/lines.size()),TEAL);
    }

    private void pin(String key,String value){
        String path=key.substring(1);
        for(String other:List.copyOf(pins.getAllKeys()))if(other.substring(1).startsWith(path+".")
                || key.startsWith("i") && other.equals("r"+path))pins.remove(other);
        if(value.isEmpty())pins.remove(key);else pins.putString(key,value);
        changed();
    }
    void select(String path){selected=path;offset=0;}
    private void queue(GuiGraphics g,int px,int py) {
        text(g,"手动优先  ·  预留材料随任务保存",9,32,w-75,DIM);
        btn(g,"刷新",w-53,28,45,false,()->send(VIEW,new CompoundTag()));
        int rows=(h-74)/43;
        scroll=Math.clamp(scroll,0,Math.max(0,jobs.size()-rows));
        if(jobs.isEmpty())text(g,"还没有任务或补货规则",12,62,w-20,DIM);
        for(int i=0;i<rows && i+scroll<jobs.size();i++){
            var j=jobs.getCompound(i+scroll);
            int t=49+i*43;
            boolean rule=j.getInt("low")>0;
            fill(g,6,t,w-12,40,PANEL);
            var stack=ItemStack.parseOptional(minecraft.player.registryAccess(),j.getCompound("item"));
            g.renderItem(stack,x+11,y+t+5);
            String label=rule?"补货 "+j.getLong("stock")+"/"+j.getInt("n"):"×"+j.getInt("n");
            text(g,name(stack)+" "+label,31,t+6,w-179,TEXT);
            String progress=j.contains("total")?" "+j.getInt("done")+"/"+j.getInt("total")+" · 预留 "+j.getLong("reserved")+" EMC":"";
            text(g,j.getString("status")+progress,12,t+24,w-25,GOLD);
            if(manager) {
                if(rule)btn(g,"改",w-147,t+3,22,false,()->job(EDIT,j));
                btn(g,"置顶",w-122,t+3,32,false,()->job(FIRST,j));
                btn(g,j.getBoolean("paused")?"继续":"暂停",w-87,t+3,36,j.getBoolean("paused"),()->job(PAUSE,j));
            }
            if(manager || j.getBoolean("own") && !rule)
                btn(g,rule?"移除":"取消",w-48,t+3,36,false,()->job(CANCEL,j));
        }
        text(g,notice.isEmpty()?"共 "+jobs.size()+" 项 · 滚轮翻页":notice,9,h-16,w-18,DIM);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        int n=dy>0?-1:1;
        if(mode==1)scroll+=n;
        else if(searching)searchOffset=Math.clamp(searchOffset+3*n,0,Math.max(0,matches.size()-searchRows()));
        else if(mx>=x+side)offset=Math.clamp(offset+n,0,details.size());
        else tree.zoom(-n);
        return true;
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if(searching && key==256){searching=false;setFocused(null);return true;}
        if(searching && key==257 && !matches.isEmpty()){choose(matches.get(searchOffset));return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseClicked(double mx,double my,int b){
        int px=(int)mx-x,py=(int)my-y;
        if(mode==0 && search.isMouseOver(mx,my)) { searching=true;return super.mouseClicked(mx,my,b); }
        if(b==0)for(var hit:hits.reversed())if(hit.has(px,py)){
            searching=false;setFocused(null);hit.action.run();return true;
        }
        if(searching){
            searching=false;
            if(number.isMouseOver(mx,my) || low.isMouseOver(mx,my))return super.mouseClicked(mx,my,b);
            setFocused(null);return true;
        }
        if(mode==0 && px>4 && px<side-4 && py>=75 && py<h-29) {
            setFocused(null);
            if(plan!=null && tree.click(this,px,py,b))return true;
            panning=b==0;return true;
        }
        return super.mouseClicked(mx,my,b);
    }
    @Override public boolean mouseDragged(double mx,double my,int b,double dx,double dy) {
        if(panning){tree.pan(dx,dy);return true;}
        return super.mouseDragged(mx,my,b,dx,dy);
    }
    @Override public boolean mouseReleased(double mx,double my,int b){panning=false;return super.mouseReleased(mx,my,b);}
}
