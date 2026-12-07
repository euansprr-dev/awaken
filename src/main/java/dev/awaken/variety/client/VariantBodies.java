package dev.awaken.variety.client;

import com.faboslav.variantsandventures.common.entity.mob.MurkEntity;
import com.faboslav.variantsandventures.common.init.VariantsAndVenturesEntityTypes;
import com.faboslav.variantsandventures.common.init.VariantsAndVenturesModelLayers;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.awaken.Awaken;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.skeleton.SkeletonModel;
import net.minecraft.client.model.monster.zombie.ZombieModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.AbstractSkeletonRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.SkeletonRenderState;
import net.minecraft.client.renderer.entity.state.ZombieRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Quaternionf;

import java.io.IOException;

/**
 * Variants and Ventures' four dead (SPEC §14.2) on Minecraft's own zombie and skeleton bodies, in their own textures: the gelid
 * and the thicket with what they wear over the top, the verdant, and the murk with its corals. Their mod gives each a body of
 * its own name, which no animation pack knows, so beside our world's they walked like Minecraft's of old. On the vanilla
 * layers Fresh Animations (through EMF) moves them exactly as it moves a zombie or a skeleton. Their textures and corals are
 * read from their mod as it runs. Only loaded when the mod is there.
 */
final class VariantBodies {
    private VariantBodies() {}

    static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(VariantsAndVenturesEntityTypes.GELID.get(), c -> new Dead(c, "gelid"));
        e.registerEntityRenderer(VariantsAndVenturesEntityTypes.THICKET.get(), c -> new Dead(c, "thicket"));
        e.registerEntityRenderer(VariantsAndVenturesEntityTypes.VERDANT.get(), Verdant::new);
        e.registerEntityRenderer(VariantsAndVenturesEntityTypes.MURK.get(), Murk::new);
    }

    private static Identifier texture(String path) {
        return Identifier.fromNamespaceAndPath("variantsandventures", "textures/entity/" + path + ".png");
    }

    /** A zombie of theirs, with the frost or the leaves it wears drawn on the body as it stands. */
    private static final class Dead extends ZombieRenderer {
        private final Identifier grown, baby;

        Dead(EntityRendererProvider.Context context, String name) {
            super(context);
            grown = texture(name + "/" + name);
            baby = texture(name + "/" + name + "_baby");
            addLayer(new Over(this, texture(name + "/" + name + "_overlay"), texture(name + "/" + name + "_baby_overlay")));
        }

        @Override
        public Identifier getTextureLocation(ZombieRenderState state) {
            return state.isBaby ? baby : grown;
        }

        @Override
        protected void setupRotations(ZombieRenderState state, PoseStack pose, float bodyRot, float scale) {
            super.setupRotations(state, pose, bodyRot, scale);
            // the gelid swims, as a drowned does
            if (state.swimAmount > 0.0F)
                pose.rotateAround(Axis.XP.rotationDegrees(Mth.lerp(state.swimAmount, 0.0F, -10.0F - state.xRot)), 0.0F, state.boundingBoxHeight / 2.0F / scale, 0.0F);
        }
    }

    private static final class Over extends RenderLayer<ZombieRenderState, ZombieModel<ZombieRenderState>> {
        private final Identifier grown, baby;

        Over(RenderLayerParent<ZombieRenderState, ZombieModel<ZombieRenderState>> parent, Identifier grown, Identifier baby) {
            super(parent);
            this.grown = grown;
            this.baby = baby;
        }

        @Override
        public void submit(PoseStack pose, SubmitNodeCollector collector, int light, ZombieRenderState state, float yRot, float xRot) {
            coloredCutoutModelCopyLayerRender(getParentModel(), state.isBaby ? baby : grown, pose, collector, light, state, -1, 1);
        }
    }

    private static final class Verdant extends AbstractSkeletonRenderer<AbstractSkeleton, SkeletonRenderState> {
        private static final Identifier TEXTURE = texture("verdant/verdant");

        Verdant(EntityRendererProvider.Context context) {
            super(context, ModelLayers.SKELETON, ModelLayers.SKELETON_ARMOR);
        }

        @Override
        public SkeletonRenderState createRenderState() {
            return new SkeletonRenderState();
        }

        @Override
        public Identifier getTextureLocation(SkeletonRenderState state) {
            return TEXTURE;
        }
    }

    private static final class MurkState extends SkeletonRenderState {
        int variant;
        boolean sheared;
    }

    private static final class Murk extends AbstractSkeletonRenderer<MurkEntity, MurkState> {
        private static final MurkEntity.Variant[] VARIANTS = MurkEntity.Variant.VARIANTS;
        /** Each variant's whole texture (the corals are in its lower half) and the skeleton's half of it. */
        private final Identifier[] whole = new Identifier[VARIANTS.length], body = new Identifier[VARIANTS.length];

        Murk(EntityRendererProvider.Context context) {
            super(context, ModelLayers.SKELETON, ModelLayers.SKELETON_ARMOR);
            var textures = Minecraft.getInstance().getTextureManager();
            for (int i = 0; i < VARIANTS.length; i++) {
                String name = VARIANTS[i].getName();
                whole[i] = texture("murk/murk_" + name);
                body[i] = Awaken.id("variety/murk_" + name);
                textures.registerAndLoad(body[i], new TopHalf(whole[i]));
            }
            addLayer(new Corals(this, context.bakeLayer(VariantsAndVenturesModelLayers.MURK).getChild("head").getChild("corals"), whole));
        }

        @Override
        public MurkState createRenderState() {
            return new MurkState();
        }

        @Override
        public void extractRenderState(MurkEntity murk, MurkState state, float partialTicks) {
            super.extractRenderState(murk, state, partialTicks);
            state.variant = Mth.clamp(murk.getVariant().ordinal(), 0, VARIANTS.length - 1);
            state.sheared = murk.isSheared();
        }

        @Override
        public Identifier getTextureLocation(MurkState state) {
            return body[state.variant];
        }
    }

    /** The corals that grow from a murk's head, carried by the head's own pose: read from its fields, as our forms' pieces are (SPEC §21.13 item 17). */
    private static final class Corals extends RenderLayer<MurkState, SkeletonModel<MurkState>> {
        private static final Quaternionf TURN = new Quaternionf();
        private final Model.Simple corals;
        private final Identifier[] textures;

        Corals(RenderLayerParent<MurkState, SkeletonModel<MurkState>> parent, ModelPart corals, Identifier[] textures) {
            super(parent);
            this.corals = new Model.Simple(corals, RenderTypes::entityCutout);
            this.textures = textures;
        }

        @Override
        public void submit(PoseStack pose, SubmitNodeCollector collector, int light, MurkState state, float yRot, float xRot) {
            if (state.sheared || state.isInvisible) return;
            ModelPart root = getParentModel().root();
            if (!root.hasChild("head")) return;
            pose.pushPose();
            move(pose, root);
            move(pose, root.getChild("head"));
            collector.submitModel(corals, Unit.INSTANCE, pose, RenderTypes.entityCutout(textures[state.variant]), light,
                    LivingEntityRenderer.getOverlayCoords(state, 0.0F), -1, null, state.outlineColor);
            pose.popPose();
        }

        private static void move(PoseStack pose, ModelPart p) {
            pose.translate(p.x / 16.0F, p.y / 16.0F, p.z / 16.0F);
            if (p.xRot != 0.0F || p.yRot != 0.0F || p.zRot != 0.0F) pose.rotate(TURN.rotationZYX(p.zRot, p.yRot, p.xRot));
            if (p.xScale != 1.0F || p.yScale != 1.0F || p.zScale != 1.0F) pose.scale(p.xScale, p.yScale, p.zScale);
        }
    }

    /** The upper half of a texture: a murk's is a skeleton's with its corals below, and the skeleton's body wants only its own. */
    private static final class TopHalf extends SimpleTexture {
        TopHalf(Identifier whole) {
            super(whole);
        }

        @Override
        public TextureContents loadContents(ResourceManager resources) throws IOException {
            try (TextureContents all = TextureContents.load(resources, resourceId())) {
                NativeImage in = all.image(), out = new NativeImage(in.getWidth(), in.getHeight() / 2, false);
                for (int y = 0; y < out.getHeight(); y++)
                    for (int x = 0; x < out.getWidth(); x++) out.setPixel(x, y, in.getPixel(x, y));
                return new TextureContents(out, all.metadata());
            }
        }
    }
}
