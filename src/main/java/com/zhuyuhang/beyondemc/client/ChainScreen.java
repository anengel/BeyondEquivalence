package com.zhuyuhang.beyondemc.client;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.zhuyuhang.beyondemc.chain.ChainPackets.*;

public final class ChainScreen extends Screen {
    private static final int TEXT=0xFFEFF5F6,ACCENT=0xFF65E8D0,MUTED=0xFFA7BAC4,GOLD=0xFFFFCF77;
    private static final String[] SOURCES={"背包","网络实物","EMC 兑换"};
    private static final String[] REFILLS={"实物 + EMC","仅实物","暂停补货"};
    private static final class Page {
        int source,equipped,page;
        String search="";
    }
    private final Map<String,Page> pages=new HashMap<>();
    private record Hit(int x,int y,int w,int h,Runnable action,Runnable alternate){
        boolean contains(double mx,double my){return mx>=x && my>=y && mx<x+w && my<y+h;}
    }
    private final List<Hit> hits=new ArrayList<>();
    private CompoundTag data;
    private String slot="";
    private int x,y,w,h,mouseX,mouseY,overview,confirm=-1,delay,age;
    private EditBox search;
    private ItemStack hovered=ItemStack.EMPTY;
    private String hint="";
    private boolean waiting;
    private ChainScreen(CompoundTag tag){
        super(Component.translatable("item.beyondemc.dimension_chain"));
        data=tag;
    }
    public static void accept(CompoundTag tag){
        var mc=Minecraft.getInstance();
        if(tag.getBoolean("open"))mc.setScreen(new ChainScreen(tag));
        else if(mc.screen instanceof ChainScreen screen && screen.data.getUUID("id").equals(tag.getUUID("id"))){
            screen.waiting=false;
            screen.age=0;
            if(!screen.slot.equals(tag.getString("slot")))return;
            screen.data=tag;
            if(screen.delay==0){
                screen.page().equipped=tag.getInt("equipped");
                screen.page().page=tag.getInt("page");
            }
        }
    }
    private Page page(){return pages.computeIfAbsent(slot,k->new Page());}
    @Override protected void init(){
        w=Math.min(496,width-16);h=Math.min(348,height-14);
        x=(width-w)/2;y=(height-h)/2;
        if(slot.isEmpty())return;
        search=addRenderableWidget(new EditBox(font,x+9,y+h/2+20,w-18,16,Component.literal("搜索")));
        search.setHint(Component.literal("搜索名称、ID 或 @模组"));
        search.setMaxLength(64);
        search.setValue(page().search);
        search.setResponder(v->{page().search=v;page().page=0;page().equipped=0;delay=5;});
    }
    private void request(int action,int index){
        CompoundTag t=new CompoundTag();
        t.putUUID("id",data.getUUID("id"));t.putInt("rev",data.getInt("rev"));
        t.putInt("index",index);
        if(action==VIEW){
            var state=page();
            t.putString("slot",slot);t.putInt("equipped",state.equipped);t.putInt("source",state.source);
            t.putInt("page",state.page);t.putString("query",state.search);
            String q=state.search.toLowerCase(Locale.ROOT).strip();
            if(!q.isEmpty() && !q.startsWith("@")){
                int[] ids=BuiltInRegistries.ITEM.stream().filter(i->i.getDescription().getString().toLowerCase(Locale.ROOT).contains(q))
                        .limit(12000).mapToInt(BuiltInRegistries.ITEM::getId).toArray();
                t.putIntArray("names",ids);
            }
        }
        waiting=true;
        PacketDistributor.sendToServer(new Request(action,t));
    }
    private void view(){delay=0;request(VIEW,0);}
    private void go(String type){
        slot=type;confirm=-1;search=null;
        clearWidgets();init();view();
    }
    @Override public void tick(){
        age++;
        if(delay>0 && --delay==0)view();
        if(!waiting && delay==0 && confirm<0 && (data.getInt("pending")>0 && age>=6 || age>=40 && (slot.isEmpty() || slot.equals("totem"))))view();
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){
        if(confirm>=0){confirm=-1;return;}
        if(!slot.isEmpty()){go("");return;}
        super.onClose();
    }
    @Override public void removed(){request(CLOSE,0);}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    private void label(GuiGraphics g,String s,int l,int t,int color){g.drawString(font,s,l,t,color,false);}
    private void button(GuiGraphics g,int l,int t,int width,String name,boolean on,Runnable action){
        var hit=new Hit(l,t,width,16,action,null);
        hits.add(hit);
        boolean over=hit.contains(mouseX,mouseY);
        g.fill(l,t,l+width,t+16,over?0xFF40606D:on?0xFF224F51:0xFF293744);
        if(on)g.fill(l,t+15,l+width,t+16,ACCENT);
        label(g,name,l+(width-font.width(name))/2,t+4,on?ACCENT:TEXT);
    }
    private static String key(String slot){
        return slot.substring(Math.max(slot.lastIndexOf('/'),slot.lastIndexOf(':'))+1).replace("_slot","");
    }
    private static String name(String slot){
        String title=switch(key(slot)){
            case "totem"->"不死图腾";case "necklace"->"项链";case "ring"->"戒指";case "belt"->"腰带";
            case "head","hat"->"头饰";case "hand","hands"->"手饰";case "wrist"->"手腕";case "back"->"背部";
            case "pendant"->"吊坠";case "feet","shoes"->"鞋靴";case "charm"->"护符";case "face"->"面饰";
            case "shield"->"盾牌";case "accessory"->"饰品";case "gloves"->"手套";case "cape"->"披风";
            case "anklet"->"脚链";case "chest"->"胸甲";case "legs"->"护腿";case "klein_star"->"克莱因之星";
            default->Component.translatableWithFallback("curios.identifier."+key(slot),key(slot)).getString();
        };
        return slot.contains("aether:")?"天境 · "+title:title;
    }
    private static ItemStack icon(CompoundTag row){
        if(row.contains("icon"))return BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("icon"))).getDefaultInstance();
        return switch(key(row.getString("id"))){
            case "totem"->Items.TOTEM_OF_UNDYING.getDefaultInstance();
            case "ring","wrist","anklet"->Items.GOLD_NUGGET.getDefaultInstance();
            case "head","hat"->Items.GOLDEN_HELMET.getDefaultInstance();
            case "feet","shoes"->Items.LEATHER_BOOTS.getDefaultInstance();
            case "shield"->Items.SHIELD.getDefaultInstance();
            case "chest"->Items.IRON_CHESTPLATE.getDefaultInstance();
            case "legs"->Items.IRON_LEGGINGS.getDefaultInstance();
            case "back","cape"->Items.ELYTRA.getDefaultInstance();
            case "belt"->Items.LEAD.getDefaultInstance();
            case "pendant","necklace"->BuiltInRegistries.ITEM.get(ResourceLocation.parse("beyondemc:dimension_chain")).getDefaultInstance();
            case "face"->Items.CARVED_PUMPKIN.getDefaultInstance();
            case "hands","hand","gloves"->Items.RABBIT_FOOT.getDefaultInstance();
            default->Items.AMETHYST_SHARD.getDefaultInstance();
        };
    }
    private void overview(GuiGraphics g){
        var rows=data.getList("types",10);
        int cols=Math.max(2,(w-12)/96),count=cols*((h-72)/34);
        overview=Math.clamp(overview,0,(rows.size()-1)/count);
        int span=(w-12)/cols;
        for(int i=0;i<count && i+count*overview<rows.size();i++){
            var row=rows.getCompound(i+count*overview);
            String type=row.getString("id");
            int l=x+7+(i%cols)*span,t=y+46+(i/cols)*34;
            var hit=new Hit(l,t,span-3,31,()->go(type),null);hits.add(hit);
            boolean over=hit.contains(mouseX,mouseY);
            g.fill(l,t,l+span-3,t+31,over?0xFF365564:0xFF23323F);
            g.renderItem(icon(row),l+4,t+7);
            int total=row.getInt("total"),active=row.getInt("active");
            label(g,font.plainSubstrByWidth(name(type),span-28),l+23,t+5,over?ACCENT:TEXT);
            String system=type.equals("totem")?"独立":type.startsWith("c/")?"Curios":"Acc.";
            label(g,system+"  "+active+"/"+total,l+23,t+18,total>active?GOLD:MUTED);
            if(over)hint=(type.equals("totem")?"不死图腾":type.startsWith("c/")?"Curios":"Accessories")
                    +" · "+name(type)+"   生效 "+active+" / 已装 "+total;
        }
        pager(g,y+h-22,overview,rows.size(),count,d->overview+=d);
        label(g,"生效 / 已装",x+9,y+h-17,MUTED);
    }
    private void pager(GuiGraphics g,int t,int page,int count,int size,java.util.function.IntConsumer turn){
        int max=Math.max(1,(count+size-1)/size),l=x+w-90;
        button(g,l,t,18,"‹",false,()->{if(page>0)turn.accept(-1);});
        g.drawCenteredString(font,(page+1)+"/"+max,l+41,t+4,TEXT);
        button(g,l+64,t,18,"›",false,()->{if(page+1<max)turn.accept(1);});
    }
    private ItemStack item(CompoundTag row){return ItemStack.parseOptional(minecraft.level.registryAccess(),row.getCompound("item"));}
    private void grid(GuiGraphics g,boolean equipped,int t){
        var list=data.getList(equipped?"items":"options",10);
        int size=Math.min(30,(h-138)/4),span=(w-16)/9;
        for(int i=0;i<PAGE;i++){
            int l=x+8+i%9*span,top=t+i/9*size;
            g.fill(l,top,l+span-2,top+size-2,0xFF0B131B);
            if(i>=list.size())continue;
            int index=i;
            var row=list.getCompound(i);
            var stack=item(row);
            var hit=new Hit(l,top,span-2,size-2,()->{
                if(equipped)request(hasShiftDown()?RETURN:TAKE,index);
                else if(page().source==2)confirm=index;
                else request(PUT,index);
            },equipped && !slot.equals("totem")?()->request(SHOW,index):null);
            hits.add(hit);
            boolean over=hit.contains(mouseX,mouseY);
            if(over)g.fill(l,top,l+span-2,top+size-2,0xFF385561);
            int sx=l+(span-18)/2,sy=top+(size-18)/2;
            g.renderItem(stack,sx,sy);
            if(equipped && row.getBoolean("display") && !slot.equals("totem"))g.fill(l,top,l+span-2,top+2,ACCENT);
            if(!row.getString("reason").isEmpty())g.fill(l,top,l+2,top+size-2,GOLD);
            if(over){
                hovered=stack;
                hint=equipped?(row.getString("reason").isEmpty()?"生效中":row.getString("reason"))+" · 单击取回 / Shift 存网络"
                        :page().source==2?"确认兑换 · "+row.getLong("price")+" EMC":"现有 "+row.getLong("count")+" · 单击装入";
            }
        }
    }
    private void detail(GuiGraphics g){
        int mid=y+h/2;
        label(g,"已装 "+data.getInt("total"),x+9,y+29,TEXT);
        if(!slot.equals("totem"))button(g,x+76,y+25,72,data.getBoolean("hidden")?"恢复展示":"隐藏整栏",false,()->request(HIDE,0));
        pager(g,y+25,page().equipped,data.getInt("total"),PAGE,d->{page().equipped+=d;view();});
        grid(g,true,y+44);
        for(int i=0;i<3;i++){
            int index=i;
            int span=Math.min((w-104)/3,81);
            button(g,x+8+i*span,mid,span-2,SOURCES[i],i==page().source,()->{page().source=index;page().page=0;view();});
        }
        pager(g,mid,page().page,data.getInt("available"),PAGE,d->{page().page+=d;view();});
        grid(g,false,mid+40);
        if(data.getInt("available")==0)
            g.drawCenteredString(font,slot.equals("totem") && data.getInt("total")>0?"图腾位已满":
                    page().source>0 && data.getInt("net")==-1?"没有可访问的网络":"没有匹配的物品",width/2,mid+51,MUTED);
        if(hint.isEmpty())hint=slot.equals("totem")?"手动取出后暂停补货":"右键指定展示件 · Shift 取回存网络实物";
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick){
        mouseX=mx;mouseY=my;hits.clear();hovered=ItemStack.EMPTY;hint="";
        g.fill(0,0,width,height,0xDF091019);
        g.fill(x,y,x+w,y+h,0xFF16222E);g.fill(x,y,x+w,y+2,ACCENT);
        if(!slot.isEmpty())button(g,x+7,y+5,36,"‹ 返回",false,()->go(""));
        label(g,slot.isEmpty()?"维度饰链  /  "+(data.getBoolean("active")?"佩戴中":"手持整理"):name(slot),x+(slot.isEmpty()?9:50),y+9,TEXT);
        if(slot.isEmpty() || slot.equals("totem")){
            button(g,x+w-107,y+5,99,REFILLS[data.getInt("mode")],true,()->request(REFILL,0));
            if(slot.isEmpty())label(g,"图腾 · "+data.getString("status"),x+9,y+29,GOLD);
            else label(g,font.plainSubstrByWidth(data.getString("status"),w-174),x+74,y+29,GOLD);
        }else{
            String emc=data.getLong("balance")+" EMC";
            label(g,emc,x+w-font.width(emc)-10,y+9,GOLD);
        }
        if(!slot.equals(data.getString("slot"))){g.drawCenteredString(font,"读取中…",width/2,height/2,TEXT);return;}
        if(slot.isEmpty())overview(g);else detail(g);
        super.render(g,mx,my,tick);
        String error=data.getString("error");
        if(data.getInt("pending")>0)error="换装中 · 剩余 "+data.getInt("pending")+" 件";
        if(!error.isEmpty() || !hint.isEmpty()){
            int limit=slot.isEmpty()?w-108:w-16;
            g.fill(x+6,y+h-20,x+limit+8,y+h-4,0xFF16222E);
            label(g,font.plainSubstrByWidth(error.isEmpty()?hint:error,limit),x+9,y+h-16,error.isEmpty()?MUTED:GOLD);
        }
        if(confirm>=0){
            hits.clear();
            var row=data.getList("options",10).getCompound(confirm);
            long cost=row.getLong("price"),left=data.getLong("balance")-cost;
            var target=item(row);
            int l=width/2-120,t=height/2-53;
            g.fill(0,0,width,height,0xC0000000);g.fill(l,t,l+240,t+106,0xFF213240);
            g.renderItem(target,l+12,t+12);
            label(g,font.plainSubstrByWidth(target.getHoverName().getString(),188),l+36,t+16,TEXT);
            label(g,"单价  "+cost+" EMC",l+14,t+39,GOLD);
            label(g,left<0?"余额不足":"兑换后  "+left+" EMC",l+14,t+55,ACCENT);
            button(g,l+14,t+78,90,"取消",false,()->confirm=-1);
            if(left>=0)button(g,l+118,t+78,108,"兑换并装入",true,()->{request(PUT,confirm);confirm=-1;});
            if(mx>=l+12 && mx<l+30 && my>=t+12 && my<t+30)g.renderTooltip(font,target,mx,my);
        }else if(!hovered.isEmpty())g.renderTooltip(font,hovered,mx,my);
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(waiting)return true;
        for(Hit hit:hits)if(hit.contains(mx,my)){
            if(button==0)hit.action.run();
            else if(button==1 && hit.alternate!=null)hit.alternate.run();
            return true;
        }
        return confirm>=0 || super.mouseClicked(mx,my,button);
    }
    @Override public boolean keyPressed(int code,int scan,int mods){
        if(code==256){onClose();return true;}
        return confirm>=0 || super.keyPressed(code,scan,mods);
    }
}
