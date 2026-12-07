package dev.awaken.lens.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.awaken.Awaken;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Block light near the camera (SPEC §22 "Torches in the shade"): the level of every block's own light (torches,
 * lanterns, glowstone, lava) in the Sun Pass map's window, so the composite can leave a placed light's share of a
 * surface's light out of the sun's shadow and the ambient shade.
 *
 * <p>The game keeps block light as 4 bits a block, a {@link DataLayer} a section; this mirrors those bytes and uploads a
 * section only when they change. The window is LensBlocks': 8 x 8 chunks and 8 sections round the camera, a ring
 * addressed by world block modulo 128 on every axis. The texture is laid out for the GPU's own filter: one RGBA8 texel
 * holds four levels of one column (y mod 4 in r, g, b, a), a cell of 129 x 129 texels holds those four levels for the
 * whole ring (x mod 128 across, z mod 128 down), and its 129th column and row repeat its first, so a bilinear read
 * between ring position 127 and 0 blends the right two blocks. 32 cells (y mod 128, four levels each) sit 8 across and
 * 4 down. A read is one filtered fetch, two where the levels it spans cross into the next cell.
 *
 * <p>The composite reads it in its cloud cells' place (its CloudCell input): the composite already reads sixteen
 * textures, all one shader stage may have on Apple's GPUs without argument buffers, so a texture of its own could cost
 * the whole chain there. The cloud cells (lens_cloud_cells.png, 128 x 128, read only by texelFetch, which no filter
 * touches) are copied into the top left corner as they are, and the cells lie below them: 1032 x 644 texels, 2.7 MB.
 *
 * <p>A light in a hand isn't in the game's light data. Its owner tells the blocks it reaches once a tick
 * ({@link LensClient#carriedLights}), and they are laid over the game's: a block holds the brighter of the two.
 *
 * <p>Each level is stored as level x 17, so the texel's unorm value is the level over 15. Nothing is drawn and nothing
 * is redone per frame: a section is read when it enters the window or its light changes (looked at again in turn, the
 * ones round the camera most often), and the frame's cost is the composite's read, made only in chunk columns that hold
 * any block light ({@link #columns}, in the frame's values).
 */
final class LensBlockLight {
    static final int CHUNKS = 8, SLOTS = 8, SECTIONS = CHUNKS * CHUNKS * SLOTS, CELL = 129, ACROSS = 8, DOWN = 4, CLOUD = 128;
    // (the cloud cells in the top CLOUD rows, the block light's cells below them)
    static final int WIDTH = CELL * ACROSS, HEIGHT = CLOUD + CELL * DOWN;
    private static final Identifier CLOUD_CELLS = Awaken.id("textures/effect/lens_cloud_cells.png");
    /** Within this many blocks of the camera (on x and z) the window holds a block and its neighbours. */
    static final float TRUSTED = 46f;
    private static final int LAYER = DataLayer.SIZE, BLOCKS = 4096;
    // sections read a tick (new to the window, or looked at again for changes), the 27 round the camera looked at again
    // a tick, and sections uploaded a tick
    private static final int READS_PER_TICK = 24, NEAR_PER_TICK = 9, UPLOADS_PER_TICK = 8;

    final Texture texture = new Texture();
    // the game's own nibbles for each section slot (DataLayer order: y << 8 | z << 4 | x, two levels a byte)
    private final byte[] light = new byte[SECTIONS * LAYER];
    // what each chunk slot and section slot holds now; whether it has been read; whether its light is all 0; whether
    // the texture is behind the mirror
    private final int[] heldX = new int[CHUNKS * CHUNKS], heldZ = new int[CHUNKS * CHUNKS];
    private final int[] heldY = new int[SECTIONS];
    private final boolean[] known = new boolean[SECTIONS], dark = new boolean[SECTIONS], dirty = new boolean[SECTIONS];
    private final byte[] filled = new byte[LAYER];
    private final ByteBuffer staging = MemoryUtil.memAlloc(16 * 16 * 4), edge = MemoryUtil.memAlloc(16 * 4);
    private final int[] order = ringOrder();
    // the carried lights (hands): each block's level x 17, by section slot in DataLayer order, as it stands in the
    // texture and as this tick tells it; the blocks set in each; and the quarters of a section (four levels, one cell)
    // the texture is behind in
    private final byte[] carried = new byte[SECTIONS * BLOCKS], telling = new byte[SECTIONS * BLOCKS];
    private int[] carriedAt = new int[4096], tellingAt = new int[4096];
    private int carriedN, tellingN;
    private final boolean[] carriedDirty = new boolean[SECTIONS * 4];
    private boolean carriedMoved;
    private long carriedColumns;
    private final LensClient.CarriedLight tell = this::tell;
    private int minSectionY, nearAt, rescanAt;
    // the level last read (by identity only: holding the level itself would keep a left world alive in the menu)
    private int levelSeen;

    LensBlockLight() {
        Arrays.fill(heldX, Integer.MIN_VALUE);
        Arrays.fill(heldY, Integer.MIN_VALUE);
        // the texture starts all 0 (no light), and so does the mirror
        Arrays.fill(dark, true);
    }

    /** The window's lowest block y (a multiple of 16): the shader's frame value. */
    int minY() {
        return minSectionY << 4;
    }

    /**
     * Once a client tick: the window follows the camera, a few sections are read, looked at again and uploaded, and the
     * lights in hands are laid where they are now ({@code lights} null: there are none to lay).
     */
    void tick(ClientLevel level, int camX, int camY, int camZ, LensClient.@Nullable CarriedLights lights) {
        int ccx = camX >> 4, ccz = camZ >> 4;
        minSectionY = (camY >> 4) - 3;
        // another level (a gate's world, a world joined): everything is read again, nearest first
        if (System.identityHashCode(level) != levelSeen) {
            levelSeen = System.identityHashCode(level);
            Arrays.fill(known, false);
        }
        for (int dz = -CHUNKS / 2; dz < CHUNKS / 2; dz++) {
            for (int dx = -CHUNKS / 2; dx < CHUNKS / 2; dx++) {
                int cx = ccx + dx, cz = ccz + dz, slot = (cz & 7) * CHUNKS + (cx & 7);
                boolean moved = heldX[slot] != cx || heldZ[slot] != cz;
                heldX[slot] = cx;
                heldZ[slot] = cz;
                for (int k = 0; k < SLOTS; k++) {
                    int sy = minSectionY + ((k - minSectionY) & 7), at = slot * SLOTS + k;
                    // a slot that now holds another section is read again (nearest first, mostly this same tick); what
                    // it held is cleared, so the texture never shows one section's light in another's place
                    if (moved || heldY[at] != sy) {
                        heldY[at] = sy;
                        known[at] = false;
                        if (!dark[at]) {
                            Arrays.fill(light, at * LAYER, at * LAYER + LAYER, (byte) 0);
                            dark[at] = true;
                            dirty[at] = true;
                        }
                    }
                }
            }
        }
        LayerLightEventListener blockLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        long until = System.nanoTime() + LensClient.tickBudget();
        int reads = 0;
        // what isn't known yet, nearest the camera first
        scan:
        for (int i = 0; i < order.length && reads < READS_PER_TICK; i++) {
            int cx = ccx + (short) (order[i] >> 16), cz = ccz + (short) order[i], slot = (cz & 7) * CHUNKS + (cx & 7);
            for (int k = 0; k < SLOTS; k++) {
                int at = slot * SLOTS + k;
                if (known[at]) continue;
                if (reads > 0 && System.nanoTime() > until) break scan;
                read(blockLight, at);
                reads++;
            }
        }
        // light changes (a torch placed or broken, lava flowing): the 27 sections round the camera in turn, nine a
        // tick (each about every 150 ms), then the rest of the window in turn (the whole of it about every second)
        for (int i = 0; i < NEAR_PER_TICK; i++) {
            nearAt = (nearAt + 1) % 27;
            int slot = ((ccz + nearAt / 9 - 1) & 7) * CHUNKS + ((ccx + nearAt / 3 % 3 - 1) & 7);
            int at = slot * SLOTS + (((camY >> 4) + nearAt % 3 - 1) & 7);
            if (known[at]) read(blockLight, at);
        }
        for (int i = 0; reads < READS_PER_TICK && i < SECTIONS && System.nanoTime() < until; i++) {
            rescanAt = (rescanAt + 1) % SECTIONS;
            if (!known[rescanAt]) continue;
            read(blockLight, rescanAt);
            reads++;
        }
        carry(level, lights);
        upload();
        long lit = carriedColumns;
        for (int at = 0; at < SECTIONS; at++) if (!dark[at]) lit |= 1L << (at / SLOTS);
        columns = lit;
    }

    // which chunk slots ((z & 7) * 8 + (x & 7)) hold any block light in any section: the composite reads the texture
    // only in those (most of the world by day holds none)
    private long columns;

    /** A bit a chunk slot, set where any of its sections holds block light, the carried lights' too (0: none in the window). */
    long columns() {
        return columns;
    }

    /** Reads one section's block light into the mirror, marking it for upload when it changed. */
    private void read(LayerLightEventListener blockLight, int at) {
        int slot = at / SLOTS;
        DataLayer layer = blockLight.getDataLayerData(SectionPos.of(heldX[slot], heldY[at], heldZ[slot]));
        int base = at * LAYER;
        known[at] = true;
        // no layer, or one with no light: the section is dark (the light engine's own reading of a missing layer)
        if (layer == null || layer.isEmpty()) {
            if (!dark[at]) {
                Arrays.fill(light, base, base + LAYER, (byte) 0);
                dark[at] = true;
                dirty[at] = true;
            }
            return;
        }
        byte[] bytes;
        if (layer.isDefinitelyHomogenous()) {
            // one level throughout (lava's depths): its value without asking the layer for an array of its own
            int v = layer.get(0, 0, 0);
            Arrays.fill(filled, (byte) (v | v << 4));
            bytes = filled;
        } else {
            bytes = layer.getData();
        }
        if (!dark[at] && Arrays.equals(light, base, base + LAYER, bytes, 0, LAYER)) return;
        System.arraycopy(bytes, 0, light, base, LAYER);
        dark[at] = false;
        dirty[at] = true;
    }

    /**
     * Lays the carried lights where they are this tick. Every block they reach is told again, and only the quarters of
     * a section where a block's level changed are sent, so a light standing still sends nothing.
     */
    private void carry(ClientLevel level, LensClient.@Nullable CarriedLights lights) {
        if (lights == null && carriedN == 0) return;
        tellingN = 0;
        carriedColumns = 0L;
        if (lights != null) lights.each(level, tell);
        for (int n = 0; n < tellingN; n++) {
            int i = tellingAt[n];
            if (carried[i] != telling[i]) lay(i, telling[i]);
        }
        // what it reached last tick and no longer does
        for (int n = 0; n < carriedN; n++) {
            int i = carriedAt[n];
            if (telling[i] == 0) lay(i, (byte) 0);
        }
        for (int n = 0; n < tellingN; n++) telling[tellingAt[n]] = 0;
        int[] was = carriedAt;
        carriedAt = tellingAt;
        carriedN = tellingN;
        tellingAt = was;
    }

    private void lay(int i, byte value) {
        carried[i] = value;
        carriedDirty[i >> 10] = true;
        carriedMoved = true;
    }

    /** One block of a carried light, the brightest where several reach it; passed over outside the window. */
    private void tell(int x, int y, int z, float level) {
        int v = Math.min(255, (int) (level * 17f + 0.5f));
        if (v <= 0) return;
        int cx = x >> 4, cy = y >> 4, cz = z >> 4, slot = (cz & 7) * CHUNKS + (cx & 7), at = slot * SLOTS + (cy & 7);
        if (heldX[slot] != cx || heldZ[slot] != cz || heldY[at] != cy) return;
        int i = at * BLOCKS + ((y & 15) << 8 | (z & 15) << 4 | (x & 15)), was = telling[i] & 255;
        if (v <= was) return;
        if (was == 0) {
            if (tellingN == tellingAt.length) tellingAt = Arrays.copyOf(tellingAt, tellingN * 2);
            tellingAt[tellingN++] = i;
        }
        telling[i] = (byte) v;
        carriedColumns |= 1L << slot;
    }

    private void upload() {
        CommandEncoder encoder = null;
        int sent = 0;
        for (int at = 0; at < SECTIONS && sent < UPLOADS_PER_TICK; at++) {
            if (!dirty[at]) continue;
            dirty[at] = false;
            sent++;
            if (encoder == null) encoder = RenderSystem.getDevice().createCommandEncoder();
            for (int q = 0; q < 4; q++) send(encoder, at, q);
        }
        // a carried light goes up whole in the tick it moves (at most some sixty small writes for one, most ticks half
        // that): in turn over several ticks its pool would tear
        if (!carriedMoved) return;
        carriedMoved = false;
        for (int i = 0; i < carriedDirty.length; i++) {
            if (!carriedDirty[i]) continue;
            if (encoder == null) encoder = RenderSystem.getDevice().createCommandEncoder();
            send(encoder, i >> 2, i & 3);
        }
    }

    /**
     * Writes a quarter of a section. Its 16 levels are four cells' four levels each (section slot k is y mod 128 / 16, so
     * its levels are cells k * 4 to k * 4 + 3), and {@code q} is which four.
     */
    private void send(CommandEncoder encoder, int at, int q) {
        carriedDirty[at * 4 + q] = false;
        int slot = at / SLOTS, k = at % SLOTS, cxs = slot % CHUNKS, czs = slot / CHUNKS, base = at * LAYER;
        GpuTexture tex = texture.getTexture();
        int cell = k * 4 + q, ox = (cell % ACROSS) * CELL, oy = CLOUD + (cell / ACROSS) * CELL;
        staging.clear();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) texel(staging, base, x, z, q * 4);
        }
        staging.flip();
        encoder.writeToTexture(tex, staging, 0, 0, ox + cxs * 16, oy + czs * 16, 16, 16);
        // the cell's repeated column and row: ring position 0 again after 127, for the filter
        if (cxs == 0) {
            edge.clear();
            for (int z = 0; z < 16; z++) texel(edge, base, 0, z, q * 4);
            edge.flip();
            encoder.writeToTexture(tex, edge, 0, 0, ox + 128, oy + czs * 16, 1, 16);
        }
        if (czs == 0) {
            edge.clear();
            for (int x = 0; x < 16; x++) texel(edge, base, x, 0, q * 4);
            edge.flip();
            encoder.writeToTexture(tex, edge, 0, 0, ox + cxs * 16, oy + 128, 16, 1);
        }
        if (cxs == 0 && czs == 0) {
            edge.clear();
            texel(edge, base, 0, 0, q * 4);
            edge.flip();
            encoder.writeToTexture(tex, edge, 0, 0, ox + 128, oy + 128, 1, 1);
        }
    }

    /**
     * One texel into {@code out}: the four levels from {@code y0} up of column (x, z), r the lowest, each as level x 17,
     * the game's or a carried light's, whichever is brighter.
     */
    private void texel(ByteBuffer out, int base, int x, int z, int y0) {
        for (int j = 0; j < 4; j++) {
            int i = (y0 + j) << 8 | z << 4 | x;
            int game = ((light[base + (i >> 1)] >> ((i & 1) << 2)) & 15) * 17;
            // (base counts bytes of two levels each: a section's blocks start at twice it)
            out.put((byte) Math.max(game, carried[base * 2 + i] & 255));
        }
    }

    /** A line for {@code /awaken lens blocklight}: how much of the window has been read and holds light. */
    String report() {
        int read = 0, lit = 0;
        for (int at = 0; at < SECTIONS; at++) {
            if (known[at]) read++;
            if (known[at] && !dark[at]) lit++;
        }
        return String.format(java.util.Locale.ROOT, "%d of %d sections read, %d with light, %d blocks in reach of a held light", read, SECTIONS, lit, carriedN);
    }

    void close() {
        texture.close();
        MemoryUtil.memFree(staging);
        MemoryUtil.memFree(edge);
    }

    private static int[] ringOrder() {
        int half = CHUNKS / 2;
        int[] out = new int[CHUNKS * CHUNKS];
        int n = 0;
        for (int ring = 0; ring <= half; ring++) {
            for (int dz = -ring; dz <= ring; dz++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring || dx < -half || dx >= half || dz < -half || dz >= half) continue;
                    out[n++] = (dx & 0xFFFF) << 16 | (dz & 0xFFFF);
                }
            }
        }
        return out;
    }

    /** The texture the lit composites read as {@code awaken:lens_block_light}, in their CloudCell input. */
    static final class Texture extends AbstractTexture {
        Texture() {
            var device = RenderSystem.getDevice();
            texture = device.createTexture(() -> "awaken lens block light", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, WIDTH, HEIGHT, 1, 1);
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            var encoder = device.createCommandEncoder();
            ByteBuffer none = MemoryUtil.memCalloc(WIDTH * HEIGHT * 4);
            encoder.writeToTexture(texture, none, 0, 0, 0, 0, WIDTH, HEIGHT);
            MemoryUtil.memFree(none);
            // the cloud cells, byte for byte as the chains' own copy (NativeImage reads every PNG as RGBA). Without
            // them the composite's Air clouds would be open sky; the block light still works
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(CLOUD_CELLS); NativeImage cells = NativeImage.read(in)) {
                if (cells.getWidth() == CLOUD && cells.getHeight() == CLOUD) encoder.writeToTexture(texture, cells, 0, 0, 0, 0);
                else Awaken.LOG.warn("[lens] {} is {}x{}, not {}x{}: the composite's cloud cells stay empty", CLOUD_CELLS, cells.getWidth(), cells.getHeight(), CLOUD, CLOUD);
            } catch (IOException e) {
                Awaken.LOG.warn("[lens] couldn't copy {} for the composite: its cloud cells stay empty", CLOUD_CELLS, e);
            }
        }
    }
}
