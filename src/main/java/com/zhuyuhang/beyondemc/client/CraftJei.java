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
