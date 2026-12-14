package shizuku.image_display.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.NonNull;
import shizuku.image_display.client.ClientImageCache;
import shizuku.image_display.entity.ImageDisplayEntity;

import java.util.Objects;

/**
 * Draws an image display entity as a flat quad in the entity's local XY plane, facing +Z.
 *
 * <p>The quad is centred on the origin, as wide and as tall as the entity's picture size, with the
 * top of the picture at +Y. A picture that is not loaded yet shows the game's missing texture, and
 * an entity without a picture draws nothing.
 *
 * <p>The translucent pipelines do not cull faces, so two coincident quads would blend over each
 * other. A double-sided picture therefore submits a single quad that faces the camera: the front
 * one when the camera is on the +Z side, the mirrored back one otherwise.
 */
public class ImageDisplayRenderer
        extends DisplayRenderer<ImageDisplayEntity, ImageDisplayRenderState, ImageDisplayRenderState> {

    /** Ticks per second; the game time is in ticks and the frame rate in frames per second. */
    private static final double TICKS_PER_SECOND = 20.0;

    /** Texture coordinates of the four corners, in the order bottom-left, bottom-right, top-right, top-left. */
    private static final float[] CORNER_U = {0.0F, 1.0F, 1.0F, 0.0F};
    private static final float[] CORNER_V = {1.0F, 1.0F, 0.0F, 0.0F};

    public ImageDisplayRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ImageDisplayRenderState createRenderState() {
        return new ImageDisplayRenderState();
    }

    @Override
    public void extractRenderState(@NonNull ImageDisplayEntity entity, @NonNull ImageDisplayRenderState state,
            float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        state.imageId = entity.getImageId();
        state.width = entity.getImageWidth();
        state.height = entity.getImageHeight();
        state.emissive = entity.isEmissive();
        state.doubleSided = entity.isDoubleSided();
        state.animated = entity.isAnimated();
        state.frameRate = entity.getFrameRate();
        state.gameTime = entity.level().getGameTime();
        state.partialTick = partialTicks;
    }

    @Override
    protected void submitInner(ImageDisplayRenderState state, @NonNull PoseStack poseStack,
            @NonNull SubmitNodeCollector submitNodeCollector, int lightCoords, float interpolationProgress) {
        String imageId = state.imageId;
        if (imageId.isEmpty()) {
            return;
        }

        // Asks for the picture once; further calls do nothing until its bytes arrive.
        ClientImageCache.request(imageId);

        int frames = ClientImageCache.frames(imageId);
        int frame = state.animated && frames > 1 ? frameAt(state, frames) : 0;
        Identifier texture = ClientImageCache.frameTexture(imageId, frame);
        if (texture == null) {
            texture = MissingTextureAtlasSprite.getLocation();
        }

        boolean front = isCameraInFront(poseStack);
        if (!front && !state.doubleSided) {
            return;
        }

        RenderType renderType = state.emissive
                ? RenderTypes.entityTranslucentEmissive(texture)
                : RenderTypes.entityTranslucent(texture);
        float halfWidth = state.width / 2.0F;
        float halfHeight = state.height / 2.0F;
        float normalZ = front ? 1.0F : -1.0F;

        submitNodeCollector.submitCustomGeometry(poseStack, renderType,
                (pose, buffer) -> quad(Objects.requireNonNull(pose), Objects.requireNonNull(buffer), halfWidth,
                        halfHeight, normalZ, lightCoords, -1));

        // The glow of a display entity is its shape drawn once more in the glow colour, which the
        // outline render type takes from the vertices; the picture itself is drawn in white.
        if (state.outlineColor != 0 && renderType.outline().isPresent()) {
            RenderType outline = Objects.requireNonNull(renderType.outline().get());
            int outlineColor = state.outlineColor;
            submitNodeCollector.submitCustomGeometry(poseStack, outline,
                    (pose, buffer) -> quad(Objects.requireNonNull(pose), Objects.requireNonNull(buffer), halfWidth,
                            halfHeight, normalZ, lightCoords, outlineColor));
        }
    }

    /**
     * The frame to show at the current game time. The game time does not advance while the game is
     * paused, so the animation pauses with it.
     */
    private static int frameAt(ImageDisplayRenderState state, int frames) {
        if (state.frameRate <= 0.0F) {
            return 0;
        }

        // In double precision, so that the fraction of the tick survives a long-running world.
        double seconds = state.gameTime / TICKS_PER_SECOND + state.partialTick / TICKS_PER_SECOND;
        long index = (long) Math.floor(seconds * state.frameRate);
        return Math.floorMod(index, frames);
    }

    /**
     * Whether the camera is on the +Z side of the picture's local space.
     *
     * <p>The pose stack maps local space to camera space, where the camera is the origin, so the
     * vector from the picture to the camera is the negated translation. The +Z side of the picture
     * is the side its normal points to.
     */
    private static boolean isCameraInFront(PoseStack poseStack) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f matrix = pose.pose();
        Vector3f normal = pose.transformNormal(0.0F, 0.0F, 1.0F, new Vector3f());
        return -(normal.x() * matrix.m30() + normal.y() * matrix.m31() + normal.z() * matrix.m32()) > 0.0F;
    }

    /**
     * Emits one quad centred on the origin of the local XY plane.
     *
     * @param normalZ the side the quad faces, {@code 1} for the front and {@code -1} for the back
     * @param color   the packed colour of the quad; the outline render type has no light, overlay
     *                or normal, and ignores those three
     */
    private static void quad(PoseStack.@NonNull Pose pose, VertexConsumer buffer, float halfWidth, float halfHeight,
            float normalZ, int lightCoords, int color) {
        float x = halfWidth;
        float y = halfHeight;
        // The corners are laid out as bottom-left, bottom-right, top-right, top-left, which runs
        // counter-clockwise seen from +Z. Walking them backwards is counter-clockwise seen from -Z.
        int first = normalZ > 0.0F ? 0 : 3;
        int step = normalZ > 0.0F ? 1 : -1;
        for (int i = 0; i < 4; i++) {
            int corner = Math.floorMod(first + i * step, 4);
            float cornerX = (corner == 1 || corner == 2) ? x : -x;
            float cornerY = corner >= 2 ? y : -y;
            buffer.addVertex(pose, cornerX, cornerY, 0.0F)
                    .setColor(color)
                    .setUv(CORNER_U[corner], CORNER_V[corner])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(lightCoords)
                    .setNormal(pose, 0.0F, 0.0F, normalZ);
        }
    }
}
