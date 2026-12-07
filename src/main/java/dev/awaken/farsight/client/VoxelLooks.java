package dev.awaken.farsight.client;

import dev.awaken.farsight.voxel.VoxelMesher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * City Sight's looks (SPEC §20): each block face's sprite in the block atlas, as the game's own baked model gives it
 * (the quad facing that way, else the model's particle sprite as the model wears it), with its tint index, cut-out and
 * glow, and a standing plant's two sheets. Looks are
 * numbered as first met and kept in a table the shaders read: per look the sprite's rectangle in the atlas, its
 * flags and its average colour (what a cut-out texture's holes take at a distance). Worker threads ask, the render
 * thread uploads the table when it grows. Rebuilt with the models (a resource reload).
 */
final class VoxelLooks implements VoxelMesher.Looks {
    static final int CUTOUT = 1, WATER = 2, GLOW = 4, FILL = 8, WINDOW = 16;
    static final int MAX = 16384;

    /** Per look: u0, v0, u1, v1, then flags, average r, g, b (0..1). */
    final float[] table = new float[MAX * 8];
    private int count;
    /** How many looks the table on the GPU holds (the render thread uploads the rest). */
    int uploaded;
    private final ConcurrentHashMap<Long, Integer> bySprite = new ConcurrentHashMap<>();
    /** Per block-state id: six faces' look | (tint index + 1) << 16, or -1; computed on first ask. */
    private final ConcurrentHashMap<Integer, int[]> byState = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Integer> tints = new ConcurrentHashMap<>();
    private final int waterId = Block.BLOCK_STATE_REGISTRY.getId(Blocks.WATER.defaultBlockState());

    synchronized int count() {
        return count;
    }

    @Override
    public int face(int id, int dir) {
        int[] faces = byState.get(id);
        if (faces == null) {
            faces = compute(id);
            byState.put(id, faces);
        }
        return faces[dir];
    }

    private final ConcurrentHashMap<Long, Integer> windows = new ConcurrentHashMap<>();
    /** Per state, its plant's sheets ({@link #NO_PLANT}: it isn't one). */
    private final ConcurrentHashMap<Integer, int[]> plants = new ConcurrentHashMap<>();
    private static final int[] NO_PLANT = new int[0];
    /** A standing plant's sheets lie this near its middle (blocks): a crop's are 0.25 off it, a vine's or ladder's 0.45. */
    private static final float INSIDE = 0.4f;
    /** A plant's second texture (its flowers, its seed heads) gets a sheet of its own from this share of the first's. */
    private static final float SECOND = 0.3f;

    /**
     * A standing plant: a model with quads, every one an upright sheet inside the block, on a diagonal (grass, flowers, ferns,
     * cobwebs), or cut out along an axis in a block you walk through, both axes or beside diagonals (crops, a stem, a
     * sunflower's head; never a pane, a metal fence or a hung cloth). Its two sheets wear the texture that covers the most,
     * one of them the next if that covers enough to show: our wild plants lay their flowers untinted over tinted leaves, and
     * some have nothing but the overlay.
     */
    @Override
    public int @Nullable [] plant(int id) {
        int[] known = plants.get(id);
        if (known == null) {
            known = NO_PLANT;
            try {
                known = sheets(id);
            } catch (RuntimeException e) {
                // a model that can't be read here: by its outline, as any other block
            }
            plants.put(id, known);
        }
        return known == NO_PLANT ? null : known;
    }

    private int[] sheets(int id) {
        BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
        if (state == null) return NO_PLANT;
        List<BakedQuad> quads = quads(parts(model(state)));
        // per texture (and tint): its look, and how much it covers
        java.util.LinkedHashMap<Integer, Float> cover = new java.util.LinkedHashMap<>();
        boolean diagonal = false, alongX = false, alongZ = false;
        Vector3f n = new Vector3f();
        for (BakedQuad q : quads) {
            float area = new Vector3f(q.position(2)).sub(q.position(0)).cross(new Vector3f(q.position(3)).sub(q.position(1)), n).length() * 0.5f;
            if (area < 1e-6f) return NO_PLANT;
            n.normalize();
            if (Math.abs(n.y) < 0.2f && Math.abs(n.x) > 0.3f && Math.abs(n.z) > 0.3f) {
                diagonal = true;
            } else {
                Vector3f mid = new Vector3f(q.position(0)).add(q.position(2)).mul(0.5f).sub(0.5f, 0.5f, 0.5f);
                if (Math.abs(n.y) > 0.5f || Math.abs(mid.dot(n)) > INSIDE || q.materialInfo().layer() == ChunkSectionLayer.SOLID) return NO_PLANT;
                if (Math.abs(n.x) > Math.abs(n.z)) alongZ = true;
                else alongX = true;
            }
            cover.merge(look(q, state, false), area * opaque(q.materialInfo().sprite()), Float::sum);
        }
        if (!diagonal && !(alongX && alongZ)) return NO_PLANT;
        if ((alongX || alongZ) && !state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) return NO_PLANT;
        int first = -1, second = -1;
        float most = 0f, next = 0f;
        for (var e : cover.entrySet()) {
            float c = e.getValue();
            if (c > most) {
                second = first;
                next = most;
                first = e.getKey();
                most = c;
            } else if (c > next) {
                second = e.getKey();
                next = c;
            }
        }
        return new int[]{first, next >= most * SECOND && second >= 0 ? second : first};
    }

    private static BlockStateModel model(BlockState state) {
        return Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
    }

    private static List<BlockStateModelPart> parts(BlockStateModel model) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(42L), parts);
        return parts;
    }

    private static List<BakedQuad> quads(List<BlockStateModelPart> parts) {
        List<BakedQuad> all = new ArrayList<>();
        for (BlockStateModelPart p : parts) {
            for (Direction d : Direction.values()) all.addAll(p.getQuads(d));
            all.addAll(p.getQuads(null));
        }
        return all;
    }

    @Override
    public boolean holes(int look) {
        return ((int) table[look * 8 + 4] & CUTOUT) != 0;
    }

    @Override
    public int window(int id, int dir) {
        long key = (long) id << 3 | dir;
        Integer w = windows.get(key);
        if (w != null) return w;
        int look = -1;
        try {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
            if (state != null) {
                BlockStateModel model = model(state);
                BakedQuad q = quad(parts(model), Direction.from3DDataValue(dir));
                TextureAtlasSprite sprite = q != null ? q.materialInfo().sprite() : model.particleMaterial().sprite();
                look = look(sprite, WINDOW, 0);
            }
        } catch (RuntimeException e) {
            look = -1;
        }
        windows.put(key, look);
        return look;
    }

    @Override
    public int tint(int id, int tintIndex, @Nullable Holder<Biome> biome) {
        long key = (long) id << 32 | (long) tintIndex << 24 | (biome == null ? 0 : System.identityHashCode(biome) & 0xFFFFFF);
        Integer c = tints.get(key);
        if (c != null) return c;
        int colour = 0xFFFFFF;
        try {
            if (id == waterId) {
                colour = biome == null ? 0x3F76E4 : biome.value().getWaterColor();
            } else {
                BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
                BlockTintSource source = state == null ? null : Minecraft.getInstance().getBlockColors().getTintSource(state, tintIndex);
                if (source != null) colour = source.colorInWorld(state, new BiomeTint(biome), BlockPos.ZERO);
            }
        } catch (RuntimeException e) {
            colour = 0xFFFFFF;
        }
        colour &= 0xFFFFFF;
        tints.put(key, colour);
        return colour;
    }

    private int[] compute(int id) {
        int[] faces = {-1, -1, -1, -1, -1, -1};
        try {
            if (id == waterId) {
                FluidState water = Fluids.WATER.defaultFluidState();
                TextureAtlasSprite still = Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(water).stillMaterial().sprite();
                int look = look(still, WATER, 0) | 1 << 16;
                java.util.Arrays.fill(faces, look);
                return faces;
            }
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
            if (state == null) return faces;
            BlockStateModel model = model(state);
            List<BlockStateModelPart> parts = parts(model);
            boolean leaves = state.is(net.minecraft.tags.BlockTags.LEAVES);
            int bare = bare(model, quads(parts), state, leaves);
            for (Direction d : Direction.values()) {
                BakedQuad q = quad(parts, d);
                faces[d.get3DDataValue()] = q == null ? bare : look(q, state, leaves);
            }
            // seamless ground (SPEC §31): from here a one-block riser is a pixel, so a lawn's sides read as green as its top, as
            // the near view wraps them
            if (dev.awaken.ground.SeamlessRules.wrapperBlock(state.getBlock()) && dev.awaken.ground.client.GroundClientConfig.seamless()
                    && !(state.hasProperty(net.minecraft.world.level.block.SnowyBlock.SNOWY) && state.getValue(net.minecraft.world.level.block.SnowyBlock.SNOWY))) {
                int top = faces[Direction.UP.get3DDataValue()];
                if (top >= 0) for (Direction side : Direction.Plane.HORIZONTAL) faces[side.get3DDataValue()] = top;
            }
        } catch (RuntimeException e) {
            // a model that can't be read here: nothing drawn for it
        }
        return faces;
    }

    /** A quad's look and, from bit 16, its tint index + 1. */
    private int look(BakedQuad q, BlockState state, boolean leaves) {
        var info = q.materialInfo();
        int flags = info.layer() == ChunkSectionLayer.SOLID ? 0 : leaves ? FILL : CUTOUT;
        if (info.lightEmission() > 0 || state.getLightEmission() > 0) flags |= GLOW;
        return look(info.sprite(), flags, 0) | (info.isTinted() ? (info.tintIndex() + 1) << 16 : 0);
    }

    /**
     * What a face the model has no quad for shows: its particle texture, as the model itself wears it. Where one of its quads
     * has that texture, that quad's tint and holes (a grey leaf texture bare of its tint is a grey block); where none has,
     * the model's own tint if every quad is tinted, and holes if the texture has them. A chest, a bed or a sign (no quads
     * here at all) shows its particle texture as it is.
     */
    private int bare(BlockStateModel model, List<BakedQuad> quads, BlockState state, boolean leaves) {
        TextureAtlasSprite particle = model.particleMaterial().sprite();
        boolean tinted = !quads.isEmpty();
        for (BakedQuad q : quads) {
            if (q.materialInfo().sprite() == particle) return look(q, state, leaves);
            tinted &= q.materialInfo().isTinted();
        }
        int flags = (state.getLightEmission() > 0 ? GLOW : 0) | (particle.contents().transparency().isOpaque() ? 0 : leaves ? FILL : CUTOUT);
        return look(particle, flags, 0) | (tinted ? (quads.getFirst().materialInfo().tintIndex() + 1) << 16 : 0);
    }

    /** The quad a model shows toward d: its culled face there, else an unculled one facing d. */
    private static @Nullable BakedQuad quad(List<BlockStateModelPart> parts, Direction d) {
        for (BlockStateModelPart p : parts) {
            List<BakedQuad> qs = p.getQuads(d);
            if (!qs.isEmpty()) return qs.getFirst();
        }
        for (BlockStateModelPart p : parts) {
            for (BakedQuad q : p.getQuads(null)) if (q.direction() == d) return q;
        }
        return null;
    }

    @Override
    public int colour(int id, int dir, @Nullable Holder<Biome> biome) {
        int look = face(id, dir);
        if (look < 0) return 0x808080;
        int rgb = averageOf(look & 0xFFFF);
        if ((look >>> 16) == 0) return rgb;
        int t = tint(id, (look >>> 16) - 1, biome), out = 0;
        for (int sh = 0; sh <= 16; sh += 8) out |= (rgb >> sh & 255) * (t >> sh & 255) / 255 << sh;
        return out;
    }

    @Override
    public float brightness() {
        return Minecraft.getInstance().options.gamma().get().floatValue();
    }

    /** Look i's texture's average colour, 0xRRGGBB. */
    private synchronized int averageOf(int i) {
        int at = i * 8;
        return Math.round(table[at + 5] * 255) << 16 | Math.round(table[at + 6] * 255) << 8 | Math.round(table[at + 7] * 255);
    }

    private synchronized int look(TextureAtlasSprite sprite, int flags, int unused) {
        long key = (long) System.identityHashCode(sprite) << 8 | flags;
        Integer known = bySprite.get(key);
        if (known != null) return known;
        if (count >= MAX) return 0;
        int i = count++;
        int at = i * 8;
        table[at] = sprite.getU0();
        table[at + 1] = sprite.getV0();
        table[at + 2] = sprite.getU1();
        table[at + 3] = sprite.getV1();
        table[at + 4] = flags;
        int avg = average(sprite);
        table[at + 5] = (avg >> 16 & 255) / 255f;
        table[at + 6] = (avg >> 8 & 255) / 255f;
        table[at + 7] = (avg & 255) / 255f;
        bySprite.put(key, i);
        return i;
    }

    /** The average colour of a sprite's opaque texels (its first frame), 0xRRGGBB. */
    private static int average(TextureAtlasSprite sprite) {
        try {
            var contents = sprite.contents();
            var image = contents.getOriginalImage();
            int w = contents.width(), h = contents.height();
            long r = 0, g = 0, b = 0, n = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = image.getPixel(x, y);
                    if ((c >>> 24) < 128) continue;
                    r += c >> 16 & 255;
                    g += c >> 8 & 255;
                    b += c & 255;
                    n++;
                }
            }
            if (n == 0) return 0x808080;
            return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
        } catch (RuntimeException e) {
            return 0x808080;
        }
    }

    /** The share of a sprite's texels that aren't holes (its first frame). */
    private static float opaque(TextureAtlasSprite sprite) {
        var contents = sprite.contents();
        var image = contents.getOriginalImage();
        int w = contents.width(), h = contents.height(), n = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if ((image.getPixel(x, y) >>> 24) >= 128) n++;
        return (float) n / Math.max(1, w * h);
    }

    /** A tint getter that answers only the biome (what grass, leaves and water ask). */
    private record BiomeTint(@Nullable Holder<Biome> biome) implements BlockAndTintGetter {
        @Override
        public int getBlockTint(BlockPos pos, ColorResolver color) {
            return biome == null ? -1 : color.getColor(biome.value(), pos.getX(), pos.getZ());
        }

        @Override
        public net.minecraft.world.level.CardinalLighting cardinalLighting() {
            return BlockAndTintGetter.EMPTY.cardinalLighting();
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return LevelLightEngine.EMPTY;
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return Fluids.EMPTY.defaultFluidState();
        }

        @Override
        public int getHeight() {
            return 0;
        }

        @Override
        public int getMinY() {
            return 0;
        }
    }
}
