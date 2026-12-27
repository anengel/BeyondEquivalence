package com.zhuyuhang.beyondemc.client;

import com.zhuyuhang.beyondemc.station.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.function.*;
import static com.zhuyuhang.beyondemc.station.PipePackets.*;
import static com.zhuyuhang.beyondemc.station.PipeConfig.*;
import static com.zhuyuhang.beyondemc.client.StationScreen.*;

public final class PipeScreen extends Screen {
    private static final String[] MODE={"关闭","抽取","送入","双向"}, ROUTES={"轮流分批","就近优先","顺序填满"},
            COLORS={"无色","白","橙","品红","淡蓝","黄","黄绿","粉","灰","淡灰","青","紫","蓝","棕","绿","红","黑"};
    public int x,y,w,h;
    private final long id;
    final SampleInventory inventory;
    private boolean dock,bag;
    private long rev;
    private int age,page,idx,kind,side,slot,start,route,rate,offset,mx,my;
    private boolean lights,direct,confirmShare;
    private CompoundTag saved;
    private String deviceLabel(){return device.isEmpty()?"设备端口":device;}
    private String name="",note="",query="",device="",tip="";
    private CompoundTag data=new CompoundTag(),port=new CompoundTag();
    PipeConfig c=new PipeConfig(0);
    private final Set<Integer> marked=new LinkedHashSet<>();
    private record Hit(int l,int t,int width,int height,Runnable action){}
    private record Choice(String name,String id,ItemStack sample){}
    private final List<Hit> hits=new ArrayList<>();
    private final List<Choice> choices=new ArrayList<>(),found=new ArrayList<>();
    PipeScreen(long id){this(id,new SampleInventory());}
    PipeScreen(long id,SampleInventory inventory){
        super(Component.literal("维度物流管"));this.id=id;this.inventory=inventory;
    }
    public static void accept(CompoundTag t){
        var mc=Minecraft.getInstance();
        if(mc.player==null)return;
        if(t.getBoolean("open"))mc.setScreen(new PipeScreen(t.getLong("id")));
        if(mc.screen instanceof PipeScreen s && s.id==t.getLong("id"))s.update(t,mc.player.registryAccess());
    }
    void update(CompoundTag t,net.minecraft.core.HolderLookup.Provider registry){
        if(t.getBoolean("close")){onClose();return;}
        if(page!=0 && t.getInt("op")==POLL && !t.getBoolean("open"))return;
        if(rev!=t.getLong("rev"))marked.clear();
        data=t;rev=t.getLong("rev");start=t.getInt("start");
        if(t.contains("cfg")){
            if(t.getBoolean("open"))direct=true;
            idx=t.getInt("idx");kind=t.getInt("kind");slot=0;confirmShare=false;
            c=PipeConfig.read(kind,t.getCompound("cfg"),registry);
            side=c.mode==2?1:0;
            port=row(idx-start);
            String id=port.getString("device");
            device=SIDES[port.getInt("side")^1]+"面 · "+id.substring(id.indexOf(':')+1)+" "+BlockPos.of(port.getLong("pos")).toShortString();
            go(1);
            saved=snapshot(registry);
        }else if(t.getInt("op")!=POLL){
            if(t.getBoolean("ok") || t.getInt("op")==VIEW)go(0);
            else if(t.getString("note").contains("管线已变化"))go(0);
        }
        if(t.contains("note"))note=t.getString("note");
        if(t.getInt("op")==PASTE && t.getBoolean("ok"))marked.clear();
    }
    CompoundTag row(int i){return data.getList("ends",10).getCompound(i);}
    private boolean shared(){return port.getBoolean("shared");}
    private CompoundTag snapshot(net.minecraft.core.HolderLookup.Provider registry){
        var t=c.save(registry);
        // An empty FE limit field is not an edit.
        if(c.kind==2)t.getList("rules",10).removeIf(v->{
            var r=(CompoundTag)v;
            return r.getInt("keep")==0 && r.getInt("target")==0 && r.getInt("low")==0;
        });
        return t;
    }
    private boolean clean(){
        if(saved==null || saved.equals(snapshot(minecraft.player.registryAccess())))return true;
        note="请先保存当前设置，或返回整线放弃修改";return false;
    }
    private void request(int op){request(op,kind);}
    private void request(int op,int medium){
        var t=new CompoundTag();
        t.putLong("id",id);t.putLong("rev",rev);t.putInt("idx",idx);t.putInt("kind",medium);t.putInt("start",start);t.putInt("op",op);
        if(op==SHARE)t.putBoolean("shared",!shared());
        if(op==SAVE){
            if(c.rate<1){note="速率不能为 0";return;}
            var cfg=c.save(minecraft.player.registryAccess());
            if(!StationPackets.fits(cfg)){note="样品数据过大";return;}
            t.put("cfg",cfg);
        }
        if(op==PipePackets.LINE){t.putInt("route",route);t.putInt("rate",rate);t.putBoolean("lights",lights);}
        if(op==FRIEND){t.putString("name",name.trim());t.putBoolean("remove",remove);}
        if(op==PASTE)t.putIntArray("indices",marked.stream().mapToInt(i->i).toArray());
        PacketDistributor.sendToServer(new Request(t));
    }
    private boolean remove;
    @Override public void tick(){if(page==0 && ++age%20==0 && minecraft.player!=null)request(POLL);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float d){}
    @Override protected void init(){
        w=Math.min(430,width-(ModList.get().isLoaded("jei") && width>415?100:8));
        dock=height>=360;
        h=Math.min(268,height-6);x=(width-w)/2;y=(height-panelHeight())/2;
        inventory.cancel();bag=false;fields();
    }
    int panelHeight(){return h+(dock?82:0);}
    private boolean showBag(){return kind==0 && !shared() && (page==2 || page==1 && (bag || dock));}
    private int inventoryX(){return page==2?w-182:8;}
    private int inventoryY(){return page==2?73:dock?h+3:154;}
    void go(int n){
        inventory.cancel();bag=false;
        if(n==1)kind=c.kind;
        if(n==0)direct=false;
        page=n;note="";confirmShare=false;fields();
    }
    private void box(int l,int top,int len,String value,boolean number,Consumer<String> set){
        var box=new EditBox(font,x+l,y+top,len,15,Component.empty());
        box.setMaxLength(number?10:140);
        if(number)box.setFilter(s->s.matches("[0-9]*") && (s.isEmpty() || Long.parseLong(s)<=MAX));
        box.setValue(value);
        box.setResponder(s->set.accept(number && s.isEmpty()?"0":s));
        addRenderableWidget(box);
        if(!number)setInitialFocus(box);
    }
    private void number(int l,int top,int len,int v,IntConsumer set){
        box(l,top,len,""+v,true,s->set.accept(Integer.parseInt(s)));
    }
    private Entry current(){return c.rules[side][slot];}
    private void fields(){
        clearWidgets();setFocused(null);
        if(page==2)box(9,31,w-18,query,false,s->{query=s;search();});
        if(page==3){
            number(113,62,96,rate,n->rate=n);
            if(data.getBoolean("owner"))box(10,139,w-20,name,false,s->name=s);
        }
        if(page!=1)return;
        if(shared() || c.mode!=2 || c.signal==3)number(55,52,86,c.rate,n->c.rate=n);
        number(189,52,36,c.priority,n->c.priority=Math.min(99,n));
        if(shared() || bag)return;
        if(kind==2 && current()==null)c.rules[side][0]=new Entry();
        var e=current();if(e==null)return;
        if(side==0)number(62,170,90,e.keep,n->e.keep=n);
        else{
            number(52,170,88,e.low,n->e.low=n);
            number(211,170,88,e.target,n->e.target=n);
        }
        if(kind==0 && e.sample.match==2)box(116,190,w-127,e.sample.tag,false,s->e.sample.tag=s.replace("#",""));
    }
    private void label(GuiGraphics g,String text,int l,int t,int len,int color){
        String s=font.plainSubstrByWidth(text,Math.max(1,len));
        if(!s.equals(text) && mx>=l && mx<l+len && my>=t-2 && my<t+11)tip=text;
        g.drawString(font,s,x+l,y+t,color,false);
    }
    private void button(GuiGraphics g,int l,int t,int len,String text,boolean active,Runnable action){
        boolean over=mx>=l && mx<l+len && my>=t && my<t+16;
        g.fill(x+l,y+t,x+l+len,y+t+16,over?StationScreen.LINE:active?HOT:CELL);
        label(g,text,l+Math.max(3,(len-font.width(text))/2),t+4,len-5,active?SEA:WHITE);
        hits.add(new Hit(l,t,len,16,action));
    }
    @Override public void render(GuiGraphics g,int px,int py,float delta){
        hits.clear();tip="";mx=px-x;my=py-y;
        g.fill(0,0,width,height,0xac051017);
        int panel=page==1 && dock && showBag()?panelHeight():h;
        g.fill(x-1,y-1,x+w+1,y+panel+1,StationScreen.LINE);g.fill(x,y,x+w,y+panel,BG);g.fill(x,y,x+w,y+23,INK);
        String title=switch(page){case 1->MEDIA[kind]+"  /  "+deviceLabel();case 2->"样品库   搜索名称、注册名、@模组";
            case 3->"整线设置  /  "+MEDIA[kind];case 4->"批量粘贴预览";default->"维度物流管   "+data.getInt("size")+" 管段   "+data.getInt("count")+" 端口";};
        label(g,title,9,8,w-114,SEA);
        button(g,w-51,4,44,page==0?"关闭":page==1?"整线":"返回",false,()->{if(page==1)go(0);else back();});
        if(page==0)overview(g);
        if(page==1)edit(g);
        if(page==2)picker(g);
        if(page==3)line(g);
        if(page==4)preview(g);
        if(!note.isEmpty())label(g,note,bag?187:8,h-14,bag?w-194:w-16,AMBER);
        ItemStack over=showBag()?inventory.render(g,x+inventoryX(),y+inventoryY(),px,py):ItemStack.EMPTY;
        super.render(g,px,py,delta);
        if(inventory.cursor(g,px,py))return;
        if(!over.isEmpty())g.renderTooltip(font,over,px,py);
        else if(!tip.isEmpty())g.renderTooltip(font,Component.literal(tip),px,py);
    }
    private void back(){if(page==0 || page==1 && direct)onClose();else go(page==2?1:0);}
    private int rows(){return Math.max(1,(h-104)/19);}
    private void scroll(int n){start=Math.clamp(start+n,0,Math.max(0,data.getInt("count")-rows()));request(POLL);}
    private void overview(GuiGraphics g){
        button(g,w-105,4,50,"整线设置",false,()->{
            route=data.getInt("route");lights=data.getBoolean("lights");rate=data.getIntArray("rates")[kind];go(3);
        });
        int m=ResourceChannel.MEK?4:3,step=(w-14)/m;
        for(int i=0;i<m;i++){int k=i;button(g,7+i*step,28,step-2,MEDIA[k],kind==k,()->kind=k);}
        label(g,"设备 · 坐标 · 机器接入面",30,50,w-155,DIM);
        label(g,"每秒抽取 / 送入",w-118,50,110,DIM);
        for(int j=0;j<Math.min(rows(),data.getList("ends",10).size());j++){
            int i=j+data.getInt("start"),t=63+j*19;var r=row(j);var pos=BlockPos.of(r.getLong("pos"));
            String dev=r.getString("device");
            button(g,7,t,17,marked.contains(i)?"✓":"+",marked.contains(i),()->{
                if(!marked.remove(i)){
                    if(!dev.equals(data.getString("clip"))){note="先进入同类设备端口复制配置";return;}
                    marked.add(i);
                }
            });
            String desc=(r.getBoolean("shared")?"共享站":dev.substring(dev.indexOf(':')+1))+" "+pos.toShortString()+" "+SIDES[r.getInt("side")^1];
            button(g,27,t,w-151,desc,r.getInt("mode"+kind)!=0,()->{idx=i;start=data.getInt("start");request(VIEW);});
            String status=r.getBoolean("pause")?"已更换 · 请确认":r.contains("pending")?"待退 "+MEDIA[r.getInt("kind")]+r.getLong("pending"):
                    r.getBoolean("station") && !r.getBoolean("armed")?"整站暂停":
                    r.getInt("mode"+kind)==0?"已关闭":r.getLongArray("out")[kind]+" / "+r.getLongArray("in")[kind];
            label(g,status,w-119,t+4,115,r.getBoolean("pause") || r.contains("pending") || status.equals("整站暂停")?AMBER:WHITE);
        }
        button(g,7,h-37,37,"上页",false,()->scroll(-rows()));
        button(g,47,h-37,37,"下页",false,()->scroll(rows()));
        label(g,"第 "+(data.getInt("count")==0?0:start+1)+" 项起",92,h-33,w-196,DIM);
        button(g,w-102,h-37,94,"粘贴预览 ("+marked.size()+")",!marked.isEmpty(),()->{if(!marked.isEmpty())go(4);});
        if(note.isEmpty())label(g,!data.getBoolean("safe")?"暂停 · 需网络管理者重新确认端口":!data.getBoolean("manage")?"只读 · 缺少网络管理权限":"点设备编辑 · 复制后点 + 多选同类端口",8,h-14,w-14,DIM);
    }
    private void line(GuiGraphics g){
        button(g,9,32,94,ROUTES[route],true,()->route=(route+1)%3);
        button(g,108,32,94,lights?"流光开启":"流光关闭",lights,()->lights=!lights);
        button(g,w-95,32,86,"保存整线",true,()->request(PipePackets.LINE));
        label(g,"该类资源每刻限额",10,65,101,WHITE);
        label(g,"填 0 跟随最快抽取端口的 8 倍，最高 21 亿",10,87,w-20,DIM);
        label(g,"服务器上限  "+data.getInt("maximum")+" / 刻",10,102,w-20,DIM);
        if(!data.getBoolean("owner"))return;
        label(g,"成员管理   输入在线玩家名或 UUID",10,121,w-20,SEA);
        button(g,9,161,82,"授权管理",false,()->{remove=false;request(FRIEND);});
        button(g,96,161,82,"移除授权",false,()->{remove=true;request(FRIEND);});
    }
    private void preview(GuiGraphics g){
        label(g,"覆盖 "+marked.size()+" 个 "+data.getString("clip")+" 端口的全部规则",9,35,w-18,AMBER);
        for(int k=0;k<(ResourceChannel.MEK?4:3);k++)label(g,MEDIA[k]+"   "+MODE[data.getInt("copy"+k)]+" · "+COLORS[data.getInt("color"+k)]+" · "+data.getInt("speed"+k)+"/刻 · "+data.getInt("rules"+k)+" 条规则",12,60+k*18,w-24,WHITE);
        label(g,data.getBoolean("cross")?"跨网允许 EMC":"跨网仅实物",9,132,w-18,AMBER);
        label(g,"保留设备绑定和管线权限，重置脉冲。",9,148,w-18,DIM);
        button(g,9,172,128,"确认覆盖并启用",true,()->request(PASTE));
    }
    private void channels(GuiGraphics g){
        int left=187,col=(w-left-5)/2;
        for(int i=0;i<(ResourceChannel.MEK?4:3);i++){
            int k=i;
            button(g,left+i%2*col,94+i/2*19,col-3,MEDIA[k],kind==k,()->{
                if(kind!=k && clean())request(VIEW,k);
            });
        }
        if(!port.getBoolean("station"))return;
        if(port.getBoolean("near") && !port.getBoolean("pause"))
            button(g,left,132,col-3,"站设置",true,()->{if(clean())request(STATION);});
        button(g,left+col,132,col-3,confirmShare?"再点确认":shared()?"改独立":"共享",shared(),()->{
            if(!clean())return;
            if(confirmShare){request(SHARE);confirmShare=false;return;}
            confirmShare=true;
            note=shared()?"将恢复原管道的独立方向、红石和过滤规则":"四类资源将改用站面方向、红石和过滤，保留管道通道与限速";
        });
    }
    private void edit(GuiGraphics g){
        if(!shared())button(g,w-106,4,50,"复制",false,()->{if(clean())request(COPY);});
        if(shared())label(g,"共享站面",9,33,60,SEA);
        else button(g,7,29,60,MODE[c.mode],c.mode!=0,()->{
            c.mode=(c.mode+1)%(kind==2?3:4);side=c.mode==2?1:0;slot=0;fields();
        });
        button(g,70,29,71,"通道 "+COLORS[c.color],true,()->c.color=(c.color+1)%17);
        if(shared())label(g,"站控红石",149,33,72,DIM);
        else button(g,144,29,77,POWER[c.signal],false,()->{c.signal=(c.signal+1)%4;fields();});
        button(g,w-84,29,77,"确认保存",true,()->request(SAVE));
        label(g,!shared() && c.mode==2 && c.signal!=3?"送入受整线额度限制":"每刻",10,55,130,DIM);label(g,"优先级",148,55,39,DIM);
        if(kind==0)button(g,229,51,w-237,c.cross?"跨网可用 EMC":"跨网仅实物",c.cross,()->c.cross=!c.cross);
        channels(g);
        if(note.isEmpty() && !bag){
            if(port.getBoolean("pause"))label(g,"设备变化 · 核对后确认保存",8,h-14,w-16,AMBER);
            else if(port.getBoolean("station") && !port.getBoolean("armed"))label(g,"整站暂停 · 请到物流站启用整站",8,h-14,w-16,AMBER);
            else if(data.contains("powerHint"))label(g,data.getString("powerHint"),8,h-14,w-16,AMBER);
            else if(!shared())label(g,c.follows()?"仅抽至同色送入白名单 · 手动抽取项可设留底":c.mode==3?"双向收发分别限速 · 白名单优先于全部或排除":"数量填 0 不限 · 触发线填 0 表示低于目标即补",8,h-14,w-16,DIM);
        }
        if(shared()){
            label(g,"物流站 · 网络 "+port.getInt("net"),9,82,172,SEA);
            label(g,"站端状态  "+MODE[port.getInt("mode"+kind)],9,103,172,WHITE);
            label(g,"方向和筛选跟随相连的站面",9,121,172,DIM);
            label(g,"在此设置分色、优先级和管道限速。远端库存目标在机器端设置。",9,165,w-18,DIM);
            if(!port.getBoolean("near"))label(g,"请靠近物流站编辑站面。",9,184,w-18,AMBER);
            return;
        }
        for(int i=0;i<2;i++){
            int s=i;button(g,7+i*67,73,64,i==0?"抽取规则":"送入规则",side==i,()->{side=s;slot=0;fields();});
        }
        if(kind!=2){
            button(g,142,73,73,new String[]{"全部","白名单","排除","跟随送入"}[c.filter[side]],c.filter[side]!=0,()->{
                c.filter[side]=(c.filter[side]+1)%(side==0 && kind==0?4:3);
                note="";
            });
            if(side==0 && kind==0 && mx>=142 && mx<215 && my>=73 && my<89)
                tip="点击切换 · 跟随送入只供给同色白名单，空名单不抽取";
            if(kind==0 && !dock)button(g,w-101,73,46,bag?"返回":"背包",bag,()->{bag=!bag;fields();});
            button(g,w-52,73,45,"搜索",false,this::openPicker);
            drawCells(g);
            if(!port.getBoolean("station"))label(g,"支持 JEI 拖入",187,136,w-194,DIM);
            if(showBag()){
                int top=inventoryY();
                label(g,"背包取样",187,top+4,w-194,SEA);
                label(g,"拖到指定槽位",187,top+20,w-194,WHITE);
                label(g,"单击填入空位",187,top+35,w-194,DIM);
                if(bag){
                    button(g,187,top+48,95,"返回设置",true,()->{bag=false;fields();});
                    return;
                }
            }
        }else label(g,"FE 仅支持单向 · 0 表示不限",10,115,171,SEA);
        var e=current();
        if(e!=null){
            String sample=kind==2?"FE":kind==0?e.sample.item.getHoverName().getString():e.name;
            label(g,sample,9,154,w-18,SEA);
            label(g,side==0?"来源留底":"低于",9,174,51,WHITE);
            if(side==1)label(g,"补到",158,174,48,WHITE);
            if(kind==0)button(g,8,189,100,"匹配 "+MATCH[e.sample.match],false,()->{e.sample.match=(e.sample.match+1)%3;fields();});
        }
    }
    private void drawCells(GuiGraphics g){
        var cells=targets();
        for(int i=0;i<cells.size();i++){
            var rect=cells.get(i);int left=rect.getX(),top=rect.getY();
            var entry=c.rules[side][i];
            g.fill(left,top,left+18,top+18,slot==i?HOT:INK);
            if(rect.contains(mx+x,my+y))tip="左击选择 · 右击清空 · 支持 JEI 拖入";
            if(entry==null)continue;
            if(kind==0)g.renderItem(entry.sample.item,left+1,top+1);
            else g.drawString(font,""+(i+1),left+6,top+5,SEA,false);
            if(rect.contains(mx+x,my+y))tip=kind==0?entry.sample.item.getHoverName().getString():entry.name;
        }
    }
    private void openPicker(){
        choices.clear();query="";
        if(kind==0){
            for(var item:BuiltInRegistries.ITEM){
                var sample=item.getDefaultInstance();
                if(!sample.isEmpty())choices.add(new Choice(sample.getHoverName().getString(),BuiltInRegistries.ITEM.getKey(item).toString(),sample));
            }
        }else ResourceChannel.choices(kind-1,(id,title)->choices.add(new Choice(title,id,ItemStack.EMPTY)));
        search();go(2);
    }
    private void search(){
        found.clear();offset=0;
        String q=query.toLowerCase(Locale.ROOT).trim();
        for(var v:choices)if(q.startsWith("@")?v.id.split(":")[0].contains(q.substring(1)):
                v.name.toLowerCase(Locale.ROOT).contains(q) || v.id.contains(q))found.add(v);
    }
    private void picker(GuiGraphics g){
        int right=kind==0?inventoryX()-6:w-8;
        for(int j=0;j<(h-79)/19 && offset+j<found.size();j++){
            var v=found.get(offset+j);int t=54+j*19;
            button(g,27,t,right-27,v.name+"   "+v.id,false,()->ghost(slot,v.sample,v.id));
            if(!v.sample.isEmpty())g.renderItem(v.sample,x+7,y+t);
        }
        if(kind==0){
            label(g,"背包 · 点击取样或拖到下方",inventoryX(),56,172,DIM);
            label(g,side==0?"抽取名单":"送入名单",inventoryX(),154,172,SEA);
            drawCells(g);
        }
        label(g,"匹配 "+found.size()+" 项 · 滚轮翻页 · 回车选择第一项",8,h-15,w-16,DIM);
    }
    List<Rect2i> targets(){
        if(page!=1 && !(page==2 && kind==0) || kind==2 || shared())return List.of();
        var cells=new ArrayList<Rect2i>();
        for(int i=0;i<c.rules[side].length;i++)cells.add(new Rect2i(x+(page==2?inventoryX():8)+i%9*19,y+(page==2?166:94)+i/9*19,18,18));
        return cells;
    }
    void ghost(int cell,ItemStack stack,String id){
        if(shared() || cell<0 || cell>=c.rules[side].length || (kind==0?stack==null || stack.isEmpty():id==null))return;
        var e=new Entry();
        if(kind==0)e.sample=new Face.Rule(stack);else e.name=id;
        slot=cell;c.rules[side][slot]=e;
        if(page==2)go(1);else fields();
    }
    @Override public boolean mouseClicked(double px,double py,int b){
        if(b==0 && showBag() && inventory.press((int)px-x-inventoryX(),(int)py-y-inventoryY()))return true;
        var cells=targets();
        for(int i=0;i<cells.size();i++)if(cells.get(i).contains((int)px,(int)py)){
            slot=i;
            if(b==1)c.rules[side][i]=null;
            else if(page==2)return true;
            else if(!bag && current()==null){openPicker();return true;}
            fields();return true;
        }
        if(b==0)for(var hit:hits)if(px-x>=hit.l && px-x<hit.l+hit.width && py-y>=hit.t && py-y<hit.t+hit.height){
            setFocused(null);hit.action.run();return true;
        }
        return super.mouseClicked(px,py,b);
    }
    @Override public boolean mouseReleased(double px,double py,int b){
        if(b==0 && showBag()){
            int target=-1;
            var cells=targets();
            for(int i=0;i<cells.size();i++)if(cells.get(i).contains((int)px,(int)py))target=i;
            if(inventory.release((int)px-x-inventoryX(),(int)py-y-inventoryY(),target,(i,s)->{
                int cell=i<0?SampleInventory.next(c.rules[side],slot):i;
                if(cell<0)note="本页已满，请拖到要替换的槽位";
                else ghost(cell,s,null);
            }))return true;
        }
        return super.mouseReleased(px,py,b);
    }
    @Override public boolean mouseScrolled(double px,double py,double dx,double dy){
        int n=dy<0?3:-3;
        if(page==0)scroll(n);
        if(page==2)offset=Math.clamp(offset+n,0,Math.max(0,found.size()-(h-79)/19));
        return true;
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==256 && bag){bag=false;inventory.cancel();fields();return true;}
        if(key==256){back();return true;}
        if(key==257 && page==2 && !found.isEmpty()){var v=found.get(offset);ghost(slot,v.sample,v.id);return true;}
        return super.keyPressed(key,scan,mods);
    }
}
