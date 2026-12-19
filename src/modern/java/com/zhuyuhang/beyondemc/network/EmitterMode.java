package com.zhuyuhang.beyondemc.network;

import com.wintercogs.beyonddimensions.common.block.entity.NetStockEmitterBlockEntity;
import net.minecraft.world.inventory.DataSlot;

public final class EmitterMode extends DataSlot {
    private static final String MODE="beyondemc:emitter_mode";
    private final NetStockEmitterBlockEntity be;
    public EmitterMode(NetStockEmitterBlockEntity be){ this.be=be; }
    public static int read(NetStockEmitterBlockEntity be) {
        if(be==null) return 0;
        int mode=be.getPersistentData().getInt(MODE);
        return mode>=0 && mode<=2 ? mode : 0;
    }
    @Override public int get(){return read(be);}
    @Override public void set(int value) {
        if(be!=null && value>=0 && value<3) {
            be.getPersistentData().putInt(MODE,value);
            be.setChanged();
        }
    }
}
