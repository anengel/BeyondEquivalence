package com.zhuyuhang.beyondemc.client;

import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.*;
import net.minecraft.world.item.*;
import java.lang.reflect.Proxy;
import java.util.Optional;

/** Title-screen render fixture. The server planner is exercised separately by CraftingTest. */
public final class CraftScreenTest {
    private static CompoundTag row(ListTag rows,String path,String item,int stock,int buy,int made) {
        CompoundTag tag=new CompoundTag();
        tag.putString("path",path);
        tag.putString("key","minecraft:"+item);
        tag.putLong("stock",stock);
        tag.putLong("buy",buy);
        tag.putLong("made",made);
        rows.add(tag);
        if(made>0){
            tag.putString("recipe","minecraft:"+item);
            ListTag recipes=new ListTag();
            recipes.add(StringTag.valueOf("minecraft:"+item));
            tag.put("recipes",recipes);
        }
        return tag;
    }
    public static void interact(Minecraft mc,int frame) throws Exception {
        CraftScreen s=(CraftScreen)mc.screen;
        var treeField=CraftScreen.class.getDeclaredField("tree");
        treeField.setAccessible(true);
        var tree=(CraftTree)treeField.get(s);
        var field=CraftTree.class.getDeclaredField("visible");
        field.setAccessible(true);
        var cards=(java.util.List<?>)field.get(tree);
        int x=s.x+(s.w-Math.min(152,Math.max(106,s.w/3)))/2,y=s.y+82;
        if(frame==34){
            if(cards.size()!=5)throw new AssertionError("tree size");
            s.mouseClicked(x,y,1);
        } else if(frame==38){
            if(cards.size()!=1)throw new AssertionError("fold");
            s.mouseClicked(x,y,1);
            s.mouseScrolled(x,y,0,1);
            s.mouseClicked(x,y,0);
        } else if(frame==42){
            if(cards.size()!=5)throw new AssertionError("unfold");
            var selected=CraftScreen.class.getDeclaredField("selected");
            selected.setAccessible(true);
            if(!"0".equals(selected.get(s)))throw new AssertionError("select recipe");
            s.mouseClicked(s.x+25,s.y+36,0);
            for(char c:"minecraft:stick".toCharArray())s.charTyped(c,0);
            s.keyPressed(257,0,0);
            var goal=CraftScreen.class.getDeclaredField("target");
            goal.setAccessible(true);
            if(!((ItemStack)goal.get(s)).is(Items.STICK))throw new AssertionError("search "+goal.get(s));
        }
    }
    @SuppressWarnings("unchecked")
    public static void open(Minecraft mc) throws Exception {
        var screen=new CraftScreen();
        mc.pushGuiLayer(screen);
        ItemStack stack=new ItemStack(Items.HOPPER);
        if(net.neoforged.fml.ModList.get().isLoaded("jei")){
            var type=ITypedIngredient.class;
            var typed=(ITypedIngredient<ItemStack>)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                    (p,m,args)->Optional.of(stack));
            var ghost=new CraftJei.Ghost();
            var target=ghost.getTargetsTyped(screen,typed,true).getFirst();
            if(!target.getArea().contains(screen.x+100,screen.y+100))throw new AssertionError("ghost area");
            target.accept(stack);
            ghost.onComplete();
        } else screen.choose(stack);
        var field=CraftScreen.class.getDeclaredField("target");
        field.setAccessible(true);
        if(!((ItemStack)field.get(screen)).is(Items.HOPPER))throw new AssertionError("ghost item");
        String file=System.getProperty("mixed.preview");
        if(file!=null){
            screen.update(NbtIo.read(java.nio.file.Path.of(file)));
            return;
        }
        var rows=new ListTag();
        row(rows,"0","hopper",0,0,1);
        row(rows,"0.0","iron_ingot",3,2,0);
        row(rows,"0.1","chest",0,0,1);
        var planks=row(rows,"0.1.0","oak_planks",0,0,8);
        ListTag choices=new ListTag();
        choices.add(StringTag.valueOf("minecraft:oak_planks"));
        choices.add(StringTag.valueOf("minecraft:birch_planks"));
        planks.put("choices",choices);
        row(rows,"0.1.0.0","oak_log",2,0,0);
        var msg=new CompoundTag();
        var plan=new CompoundTag();
        plan.putBoolean("ok",true);
        plan.putInt("max",1);
        plan.putLong("cost",512);
        plan.put("rows",rows);
        msg.put("plan",plan);
        msg.putInt("seq",1);
        screen.update(msg);
    }
}
