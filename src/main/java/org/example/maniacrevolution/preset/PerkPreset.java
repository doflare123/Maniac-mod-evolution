package org.example.maniacrevolution.preset;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.example.maniacrevolution.perk.PerkRegistry;

import java.util.ArrayList;
import java.util.List;

public class PerkPreset {
    private String name;
    private final List<String> perkIds;
    private long createdAt;
    private final Runnable onChange;

    public PerkPreset(String name, List<String> perkIds) {
        this(name, perkIds, () -> {});
    }

    public PerkPreset(String name, List<String> perkIds, Runnable onChange) {
        this.onChange = onChange;
        this.name = name;
        this.perkIds = perkIds.stream().map(PerkRegistry::canonicalId).distinct().toList();
        this.createdAt = System.currentTimeMillis();
    }

    public String getName() { return name; }
    public void setName(String name) {
        if (!java.util.Objects.equals(this.name, name)) {
            this.name = name;
            onChange.run();
        }
    }

    public List<String> getPerkIds() {
        return perkIds;
    }

    public int getPerkCount() { return perkIds.size(); }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        tag.putLong("created", createdAt);

        ListTag perksTag = new ListTag();
        for (String id : perkIds) {
            perksTag.add(StringTag.valueOf(id));
        }
        tag.put("perks", perksTag);

        return tag;
    }

    public static PerkPreset load(CompoundTag tag) {
        return load(tag, () -> {});
    }

    public static PerkPreset load(CompoundTag tag, Runnable onChange) {
        String name = tag.getString("name");
        List<String> perks = new ArrayList<>();

        ListTag perksTag = tag.getList("perks", Tag.TAG_STRING);
        for (int i = 0; i < perksTag.size(); i++) {
            perks.add(perksTag.getString(i));
        }

        PerkPreset preset = new PerkPreset(name, perks, onChange);
        preset.createdAt = tag.getLong("created");
        return preset;
    }
}

