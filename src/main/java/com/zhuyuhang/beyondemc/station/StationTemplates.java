package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Keep large dropped configurations out of item packets. Only immutable
 * templates are shared, never live network IDs, permissions or inventories. */
final class StationTemplates extends SavedData {
    private static final String KEY="stationTemplate";
    private final Map<UUID,CompoundTag> templates=new HashMap<>();
    private final Map<CompoundTag,UUID> ids=new HashMap<>();

    private static StationTemplates get(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(StationTemplates::new,StationTemplates::load),"beyondemc_station_templates");
    }
    static CompoundTag pack(ServerLevel level,CompoundTag config){
        if(config.sizeInBytes()<512_000)return config;
        var archive=get(level);
        var id=archive.ids.computeIfAbsent(config,template->{
            UUID key=UUID.randomUUID();
            archive.templates.put(key,template);
            archive.setDirty();
            return key;
        });
        var ref=new CompoundTag();
        ref.putUUID(KEY,id);
        return ref;
    }
    static CompoundTag resolve(ServerLevel level,CompoundTag data){
        if(!data.hasUUID(KEY))return data;
        return get(level).templates.get(data.getUUID(KEY));
    }
    private static StationTemplates load(CompoundTag tag,HolderLookup.Provider registry){
        var archive=new StationTemplates();
        for(String key:tag.getAllKeys()){
            var id=UUID.fromString(key);
            var config=tag.getCompound(key);
            archive.templates.put(id,config);
            archive.ids.put(config,id);
        }
        return archive;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registry){
        templates.forEach((id,config)->tag.put(id.toString(),config));
        return tag;
    }
}
