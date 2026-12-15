package org.example.maniacrevolution.downed;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

public class DownedData {

    // ── Константы ──────────────────────────────────────────────────────────
    /** Тиков до автосмерти (60 сек × 20 тиков) */
    public static final int DOWNED_TIMEOUT_TICKS = 60 * 20;
    public static final float DEFAULT_SELF_REVIVE_MANA_MULTIPLIER = 1.0F;

    /** Тиков нужно держать ПКМ чтобы поднять (5 сек × 20 тиков) */
    public static final int REVIVE_HOLD_TICKS = 5 * 20;
    public static final int NORMAL_REVIVE_TICKS = 6 * 20;
    public static final int MEDIC_REVIVE_TICKS = 3 * 20;

    // ── Поля ───────────────────────────────────────────────────────────────
    private DownedState state = DownedState.ALIVE;
    private float bodyYaw = Float.NaN;

    /** Сколько тиков игрок уже лежит */
    private int downedTicksElapsed = 0;

    /** Индивидуальный лимит текущего нокдауна. */
    private int downedTimeoutTicks = DOWNED_TIMEOUT_TICKS;

    /** Множитель цены самостоятельного подъёма в текущем нокдауне. */
    private float selfReviveManaMultiplier = DEFAULT_SELF_REVIVE_MANA_MULTIPLIER;

    /**
     * UUID игрока который сейчас поднимает этого игрока.
     * null если никто не поднимает.
     */
    private UUID reviverUUID = null;

    /** Сколько тиков текущий союзник уже держит ПКМ */
    private int reviveProgressTicks = 0;

    /**
     * Сколько тиков нужно для подъёма (зависит от класса хелпера).
     * 120 = 6 сек (обычный), 60 = 3 сек (медик).
     * Устанавливается при начале подъёма.
     */
    private int requiredReviveTicks = NORMAL_REVIVE_TICKS;

    /**
     * Серверный тик последнего клика хелпера.
     * Если текущий тик - lastReviveInteractTick > 5 — хелпер отпустил ПКМ, сбрасываем.
     */
    private long lastReviveInteractTick = -1;

    /**
     * Использован ли уже второй шанс.
     * Если true — следующая смерть фатальна даже в состоянии WEAKENED.
     */
    private boolean usedSecondChance = false;

    /**
     * Оригинальный макс HP до урезания (сохраняем при подъёме союзником).
     * -1 означает что HP не были урезаны (подъём командой или ещё не поднят).
     */
    private double originalMaxHp = -1;

    // ── Геттеры / Сеттеры ─────────────────────────────────────────────────
    public DownedState getState() { return state; }
    public void setState(DownedState state) { this.state = state; }

    public float getBodyYaw() { return bodyYaw; }
    public void setBodyYaw(float bodyYaw) { this.bodyYaw = bodyYaw; }

    public int getDownedTicksElapsed() { return downedTicksElapsed; }
    void tickDeathTimer() {
        if (reviverUUID == null) incrementDownedTicks();
    }
    public void setDownedTicksElapsed(int t) { this.downedTicksElapsed = t; }
    public void incrementDownedTicks() { downedTicksElapsed++; }

    public int getDownedTimeoutTicks() { return downedTimeoutTicks; }
    public void setDownedTimeoutTicks(int ticks) {
        downedTimeoutTicks = Math.max(1, ticks);
    }

    public float getSelfReviveManaMultiplier() { return selfReviveManaMultiplier; }
    public void setSelfReviveManaMultiplier(float multiplier) {
        selfReviveManaMultiplier = Math.max(
                DEFAULT_SELF_REVIVE_MANA_MULTIPLIER,
                multiplier
        );
    }

    public void resetDownedModifiers() {
        downedTimeoutTicks = DOWNED_TIMEOUT_TICKS;
        selfReviveManaMultiplier = DEFAULT_SELF_REVIVE_MANA_MULTIPLIER;
    }

    public UUID getReviverUUID() { return reviverUUID; }
    public void setReviverUUID(UUID uuid) { this.reviverUUID = uuid; }

    public int getReviveProgressTicks() { return reviveProgressTicks; }
    public void setReviveProgressTicks(int t) { this.reviveProgressTicks = t; }
    public void incrementReviveProgress() { reviveProgressTicks++; }
    public int getRequiredReviveTicks() { return requiredReviveTicks; }
    public void setRequiredReviveTicks(int t) { this.requiredReviveTicks = t; }

    public boolean hasUsedSecondChance() { return usedSecondChance; }
    public void setUsedSecondChance(boolean v) { this.usedSecondChance = v; }

    public long getLastReviveInteractTick() { return lastReviveInteractTick; }
    public void setLastReviveInteractTick(long tick) { this.lastReviveInteractTick = tick; }

    public double getOriginalMaxHp() { return originalMaxHp; }
    public void setOriginalMaxHp(double hp) { this.originalMaxHp = hp; }
    public boolean hasHpPenalty() { return originalMaxHp > 0; }

    // ── Утилиты ───────────────────────────────────────────────────────────

    /** Сбросить всё в начальное состояние (для команды reset) */
    public void fullReset() {
        state = DownedState.ALIVE;
        bodyYaw = Float.NaN;
        downedTicksElapsed = 0;
        resetDownedModifiers();
        reviverUUID = null;
        reviveProgressTicks = 0;
        usedSecondChance = false;
        originalMaxHp = -1;
        lastReviveInteractTick = -1;
    }

    /** Прервать текущий прогресс подъёма, не меняя состояние */
    public void cancelRevive() {
        reviverUUID = null;
        reviveProgressTicks = 0;
        requiredReviveTicks = NORMAL_REVIVE_TICKS;
        lastReviveInteractTick = -1;
    }

    /** Прогресс подъёма от 0.0 до 1.0 */
    public float getReviveProgress() {
        if (requiredReviveTicks <= 0) return 0f;
        return (float) reviveProgressTicks / requiredReviveTicks;
    }

    // ── NBT ───────────────────────────────────────────────────────────────
    public CompoundTag serializeNBT() {
        CompoundTag tag = new CompoundTag();
        tag.putString("state", state.name());
        if (state == DownedState.DOWNED && Float.isFinite(bodyYaw)) tag.putFloat("bodyYaw", bodyYaw);
        tag.putInt("downedTicks", downedTicksElapsed);
        tag.putInt("downedTimeoutTicks", downedTimeoutTicks);
        tag.putFloat("selfReviveManaMultiplier", selfReviveManaMultiplier);
        tag.putBoolean("usedSecondChance", usedSecondChance);
        tag.putDouble("originalMaxHp", originalMaxHp);
        // reviverUUID и reviveProgressTicks не сохраняем — они сессионные
        return tag;
    }

    public void deserializeNBT(CompoundTag tag) {
        try {
            state = DownedState.valueOf(tag.getString("state"));
        } catch (IllegalArgumentException e) {
            state = DownedState.ALIVE;
        }
        bodyYaw = tag.contains("bodyYaw") ? tag.getFloat("bodyYaw") : Float.NaN;
        downedTicksElapsed = tag.getInt("downedTicks");
        downedTimeoutTicks = tag.contains("downedTimeoutTicks")
                ? Math.max(1, tag.getInt("downedTimeoutTicks"))
                : DOWNED_TIMEOUT_TICKS;
        selfReviveManaMultiplier = tag.contains("selfReviveManaMultiplier")
                ? Math.max(DEFAULT_SELF_REVIVE_MANA_MULTIPLIER,
                tag.getFloat("selfReviveManaMultiplier"))
                : DEFAULT_SELF_REVIVE_MANA_MULTIPLIER;
        usedSecondChance = tag.getBoolean("usedSecondChance");
        originalMaxHp = tag.contains("originalMaxHp") ? tag.getDouble("originalMaxHp") : -1;
        reviverUUID = null;
        reviveProgressTicks = 0;
    }
}
