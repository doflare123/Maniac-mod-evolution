package org.example.maniacrevolution.atmosphere.client;

import foundry.veil.api.client.render.post.PostPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.atmosphere.AtmosphereRules;
import org.example.maniacrevolution.atmosphere.LightTransition;
import org.example.maniacrevolution.settings.GraphicsMode;
import org.joml.Vector4f;

import java.util.*;

/** Indexed world lights are independent of camera visibility and of the shader's current slots. */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class AtmosphereLights {
    private static final class Source {
        AtmosphereLightIndex.Group group;
        final LightTransition strength = new LightTransition(1);
        List<Vec3> probes;
        Vec3 checkedEye;
        long checkedRevision = -1, probeRevision = -1;
        boolean visible;
        final AtmosphereLightIndex.VisibilityFade visibilityFade = new AtmosphereLightIndex.VisibilityFade();
        List<Source> touchingEmitters = List.of();

        Source(AtmosphereLightIndex.Group group) { this.group = group; }

        boolean needsVisibilityCheck(Vec3 eye) {
            return checkedEye == null || checkedRevision != visibilityRevision
                    || checkedEye.distanceToSqr(eye) >= .0625;
        }

        boolean hasCurrentProbes() { return probes != null && probeRevision == visibilityRevision; }
    }

    private record SectionScan(long key, LevelChunkSection section, List<AtmosphereLightIndex.Group> previousGroups,
                               double distanceSquared) {}

    private static final class VisibilityBudget {
        int remaining = MAX_VISIBILITY_RAYS_PER_TICK;

        boolean canCheck(Source source, int reserved) {
            int members = source.group.members().size();
            // Each endpoint face can require two rays to build probes and two more to test them.
            int probeRays = source.hasCurrentProbes() ? source.probes.size() : Math.min(2, members) * PROBE_FACES.length * 4;
            return remaining - reserved >= members + probeRays;
        }

        BlockHitResult clip(Vec3 from, Vec3 to) {
            remaining--;
            return AtmosphereLights.clip(from, to);
        }
    }

    static final int MAX_SOURCES = 64;
    private static final int RESERVE_SIZE = 16;
    private static Vec3 previousPosition;
    static final int MAX_SECTION_SCANS_PER_TICK = 8;
    private static final long SCAN_BUDGET_NS = 2_000_000L;
    static final int MAX_VISIBILITY_RAYS_PER_TICK = 192;
    private static final Direction[] PROBE_FACES = Direction.values();
    // Keep at least one extra section warm beyond the longest row's influence.
    private static final int SCAN_RADIUS = (int) Math.ceil(AtmosphereRules.FOG_END + 9.25 + 1.5 + 17);
    private static final AtmosphereLightIndex index = new AtmosphereLightIndex();
    private static final BakedLightVolume volume = new BakedLightVolume();
    private static boolean baked;
    private static final Map<BlockPos, Source> sources = new LinkedHashMap<>();
    private static final Set<Source> pendingVisibility = new LinkedHashSet<>();
    private static final Set<BlockPos> previousSelection = new HashSet<>();
    private static final List<Source> selected = new ArrayList<>();
    private static final Vector4f[] positions = new Vector4f[MAX_SOURCES];
    private static final Vector4f[] colors = new Vector4f[MAX_SOURCES];
    private static final Vector4f[] extents = new Vector4f[MAX_SOURCES];
    private static LightTransition handStrength = new LightTransition();
    private static long visibilityRevision;
    private static int uploadedCount, uploadedHandCount;

    static {
        for (int i = 0; i < MAX_SOURCES; i++) {
            positions[i] = new Vector4f(); colors[i] = new Vector4f(); extents[i] = new Vector4f();
        }
    }

    private AtmosphereLights() {}

    /** Stop rendering without throwing away the world index on blindness, menus or quality changes. */
    static void suspend() {
        baked = false;
        previousPosition = null;
        pendingVisibility.clear();
        sources.clear(); selected.clear(); previousSelection.clear();
        handStrength = new LightTransition(); uploadedCount = uploadedHandCount = 0;
    }

    static void clear() { suspend(); volume.clear(); index.clear(); visibilityRevision = 0; }

    /** Called after a client block change; normal packet updates and local predictions both pass here. */
    public static void blockChanged(BlockPos block, BlockState before, BlockState after) {
        if (before == after) return;
        // The lighter's temporary vanilla LIGHT has neither geometry nor an atmospheric emitter.
        if (inertAir(before) && inertAir(after)) return;
        index.invalidate(block);
        volume.invalidate(block.getX(), block.getZ());
        visibilityRevision++;
    }

    private static boolean inertAir(BlockState state) {
        return state.is(Blocks.LIGHT) || state.isAir() && state.getLightEmission() == 0;
    }

    @SubscribeEvent
    public static void chunkLoaded(ChunkEvent.Load event) {
        if (event.getLevel() != Minecraft.getInstance().level) return;
        // Also handles a full chunk packet replacing the contents of an existing section object.
        index.invalidate(event.getChunk().getPos());
        volume.invalidate(event.getChunk().getPos().getMinBlockX(), event.getChunk().getPos().getMinBlockZ());
        visibilityRevision++;
    }

    @SubscribeEvent
    public static void chunkUnloaded(ChunkEvent.Unload event) {
        if (event.getLevel() == Minecraft.getInstance().level) {
            volume.invalidate(event.getChunk().getPos().getMinBlockX(), event.getChunk().getPos().getMinBlockZ());
            visibilityRevision++;
        }
    }

    static void tick(GraphicsMode mode, boolean burningHandLight) {
        if (!mode.enabled()) { suspend(); return; }
        handStrength.tick(burningHandLight ? 1 : 0);
        var mc = Minecraft.getInstance();
        Vec3 eye = mc.player.getEyePosition();
        baked = !Boolean.getBoolean("maniacrev.atmosphere.dynamicArenas")
                && volume.useArena(mc.level.dimension().location());
        if (baked) return;
        baked = Boolean.getBoolean("maniacrev.atmosphere.bakeLights");
        if (baked) {
            volume.tick(mc.level, eye);
            return;
        }
        Set<BlockPos> found = new HashSet<>();
        for (var group : nearbyGroups(eye)) {
            if (group.position().distanceToSqr(eye) > SCAN_RADIUS * SCAN_RADIUS) continue;
            Source source = sources.computeIfAbsent(group.key(), key -> new Source(group));
            if (source.group != group) {
                source.group = group;
                source.checkedEye = null;
                source.probes = null;
            }
            source.strength.snap(1);
            found.add(group.key());
        }
        for (var entry : sources.entrySet()) if (!found.contains(entry.getKey())) entry.getValue().strength.tick(0);
        sources.entrySet().removeIf(entry -> entry.getValue().strength.dark()
                || !mc.level.hasChunkAt(entry.getKey())
                || entry.getValue().group.position().distanceToSqr(eye) > SCAN_RADIUS * SCAN_RADIUS);
        Vec3 position = mc.player.position();
        select(eye, AtmosphereLightIndex.lookAhead(previousPosition, position));
        previousPosition = position;
    }

    private static List<AtmosphereLightIndex.Group> nearbyGroups(Vec3 eye) {
        BlockPos center = BlockPos.containing(eye);
        var level = Minecraft.getInstance().level;
        int minY = Math.max(level.getMinBuildHeight(), center.getY() - SCAN_RADIUS) >> 4;
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + SCAN_RADIUS) >> 4;
        List<AtmosphereLightIndex.Group> result = new ArrayList<>();
        List<SectionScan> scans = new ArrayList<>();
        for (int cx = (center.getX() - SCAN_RADIUS) >> 4; cx <= (center.getX() + SCAN_RADIUS) >> 4; cx++) {
            for (int cz = (center.getZ() - SCAN_RADIUS) >> 4; cz <= (center.getZ() + SCAN_RADIUS) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                var chunk = level.getChunk(cx, cz);
                for (int sy = minY; sy <= maxY; sy++) {
                    double distance = AtmosphereLightIndex.sectionDistanceSquared(eye, cx, sy, cz);
                    if (distance > SCAN_RADIUS * SCAN_RADIUS) continue;
                    var section = chunk.getSection(level.getSectionIndex(sy << 4));
                    long key = SectionPos.asLong(cx, sy, cz);
                    var cached = index.get(key);
                    if (cached != null && cached.isCurrent(section)) {
                        result.addAll(cached.groups);
                    } else if (hasPotentialEmitters(section)) {
                        scans.add(new SectionScan(key, section, cached == null ? List.of() : cached.groups, distance));
                    } else {
                        index.refresh(key, section, List.of());
                    }
                }
            }
        }
        // The player can cross several sections while the initial scan is still in progress.
        scans.sort(Comparator.comparingDouble(SectionScan::distanceSquared).thenComparingLong(SectionScan::key));
        int scanned = 0;
        long start = System.nanoTime();
        for (var scan : scans) {
            long key = scan.key();
            if (scanned >= MAX_SECTION_SCANS_PER_TICK || (scanned >= 2 && System.nanoTime() - start >= SCAN_BUDGET_NS)) {
                result.addAll(scan.previousGroups());
                continue;
            }
            int x = SectionPos.x(key) << 4, y = SectionPos.y(key) << 4, z = SectionPos.z(key) << 4;
            result.addAll(index.refresh(key, scan.section(), scanSection(scan.section(), x, y, z)));
            scanned++;
        }
        return result;
    }

    private static boolean hasPotentialEmitters(LevelChunkSection section) {
        return !section.hasOnlyAir() && section.maybeHas(state -> !state.is(Blocks.LIGHT) && state.getLightEmission() > 0);
    }

    private static List<AtmosphereLightIndex.Emitter> scanSection(LevelChunkSection section, int x0, int y0, int z0) {
        var level = Minecraft.getInstance().level;
        var cursor = new BlockPos.MutableBlockPos();
        List<AtmosphereLightIndex.Emitter> result = new ArrayList<>();
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            BlockState state = section.getBlockState(x, y, z);
            if (state.is(Blocks.LIGHT)) continue;
            cursor.set(x0 + x, y0 + y, z0 + z);
            int emission = state.getLightEmission(level, cursor);
            if (emission > 0) result.add(new AtmosphereLightIndex.Emitter(cursor.immutable(),
                    AtmosphereLightPalette.position(cursor, state), emission, AtmosphereLightPalette.color(state), state));
        }
        return result;
    }

    private static boolean clearRay(Vec3 eye, Vec3 point, BlockPos emitter) {
        return reachesEmitter(clip(eye, point), emitter);
    }

    private static BlockHitResult clip(Vec3 from, Vec3 to) {
        var mc = Minecraft.getInstance();
        return mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
    }

    private static boolean reachesEmitter(BlockHitResult hit, BlockPos emitter) {
        return hit.getType() == HitResult.Type.MISS || emitter != null && hit.getBlockPos().equals(emitter);
    }

    /** Conservative visibility of lit space, rather than requiring the lamp itself to face the camera. */
    private static boolean directlyVisible(Source source, Vec3 eye, VisibilityBudget budget) {
        for (var member : source.group.members()) {
            if (reachesEmitter(budget.clip(eye, member.position()), member.block())) return true;
        }
        return false;
    }

    private static boolean influenceVisible(Source source, Vec3 eye, VisibilityBudget budget) {
        if (directlyVisible(source, eye, budget)) return true;
        if (!source.hasCurrentProbes()) {
            source.probes = influenceProbes(source.group, budget);
            source.probeRevision = visibilityRevision;
        }
        for (int i = 0; i < source.probes.size(); i++) {
            if (budget.clip(eye, source.probes.get(i)).getType() == HitResult.Type.MISS) {
                // The same exposed edge usually remains visible over successive steps.
                Collections.swap(source.probes, 0, i);
                return true;
            }
        }
        return false;
    }

    private static List<Vec3> influenceProbes(AtmosphereLightIndex.Group group, VisibilityBudget budget) {
        List<Vec3> points = new ArrayList<>();
        // Endpoints preserve a partly exposed row; rays terminate before the first world obstacle.
        var ends = group.members().size() == 1 ? List.of(group.members().get(0))
                : List.of(group.members().get(0), group.members().get(group.members().size() - 1));
        for (var member : ends) for (Direction face : PROBE_FACES) {
            Vec3 direction = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
            Vec3 start = member.position().add(direction.scale(.55));
            if (!reachesEmitter(budget.clip(member.position(), start), member.block())) continue;
            Vec3 end = member.position().add(direction.scale(group.radius() * .65));
            var hit = budget.clip(start, end);
            points.add(hit.getType() == HitResult.Type.MISS ? end : hit.getLocation().subtract(direction.scale(.06)));
            points.add(start);
        }
        return points;
    }

    private static int band(double distanceSquared) { return Math.min(3, (int) (Math.sqrt(distanceSquared) / 7.5)); }

    /** Only select once per tick. A small retention bias prevents equally useful lamps swapping slots. */
    private static void select(Vec3 camera, Vec3 travel) {
        boolean moving = travel.lengthSqr() > 0;
        Vec3 future = camera.add(travel);
        List<Source> reserve = new ArrayList<>();
        List<List<Source>> buckets = new ArrayList<>();
        for (int i = 0; i < 32; i++) buckets.add(new ArrayList<>());
        for (Source source : sources.values()) {
            Vec3 delta = source.group.position().subtract(camera);
            if (source.strength.dark()) continue;
            if (moving && delta.dot(travel) > 0 && !previousSelection.contains(source.group.key())
                    && AtmosphereRules.lightIntersectsView(source.group.position().distanceTo(future), source.group.reach())) {
                reserve.add(source);
            }
            if (!AtmosphereRules.lightIntersectsView(delta.length(), source.group.reach())) continue;
            int direction = Math.min(7, (int) ((Math.atan2(delta.z, delta.x) + Math.PI) * 8 / (Math.PI * 2)));
            buckets.get(band(delta.lengthSqr()) * 8 + direction).add(source);
        }
        Comparator<Source> priority = Comparator.comparingDouble(source ->
                source.group.position().distanceToSqr(camera) * (previousSelection.contains(source.group.key()) ? .8 : 1));
        for (var bucket : buckets) bucket.sort(priority);
        List<Source> candidates = new ArrayList<>();
        for (int round = 0;; round++) {
            boolean available = false;
            for (var bucket : buckets) if (round < bucket.size()) {
                available = true;
                candidates.add(bucket.get(round));
            }
            if (!available) break;
        }
        Comparator<Source> ahead = Comparator.comparingDouble(source ->
                source.group.position().distanceToSqr(future) * (previousSelection.contains(source.group.key()) ? .9 : 1));
        AtmosphereLightIndex.prioritizeRoute(candidates, priority, moving ? ahead : null, MAX_SOURCES / 2, RESERVE_SIZE);
        reserve.sort(ahead);
        refreshVisibility(candidates, camera, reserve.subList(0, Math.min(RESERVE_SIZE, reserve.size())));
        selected.clear();
        for (Source source : candidates) {
            if (source.visibilityFade.tick(source.visible, previousSelection.contains(source.group.key())))
                selected.add(source);
            if (selected.size() == MAX_SOURCES) break;
        }
        previousSelection.clear();
        for (Source source : selected) previousSelection.add(source.group.key());
        linkTouchingEmitters();
    }

    private static void refreshVisibility(List<Source> candidates, Vec3 eye, List<Source> reserve) {
        Set<Source> needsCheck = new LinkedHashSet<>();
        for (Source source : reserve) if (source.needsVisibilityCheck(eye)) needsCheck.add(source);
        int visible = 0;
        for (Source source : candidates) {
            if (source.needsVisibilityCheck(eye)) needsCheck.add(source);
            if (source.visible && ++visible == MAX_SOURCES + RESERVE_SIZE) break;
        }
        pendingVisibility.retainAll(needsCheck);
        pendingVisibility.addAll(needsCheck);
        var budget = new VisibilityBudget();
        // A wall can cost 52 rays to probe. Discover clear sight lines before paying that cost.
        // A direct miss says nothing about light spilling around a corner, so keep it queued.
        for (Source source : needsCheck) {
            if (source.visible) continue;
            if (budget.remaining - source.group.members().size() < MAX_VISIBILITY_RAYS_PER_TICK * 2 / 3) break;
            if (directlyVisible(source, eye, budget)) {
                recordVisibility(source, eye, true);
                pendingVisibility.remove(source);
            }
        }
        // After the reserve's direct checks, give nearby active lights priority for costly probes.
        // Leave enough rays for the oldest queued four-block row, including off-screen reserves.
        for (Source source : candidates) {
            if (!pendingVisibility.contains(source)) continue;
            if (!budget.canCheck(source, MAX_VISIBILITY_RAYS_PER_TICK / 3)) break;
            checkVisibility(source, eye, budget);
            pendingVisibility.remove(source);
        }
        for (var queue = pendingVisibility.iterator(); queue.hasNext();) {
            Source source = queue.next();
            if (!budget.canCheck(source, 0)) break;
            checkVisibility(source, eye, budget);
            queue.remove();
        }
        // Warm geometry only. Visibility from a future eye position still needs a fresh test.
        if (!pendingVisibility.isEmpty() || budget.remaining < 12) return;
        for (Source source : sources.values()) {
            if (source.hasCurrentProbes() || source.visible) continue;
            int cost = Math.min(2, source.group.members().size()) * PROBE_FACES.length * 2;
            if (budget.remaining < cost) break;
            source.probes = influenceProbes(source.group, budget);
            source.probeRevision = visibilityRevision;
        }
    }

    private static void checkVisibility(Source source, Vec3 eye, VisibilityBudget budget) {
        recordVisibility(source, eye, influenceVisible(source, eye, budget));
    }

    private static void recordVisibility(Source source, Vec3 eye, boolean visible) {
        source.visible = visible;
        source.checkedEye = eye;
        source.checkedRevision = visibilityRevision;
    }

    /** A luminous block is not a screen-space occluder for its own connected light fixture. */
    private static void linkTouchingEmitters() {
        Map<BlockPos, Source> owners = new HashMap<>();
        for (Source source : selected) for (var member : source.group.members()) owners.put(member.block(), source);
        Map<Source, Set<Source>> connections = new IdentityHashMap<>();
        for (Source source : selected) {
            Set<Source> neighbors = new LinkedHashSet<>();
            for (var member : source.group.members()) for (Direction face : Direction.values()) {
                Source neighbor = owners.get(member.block().relative(face));
                if (neighbor != null && neighbor != source) neighbors.add(neighbor);
            }
            connections.put(source, neighbors);
        }
        // A 2x2 tile straddling grid boundaries can occupy four groups. Include its diagonal via connectivity.
        Set<Source> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Source root : selected) {
            if (!visited.add(root)) continue;
            List<Source> fixture = new ArrayList<>();
            fixture.add(root);
            for (int next = 0; next < fixture.size(); next++) for (Source neighbor : connections.get(fixture.get(next))) {
                if (visited.add(neighbor)) fixture.add(neighbor);
            }
            for (Source source : fixture) source.touchingEmitters = fixture.stream().filter(neighbor -> neighbor != source)
                    .sorted(Comparator.comparingDouble(neighbor -> neighbor.group.position().distanceToSqr(source.group.position())))
                    .limit(3).toList();
        }
    }

    static void upload(PostPipeline pipeline, PostPipeline.Context context, GraphicsMode mode, Vec3 lamp, boolean anchored, float partialTick) {
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        boolean useVolume = mode.enabled() && baked && volume.textureId() != 0;
        pipeline.setInt("UseBakedLight", useVolume ? 1 : 0);
        // Veil retains sampler bindings between frames. Drop the previous dimension's
        // texture while the new atlas is being decompressed.
        context.setSampler("BakedLightSampler", useVolume ? volume.textureId() : 0);
        if (useVolume) {
            BlockPos origin = volume.origin();
            BlockPos size = volume.size();
            pipeline.setVector("BakedSize", (float) size.getX(), (float) size.getY(), (float) size.getZ());
            pipeline.setVector("BakedEye", (float)(camera.x - origin.getX()),
                    (float)(camera.y - origin.getY()), (float)(camera.z - origin.getZ()));
        }
        int count = 0;
        if (mode.enabled() && lamp != null && AtmosphereRules.lightIntersectsView(lamp.distanceTo(camera), 10)
                && (!anchored || clearRay(camera, lamp, null))) {
            put(count++, lamp.subtract(camera), 10, 1.35F * handStrength.value(partialTick), 0xFFA147, Vec3.ZERO, 1);
        }
        pipeline.setInt("HandLightCount", count); uploadedHandCount = count;
        Map<Source, Integer> slots = new IdentityHashMap<>();
        if (mode.enabled() && !baked) for (Source source : selected) {
            if (count == MAX_SOURCES) break;
            slots.put(source, count);
            var group = source.group;
            put(count++, group.position().subtract(camera), group.radius(), group.emission() / 15F
                    * source.strength.value(partialTick) * source.visibilityFade.value(partialTick)
                    * group.members().size(), group.color(), group.extent(), group.members().size());
        }
        for (var entry : slots.entrySet()) {
            Source source = entry.getKey();
            // 3 count bits + three 7-bit (slot + 1) references fit exactly in a float's 24-bit integer range.
            int metadata = source.group.members().size(), shift = 3;
            for (Source neighbor : source.touchingEmitters) {
                Integer slot = slots.get(neighbor);
                if (slot == null) continue;
                metadata |= (slot + 1) << shift;
                shift += 7;
            }
            extents[entry.getValue()].w = metadata;
        }
        for (int i = count; i < MAX_SOURCES; i++) { positions[i].zero(); colors[i].zero(); extents[i].zero(); }
        pipeline.setInt("LightCount", count);
        pipeline.setInt("LightSamples", mode.lightSamples());
        pipeline.setVectors("LightPositionRadius", positions); pipeline.setVectors("LightColorPower", colors);
        pipeline.setVectors("LightExtent", extents);
        pipeline.setFloat("SurfaceLight", mode.enabled() ? 1 : 0);
        pipeline.setFloat("ContactShadows", mode.dynamicLights() ? 1 : 0);
        uploadedCount = count;
    }

    private static void put(int i, Vec3 relative, float radius, float power, int rgb, Vec3 extent, int members) {
        positions[i].set((float) relative.x, (float) relative.y, (float) relative.z, radius);
        colors[i].set((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F, power);
        extents[i].set((float) extent.x, (float) extent.y, (float) extent.z, members);
    }

    static int sourceCount() { return uploadedCount; }
    static List<BlockPos> selectedKeys() { return selected.stream().map(source -> source.group.key()).toList(); }
    static int handLightCount() { return uploadedHandCount; }
    static float handStrength() { return handStrength.value(1); }
    static int cachedSections() { return index.size(); }
    static long sectionScans() { return index.scans(); }
    static int bakedTextureId() { return volume.textureId(); }
    static int groupCount() { return baked ? volume.lamps() : sources.size(); }
    static int rowSizeAt(BlockPos block) {
        for (Source source : sources.values()) if (source.group.contains(block)) return source.group.members().size();
        return 0;
    }
    static int fixtureNeighborsAt(BlockPos block) {
        for (Source source : selected) if (source.group.contains(block)) return source.touchingEmitters.size();
        return 0;
    }
    static float strengthAt(BlockPos block) {
        for (Source source : sources.values()) if (source.group.contains(block)) return source.strength.value(1);
        return 0;
    }
    static boolean uploaded(BlockPos block) {
        return selected.stream().limit(MAX_SOURCES - uploadedHandCount).anyMatch(source -> source.group.contains(block));
    }
}
