package org.example.maniacrevolution.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.example.maniacrevolution.data.ClientGameState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@OnlyIn(Dist.CLIENT)
public class CustomTabListRenderer {
    private static final int WIDTH = 190;
    private static final int HEADER = 17;
    private static final int ROW = 14;
    private static final int GAP = 4;
    private static final int MUTED = 0xFFB8C0C8;
    private static final String KEY = "hud.maniacrev.tab.";
    private static final Comparator<PlayerInfo> ORDER = Comparator
            .comparing(CustomTabListRenderer::isDead)
            .thenComparing(player -> player.getProfile().getName(), String.CASE_INSENSITIVE_ORDER);

    private record Group(Component title, int color, List<PlayerInfo> players) {
        int height(int columns) {
            return HEADER + ROW * ((players.size() + columns - 1) / columns) + 2;
        }
    }

    private static boolean isDead(PlayerInfo player) {
        return player.getGameMode() == GameType.SPECTATOR;
    }

    public static void render(GuiGraphics gui, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.getConnection() == null) return;

        Map<String, Group> teams = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<PlayerInfo> unassigned = new ArrayList<>();
        for (PlayerInfo player : mc.getConnection().getListedOnlinePlayers()) {
            PlayerTeam team = player.getTeam();
            if (team == null) {
                unassigned.add(player);
            } else {
                teams.computeIfAbsent(team.getName(), key -> createGroup(team)).players().add(player);
            }
        }

        List<Group> groups = new ArrayList<>();
        for (String id : List.of("maniac", "survivors")) {
            Group team = teams.remove(id);
            if (team != null) groups.add(team);
        }
        groups.addAll(teams.values());
        if (!unassigned.isEmpty()) {
            boolean lobby = groups.isEmpty() && !ClientGameState.isGameRunning();
            groups.add(new Group(Component.translatable(KEY + (lobby ? "lobby" : "unassigned")), MUTED, unassigned));
        }
        if (groups.isEmpty()) return;

        int top = 32;
        int available = screenHeight - top - 8;
        int columns = 1;
        int height = totalHeight(groups, columns);
        while (height > available && (columns + 1) * WIDTH <= screenWidth - 12) {
            int nextHeight = totalHeight(groups, columns + 1);
            if (nextHeight == height) break;
            columns++;
            height = nextHeight;
        }

        int width = columns * WIDTH;
        float scale = Math.min(1F, Math.min((screenWidth - 12F) / width, (float) available / height));
        gui.pose().pushPose();
        gui.pose().translate((screenWidth - width * scale) / 2F, top, 0);
        gui.pose().scale(scale, scale, 1F);
        int y = 0;
        for (Group group : groups) {
            drawGroup(gui, mc.font, group, y, columns);
            y += group.height(columns) + GAP;
        }
        gui.pose().popPose();
    }

    private static Group createGroup(PlayerTeam team) {
        Integer color = team.getColor().getColor();
        if ("maniac".equalsIgnoreCase(team.getName())) {
            return new Group(Component.literal("🔪 ").append(Component.translatable(KEY + "maniacs")),
                    color == null ? 0xFFFF5555 : 0xFF000000 | color, new ArrayList<>());
        }
        if ("survivors".equalsIgnoreCase(team.getName())) {
            return new Group(Component.literal("🔍 ").append(Component.translatable(KEY + "survivors")),
                    color == null ? 0xFF55FFFF : 0xFF000000 | color, new ArrayList<>());
        }
        return new Group(team.getDisplayName(), MUTED, new ArrayList<>());
    }

    private static int totalHeight(List<Group> groups, int columns) {
        int height = -GAP;
        for (Group group : groups) height += group.height(columns) + GAP;
        return height;
    }

    private static void drawGroup(GuiGraphics gui, Font font, Group group, int y, int columns) {
        int width = columns * WIDTH;
        int height = group.height(columns);
        List<PlayerInfo> players = group.players();
        players.sort(ORDER);
        long alive = players.stream().filter(player -> !isDead(player)).count();
        Component count = Component.translatable(KEY + "alive", alive, players.size());
        int countX = width - 6 - font.width(count);

        gui.fill(0, y, width, y + height, 0xE61B222A);
        gui.fill(0, y, width, y + HEADER, 0xE02A333D);
        gui.renderOutline(0, y, width, height, 0xE064707D);
        gui.fill(1, y + 1, 4, y + HEADER, group.color());
        gui.drawString(font, font.plainSubstrByWidth(group.title().getString(), countX - 14),
                8, y + 5, group.color(), true);
        gui.drawString(font, count, countX, y + 5, MUTED, true);

        for (int i = 0; i < players.size(); i++) {
            drawPlayer(gui, font, players.get(i), (i % columns) * WIDTH, y + HEADER + (i / columns) * ROW);
        }
    }

    private static void drawPlayer(GuiGraphics gui, Font font, PlayerInfo player, int x, int y) {
        boolean dead = isDead(player);
        int ping = player.getLatency();
        String status = dead ? Component.translatable(KEY + "dead").getString()
                : ping < 0 ? "-" : ping + " ms";
        int statusX = x + WIDTH - 6 - font.width(status);
        int statusColor = dead ? 0xFFE59399 : ping >= 200 ? 0xFFFFB347 : MUTED;

        gui.fill(x + 2, y, x + WIDTH - 2, y + ROW - 1, dead ? 0x40000000 : 0x0CFFFFFF);
        PlayerFaceRenderer.draw(gui, player.getSkinLocation(), x + 5, y + 2, 10);
        if (dead) gui.fill(x + 5, y + 2, x + 15, y + 12, 0x88000000);

        Component display = player.getTabListDisplayName();
        String name = display == null ? player.getProfile().getName() : display.getString();
        int maxWidth = statusX - x - 25;
        if (font.width(name) > maxWidth) {
            name = font.plainSubstrByWidth(name, maxWidth - font.width("...")) + "...";
        }
        gui.drawString(font, name, x + 19, y + 3, dead ? 0xFF949DA7 : 0xFFF0F2F4, true);
        gui.drawString(font, status, statusX, y + 3, statusColor, true);
    }
}
