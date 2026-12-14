package shizuku.image_display.client.gui;

import net.minecraft.client.Minecraft;
import shizuku.image_display.network.ImagePayloads;

/**
 * Entry point for opening the mod's screens from the client networking code.
 *
 * <p>The server decides which screen a player may see; the packet handler only has to forward the
 * mode and its target to {@link #open(int, int, int)}.
 */
public final class ImageScreens {

    private ImageScreens() {
    }

    /**
     * Opens the picture screen on the client.
     *
     * @param mode     {@link ImagePayloads#MODE_LIBRARY}, {@link ImagePayloads#MODE_ENTITY} or
     *                 {@link ImagePayloads#MODE_ITEM}
     * @param entityId the entity to edit in entity mode, ignored otherwise
     * @param slot     the inventory slot of the item to bind in item mode, ignored otherwise
     */
    public static void open(int mode, int entityId, int slot) {
        Minecraft.getInstance().gui.setScreen(new ImageDisplayScreen(mode, entityId, slot));
    }
}
