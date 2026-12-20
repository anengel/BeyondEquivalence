package com.zhuyuhang.beyondemc.client;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import com.zhuyuhang.beyondemc.exchange.ExchangeIntent;
import com.zhuyuhang.beyondemc.exchange.ExchangeRequestPacket;
import com.zhuyuhang.beyondemc.network.*;
import moze_intel.projecte.api.ItemInfo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class GuideScreen extends Screen {
    private static final int WHITE=0xffedf4fa, MUTED=0xffb0bfce, GOLD=0xffffce72, MINT=0xff63e5be;
    private static final String[] FILTERS={"全部","已学习","未学习","余额不足","收藏","优先"};
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private final AbstractUnorderedStackHandler storage;
    private record Row(ItemInfo info,ItemStack stack,String id,String name,String search) {}
    private final Map<ItemInfo,Row> index=new LinkedHashMap<>();
    private final List<Row> results=new ArrayList<>();
    private final Set<String> stars=new TreeSet<>();
    private ClientKnowledgeCache.Entry data;
    private Path favoriteFile;
    private int x,y,w,h,rows,offset,filter,mode,knownSize=-1,catalogueSize=-1;
    private long balance=-1, revision=-1;
    private String selected="",notice="";
    private boolean dirty=true;
    private EditBox search,number;

    public GuideScreen(AbstractUnorderedStackHandler storage) {
        super(Component.literal("维度网络 · 知识图鉴"));
        this.storage=storage;
    }

    private EditBox input(int left,int top,int length,String hint) {
        var box=new EditBox(font,left,top,length,16,Component.literal(hint));
        box.setHint(Component.literal(hint));
        return addRenderableWidget(box);
    }

    @Override protected void init() {
        w=Math.min(width-8,404);
        h=Math.min(height-8,314);
        x=(width-w)/2;
        y=(height-h)/2;
        rows=Math.max(1,(h-102)/21);
        search=input(x+9,y+30,w-108,"按名称、模组或物品 ID 搜索");
        search.setMaxLength(128);
        search.setResponder(text->{offset=0;dirty=true;});
        number=input(x+10,y+h-47,w-185,"输入数量");
        number.setMaxLength(19);
        number.setFilter(s->s.matches("[0-9]*"));
        favoriteFile=FMLPaths.CONFIGDIR.get().resolve("beyondemc-stars-"+minecraft.getUser().getProfileId()+".txt");
        try { if (Files.isRegularFile(favoriteFile)) stars.addAll(Files.readAllLines(favoriteFile)); }
        catch (IOException e) { BeyondEmc.LOGGER.warn("收藏读取失败",e); }
        dirty=true;
        update();
    }

    @Override public boolean isPauseScreen(){return false;}
    private void send(int action,String id,long amount) {
        if (minecraft.player!=null && data!=null)
            PacketDistributor.sendToServer(new PanelAction(data.netId(),action,id,amount));
    }

    private void update() {
        var entry=ClientKnowledgeCache.get();
        if (entry==null) return;
        if (data!=entry) {
            data=entry;
            index.clear();
            dirty=true;
            if (!data.manager && mode>=2) mode=0;
            send(PanelAction.CATALOGUE,"",0);
            if (mode==1) send(PanelAction.HISTORY,"",0);
        }
        long emc=storage.getStackByKey(EmcStackKey.INSTANCE).amount();
        if(revision!=entry.settings.revision()) {
            revision=entry.settings.revision();
            if(filter==5) dirty=true;
        }
        if (emc!=balance && filter==3) dirty=true;
        balance=emc;
        if (knownSize!=data.learned().size() || catalogueSize!=data.catalogue.size()) dirty=true;
        if (!dirty) return;
        dirty=false;
        knownSize=data.learned().size();
        catalogueSize=data.catalogue.size();
        data.learned().keySet().forEach(this::indexItem);
        data.catalogue.keySet().forEach(this::indexItem);
        results.clear();
        String q=search.getValue().strip().toLowerCase(Locale.ROOT);
        for (var row:index.values()) {
            if (!row.search.contains(q)) continue;
            boolean known=data.learned().containsKey(row.info);
            boolean include=switch(filter) {
                case 1 -> known;
                case 2 -> !known;
                case 3 -> known && price(row)>balance;
                case 4 -> stars.contains(row.id);
                case 5 -> data.settings.pinned(row.id);
                default -> true;
            };
            if(include) results.add(row);
        }
        results.sort(Comparator.comparing(Row::id));
        scroll(0);
    }

    private void indexItem(ItemInfo info) {
        index.computeIfAbsent(info,item->{
            var stack=item.createStack();
            String id=NetworkData.id(item);
            String name=stack.getHoverName().getString();
            return new Row(item,stack,id,name,(id+" "+name).toLowerCase(Locale.ROOT));
        });
    }

    private long price(Row row) {return data.learned().getOrDefault(row.info,data.catalogue.getOrDefault(row.info,0L));}
    private long stock(Row row) {
        var key=data.key(row.info);
        return storage.getStackByKey(key!=null ? key :
                new com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey(row.stack)).amount();
    }
    private long buy(Row row) {return data.learned().containsKey(row.info) && price(row)>0 ? balance/price(row) : 0;}
    private int size() {return mode==1 ? data.settings.lines().size() : results.size();}
    private void scroll(int n) {offset=Math.max(0,Math.min(Math.max(0,size()-rows),offset+n));}
    private String trim(String text,int pixels) {return font.plainSubstrByWidth(text,Math.max(0,pixels));}
    private void label(GuiGraphics g,String text,int left,int top,int color) {
        g.drawString(font,text,x+left,y+top,color,false);
    }
    private void chip(GuiGraphics g,int left,int top,int length,String text,boolean active) {
        g.fill(x+left,y+top,x+left+length,y+top+17,active?0xff185749:0xff2c4154);
        label(g,text,left+(length-font.width(text))/2,top+5,active?MINT:WHITE);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        update();
        if (data==null) return;
        int px=mx-x,py=my-y;
        g.fill(0,0,width,height,0xaa050a13);
        g.fill(x-1,y-1,x+w+1,y+h+1,0xff60829a);
        g.fill(x,y,x+w,y+h,0xff101d2a);
        g.fill(x,y,x+w,y+24,0xff192f41);
        chip(g,6,4,42,"图鉴",mode==0);
        chip(g,50,4,42,"收支",mode==1);
        if(data.manager) chip(g,94,4,42,"管理",mode==2);
        if(data.manager) chip(g,138,4,42,"设备",mode==3);
        String amount=balance+" EMC";
        label(g,trim(amount,w-216),Math.max(184,w-32-font.width(amount)),9,GOLD);
        chip(g,w-24,4,18,"×",false);
        search.visible=mode!=1 && mode!=3;
        number.visible=mode==2;
        int hovered=(py>=52 && py<52+rows*21 && px>=7 && px<w-7)?(py-52)/21:-1;
        if(mode==3) {
            devices(g);
            return;
        }
        if(mode==1) ledger(g);
        else {
            chip(g,w-92,29,84,FILTERS[filter]+"  ▸",filter!=0);
            for(int i=0;i<rows && offset+i<results.size();i++) {
                var r=results.get(offset+i);
                int top=52+i*21;
                boolean known=data.learned().containsKey(r.info);
                boolean focus=mode==2 && selected.equals(r.id);
                g.fill(x+7,y+top,x+w-7,y+top+20,focus?0xff194c46:hovered==i?0xff304a60:0xff192c3e);
                g.renderItem(r.stack,x+10,y+top+2);
                label(g,trim(r.name,w-203),31,top+6,WHITE);
                label(g,trim(price(r)+" EMC",72),w-170,top+6,GOLD);
                String state=!known?"未学习":price(r)==0?"无价格":buy(r)==0?"余额不足":"已学习";
                label(g,state,w-93,top+6,known && buy(r)>0?MINT:MUTED);
                if(data.settings.pinned(r.id)) label(g,"优",w-44,top+6,MINT);
                label(g,stars.contains(r.id)?"★":"☆",w-25,top+5,GOLD);
            }
            if(results.isEmpty()) label(g,"没有匹配的物品",12,58,MUTED);
            if(mode==0 && !notice.isEmpty()) label(g,notice,10,h-36,GOLD);
            if(mode==2) {
                chip(g,w-170,h-48,51,"保留量",false);
                chip(g,w-117,h-48,51,"仅实物",false);
                chip(g,w-64,h-48,55,"设保底",false);
                chip(g,9,h-25,52,"优先",data.settings.pinned(selected));
                chip(g,63,h-25,52,"自动",false);
                long keep=data.settings.keep(selected);
                String rule=keep<0?"仅实物":keep==0?"自动":"保留 "+keep;
                label(g,trim(notice.isEmpty()? (selected.isEmpty()?"选物品设置规则":"规则 "+rule)+"  保底 "+data.settings.reserve():notice,w-128),120,h-20,MUTED);
            } else label(g,"点击取 1 件 · Shift 取一组 · ☆ 收藏",10,h-20,MUTED);
        }
        if(mode!=2) label(g,(size()==0?0:offset+1)+"–"+Math.min(offset+rows,size())+" / "+size(),w-98,h-20,WHITE);
        super.render(g,mx,my,tick);
        if(mode!=1 && hovered>=0 && offset+hovered<results.size()) {
            Row r=results.get(offset+hovered);
            List<Component> lines=new ArrayList<>();
            lines.add(Component.literal(r.name+"  "+r.id));
            lines.add(Component.literal("实物 "+stock(r)+"   可兑换 "+buy(r)+"   单价 "+price(r)+" EMC"));
            if(!data.learned().containsKey(r.info)) lines.add(Component.literal("未学习 · 首次实际折算后学会"));
            else if(price(r)>balance) lines.add(Component.literal("还差 "+(price(r)-balance)+" EMC"));
            long keep=data.settings.keep(r.id);
            lines.add(Component.literal(keep<0?"仅存实物":keep==0?"自动折算":"保留 "+keep+" 件后折算"));
            g.renderComponentTooltip(font,lines,mx,my);
        }
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {}

    private int deviceHeight() {return Math.min(30,(h-68)/8);}
    private void devices(GuiGraphics g) {
        label(g,"自动兑换 · 关闭后仍可取实物",10,31,WHITE);
        int col=(w-16)/2,step=deviceHeight();
        for(int i=0;i<Device.values().length+2;i++){
            int left=8+i%2*col,top=45+i/2*step;
            Device d=i<Device.values().length ? Device.values()[i] : i==Device.values().length ? Device.AE2 : Device.RS;
            boolean enabled=i<Device.values().length?data.settings.allows(d):data.settings.displays(d);
            g.fill(x+left,y+top,x+left+col-3,y+top+step-3,enabled?0xff185749:0xff2c4154);
            label(g,d.title+(i<Device.values().length?"":" 展示优先清单"),left+5,top+(step-10)/2,WHITE);
            label(g,enabled?"开":"关",left+col-21,top+(step-10)/2,enabled?MINT:MUTED);
        }
        label(g,"展示开关只控制外部库存列表",10,h-17,MUTED);
    }

    private void ledger(GuiGraphics g) {
        BigInteger in=BigInteger.ZERO,out=BigInteger.ZERO;
        int i=0;
        for (var line:data.settings.lines()) {
            if(line.delta()>0) in=in.add(BigInteger.valueOf(line.delta()));
            else out=out.subtract(BigInteger.valueOf(line.delta()));
            int row=i++-offset;
            if(row<0 || row>=rows) continue;
            int top=52+row*21;
            g.fill(x+7,y+top,x+w-7,y+top+20,0xff192c3e);
            label(g,CLOCK.format(Instant.ofEpochMilli(line.time())),11,top+6,MUTED);
            label(g,trim(line.source()+"  "+line.item(),w-163),65,top+6,WHITE);
            String delta=(line.delta()>0?"+":"")+line.delta();
            label(g,trim(delta,87),w-97,top+6,line.delta()>0?MINT:GOLD);
        }
        label(g,trim("收入 "+in+"   支出 "+out,w-75),10,34,WHITE);
        label(g,trim("净变化 "+in.subtract(out)+" EMC",w-116),10,h-20,MINT);
        chip(g,w-60,29,51,"刷新",false);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (data!=null) scroll(dy>0?-3:3);
        return true;
    }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (data==null || button!=0) return super.mouseClicked(mx,my,button);
        int px=(int)mx-x,py=(int)my-y;
        notice="";
        if(py>=4 && py<21) {
            if(px>=w-24 && px<w-6) { onClose();return true; }
            if(px>=6 && px<(data.manager?180:92)) {
                mode=(px-6)/44;
                offset=0;
                search.setFocused(false);
                number.setFocused(false);
                if(mode==1) send(PanelAction.HISTORY,"",0);
                return true;
            }
        }
        if(mode==3) {
            int col=(w-16)/2,step=deviceHeight();
            if(px>=8 && px<8+2*col && py>=45 && py<45+8*step) {
                int i=(py-45)/step*2+(px-8)/col;
                if(i>=Device.values().length+2)return true;
                Device d=i<Device.values().length ? Device.values()[i] : i==Device.values().length ? Device.AE2 : Device.RS;
                boolean enabled=i<Device.values().length ? data.settings.allows(d) : data.settings.displays(d);
                send(i<Device.values().length?PanelAction.PERMISSION:PanelAction.DISPLAY,d.name(),enabled?0:1);
            }
            return true;
        }
        if(py>=29 && py<46 && px>=w-(mode==1?60:92) && px<w-8) {
            if(mode==1) send(PanelAction.HISTORY,"",0);
            else {filter=(filter+1)%FILTERS.length;dirty=true;offset=0;}
            return true;
        }
        if(mode!=1 && py>=52 && py<52+rows*21 && px>=7 && px<w-7) {
            int i=offset+(py-52)/21;
            if(i>=results.size()) return true;
            var row=results.get(i);
            if(px>=w-32) {
                if (!stars.remove(row.id)) stars.add(row.id);
                try {Files.write(favoriteFile,stars);}
                catch(IOException ex) {BeyondEmc.LOGGER.warn("无法保存收藏",ex);}
                dirty=true;
                notice=stars.contains(row.id)?"已加入个人收藏":"已移出个人收藏";
            } else if(mode==2) selected=row.id;
            else if(data.learned().containsKey(row.info) && (buy(row)>0 || stock(row)>0)) {
                PacketDistributor.sendToServer(new ExchangeRequestPacket(data.netId(),row.stack.copyWithCount(1),
                        hasShiftDown()?row.stack.getMaxStackSize():1,ExchangeIntent.QUICK_MOVE_TO_INVENTORY));
            } else notice=!data.learned().containsKey(row.info)?"该物品尚未学习":"余额不足或当前无价格";
            return true;
        }
        if(mode==2) {
            if(py>=h-48 && py<h-31 && px>=w-170 && px<w-9) {
                boolean reserve=px>=w-64;
                boolean physical=px>=w-117 && !reserve;
                if (!reserve && selected.isEmpty()) notice="请先选择物品";
                else try {
                    long amount=physical?-1:Long.parseLong(number.getValue());
                    send(reserve?PanelAction.RESERVE:PanelAction.KEEP,selected,amount);
                } catch(NumberFormatException e) {notice="请输入有效数量";}
                return true;
            }
            if(py>=h-25 && py<h-8 && px>=9 && px<115) {
                if(selected.isEmpty()) notice="请先选择物品";
                else if(px<62) {
                    if (!data.settings.pinned(selected) && data.learned().keySet().stream().noneMatch(i->NetworkData.id(i).equals(selected)))
                        notice="请先学习该物品";
                    else send(PanelAction.PIN,selected,data.settings.pinned(selected)?0:1);
                } else send(PanelAction.KEEP,selected,0);
                return true;
            }
        }
        return super.mouseClicked(mx,my,button);
    }
}
