package shizuku.image_display.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.NonNull;
import shizuku.image_display.ImageDisplay;
import shizuku.image_display.ModContent;
import shizuku.image_display.client.gui.ImageScreens;
import shizuku.image_display.client.render.ImageDisplayRenderer;
import shizuku.image_display.network.ImagePayloads;

import java.util.Objects;

/**
 * Client entrypoint of the mod: registers the renderer of the image display entity, the packet
 * handlers and the key that opens the image library.
 */
public class ImageDisplayClient implements ClientModInitializer {

    @SuppressWarnings("null")
    private static final KeyMapping.@NonNull Category CATEGORY =
            Objects.requireNonNull(KeyMapping.Category.register(ImageDisplay.id("image_display")));

    private static final KeyMapping OPEN_LIBRARY = KeyMappingHelper.registerKeyMapping(
            new KeyMapping("key.image-display.open_library", InputConstants.KEY_I, CATEGORY));

    @Override
    @SuppressWarnings("deprecation")
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModContent.IMAGE_DISPLAY_ENTITY, ImageDisplayRenderer::new);
        ClientNetworking.register();
        ClientTickEvents.END_CLIENT_TICK.register(ImageDisplayClient::onEndTick);
    }

    private static void onEndTick(Minecraft client) {
        while (OPEN_LIBRARY.consumeClick()) {
            // Vanilla only counts key presses while no screen is open, so typing the key in chat does
            // nothing; the player check covers the moments before a world has a player in it.
            if (client.player != null && client.gui.screen() == null) {
                ImageScreens.open(ImagePayloads.MODE_LIBRARY, 0, 0);
            }
        }
    }
}
