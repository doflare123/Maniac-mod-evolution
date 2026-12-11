package org.example.maniacrevolution.stats;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.UUID;

/** One world-owned recovery slot when the normal delivery queue cannot accept a match. */
final class PendingMatch extends SavedData {
    private UUID id;
    private byte[] json;

    static PendingMatch load(CompoundTag tag) {
        PendingMatch report = new PendingMatch();
        if (tag.hasUUID("id")) {
            report.id = tag.getUUID("id");
            report.json = tag.getByteArray("report");
        }
        return report;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        if (id != null) {
            tag.putUUID("id", id);
            tag.putByteArray("report", json);
        }
        return tag;
    }

    void retain(UUID matchId, byte[] payload) {
        if (id != null) throw new IllegalStateException("Unrecovered stats report " + id);
        id = matchId;
        json = payload;
        setDirty();
    }

    boolean flush() {
        if (id == null) return true;
        if (!StatsTransport.saveFinal(id.toString(), json)) return false;
        id = null;
        json = null;
        setDirty();
        return true;
    }
}
