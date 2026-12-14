package shizuku.image_display.client.render;

import net.minecraft.client.renderer.entity.state.DisplayEntityRenderState;

/**
 * What the renderer needs to know about one image display entity for one frame.
 *
 * <p>The base class only fills in the vanilla display data; the picture fields are copied from the
 * entity by {@code ImageDisplayRenderer.extractRenderState}.
 */
public class ImageDisplayRenderState extends DisplayEntityRenderState {

    /** The picture to show; empty when the entity has none. */
    public String imageId = "";

    /** Width of the quad in blocks. */
    public float width = 1.0F;

    /** Height of the quad in blocks. */
    public float height = 1.0F;

    /** Whether the picture ignores the light around it. */
    public boolean emissive;

    /** Whether the back of the picture shows the picture again, mirrored. */
    public boolean doubleSided;

    /** Whether the frames of the picture follow each other. */
    public boolean animated;

    /** Frames per second of the animation. */
    public float frameRate;

    /** The level's game time in ticks; it stops while the game is paused. */
    public long gameTime;

    /** How far the current tick has advanced, so the animation stays smooth between ticks. */
    public float partialTick;

    /**
     * The base class only draws the display content when the state says it has one, and the
     * picture is not part of the vanilla display state.
     */
    @Override
    public boolean hasSubState() {
        return true;
    }
}
