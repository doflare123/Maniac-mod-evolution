package org.example.maniacrevolution.game;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.example.maniacrevolution.forester.ForesterTrapBlockEntity;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Traps and totems in unloaded chunks expire on their next server tick. */
public final class PlacedDevices extends SavedData {
    private long generation;
    private final Set<ForesterTrapBlockEntity> traps = Collections.newSetFromMap(new WeakHashMap<>());

    public static PlacedDevices get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(PlacedDevices::load, PlacedDevices::new, "maniacrev_devices");
    }

    private static PlacedDevices load(CompoundTag tag) {
        var data = new PlacedDevices();
        data.generation = tag.getLong("Generation");
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        tag.putLong("Generation", generation);
        return tag;
    }

    public long generation() { return generation; }

    public void track(ForesterTrapBlockEntity trap) { traps.add(trap); }

    public void clear(ServerLevel level) {
        generation++;
        setDirty();
        for (var trap : List.copyOf(traps)) {
            var pos = trap.getBlockPos();
            if (!trap.isRemoved() && level.hasChunkAt(pos) && level.getBlockEntity(pos) == trap)
                level.removeBlock(pos, false);
        }
        traps.clear();
    }
}
