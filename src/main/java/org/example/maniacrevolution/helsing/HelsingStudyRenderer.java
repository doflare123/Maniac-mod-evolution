package org.example.maniacrevolution.helsing;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.example.maniacrevolution.Maniacrev;
import org.joml.Matrix4f;

final class HelsingStudyRenderer {
    private static final ResourceLocation MANA = Maniacrev.loc("textures/mob_effect/mana_flow.png");
    private static final ResourceLocation BLOOD = Maniacrev.loc("textures/gui/abilities/helsing_blood.png");

    static void progress(GuiGraphics gui, float fraction) {
        PoseStack pose = gui.pose();
        pose.pushPose();
        pose.translate(gui.guiWidth() / 2, gui.guiHeight() / 2, 0);
        VertexConsumer vertices = gui.bufferSource().getBuffer(RenderType.gui());
        arc(vertices, pose.last().pose(), 10, 13, 1, 0xAD10111A);
        arc(vertices, pose.last().pose(), 10.5f, 12.5f, fraction, 0xFFFFCF84);
        pose.popPose();
        gui.flush();
    }

    static void render(RenderLevelStageEvent event, Player prey, HelsingStatePacket state) {
        var camera = event.getCamera();
        Vec3 offset = prey.getPosition(event.getPartialTick()).subtract(camera.getPosition());
        if (offset.dot(new Vec3(camera.getLookVector())) <= 0) return;
        // Keep the badges legible at range and outside the shoulders up close.
        float scale = Mth.clamp((float) offset.length() * 0.0045f, 0.009f, 0.11f);
        float side = (prey.getBbWidth() * 0.5f + 0.13f) / scale + 13;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(offset.x, offset.y + prey.getBbHeight() * 0.63, offset.z);
        pose.mulPose(camera.rotation());
        pose.scale(-scale, -scale, scale);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        int tint = state.blood() ? 0xFFFF607A : 0xFF66D9FF;
        float fill = state.maximum() > 0 ? state.resource() / state.maximum() : 0;
        badge(pose, buffers, -side, 0, state.blood() ? BLOOD : MANA, tint, fill,
                Math.round(state.resource()) + "/" + Math.round(state.maximum()), false);
        int count = state.abilities().size();
        for (int i = 0; i < count; i++) {
            var ability = state.abilities().get(i);
            boolean cooling = ability.seconds() > 0;
            // Alternate between the right and left columns, reserving the left centre for mana.
            int slot = i % 2 == 0 ? i / 2 : (i + 1) / 2;
            float x = i % 2 == 0 ? side : -side;
            float y = i % 2 == 0 ? (slot - ((count + 1) / 2 - 1) * 0.5f) * 24
                    : (slot % 2 == 1 ? -1 : 1) * ((slot + 1) / 2) * 28;
            badge(pose, buffers, x, y, ability.icon(), cooling ? 0xFFDF6674 : 0xFF84E7BC,
                    1, cooling ? Integer.toString(ability.seconds()) : "", cooling);
        }
        buffers.endBatch();
        pose.popPose();
    }

    private static void badge(PoseStack pose, MultiBufferSource buffers, float x, float y,
                              ResourceLocation icon, int tint, float fill, String label, boolean cooling) {
        pose.pushPose();
        pose.translate(x, y, 0);
        Matrix4f matrix = pose.last().pose();
        VertexConsumer bg = buffers.getBuffer(RenderType.gui());
        arc(bg, matrix, 0, 10.5f, 1, 0xE510131D);
        arc(bg, matrix, 8.5f, 10, fill, tint);
        VertexConsumer texture = buffers.getBuffer(RenderType.text(icon));
        int light = cooling ? 90 : 255;
        for (int i = 0; i < 4; i++) {
            // Both billboard axes are inverted, so the front face needs counterclockwise winding.
            int u = i == 1 || i == 2 ? 1 : 0;
            int v = i >= 2 ? 1 : 0;
            texture.vertex(matrix, u * 12 - 6, v * 12 - 6, 0.1f).color(light, light, light, 255)
                    .uv(u, v).uv2(LightTexture.FULL_BRIGHT).endVertex();
        }
        if (!label.isEmpty()) {
            Font font = Minecraft.getInstance().font;
            float size = Math.min(0.85f, (cooling ? 17f : 38f) / font.width(label));
            pose.translate(0, cooling ? 0 : 14, 0.3);
            pose.scale(size, size, size);
            font.drawInBatch(label, -font.width(label) / 2f, -4, cooling ? 0xFFFFFFFF : tint, true,
                    pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0x80000000, LightTexture.FULL_BRIGHT);
        }
        pose.popPose();
    }

    private static void arc(VertexConsumer out, Matrix4f matrix, float inner, float outer, float fill, int color) {
        float end = Mth.clamp(fill, 0, 1) * 64;
        float x = 0, y = -1;
        for (int i = 0; i < end; i++) {
            float angle = Math.min(i + 1, end) * Mth.TWO_PI / 64;
            float nx = Mth.sin(angle), ny = -Mth.cos(angle);
            out.vertex(matrix, x * inner, y * inner, 0).color(color).endVertex();
            out.vertex(matrix, nx * inner, ny * inner, 0).color(color).endVertex();
            out.vertex(matrix, nx * outer, ny * outer, 0).color(color).endVertex();
            out.vertex(matrix, x * outer, y * outer, 0).color(color).endVertex();
            x = nx;
            y = ny;
        }
    }
}
