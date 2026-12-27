package com.zhuyuhang.beyondemc.client;

import mezz.jei.api.*;
import mezz.jei.api.gui.handlers.*;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import java.util.List;

/** 无 JEI 的实例不会加载本类。收藏与右侧列表共用 JEI 的物品拖放接口。 */
@JeiPlugin
public final class CraftJei implements IModPlugin {
    @Override public ResourceLocation getPluginUid(){
        return ResourceLocation.fromNamespaceAndPath("beyondemc","crafting");
    }
    record Bounds(Class<? extends Screen> screenClass,int guiLeft,int guiTop,int guiXSize,int guiYSize,
                  int screenWidth,int screenHeight) implements IGuiProperties {}

    @Override public void registerGuiHandlers(IGuiHandlerRegistration registry) {
        registry.addGuiScreenHandler(CraftScreen.class,s->new Bounds(CraftScreen.class,s.x,s.y,s.w,s.h,s.width,s.height));
        registry.addGhostIngredientHandler(CraftScreen.class,new Ghost());
        registry.addGuiScreenHandler(StationScreen.class,s->new Bounds(StationScreen.class,s.x,s.y,s.w,s.panelHeight(),s.width,s.height));
        registry.addGhostIngredientHandler(StationScreen.class,new StationGhost());
        registry.addGuiScreenHandler(PipeScreen.class,s->new Bounds(PipeScreen.class,s.x,s.y,s.w,s.panelHeight(),s.width,s.height));
        registry.addGhostIngredientHandler(PipeScreen.class,new PipeGhost());
    }
    static class PipeGhost implements IGhostIngredientHandler<PipeScreen> {
        @Override public <I> List<Target<I>> getTargetsTyped(PipeScreen s, ITypedIngredient<I> value,boolean start){
            var sample=value.getItemStack().orElse(null);
            int k=s.c.kind;
            String id=k==0?null:com.zhuyuhang.beyondemc.station.ResourceChannel.ingredient(k-1,value.getIngredient());
            if(k==0?sample==null || sample.isEmpty():id==null)return List.of();
            var cells=s.targets();
            var list=new java.util.ArrayList<Target<I>>();
            for(int i=0;i<cells.size();i++){
                int cell=i;
                list.add(new Target<I>(){
                    public Rect2i getArea(){return cells.get(cell);}
                    public void accept(I v){if(s.c.kind==k)s.ghost(cell,sample,id);}
                });
            }
            return list;
        }
        public void onComplete(){}
    }
    static class StationGhost implements IGhostIngredientHandler<StationScreen> {
        @Override public <I> List<Target<I>> getTargetsTyped(StationScreen screen,ITypedIngredient<I> value,boolean start){
            String id=screen.resourceIngredient(value.getIngredient());
            if(id!=null){
                var slots=new java.util.ArrayList<Target<I>>();
                for(int i=0;i<2;i++){
                    boolean send=i==0;
                    slots.add(new Target<I>(){
                        public Rect2i getArea(){return new Rect2i(screen.x+57,screen.y+(send?97:119),screen.w-112,16);}
                        public void accept(I ignored){screen.setResource(send,id);}
                    });
                }
                return slots;
            }
            var sample=value.getItemStack().orElse(null);
            if(sample==null || sample.isEmpty())return List.of();
            var cells=screen.targets();
            var targets=new java.util.ArrayList<Target<I>>();
            for(int i=0;i<cells.size();i++){
                int slot=i;
                targets.add(new Target<I>() {
                    public Rect2i getArea(){return cells.get(slot);}
                    public void accept(I ignored){screen.ghost(slot,sample);}
                });
            }
            return targets;
        }
        public void onComplete(){}
    }
    static class Ghost implements IGhostIngredientHandler<CraftScreen> {
        @Override public <I> List<Target<I>> getTargetsTyped(CraftScreen s,ITypedIngredient<I> value,boolean start) {
            var stack=value.getItemStack().orElse(null);
            if(stack==null || stack.isEmpty()) return List.of();
            return List.of(new Target<I>() {
                public Rect2i getArea(){return new Rect2i(s.x+5,s.y+25,s.w-10,s.h-53);}
                public void accept(I ignored){ s.choose(stack); }
            });
        }
        public void onComplete(){}
    }
}
