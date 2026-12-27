package com.zhuyuhang.beyondemc.client;

import com.zhuyuhang.beyondemc.station.Face;
import com.zhuyuhang.beyondemc.station.ResourceChannel;
import com.zhuyuhang.beyondemc.station.Face.Rule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.function.Consumer;
import static com.zhuyuhang.beyondemc.station.StationPackets.*;
import static com.zhuyuhang.beyondemc.station.Face.SIZE;

public final class StationScreen extends Screen {
    static final int INK=0xff0b1824,BG=0xff132938,CELL=0xff203d50,LINE=0xff34566b,
            WHITE=0xffeffaff,DIM=0xffaac3d2,SEA=0xff69f4cf,AMBER=0xffffbf69,HOT=0xff20736a;
    static final String[] SIDES={"下","上","北","南","西","东"},DIR={"关闭","送出","收回","双向"},
            LINK={"","主动搬运","管道取放","主动+管道"},POWER={"始终运行","有信号","无信号","脉冲"},
            FILTER={"白名单","全收","排除"},MATCH={"精确","物品 ID","标签"};
    public int x,y,w,h;
    private int side,slot,rev,net,clip,turn,age,page,source,offset,amount=64,line;
    private boolean manager,armed,output=true,dirty,waiting,confirm,shared;
    private int pipeSide=-1;
    private final long session;
    private final int[] modes=new int[6];
    private CompoundTag stats=new CompoundTag();
    private Face f=new Face();
    private String note="",query="",tip="";
    private final List<ItemStack> all=new ArrayList<>(),stock=new ArrayList<>(),known=new ArrayList<>(),results=new ArrayList<>();
    private boolean catalogRequested;
    private int nextCatalog;
    private ItemStack hover=ItemStack.EMPTY;
    final SampleInventory inventory;
    private boolean bag,dock;
    private int listPage,pages=1,pendingPage=-1;
    private final List<Hit> hits=new ArrayList<>();
    private record Hit(int x,int y,int w,int h,Runnable run){
        boolean has(int a,int b){return a>=x && a<x+w && b>=y && b<y+h;}
    }
    private int mx,my;
    public StationScreen(long session){this(session,new SampleInventory());}
    StationScreen(long session,SampleInventory inventory){
        super(Component.literal("维度物流站"));this.session=session;this.inventory=inventory;
    }
    public static void accept(CompoundTag t){
        var mc=Minecraft.getInstance();
        if(mc.player==null)return;
        if(t.getBoolean("open"))mc.setScreen(new StationScreen(t.getLong("session")));
        if(mc.screen instanceof StationScreen s && s.session==t.getLong("session"))s.update(t);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float d){}
    @Override protected void init(){
        w=Math.min(426,width-(ModList.get().isLoaded("jei") && width>=418?100:8));
        dock=height>=360;
        h=Math.min(270,height-8);x=(width-w)/2;y=(height-panelHeight())/2;
        inventory.cancel();bag=false;
        fields();
    }
    int panelHeight(){return h+(dock?82:0);}
    private int inventoryX(){return page==1?w-183:gridX();}
    private int inventoryY(){return page==1?91:dock?h+3:149;}
    private boolean showBag(){return manager && (page==1 || page==0 && (bag || dock));}
    @Override public void tick(){
        if(++age%20==0)request(POLL,new CompoundTag());
    }
    private void request(int op,CompoundTag t){
        if(minecraft.player==null)return;
        t.putLong("session",session);t.putInt("op",op);t.putInt("rev",rev);
        if(!t.contains("side"))t.putInt("side",side);
        if(!t.contains("page"))t.putInt("page",listPage);
        PacketDistributor.sendToServer(new Request(t));
    }
    void update(CompoundTag t){
        if(t.getBoolean("close")){onClose();return;}
        if(t.contains("pipeSide")){pipeSide=t.getInt("pipeSide");shared=t.getBoolean("shared");}
        if(t.contains("catalog")){
            if(t.getBoolean("reset")){stock.clear();known.clear();}
            var list=t.getInt("catalog")==1?stock:known;
            for(var entry:t.getList("items",10)){
                var s=ItemStack.parseOptional(minecraft.player.registryAccess(),(CompoundTag)entry);
                if(!s.isEmpty())list.add(s);
            }
            if(page==1 && source==t.getInt("catalog"))find();
            return;
        }
        if(net!=t.getInt("net")){
            stock.clear();known.clear();catalogRequested=false;
        }
        manager=t.getBoolean("manager");armed=t.getBoolean("armed");net=t.getInt("net");
        stats=t.getCompound("stats");clip=t.getInt("clip");
        for(int i=0;i<6;i++)modes[i]=t.getInt("dir"+i);
        if(t.contains("face")){
            waiting=false;confirm=false;pendingPage=-1;inventory.cancel();
            if(t.getBoolean("open") || t.getInt("side")!=side){slot=0;bag=false;output=t.getInt("dir"+t.getInt("side"))!=2;}
            if(listPage!=t.getInt("page"))slot=0;
            listPage=t.getInt("page");pages=Math.max(1,t.getInt("pages"));
            side=t.getInt("side");
            f=Face.read(t.getCompound("face"),minecraft.player.registryAccess());
            rev=t.getInt("rev");dirty=false;page=0;note="";fields();
        }else if(rev!=t.getInt("rev")){
            if(dirty)note="设置有更新，请点撤销重新载入";
            else if(!waiting)load(side);
        }
        if(t.contains("note")){note=t.getString("note");waiting=false;}
    }
    private void load(int i){
        if(dirty && i!=side){note="请先保存或撤销当前面";return;}
        CompoundTag t=new CompoundTag();t.putInt("side",i);t.putInt("page",i==side?listPage:0);
        waiting=true;request(VIEW,t);
    }
    private void flip(int delta){
        int next=listPage+delta;
        boolean extendsList=dirty && listPage==pages && (Arrays.stream(f.out).anyMatch(Objects::nonNull)
                || Arrays.stream(f.in).anyMatch(Objects::nonNull));
        if(next<0 || next>=pages && (!manager || next>pages && !extendsList)){
            note=next<0?"已是第一页":"请先在当前空白页添加样品";return;
        }
        if(dirty){
            if(pendingPage!=next){pendingPage=next;note="再次点击保存并翻页，或点撤销放弃修改";return;}
            save(next);return;
        }
        var t=new CompoundTag();t.putInt("page",next);waiting=true;request(VIEW,t);
    }
    private void dirty(){dirty=true;note="";confirm=false;pendingPage=-1;}
    private Rule[] rules(){return output?f.out:f.in;}
    private Rule current(){return rules()[slot];}
    private int editX(){return w-118;}
    private int gridX(){return (editX()-171)/2;}
    private void box(int l,int top,int wide,String value,boolean numeric,Consumer<String> fn){
        var field=new EditBox(font,x+l,y+top,wide,15,Component.empty());
        field.setMaxLength(numeric?10:110);
        if(numeric)field.setFilter(s->s.matches("[0-9]*") && (s.isEmpty() || Long.parseLong(s)<=Integer.MAX_VALUE));
        field.setValue(value);field.setResponder(s->fn.accept(numeric && s.isEmpty()?"0":s));
        field.setEditable(manager || page==1);addRenderableWidget(field);
        if(page==1 || page==4)setInitialFocus(field);
    }
    private void fields(){
        clearWidgets();setFocused(null);
        if(page==1){box(9,51,w-18,query,false,s->{query=s;find();});return;}
        if(!manager || bag && page==0)return;
        if(page==3){
            var c=f.channels[medium];
            box(80,74,90,""+c.rate,true,s->{c.rate=Integer.parseInt(s);dirty();});
            return;
        }
        if(page==4){
            box(9,50,w-18,resourceSearch,false,s->{resourceSearch=s;filterResources();});
            return;
        }
        if(page==2){
            box(93,85,78,""+amount,true,s->amount=Integer.parseInt(s));
            box(93,108,78,""+line,true,s->line=Integer.parseInt(s));
            return;
        }
        int l=editX()+52;
        box(55,h-64,48,""+f.rate,true,s->{f.rate=Integer.parseInt(s);dirty();});
        box(152,h-64,46,""+f.batch,true,s->{f.batch=Integer.parseInt(s);dirty();});
        var r=current();if(r==null)return;
        box(l,91,58,""+r.keep,true,s->{r.keep=Integer.parseInt(s);dirty();});
        if(output){
            box(l,109,58,""+r.target,true,s->{r.target=Integer.parseInt(s);if(r.target==0)r.low=0;dirty();});
            box(l,127,58,""+r.low,true,s->{r.low=Integer.parseInt(s);dirty();});
        }else if(r.match==2)box(editX()+5,128,105,r.tag,false,s->{r.tag=s.replaceFirst("^#","");dirty();});
    }
    private void choose(int idx,ItemStack sample){
        if(!manager || sample.isEmpty() || waiting)return;
        if(idx<0){note="本页已满，请翻页或拖到指定槽位";return;}
        if(output)for(int i=0;i<SIZE;i++){
            if(f.out[i]!=null && f.out[i].matches(sample)){
                slot=i;page=0;note="已选中相同的送料规则";fields();return;
            }
        }
        slot=idx;rules()[idx]=new Rule(sample);dirty();page=0;fields();
    }
    public void ghost(int idx,ItemStack stack){choose(idx<0?slot:idx,stack);}
    public int cell(int px,int py){
        int col=px-gridX(),row=py-87;
        if(page!=0 || col<0 || col>=171 || row<0 || row>=57)return -1;
        return row/19*9+col/19;
    }
    private void save(){save(listPage);}
    private void save(int next){
        for(var c:f.channels){
            if(c.rate<1 || c.rate>ResourceChannel.LIMIT){note=MEDIA[c.kind]+"速率须在 1 至 21 亿之间";return;}
            if(c.kind!=1 && (c.direction&1)!=0 && c.out.isEmpty()){note="请选择送出的"+MEDIA[c.kind];return;}
            if(c.direction==3 && c.out.equals(c.in)){note="双向收发不可同种";return;}
        }
        if(f.rate>65536 || f.batch<1 || f.batch>65536){note="速率 0–65536，脉冲 1–65536";return;}
        for(var r:f.out)if(r!=null && r.target>0 && r.low>r.target){note="触发线不能超过目标";return;}
        if(minecraft.player==null)return;
        var data=f.save(minecraft.player.registryAccess());
        if(!fits(data)){note="本页组件过大，请把复杂样品分到其他页";return;}
        var t=new CompoundTag();t.put("face",data);t.putInt("next",next);waiting=true;request(SAVE,t);
    }
    private void startPicker(){
        page=1;note="";
        if(all.isEmpty())for(var item:BuiltInRegistries.ITEM)if(item!=Items.AIR)all.add(item.getDefaultInstance());
        if(!catalogRequested || age>=nextCatalog){catalogRequested=true;nextCatalog=age+20;request(CATALOG,new CompoundTag());}
        find();fields();
    }
    private void find(){
        offset=0;results.clear();
        String q=query.strip().toLowerCase(Locale.ROOT);
        var list=source==0?all:source==1?stock:known;
        for(var s:list){
            String id=CraftScreen.id(s);
            if(!q.isEmpty() && id.equals(q))results.addFirst(s);
            else if(q.isEmpty() || (q.startsWith("@")?id.split(":")[0].contains(q.substring(1)):
                    id.contains(q) || CraftScreen.name(s).toLowerCase(Locale.ROOT).contains(q)))results.add(s);
        }
    }
    private boolean over(int l,int t,int a,int b){return mx>=l && mx<l+a && my>=t && my<t+b;}
    private void fill(GuiGraphics g,int l,int t,int a,int b,int color){g.fill(x+l,y+t,x+l+a,y+t+b,color);}
    private void label(GuiGraphics g,String text,int l,int t,int max,int color){
        g.drawString(font,font.plainSubstrByWidth(text,Math.max(0,max)),x+l,y+t,color,false);
        if(font.width(text)>max && over(l,t,max,11))tip=text;
    }
    private void btn(GuiGraphics g,int l,int t,int a,String s,boolean active,String hint,Runnable fn){
        boolean hover=over(l,t,a,16);
        fill(g,l,t,a,16,hover?LINE:active?HOT:CELL);
        label(g,s,l+Math.max(2,(a-font.width(s))/2),t+4,a-3,active?SEA:WHITE);
        if(hover && !hint.isEmpty())tip=hint;
        hits.add(new Hit(l,t,a,16,fn));
    }
    private void edit(GuiGraphics g,int l,int t,int a,String s,String hint,Runnable fn){
        btn(g,l,t,a,s,false,hint,()->{if(manager){fn.run();dirty();fields();}});
    }
    private void icon(GuiGraphics g,int l,int t,ItemStack stack,boolean chosen){
        fill(g,l,t,18,18,chosen?SEA:over(l,t,18,18)?LINE:CELL);
        fill(g,l+1,t+1,16,16,chosen?HOT:INK);
        if(!stack.isEmpty()){
            g.renderItem(stack,x+l+1,y+t+1);
            if(over(l,t,18,18))hover=stack;
        }
    }
    @Override public void render(GuiGraphics g,int px,int py,float delta){
        mx=px-x;my=py-y;hits.clear();tip="";hover=ItemStack.EMPTY;
        fill(g,-x,-y,width,height,0xb0051017);
        int panel=page==0 && dock?panelHeight():h;
        fill(g,-1,-1,w+2,panel+2,LINE);fill(g,0,0,w,panel,INK);fill(g,0,0,w,23,BG);
        label(g,(pipeSide==side?(shared?"管站共享":"管道接入")+" · "+SIDES[side]+"面":"维度物流站")+"  /  "+(net<0?"未绑定":"网络 "+net),9,8,w-(pipeSide==side?244:195),SEA);
        if(page==0){
            if(pipeSide==side)btn(g,w-233,4,46,"管道",false,"管道设置 · 通道、优先级、限速及跨网 EMC",()->action(ROUTING,false));
            btn(g,w-184,4,46,"资源",Arrays.stream(f.channels).anyMatch(c->c.direction!=0),
                    "流体、FE 和 Mekanism 化学品",()->resources(medium));
            if(manager){
                btn(g,w-135,4,50,"换绑",net<0,"绑定当前网络并暂停",()->action(BIND,false));
                btn(g,w-82,4,52,armed?"运行中":"启用整站",armed,armed?"点击暂停整台物流站":"整站已暂停，点击后启用所有已配置的面",()->action(ARM,false));
            }else label(g,"只读",w-64,8,34,DIM);
        }
        btn(g,w-25,4,19,"×",false,"关闭",this::onClose);
        if(page==1)picker(g);else if(page==2)supply(g);else if(page==3)resourcePanel(g);else if(page==4)resourcePicker(g);else main(g);
        if(showBag()){
            var sample=inventory.render(g,x+inventoryX(),y+inventoryY(),px,py);
            if(!sample.isEmpty())hover=sample;
        }
        super.render(g,px,py,delta);
        if(inventory.cursor(g,px,py))return;
        if(!hover.isEmpty())g.renderTooltip(font,hover,px,py);
        else if(!tip.isEmpty())g.renderTooltip(font,Component.literal(tip),px,py);
    }
    private void action(int op,boolean all){
        if(dirty){note="请先保存或撤销当前面";return;}
        var t=new CompoundTag();t.putBoolean("all",all);t.putInt("turn",turn);
        if(op==COPY || op==PASTE)confirm=false;
        request(op,t);
    }
    private void navigation(GuiGraphics g,int left,int top){
        btn(g,left,top,20,"<",false,"上一页",()->flip(-1));
        label(g,(listPage+1)+"/"+Math.max(pages,listPage+1),left+24,top+4,44,SEA);
        boolean last=listPage+1>=pages;
        btn(g,left+69,top,20,last && manager?"+":">",false,"下一页 · 末页后可继续添加",()->flip(1));
    }
    private void main(GuiGraphics g){
        int step=(w-12)/6;
        for(int i=0;i<6;i++){
            int a=i;int mode=i==side?f.arrows():modes[i];
            var row=stats.getCompound(""+i);
            btn(g,6+i*step,26,step-2,SIDES[i]+" "+DIR[mode],i==side,
                    "送 "+row.getLong("out")+"/秒  收 "+row.getLong("in")+"/秒  "+row.getString("why"),
                    ()->{if(!dirty)load(a);else note="请先保存或撤销";});
        }
        int col=(w-12)/4;
        edit(g,6,46,col-2,"物品 "+DIR[f.direction],"此面的物品物流方向",()->f.direction=(f.direction+1)%4);
        edit(g,6+col,46,col-2,LINK[f.connection],"主动对接相邻容器或由管道取放",()->f.connection=f.connection%3+1);
        String input=f.signalInput==0?"全站":SIDES[f.signalInput-1];
        edit(g,6+2*col,46,col-2,POWER[f.redstone]+(f.redstone==0?"":" · "+input),
                "点击切换模式，Shift 点击切换信号来源（"+input+"）",()->{
                    if(hasShiftDown())f.signalInput=(f.signalInput+1)%7;
                    else f.redstone=(f.redstone+1)%4;
                });
        edit(g,6+3*col,46,col-2,"收 · "+FILTER[f.filter],"收回过滤方式，送料项永不回收",()->f.filter=(f.filter+1)%3);
        int l=editX();
        fill(g,l,66,115,h-113,BG);
        int tab=(l-12)/(manager && !dock?4:3);
        btn(g,7,66,tab-2,"送出",output,"从网络到机器",()->{output=true;slot=0;fields();});
        btn(g,7+tab,66,tab-2,"收回",!output,"从机器到网络",()->{output=false;slot=0;fields();});
        if(manager)btn(g,7+tab*2,66,tab-2,"搜索",false,"搜索物品或从 JEI 拖入",this::startPicker);
        if(manager && !dock)btn(g,7+tab*3,66,tab-2,bag?"返回":"背包",bag,"拖入样品，点击自动填空",()->{bag=!bag;fields();});
        for(int i=0;i<SIZE;i++){
            var r=rules()[i];int a=gridX()+i%9*19,b=87+i/9*19;
            icon(g,a,b,r==null?ItemStack.EMPTY:r.item,i==slot);
            if(r!=null && r.priority)fill(g,a+1,b+1,4,3,AMBER);
        }
        if(bag){
            label(g,"背包取样",l+6,73,104,SEA);
            label(g,"拖到左侧名单",l+6,93,104,WHITE);
            label(g,"单击填入空位",l+6,109,104,DIM);
            label(g,"不会消耗物品",l+6,125,104,DIM);
            btn(g,l+5,144,106,"返回设置",true,"",()->{bag=false;fields();});
            if(manager)btn(g,l+5,164,106,dirty?"保存 *":"保存",true,"保存当前面",this::save);
            navigation(g,l+5,183);
            label(g,note,l+5,206,105,AMBER);
            return;
        }
        var r=current();
        label(g,r==null?"选择物品规则":CraftScreen.name(r.item),l+6,72,104,SEA);
        if(r!=null){
            label(g,output?"网留底":"机留底",l+5,95,46,DIM);
            if(output){
                label(g,"补到",l+5,113,46,DIM);label(g,"低于",l+5,131,46,DIM);
                edit(g,l+5,146,66,r.buy?"可用 EMC":"仅实物","实物优先，保底以上补缺",()->r.buy=!r.buy);
                if(manager)btn(g,l+5,165,106,"设置网络常备",false,"打开全网自动合成补货",()->{
                    if(dirty){note="请先保存";return;}
                    page=2;note="";fields();supplyRequest(0);
                });
            }else{
                edit(g,l+5,109,106,MATCH[r.match],"精确 → 物品 ID → 标签",()->{
                    r.match=(r.match+1)%3;
                    if(r.match==2)r.tag=r.item.getTags().map(tag->tag.location().toString()).sorted().findFirst().orElse("");
                });
                edit(g,l+5,146,66,r.physical?"仅存实物":"跟随网络","仅存实物不会折算",()->r.physical=!r.physical);
                label(g,f.filter==2?"清单物品不收":r.match==2?"上方可改标签":"送出项禁止回收",l+5,170,105,DIM);
            }
            edit(g,l+74,146,37,r.priority?"优先":"普通","先处理优先项",()->r.priority=!r.priority);
        }else{
            label(g,"左键选择槽位",l+7,94,102,DIM);label(g,"右键清除规则",l+7,110,102,DIM);
            label(g,"JEI 可直接拖入",l+7,126,102,DIM);label(g,"补到 0 持续送",l+7,145,102,AMBER);
        }
        var stat=stats.getCompound(""+side);
        navigation(g,7,147);
        if(output)btn(g,99,147,l-105,new String[]{"手动名单","跟随·实物","跟随+EMC"}[f.follow],f.follow!=0,
                "点击切换 · 跟随同色送入白名单，保留网留底和仅实物限制",()->{
                    if(manager){
                        f.follow=(f.follow+1)%3;dirty();
                        note=switch(f.follow){
                            case 1->"跟随同色送入白名单，仅供实物，无需逐项添加";
                            case 2->"跟随白名单，允许用保底以上的 EMC 补缺";
                            default->"仅供手动名单中的物品";
                        };
                    }
                });
        if(h>=250)label(g,"物品 送 "+stat.getLong("out")+"/秒  收 "+stat.getLong("in")+"/秒",8,171,l-14,WHITE);
        if(dock && manager){
            label(g,"背包取样",l+6,h+14,104,SEA);
            label(g,"拖到指定槽位",l+6,h+32,104,WHITE);
            label(g,"单击填入空位",l+6,h+48,104,DIM);
        }
        label(g,"面限速",8,h-60,46,DIM);label(g,"脉冲",112,h-60,37,DIM);
        if(!manager){
            label(g,""+f.rate,55,h-60,46,WHITE);label(g,""+f.batch,152,h-60,44,WHITE);
            if(r!=null){
                if(!output && r.match==2)label(g,"#"+r.tag,l+5,132,105,WHITE);
                label(g,""+r.keep,l+53,95,56,WHITE);
                if(output){label(g,""+r.target,l+53,113,56,WHITE);label(g,""+r.low,l+53,131,56,WHITE);}
            }
        }
        if(manager){
            int t=h-43;
            btn(g,6,t,43,"复制面",false,"复制当前面",()->action(COPY,false));
            btn(g,52,t,47,"复制站",false,"复制六面规则，不含绑定",()->action(COPY,true));
            if(clip==2)btn(g,102,t,39,turn*90+"°",false,"水平顺时针旋转",()->{turn=(turn+1)%4;confirm=false;});
            if(clip>0)btn(g,144,t,52,confirm?"确认覆盖":clip==2?"粘贴站":"粘贴面",confirm,"粘贴后整站暂停",()->{
                if(confirm){action(PASTE,false);confirm=false;}else{confirm=true;note="再次点击确认覆盖";}
            });
            btn(g,w-115,t,43,"撤销",false,"重读此面",()->load(side));
            btn(g,w-69,t,62,dirty?"保存 *":"保存",true,"保存当前面",this::save);
        }
        String message=note.isEmpty()?(stat.contains("why")?stat.getString("why"):"等待")+" · 限速 0 跟随服务器，补到 0 持续送":note;
        if(!armed && manager && (note.isEmpty() || note.equals("已保存此面") || note.equals("已暂停")))
            message=(note.equals("已保存此面")?"已保存 · ":"")+"整站已暂停，确认各面后点击右上角「启用整站」";
        label(g,message,9,h-18,w-17,note.isEmpty() && armed?DIM:AMBER);
    }

    private static final String[] MEDIA={"流体","能量 FE","化学品"};
    private int medium,resourceOffset;
    private boolean sending;
    private String resourceSearch="";
    private final Map<String,String> names=new LinkedHashMap<>();
    private final List<String> matches=new ArrayList<>();

    private void resources(int kind){
        page=3;medium=kind;note="";names.clear();
        ResourceChannel.choices(kind,names::put);
        fields();
    }
    private void filterResources(){
        resourceOffset=0;matches.clear();
        String q=resourceSearch.strip().toLowerCase(Locale.ROOT);
        names.forEach((id,name)->{
            if(q.isEmpty() || (q.startsWith("@")?id.split(":")[0].contains(q.substring(1)):
                    id.contains(q) || name.toLowerCase(Locale.ROOT).contains(q)))matches.add(id);
        });
    }
    private void selectResource(boolean send){
        if(!manager)return;
        sending=send;page=4;resourceSearch="";filterResources();fields();
    }
    void setResource(boolean send,String id){
        if(page<3 || !manager || waiting || !id.isEmpty() && !names.containsKey(id))return;
        var c=f.channels[medium];
        if(send)c.out=id;else c.in=id;
        dirty();page=3;fields();
    }
    private void resourcePanel(GuiGraphics g){
        var c=f.channels[medium];
        int col=(w-16)/3;
        for(int i=0;i<3;i++){
            int kind=i;
            btn(g,8+i*col,28,col-2,MEDIA[i]+" "+DIR[f.channels[i].direction],medium==i,
                    "本面独立设置，同时生效",()->resources(kind));
        }
        if(medium==ResourceChannel.CHEMICAL && !ResourceChannel.MEK){
            label(g,"不可用",10,54,col-4,AMBER);
        }else edit(g,8,50,col-2,DIR[c.direction],"相对于维度网络的方向",()->c.direction=(c.direction+1)%(medium==1?3:4));
        edit(g,8+col,50,col-2,LINK[c.connection],"主动与管道共用本面额度",()->c.connection=c.connection%3+1);
        label(g,SIDES[side]+"面 · "+POWER[f.redstone],14+2*col,54,col-10,SEA);
        String unit=medium==1?"FE":medium==0?"mB":"单位";
        label(g,"每刻上限",9,78,65,DIM);
        if(!manager)label(g,""+c.rate,82,78,86,WHITE);
        label(g,unit+" / 方向 · 脉冲按此量",176,78,w-182,DIM);
        if(medium==1){
            label(g,"能量只搬运网络中的 FE，不消耗 EMC。",9,106,w-18,WHITE);
            label(g,"为避免回流，同一面只能送出或收回。",9,129,w-18,DIM);
        }else if(medium==2 && !ResourceChannel.MEK){
            label(g,"未安装 Mekanism，化学品通道不可用。",9,109,w-18,AMBER);
        }else{
            for(int i=0;i<2;i++){
                boolean send=i==0;
                String id=send?c.out:c.in;
                int top=97+22*i;
                label(g,send?"送出":"收回",9,top+4,50,DIM);
                btn(g,57,top,w-112,id.isEmpty()?(send?"点击选择资源":"全部 · 排除送出项"):names.getOrDefault(id,id),
                        (c.direction&(send?1:2))!=0,id.isEmpty()?"搜索名称或注册名，支持 JEI 拖入":id,()->selectResource(send));
                if(manager)btn(g,w-52,top,43,"清空",false,"",()->setResource(send,""));
            }
            label(g,"收回留空时允许全部，自动排除同面送出项。",9,143,w-18,DIM);
        }
        var row=stats.getCompound(""+side);
        label(g,"送 "+row.getLong("sent"+medium)+"    收 "+row.getLong("received"+medium)+" "+unit+"/秒",9,161,w-18,SEA);
        String why=!armed?"整站暂停，请返回物品页启用整站":row.getString("why").equals("等待回库")?"等待回库":row.getString("why"+medium);
        label(g,note.isEmpty()?why:note,9,177,w-18,AMBER);
        btn(g,8,h-28,80,"返回物品",false,"保留当前面未保存的改动",this::back);
        if(manager)btn(g,w-105,h-28,96,dirty?"保存此面 *":"保存此面",true,"同时保存物品与资源配置",this::save);
    }
    private int resourceRows(){return Math.max(1,(h-83)/18);}
    private void resourcePicker(GuiGraphics g){
        label(g,MEDIA[medium]+" / "+(sending?"送出":"收回")+" · 名称、ID 或 @模组",9,32,w-78,SEA);
        btn(g,w-65,28,56,"返回",false,"",()->resources(medium));
        for(int i=0;i<resourceRows() && resourceOffset+i<matches.size();i++){
            String id=matches.get(resourceOffset+i);
            btn(g,9,70+i*18,w-18,names.get(id)+"   "+id,false,id,()->setResource(sending,id));
        }
        label(g,"共 "+matches.size()+" 项 · 滚轮翻页",9,h-13,w-16,DIM);
    }
    String resourceIngredient(Object ingredient){
        if(page!=3 || !manager || waiting || medium==1)return null;
        String id=ResourceChannel.ingredient(medium,ingredient);
        return id!=null && names.containsKey(id)?id:null;
    }
    private void supplyRequest(int n){
        var t=new CompoundTag();t.putInt("index",listPage*SIZE+slot);t.putInt("amount",n);
        t.putInt("low",line==0?n:line);request(SUPPLY,t);
    }
    private void back(){page=0;note="";inventory.cancel();fields();}
    private void supply(GuiGraphics g){
        label(g,"全网常备  /  "+CraftScreen.name(current().item),10,37,w-20,SEA);
        label(g,"自动合成后存回网络，已有规则不会被覆盖",10,57,w-20,DIM);
        label(g,"目标库存",11,89,77,WHITE);label(g,"低于",11,112,77,WHITE);
        label(g,"1–65536",178,89,w-186,DIM);label(g,"0 跟随目标",178,112,w-186,DIM);
        label(g,note,10,143,w-20,AMBER);
        btn(g,10,h-29,56,"返回",false,"",this::back);
        btn(g,w-116,h-29,106,"创建常备规则",true,"使用网络自动补货权限",()->{
            if(amount<1 || amount>65536 || line>amount)note="请检查数量和触发线";
            else supplyRequest(amount);
        });
    }
    private void picker(GuiGraphics g){
        for(int i=0;i<3;i++){
            int a=i;
            btn(g,8+66*i,28,63,new String[]{"全部","网络实物","已学习"}[i],source==i,"",()->{source=a;find();});
        }
        btn(g,w-60,28,51,"返回",false,"",this::back);
        int left=w-183,rows=(h-97)/20;
        for(int i=0;i<rows && i+offset<results.size();i++){
            int top=73+i*20;
            var stack=results.get(i+offset);
            fill(g,8,top,left-16,19,over(8,top,left-16,19)?HOT:BG);
            icon(g,9,top,stack,false);label(g,CraftScreen.name(stack),30,top+5,left-39,WHITE);
            if(over(8,top,left-16,19))hover=stack;
            hits.add(new Hit(8,top,left-16,19,()->choose(slot,stack)));
        }
        label(g,"背包 · 点击取样或拖到下方",left,77,176,DIM);
        for(int i=0;i<SIZE;i++){
            var r=rules()[i];
            icon(g,left+i%9*19,171+i/9*19,r==null?ItemStack.EMPTY:r.item,i==slot);
        }
        label(g,"匹配 "+results.size()+" 项 · 滚轮翻页",8,h-17,left-12,DIM);
    }
    @Override public boolean mouseClicked(double px,double py,int b){
        if(waiting)return true;
        int u=(int)px-x,v=(int)py-y;
        if(b==0 && showBag() && inventory.press(u-inventoryX(),v-inventoryY()))return true;
        if(page==1 && b==0){
            int to=SampleInventory.cell(u-inventoryX(),v-171,3);
            if(to>=0){slot=to;return true;}
        }
        int i=cell(u,v);
        if(i>=0){
            if(b==1 && manager){rules()[i]=null;dirty();}
            else if(b==0 && !bag && slot==i && current()==null && manager){startPicker();return true;}
            slot=i;fields();return true;
        }
        if(b==0)for(var hit:hits.reversed())if(hit.has(u,v)){
            setFocused(null);hit.run.run();return true;
        }
        return super.mouseClicked(px,py,b);
    }
    @Override public boolean mouseReleased(double px,double py,int b){
        int u=(int)px-x,v=(int)py-y;
        if(b==0 && showBag() && inventory.release(u-inventoryX(),v-inventoryY(),
                page==1?SampleInventory.cell(u-inventoryX(),v-171,3):cell(u,v),
                (i,s)->choose(i<0?SampleInventory.next(rules(),slot):i,s)))return true;
        return super.mouseReleased(px,py,b);
    }
    @Override public boolean mouseScrolled(double px,double py,double dx,double dy){
        if(page==4){
            resourceOffset=Math.clamp(resourceOffset+(dy<0?3:-3),0,Math.max(0,matches.size()-resourceRows()));
            return true;
        }
        if(page!=1)return super.mouseScrolled(px,py,dx,dy);
        offset=Math.clamp(offset+(dy<0?3:-3),0,Math.max(0,results.size()-(h-97)/20));return true;
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==256 && bag && page==0){bag=false;inventory.cancel();fields();return true;}
        if(key==256 && page==4){resources(medium);return true;}
        if(key==257 && page==4 && !matches.isEmpty()){setResource(sending,matches.get(resourceOffset));return true;}
        if(key==256 && page!=0){back();return true;}
        if(key==257 && page==1 && !results.isEmpty()){choose(slot,results.get(offset));return true;}
        return super.keyPressed(key,scan,mods);
    }
    public List<net.minecraft.client.renderer.Rect2i> targets(){
        if(!manager || waiting || page>=2)return List.of();
        var list=new ArrayList<net.minecraft.client.renderer.Rect2i>();
        for(int i=0;i<SIZE;i++)list.add(new net.minecraft.client.renderer.Rect2i(
                x+(page==1?w-183:gridX())+i%9*19,y+(page==1?171:87)+i/9*19,18,18));
        return list;
    }
}
