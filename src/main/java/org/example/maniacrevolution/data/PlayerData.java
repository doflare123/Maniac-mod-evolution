package org.example.maniacrevolution.data;

import org.example.maniacrevolution.cosmetic.CosmeticData;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.perk.*;
import org.example.maniacrevolution.preset.PerkPreset;
import org.example.maniacrevolution.settings.GameSettings;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

public class PlayerData {
    private final UUID playerUuid;
    private java.util.function.Consumer<UUID> onChange = id -> {};

    void trackChanges(java.util.function.Consumer<UUID> listener) { onChange = listener; }
    private void changed() { onChange.accept(playerUuid); }

    // Система уровней
    private int level = 1;
    private int experience = 0;
    private int coins = 0;

    // Выбранные перки на текущую игру (2 или 3 с экспериментом)
    private final List<PerkInstance> selectedPerks = new ArrayList<>(GameSettings.EXPERIMENTAL_PERK_LIMIT);
    private final List<PerkInstance> selectedPerksView = Collections.unmodifiableList(selectedPerks);
    private int activePerkIndex = 0;

    // Kept only until this profile's old class IDs have been migrated to the scoreboard.
    private int legacySurvivorClassId = -1;
    private int legacyManiacClassId = -1;

    // Пресеты (максимум 2 по умолчанию, можно докупить)
    private final List<PerkPreset> presets = new ArrayList<>();
    private final List<PerkPreset> presetsView = Collections.unmodifiableList(presets);
    private int maxPresets = 2;

    // Косметика
    private final CosmeticData cosmeticData = new CosmeticData(this::changed);

    public PlayerData(UUID uuid) {
        this.playerUuid = uuid;
    }

    // Купленные товары в магазине
    private final Set<String> purchasedItems = new HashSet<>();

    // === Система уровней ===

    public int getLevel() { return level; }
    public int getExperience() { return experience; }
    public int getCoins() { return coins; }

    public int getExperienceForNextLevel() {
        return 100 + (level - 1) * 25;
    }

    public float getExperienceProgress() {
        return (float) experience / getExperienceForNextLevel();
    }

    public void addExperience(int amount) {
        if (amount == 0) return;
        changed();
        experience += amount;
        while (experience >= getExperienceForNextLevel()) {
            experience -= getExperienceForNextLevel();
            levelUp();
        }
    }

    private void levelUp() {
        level++;
        coins += 10;
    }

    public void addCoins(int amount) {
        if (amount == 0) return;
        changed();
        coins += amount;
    }

    public boolean spendCoins(int amount) {
        if (coins >= amount) {
            addCoins(-amount);
            return true;
        }
        return false;
    }

    // === Магазин ===

    public Set<String> getPurchasedItems() {
        return Collections.unmodifiableSet(purchasedItems);
    }

    public boolean hasPurchased(String itemId) {
        return purchasedItems.contains(itemId);
    }

    public void addPurchase(String itemId) {
        if (purchasedItems.add(itemId)) changed();
    }

    // === Перки ===

    public List<PerkInstance> getSelectedPerks() {
        return selectedPerksView;
    }

    public int getActivePerkIndex() { return activePerkIndex; }

    public PerkInstance getActivePerk() {
        if (activePerkIndex >= 0 && activePerkIndex < selectedPerks.size()) {
            return selectedPerks.get(activePerkIndex);
        }
        return null;
    }

    public PerkInstance getPerkInstance(String perkId) {
        for (PerkInstance instance : selectedPerks) {
            if (instance.getPerk().getId().equals(perkId)) {
                return instance;
            }
        }
        return null;
    }

    public boolean selectPerk(Perk perk, ServerPlayer player) {
        if (selectedPerks.size() >= GameSettings.get(player.server).getPerkLimit()) return false;

        for (PerkInstance inst : selectedPerks) {
            if (inst.getPerk().getId().equals(perk.getId())) return false;
        }

        PerkTeam playerTeam = PerkTeam.fromPlayer(player);
        if (playerTeam != null && !perk.isAvailableForTeam(playerTeam)) {
            return false;
        }

        selectedPerks.add(new PerkInstance(perk));
        changed();

        return true;
    }

    public void deselectPerk(int index, ServerPlayer player) {
        if (index >= 0 && index < selectedPerks.size()) {
            selectedPerks.get(index).onRemove(player);
            selectedPerks.remove(index);
            changed();
            if (activePerkIndex >= selectedPerks.size()) {
                activePerkIndex = Math.max(0, selectedPerks.size() - 1);
            }

        }
    }

    public void clearPerks(ServerPlayer player) {
        if (selectedPerks.isEmpty()) return;
        changed();
        for (PerkInstance inst : selectedPerks) {
            inst.onRemove(player);
        }
        selectedPerks.clear();
        activePerkIndex = 0;

    }

    public void onDisconnect(ServerPlayer player) {
        for (PerkInstance instance : selectedPerks) {
            instance.detachPassiveEffect(player);
        }
    }

    public void endRound(ServerPlayer player) {
        for (PerkInstance instance : selectedPerks) {
            instance.endRound(player);
        }
    }

    public void trimPerksToLimit(ServerPlayer player) {
        int limit = GameSettings.get(player.server).getPerkLimit();
        while (selectedPerks.size() > limit) {
            deselectPerk(selectedPerks.size() - 1, player);
        }
    }

    public void switchActivePerk() {
        if (selectedPerks.size() > 1) {
            activePerkIndex = (activePerkIndex + 1) % selectedPerks.size();
            changed();
        }
    }

    // === Пресеты ===

    public List<PerkPreset> getPresets() {
        return presetsView;
    }

    public int getMaxPresets() { return maxPresets; }

    public void increaseMaxPresets() { maxPresets++; changed(); }

    public boolean createPreset(String name, List<String> perkIds, ServerPlayer player) {
        if (presets.size() >= maxPresets) return false;
        if (perkIds.isEmpty()
                || perkIds.size() > GameSettings.get(player.server).getPerkLimit()) return false;

        presets.add(new PerkPreset(name, perkIds, this::changed));
        changed();
        return true;
    }

    public boolean deletePreset(int index) {
        if (index >= 0 && index < presets.size()) {
            presets.remove(index);
            changed();
            return true;
        }
        return false;
    }

    public boolean applyPreset(int index, ServerPlayer player) {
        return applyPreset(index, player, GameSettings.get(player.server).getPerkLimit(), PerkTeam.fromPlayer(player));
    }

    boolean applyPreset(int index, ServerPlayer player, int limit, PerkTeam team) {
        if (index < 0 || index >= presets.size()) return false;

        PerkPreset preset = presets.get(index);
        if (preset.getPerkCount() == 0 || preset.getPerkCount() > limit) return false;
        List<PerkInstance> replacement = new ArrayList<>();
        for (String perkId : preset.getPerkIds()) {
            Perk perk = PerkRegistry.getPerk(perkId);
            if (perk == null || (team != null && !perk.isAvailableForTeam(team))) return false;
            replacement.add(new PerkInstance(perk));
        }
        clearPerks(player);
        selectedPerks.addAll(replacement);
        changed();
        return true;
    }

    // === Косметика ===

    public CosmeticData getCosmeticData() {
        return cosmeticData;
    }

    // === Классы ===

    int takeLegacyClass(CharacterType type) {
        if (type == CharacterType.SURVIVOR) {
            int classId = legacySurvivorClassId;
            legacySurvivorClassId = -1;
            if (classId > 0) changed();
            return classId;
        }
        int classId = legacyManiacClassId;
        legacyManiacClassId = -1;
        if (classId > 0) changed();
        return classId;
    }

    // === Тик ===

    public void tick(ServerPlayer player, PerkPhase currentPhase) {
        for (PerkInstance inst : selectedPerks) {
            inst.tick(player, currentPhase);
        }
    }

    // === Игровые события ===

    public void onGameStart(ServerPlayer player) {
        for (PerkInstance inst : selectedPerks) {
            inst.onGameStart(player);
        }
    }

    public void onPhaseChange(ServerPlayer player, PerkPhase newPhase) {
        for (PerkInstance inst : selectedPerks) {
            inst.onPhaseChange(player, newPhase);
        }
    }

    // === Сериализация ===

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("level", level);
        tag.putInt("experience", experience);
        tag.putInt("coins", coins);
        tag.putInt("maxPresets", maxPresets);
        if (legacySurvivorClassId > 0) tag.putInt("survivorClassId", legacySurvivorClassId);
        if (legacyManiacClassId > 0) tag.putInt("maniacClassId", legacyManiacClassId);
        ListTag purchasesTag = new ListTag();
        purchasedItems.forEach(id -> purchasesTag.add(StringTag.valueOf(id)));
        tag.put("purchasedItems", purchasesTag);

        // Пресеты
        ListTag presetsTag = new ListTag();
        for (PerkPreset preset : presets) {
            presetsTag.add(preset.save());
        }
        tag.put("presets", presetsTag);

        // ФИКС: Сохранение косметики
        tag.put("cosmetics", cosmeticData.save());

        // Выбранные перки
        ListTag perksTag = new ListTag();
        for (PerkInstance inst : selectedPerks) {
            perksTag.add(inst.saveSelection());
        }
        tag.put("selectedPerks", perksTag);
        tag.putInt("activePerkIndex", activePerkIndex);

        return tag;
    }

    public static PlayerData load(UUID uuid, CompoundTag tag) {
        PlayerData data = new PlayerData(uuid);
        data.level = tag.getInt("level");
        if (data.level < 1) data.level = 1;
        data.experience = tag.getInt("experience");
        data.coins = tag.getInt("coins");
        data.maxPresets = tag.getInt("maxPresets");
        if (data.maxPresets < 2) data.maxPresets = 2;
        data.legacySurvivorClassId = tag.getInt("survivorClassId");
        data.legacyManiacClassId = tag.getInt("maniacClassId");
        ListTag purchasesTag = tag.getList("purchasedItems", Tag.TAG_STRING);
        for (int i = 0; i < purchasesTag.size(); i++) {
            data.purchasedItems.add(purchasesTag.getString(i));
        }

        // Пресеты
        ListTag presetsTag = tag.getList("presets", Tag.TAG_COMPOUND);
        for (int i = 0; i < presetsTag.size(); i++) {
            PerkPreset preset = PerkPreset.load(presetsTag.getCompound(i), data::changed);
            if (preset != null) data.presets.add(preset);
        }

        // ФИКС: Загрузка косметики - правильное восстановление данных
        if (tag.contains("cosmetics")) {
            CompoundTag cosmeticsTag = tag.getCompound("cosmetics");

            // Загружаем купленные
            ListTag purchasedTag = cosmeticsTag.getList("purchased", Tag.TAG_STRING);
            for (int i = 0; i < purchasedTag.size(); i++) {
                data.cosmeticData.addPurchase(purchasedTag.getString(i));
            }

            // Загружаем включённые
            ListTag enabledTag = cosmeticsTag.getList("enabled", Tag.TAG_STRING);
            for (int i = 0; i < enabledTag.size(); i++) {
                String id = enabledTag.getString(i);
                // Включаем только если куплено
                if (data.cosmeticData.hasPurchased(id)) {
                    data.cosmeticData.setEnabled(id, true);
                }
            }
        }

        // Выбранные перки
        ListTag perksTag = tag.getList("selectedPerks", Tag.TAG_COMPOUND);
        for (int i = 0; i < perksTag.size(); i++) {
            PerkInstance inst = PerkInstance.loadSelection(perksTag.getCompound(i));
            if (inst != null) data.selectedPerks.add(inst);
        }
        data.activePerkIndex = Math.max(0, Math.min(tag.getInt("activePerkIndex"), data.selectedPerks.size() - 1));

        return data;
    }
}
