package shizuku.image_display;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shizuku.image_display.command.ImageDisplayCommands;
import shizuku.image_display.network.ImagePayloads;
import shizuku.image_display.network.ServerNetworking;

/**
 * Adds the image display entity: a display entity that shows a picture from the save's image
 * library instead of a block, an item or text.
 */
public class ImageDisplay implements ModInitializer {

    public static final String MOD_ID = "image-display";

    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ModContent.register();
        ImagePayloads.register();
        ServerNetworking.register();

        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess, environment) -> ImageDisplayCommands.register(dispatcher));
    }

    public static @NonNull Identifier id(@NonNull String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
