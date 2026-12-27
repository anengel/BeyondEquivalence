package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import java.util.*;

/**
 * A view for one pass of a linked station. Never publish these slots to external
 * capabilities or persist a copy of a remote filter. The scheduler still checks
 * the destination, its live stock and the transfer budget for every move.
 */
final class PipeDemand {
    private final StationEntity station;
    private final List<Face.Rule> samples=new ArrayList<>();
    private final NavigableMap<Integer,Face> pages=new TreeMap<>();
    private final int exact,total;

    PipeDemand(StationEntity station,List<PipeAccess> targets){
        this.station=station;
        boolean broad=false;
        int length=0;
        for(var target:targets){
            if(!target.port.shared && target.config.filter[1]==1){
                for(var entry:target.config.rules[1])if(entry!=null){
                    samples.add(entry.sample);
                    broad|=entry.sample.match!=0;
                }
            }else if(target.station!=null && target.port.face().filter==0){
                var f=target.port.face();
                if(f.receiveSlots==null)f.index();
                if(f.receiveSlots.length==0)continue;
                pages.put(length,f);
                length+=f.receiveSlots.length;
                broad|=f.broad;
            }
        }
        exact=samples.size()+length;
        // For ID/tag filters also consider variants in physical stock. Use the
        // persistent pipe cursor and operation budget instead of scanning the net.
        var net=station.network();
        total=exact+(broad && net!=null?net.getUnifiedStorage().getStorage().size():0);
    }
    int size(){return total;}
    KeyAmount at(int slot){
        if(slot>=exact){
            var net=station.network();
            if(net==null)return null;
            var row=net.getUnifiedStorage().getStackBySlot(slot-exact);
            return row.key() instanceof ItemStackKey?row:null;
        }
        Face.Rule r;
        if(slot<samples.size())r=samples.get(slot);
        else{
            int index=slot-samples.size();
            var page=pages.floorEntry(index);
            var f=page.getValue();
            r=f.in[f.receiveSlots[index-page.getKey()]];
        }
        return new KeyAmount(new ItemStackKey(r.item),PipeConfig.MAX);
    }
}
