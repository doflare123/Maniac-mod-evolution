package org.example.maniacrevolution.warden.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;

/** Opt-in real OpenGL check and offscreen depth-copy benchmark; no world or account is needed. */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class WardenDepthClientProbe {
    private static boolean done;
    private static int frames;

    @SubscribeEvent
    public static void render(TickEvent.RenderTickEvent event) {
        if (!Boolean.getBoolean("maniacrev.warden.depthProbe") || done || event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.getOverlay() != null || mc.getMainRenderTarget().width <= 0 || ++frames < 10) return;
        done = true;
        var output = mc.gameDirectory.toPath();
        var depth = new WardenWorldDepth();
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        double clearDepth = GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE);
        var colorMask = BufferUtils.createByteBuffer(4);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("depth-result.txt"), "RUNNING\n");
            while (GL11.glGetError() != GL11.GL_NO_ERROR) { }
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            RenderSystem.depthMask(true);
            var report = new StringBuilder("width,height,stencil,path,timer,median_ms,p95_ms\n");
            for (int width : new int[]{1920, 3840}) {
                int height = width * 9 / 16;
                var world = new TextureTarget(width, height, true, Minecraft.ON_OSX);
                try {
                    for (int stencil = 0; stencil < 2; stencil++) {
                        if (stencil == 1) world.enableStencil();
                        world.bindWrite(true);
                        GL11.glClearDepth(0.25);
                        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                        depth.capture(world);
                        require(depth.ready(), "capture makes depth ready");
                        var field = WardenWorldDepth.class.getDeclaredField("snapshot");
                        field.setAccessible(true);
                        Object snapshot = field.get(depth);
                        GL11.glClearDepth(0.75);
                        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                        require(depth.restore(world), "current-frame depth can be restored");
                        near(readDepth(width, height), 0.25, "restored depth contains the captured value");

                        depth.invalidate();
                        GL11.glClearDepth(0.75);
                        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                        require(!depth.ready() && !depth.restore(world), "empty frame cannot restore stale depth");
                        near(readDepth(width, height), 0.75, "invalidated snapshot leaves current depth untouched");
                        depth.capture(world);
                        require(snapshot == field.get(depth), "empty frames retain the allocated buffer for reuse");
                        report.append(measure(width, height, stencil, "capture", () -> depth.capture(world)));
                        report.append(measure(width, height, stencil, "empty_frame", depth::invalidate));
                        require(!depth.restore(world), "empty-frame benchmark left no usable old snapshot");
                    }
                } finally {
                    depth.clear();
                    world.destroyBuffers();
                }
            }
            var maskField = WardenVisionPrototype.class.getDeclaredField("COLOR_MASK");
            maskField.setAccessible(true);
            var reused = (ByteBuffer) maskField.get(null);
            RenderSystem.colorMask(false, true, false, true);
            reused.clear();
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, reused);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.colorMask(reused.get(0) != 0, reused.get(1) != 0, reused.get(2) != 0, reused.get(3) != 0);
            var verified = BufferUtils.createByteBuffer(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, verified);
            for (int i = 0; i < 4; i++) require(reused.get(i) == verified.get(i), "reused color-mask buffer restores every channel");
            require(reused == maskField.get(null), "color mask uses one persistent direct buffer");
            require(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL error during depth validation");
            Files.writeString(output.resolve("depth-benchmark.csv"), report.toString());
            Files.writeString(output.resolve("depth-result.txt"), "PASSED\nRenderer: " + GL11.glGetString(GL11.GL_RENDERER)
                    + "\nOpenGL: " + GL11.glGetString(GL11.GL_VERSION) + "\n" + report);
            Maniacrev.LOGGER.info("Warden depth probe PASSED: {}", report);
        } catch (Exception | AssertionError failure) {
            Maniacrev.LOGGER.error("Warden depth probe FAILED", failure);
            try { Files.writeString(output.resolve("depth-result.txt"), "FAILED\n" + failure); }
            catch (Exception suppressed) { failure.addSuppressed(suppressed); }
        } finally {
            depth.clear();
            RenderSystem.colorMask(colorMask.get(0) != 0, colorMask.get(1) != 0, colorMask.get(2) != 0, colorMask.get(3) != 0);
            RenderSystem.depthMask(depthMask);
            GL11.glClearDepth(clearDepth);
            if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
            mc.getMainRenderTarget().bindWrite(true);
            mc.stop();
        }
    }

    private static String measure(int width, int height, int stencil, String path, Runnable action) {
        boolean gpuTimer = GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_timer_query;
        int query = gpuTimer ? GL15.glGenQueries() : 0;
        double[] times = new double[41];
        try {
            for (int i = -10; i < times.length; i++) {
                if (gpuTimer) GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query); else GL11.glFinish();
                long start = System.nanoTime();
                action.run();
                double elapsed;
                if (gpuTimer) {
                    GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
                    elapsed = GL33.glGetQueryObjecti64(query, GL15.GL_QUERY_RESULT) / 1_000_000.0;
                } else {
                    GL11.glFinish();
                    elapsed = (System.nanoTime() - start) / 1_000_000.0;
                }
                if (i >= 0) times[i] = elapsed;
            }
        } finally { if (gpuTimer) GL15.glDeleteQueries(query); }
        Arrays.sort(times);
        return String.format(Locale.ROOT, "%d,%d,%d,%s,%s,%.6f,%.6f%n", width, height, stencil, path,
                gpuTimer ? "gpu" : "cpu_finished", times[20], times[38]);
    }
    private static float readDepth(int width, int height) {
        var pixel = BufferUtils.createFloatBuffer(1);
        GL11.glReadPixels(width / 2, height / 2, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, pixel);
        return pixel.get(0);
    }
    private static void near(double actual, double expected, String message) { require(Math.abs(actual - expected) < 1e-4, message); }
    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }
}
