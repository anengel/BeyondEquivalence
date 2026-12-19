package com.zhuyuhang.beyondemc.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.*;
import java.util.*;
import static com.zhuyuhang.beyondemc.client.CraftScreen.*;

/** 父节点在子树正中。折叠状态只影响布局，预算始终来自完整计划。 */
final class CraftTree {
    private static final int WIDTH=90,HEIGHT=34;
    private static final class Card {
        final CompoundTag data;
        final List<Card> children=new ArrayList<>();
        final String path;
        int cx,top;
        Card(CompoundTag data){this.data=data;path=data.getString("path");}
    }
    private final Map<String,Card> nodes=new LinkedHashMap<>();
    private final Set<String> folded=new HashSet<>();
    private final List<Card> visible=new ArrayList<>();
    private int leaves;
    private boolean fit=true;
    private float zoom=1,dx,dy,originX,originY;
    void reset(){fit=true;zoom=1;dx=dy=0;folded.clear();}
    void zoom(int step){zoom=Math.clamp(zoom+step*0.1f,0.4f,1.6f);}
    void pan(double mx,double my){dx+=mx;dy+=my;}
    CompoundTag get(String path){var c=nodes.get(path);return c==null?null:c.data;}
    void layout(ListTag list) {
        nodes.clear();
        for(var t:list){
            var card=new Card((CompoundTag)t);
            nodes.put(card.path,card);
            int split=card.path.lastIndexOf('.');
            if(split>=0)nodes.get(card.path.substring(0,split)).children.add(card);
        }
    }
    private void position(Card c,int depth) {
        visible.add(c);
        c.top=depth*49;
        if(c.children.isEmpty() || folded.contains(c.path)) c.cx=leaves++*98;
        else {
            for(var child:c.children)position(child,depth+1);
            c.cx=(c.children.getFirst().cx+c.children.getLast().cx)/2;
        }
    }
    private String detail(CompoundTag t){
        StringBuilder s=new StringBuilder();
        String[] keys={"miss","stock","buy","made","extra"},names={"缺","存","换","制","余"};
        for(int i=0;i<keys.length;i++)if(t.getLong(keys[i])>0)s.append(names[i]).append(t.getLong(keys[i])).append(" ");
        return s.toString();
    }
    void draw(CraftScreen screen,GuiGraphics g,int side,int h,String selected) {
        visible.clear();leaves=0;
        var root=nodes.get("0");
        if(root==null)return;
        position(root,0);
        if(fit) {
            int radius=0,bottom=0;
            for(var c:visible){
                radius=Math.max(radius,Math.abs(c.cx-root.cx)+WIDTH/2);
                bottom=Math.max(bottom,c.top+HEIGHT);
            }
            zoom=Math.clamp(Math.min((side-16f)/(2*radius),(h-110f)/bottom),0.4f,1f);
            fit=false;
        }
        originX=side/2f+dx-root.cx*zoom;originY=77+dy;
        g.enableScissor(screen.x+5,screen.y+74,screen.x+side-5,screen.y+h-29);
        g.pose().pushPose();
        g.pose().translate(screen.x+originX,screen.y+originY,0);
        g.pose().scale(zoom,zoom,1);
        var font=net.minecraft.client.Minecraft.getInstance().font;
        for(var c:visible){
            if(c.children.isEmpty() || folded.contains(c.path))continue;
            int split=c.top+41;
            g.fill(c.cx,c.top+HEIGHT,c.cx+1,split+1,0xff53768a);
            g.fill(c.children.getFirst().cx,split,c.children.getLast().cx+1,split+1,0xff53768a);
            for(var ch:c.children)g.fill(ch.cx,split,ch.cx+1,ch.top,0xff53768a);
        }
        for(var c:visible){
            int x=c.cx-WIDTH/2,y=c.top;
            if(x*zoom+originX>side || (x+WIDTH)*zoom+originX<0 || y*zoom+originY>h || (y+HEIGHT)*zoom+originY<74)continue;
            var tag=c.data;
            var stack=nodeItem(tag);
            int accent=tag.getLong("miss")>0?RED:tag.getLong("buy")>0?GOLD:tag.getLong("made")>0?TEAL:DIM;
            g.fill(x,y,x+WIDTH,y+HEIGHT,selected.equals(c.path)?TEAL:LINE);
            g.fill(x+1,y+1,x+WIDTH-1,y+HEIGHT-1,PANEL);
            g.fill(x,y,x+2,y+HEIGHT,accent);
            g.renderItem(stack,x+5,y+8);
            g.drawString(font,font.plainSubstrByWidth(name(stack),52),x+25,y+6,TEXT,false);
            g.drawString(font,font.plainSubstrByWidth(detail(tag),62),x+25,y+20,accent,false);
            if(!c.children.isEmpty())g.drawString(font,folded.contains(c.path)?"+":"−",x+80,y+5,DIM,false);
        }
        g.pose().popPose();g.disableScissor();
    }
    boolean click(CraftScreen screen,int x,int y,int button){
        float u=(x-originX)/zoom,v=(y-originY)/zoom;
        for(var c:visible)if(Math.abs(u-c.cx)<=WIDTH/2 && v>=c.top && v<c.top+HEIGHT) {
            if((button==1 || u-c.cx>31) && !c.children.isEmpty()) {
                if(!folded.remove(c.path))folded.add(c.path);
            } else screen.select(c.path);
            return true;
        }
        return false;
    }
}
