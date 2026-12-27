package com.zhuyuhang.beyondemc.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import static com.zhuyuhang.beyondemc.client.StationScreen.*;

/** Read-only player inventory. No menu clicks or carried stacks are involved. */
final class SampleInventory {
    static final int WIDTH=171;
    private final Supplier<List<ItemStack>> items;
    private int origin=-1;
    private ItemStack ghost=ItemStack.EMPTY;
    SampleInventory(){
        this(()->{
            var player=Minecraft.getInstance().player;
            return player==null?List.of():player.getInventory().items;
        });
    }
    SampleInventory(Supplier<List<ItemStack>> items){this.items=items;}
    static int cell(int x,int y,int rows){
        return x<0 || x>=WIDTH || y<0 || y>=rows*19?-1:y/19*9+x/19;
    }
    private ItemStack stack(int index){
        var list=items.get();
        int slot=(index+9)%36;
        return index<0 || slot>=list.size()?ItemStack.EMPTY:list.get(slot);
    }
    ItemStack render(GuiGraphics g,int x,int y,int mx,int my){
        int over=cell(mx-x,my-y,4);
        for(int i=0;i<36;i++){
            int l=x+i%9*19,t=y+i/9*19;
            g.fill(l,t,l+18,t+18,over==i?SEA:i>=27?LINE:CELL);
            g.fill(l+1,t+1,l+17,t+17,over==i?HOT:INK);
            var item=stack(i);
            if(item.isEmpty())continue;
            g.renderItem(item,l+1,t+1);
            g.renderItemDecorations(Minecraft.getInstance().font,item,l+1,t+1);
        }
        return stack(over);
    }
    boolean cursor(GuiGraphics g,int x,int y){
        if(ghost.isEmpty())return false;
        g.pose().pushPose();g.pose().translate(0,0,300);
        g.renderItem(ghost,x-8,y-8);
        g.pose().popPose();
        return true;
    }
    void cancel(){origin=-1;ghost=ItemStack.EMPTY;}
    boolean press(int x,int y){
        origin=cell(x,y,4);
        ghost=stack(origin).copyWithCount(1);
        return origin>=0;
    }
    boolean release(int x,int y,int target,BiConsumer<Integer,ItemStack> put){
        if(origin<0)return false;
        var sample=ghost;
        boolean click=origin==cell(x,y,4);
        cancel();
        if(!sample.isEmpty() && (target>=0 || click))put.accept(target,sample);
        return true;
    }
    static int next(Object[] rules,int selected){
        for(int i=0;i<rules.length;i++){
            int index=(selected+i)%rules.length;
            if(rules[index]==null)return index;
        }
        return -1;
    }
}
