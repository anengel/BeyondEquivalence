package com.zhuyuhang.beyondemc.client;

import com.zhuyuhang.beyondemc.station.Face;
import com.zhuyuhang.beyondemc.station.PipeBlock;
import com.zhuyuhang.beyondemc.station.PipeEntity;
import com.zhuyuhang.beyondemc.station.Station;
import com.mojang.blaze3d.vertex.*;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.*;
import java.lang.reflect.Proxy;
import java.util.Optional;

public final class StationScreenTest {
    static final java.util.List<ItemStack> bag=new java.util.ArrayList<>(
            java.util.Collections.nCopies(36,ItemStack.EMPTY));
    static {
        var paper=new ItemStack(Items.PAPER,49);
        paper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("指定样品"));
        bag.set(9,paper);
        bag.set(0,new ItemStack(Items.APPLE,16));
    }
    private static void drag(net.minecraft.client.gui.screens.Screen s,int x,int y,int toX,int toY){
        if(!s.mouseClicked(x,y,0))throw new AssertionError("sample press");
        s.mouseDragged(toX,toY,0,toX-x,toY-y);
        if(!s.mouseReleased(toX,toY,0))throw new AssertionError("sample release");
    }
    private static void checkSample(Face.Rule r){
        if(r==null || !ItemStack.isSameItemSameComponents(r.item,bag.get(9)) || r.item.getCount()!=1 ||
                bag.get(9).getCount()!=49 || bag.get(0).getCount()!=16)throw new AssertionError("inventory copy changed");
    }
    private static java.lang.reflect.Field field(String name) throws Exception {
        var f=StationScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    @SuppressWarnings("unchecked")
    public static void open(Minecraft mc) throws Exception {
        var screen=new StationScreen(7,new SampleInventory(()->bag));
        mc.pushGuiLayer(screen);
        field("manager").set(screen,true);
        field("armed").set(screen,true);
        field("net").set(screen,7);
        field("side").set(screen,5);
        var f=(Face)field("f").get(screen);
        f.direction=3;
        int i=1;
        for(var item:new Item[]{Items.GOLD_INGOT,Items.REDSTONE,Items.DIAMOND,Items.LAPIS_LAZULI,Items.COAL})
            f.out[i++]=new Face.Rule(new ItemStack(item));
        var stack=new ItemStack(Items.IRON_INGOT);
        if(net.neoforged.fml.ModList.get().isLoaded("jei")){
            var type=ITypedIngredient.class;
            var typed=(ITypedIngredient<ItemStack>)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                    (p,m,args)->Optional.of(stack));
            var ghost=new CraftJei.StationGhost();
            var targets=ghost.getTargetsTyped(screen,typed,true);
            if(targets.size()!=27)throw new AssertionError("station targets");
            targets.getFirst().accept(stack);
            ghost.onComplete();
        }else screen.ghost(0,stack);
        if(!f.out[0].item.is(Items.IRON_INGOT))throw new AssertionError("station ghost");
        f.out[0].priority=true;
        f.out[0].target=64;
        f.out[0].low=16;
        f.out[0].keep=100;
        screen.resize(mc,screen.width,screen.height);
    }
    @SuppressWarnings("unchecked")
    public static void interact(Minecraft mc,int frame) throws Exception {
        var screen=(StationScreen)mc.screen;
        boolean dock=screen.height>=360;
        int tab=(screen.w-130)/(dock?3:4);
        if(frame==44 && !dock)screen.mouseClicked(screen.x+11+tab*3,screen.y+72,0);
        if(frame==46){
            var f=(Face)field("f").get(screen);
            int x=screen.x+(screen.w-289)/2+5,y=screen.y+(dock?screen.h+3:149)+5;
            drag(screen,x,y,x+19*6,screen.y+92);
            checkSample(f.out[6]);
            drag(screen,x,y,x-12,y);
            if(f.out[7]!=null)throw new AssertionError("missed drop accepted");
            drag(screen,x,y+57,x,y+57);
            if(f.out[7]==null || !f.out[7].item.is(Items.APPLE))throw new AssertionError("hotbar click");
            screen.mouseClicked(screen.x+12+tab,screen.y+72,0);
            drag(screen,x,y,x+19*8,screen.y+92+38);
            checkSample(f.in[26]);
            screen.mouseClicked(screen.x+12,screen.y+72,0);
        }
        if(frame==48 && !dock)screen.keyPressed(256,0,0);
        if(frame==49){
            screen.mouseClicked(screen.x+132,screen.y+152,0);
            if(((Face)field("f").get(screen)).follow!=1)throw new AssertionError("station demand switch");
            var cell=screen.targets().getFirst();
            screen.mouseClicked(cell.getX()+2,cell.getY()+2,0);
            screen.mouseClicked(screen.x+11+tab*2,screen.y+72,0);
        }
        if(frame==51){
            screen.mouseClicked(screen.x+38,screen.y+56,0);
            var box=(net.minecraft.client.gui.components.EditBox)screen.getFocused();
            for(String query:new String[]{"漏斗","@minecraft"}){
                box.setValue(query);
                var results=(java.util.List<?>)field("results").get(screen);
                if(results.stream().noneMatch(item->((ItemStack)item).is(Items.HOPPER)))throw new AssertionError(query);
            }
            box.setValue("");
            "minecraft:hopper".chars().forEach(c->screen.charTyped((char)c,0));
        }
        if(frame==56){
            screen.keyPressed(257,0,0);
            var f=(Face)field("f").get(screen);
            if(!f.out[0].item.is(Items.HOPPER))throw new AssertionError("station search");
        }
        var face=(Face)field("f").get(screen);
        if(frame==59)screen.mouseClicked(screen.x+screen.w-162,screen.y+10,0);
        if(frame==61){
            if(field("page").getInt(screen)!=3)throw new AssertionError("resource panel");
            screen.mouseClicked(screen.x+25,screen.y+57,0);
            if(net.neoforged.fml.ModList.get().isLoaded("jei")){
                var type=ITypedIngredient.class;
                var stack=new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER,1000);
                var typed=(ITypedIngredient<net.neoforged.neoforge.fluids.FluidStack>)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                        (p,m,args)->m.getName().equals("getIngredient")?stack:Optional.empty());
                var targets=new CraftJei.StationGhost().getTargetsTyped(screen,typed,true);
                if(targets.size()!=2)throw new AssertionError("fluid ghost");
                targets.getFirst().accept(stack);
            }else screen.setResource(true,"minecraft:water");
            if(!face.channels[0].out.equals("minecraft:water") || face.channels[0].direction!=1)
                throw new AssertionError("water selection");
        }
        if(frame==64)screen.mouseClicked(screen.x+110,screen.y+104,0);
        if(frame==66){
            screen.mouseClicked(screen.x+30,screen.y+55,0);
            ((net.minecraft.client.gui.components.EditBox)screen.getFocused()).setValue("minecraft:lava");
        }
        if(frame==69){
            screen.keyPressed(257,0,0);
            if(!face.channels[0].out.equals("minecraft:lava"))throw new AssertionError("lava search");
        }
        if(frame==71)screen.mouseClicked(screen.x+screen.w/2,screen.y+35,0);
        if(frame==73){
            screen.mouseClicked(screen.x+35,screen.y+55,0);
            if(face.channels[1].direction!=1)throw new AssertionError("energy settings");
            screen.mouseClicked(screen.x+screen.w-58,screen.y+35,0);
        }
        if(frame==75 && net.neoforged.fml.ModList.get().isLoaded("mekanism")){
            screen.mouseClicked(screen.x+35,screen.y+55,0);
            screen.setResource(true,"mekanism:oxygen");
            if(!face.channels[2].out.equals("mekanism:oxygen"))throw new AssertionError("oxygen");
        }
    }
    private static float[] pipeLights(float phase){
        int up=net.minecraft.core.Direction.UP.ordinal();
        var state=Station.PIPE.get().defaultBlockState().setValue(PipeBlock.ARMS[up],true);
        var pipe=new PipeEntity(net.minecraft.core.BlockPos.ZERO,state);
        pipe.flow=(1 | 1<<6 | 1<<12)<<up;
        var format=DefaultVertexFormat.POSITION_COLOR;
        try(var memory=new ByteBufferBuilder(1024)){
            var builder=new BufferBuilder(memory,VertexFormat.Mode.QUADS,format);
            new PipeRenderer().renderAtPhase(pipe,phase,new PoseStack(),type->builder);
            try(var mesh=builder.buildOrThrow()){
                if(mesh.drawState().vertexCount()!=32)throw new AssertionError("two lights per surface");
                var bytes=mesh.vertexBuffer().order(java.nio.ByteOrder.nativeOrder());
                return new float[]{bytes.getFloat(4),bytes.getFloat(4*format.getVertexSize()+4)};
            }
        }
    }
    @SuppressWarnings("unchecked")
    public static void pipe(Minecraft mc)throws Exception{
        var early=pipeLights(.25f);var late=pipeLights(.75f);
        if(early[0]<=late[0] || early[1]>=late[1])throw new AssertionError("duplex light movement");
        System.out.println("SEARCH_TEST pipe duplex light vertices PASS");
        var screen=new PipeScreen(10,new SampleInventory(()->bag));
        mc.pushGuiLayer(screen);
        screen.c=new com.zhuyuhang.beyondemc.station.PipeConfig(1);
        screen.go(1);
        if(net.neoforged.fml.ModList.get().isLoaded("jei")){
            var water=new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER,1000);
            var type=ITypedIngredient.class;
            var typed=(ITypedIngredient<Object>)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                (p,m,args)->m.getName().equals("getIngredient")?water:Optional.empty());
            var slots=new CraftJei.PipeGhost().getTargetsTyped(screen,typed,true);
            if(slots.size()!=9)throw new AssertionError("pipe water ghost");
            slots.getFirst().accept(water);
            if(!screen.c.rules[0][0].name.equals("minecraft:water"))throw new AssertionError("water");
        }
        screen.c=new com.zhuyuhang.beyondemc.station.PipeConfig(0);
        screen.go(1);screen.c.mode=1;screen.c.filter[0]=1;
        var sample=new ItemStack(Items.IRON_INGOT);
        if(net.neoforged.fml.ModList.get().isLoaded("jei")){
            var type=ITypedIngredient.class;
            var typed=(ITypedIngredient<ItemStack>)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                (p,m,args)->Optional.of(sample));
            var targets=new CraftJei.PipeGhost().getTargetsTyped(screen,typed,true);
            if(targets.size()!=27)throw new AssertionError("pipe ghost");
            targets.getFirst().accept(sample);
        }else screen.ghost(0,sample,"");
        if(!screen.c.rules[0][0].sample.item.is(Items.IRON_INGOT))throw new AssertionError("pipe item");
        screen.mouseClicked(screen.x+31,screen.y+100,0);
        var input=(net.minecraft.client.gui.components.EditBox)screen.getFocused();
        input.setValue("minecraft:hopper");
        screen.keyPressed(257,0,0);
        if(!screen.c.rules[0][1].sample.item.is(Items.HOPPER))throw new AssertionError("pipe search");
        screen.ghost(0,sample,"");
        screen.c.rules[0][0].keep=100;
        screen.resize(mc,screen.width,screen.height);
    }
    public static void dragPipe(Minecraft mc,int frame){
        var s=(PipeScreen)mc.screen;
        boolean dock=s.height>=360;
        if(frame==79 && !dock)s.mouseClicked(s.x+s.w-83,s.y+78,0);
        if(frame==81){
            int x=s.x+12,y=s.y+(dock?s.h+3:154)+5;
            drag(s,x,y,x+38,s.y+100);
            checkSample(s.c.rules[0][2].sample);
            drag(s,x,y+57,x,y+57);
            if(!s.c.rules[0][3].sample.item.is(Items.APPLE))throw new AssertionError("pipe inventory hotbar");
            drag(s,x,y,s.x-5,y);
            if(s.c.rules[0][4]!=null)throw new AssertionError("pipe missed drop accepted");
            s.mouseClicked(s.x+85,s.y+79,0);
            drag(s,x,y,x+8*19,s.y+100+38);
            checkSample(s.c.rules[1][26].sample);
            s.mouseClicked(s.x+25,s.y+79,0);
        }
        if(frame==83){
            if(!dock)s.keyPressed(256,0,0);
            for(int i=0;i<2;i++)s.mouseClicked(s.x+163,s.y+79,0);
            if(!s.c.follows())throw new AssertionError("pipe demand switch");
        }
    }
    public static void port(Minecraft mc,boolean shared){
        var s=(PipeScreen)mc.screen;
        var registry=net.minecraft.core.RegistryAccess.EMPTY;
        var msg=new net.minecraft.nbt.CompoundTag();
        var r=new net.minecraft.nbt.CompoundTag();
        var rows=new net.minecraft.nbt.ListTag();rows.add(r);
        msg.put("ends",rows);msg.putBoolean("open",true);
        msg.putInt("count",64);msg.putInt("start",53);msg.putInt("idx",53);
        var c=new com.zhuyuhang.beyondemc.station.PipeConfig(2);
        if(shared){
            r.putBoolean("station",true);r.putBoolean("shared",true);r.putBoolean("near",true);
            r.putString("device","beyondemc:station");r.putInt("side",3);
        }else{
            c.mode=2;r.putString("device","hostilenetworks:sim_chamber");r.putInt("side",4);
            msg.putString("powerHint","供电站 1, 240, 7 已暂停，需在站内启用");
        }
        msg.putInt("kind",2);msg.put("cfg",c.save(registry));
        s.update(msg,registry);
        if(s.c.kind!=2 || !s.targets().isEmpty() || !shared && s.c.rules[1][0]==null)
            throw new AssertionError("direct FE editor");
    }
}
