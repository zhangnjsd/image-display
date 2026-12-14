package shizuku.image_display.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import shizuku.image_display.client.gui.ImageScreens;
import shizuku.image_display.network.ImagePayloads;

/**
 * Connects the packets of {@link ImagePayloads} to the client: they keep
 * {@link ClientImageCache} up to date and open the image screens on request.
 */
public final class ClientNetworking {

    private ClientNetworking() {
    }

    /**
     * Registers the packet handlers and the connection callbacks. Call once from the client
     * entrypoint.
     */
    public static void register() {
        // Fabric calls play payload handlers on the render thread, so the cache is used directly.
        ClientPlayNetworking.registerGlobalReceiver(ImagePayloads.ImageList.TYPE,
                (payload, context) -> ClientImageCache.onImageList(payload.images()));
        ClientPlayNetworking.registerGlobalReceiver(ImagePayloads.ImageData.TYPE,
                (payload, context) -> ClientImageCache.onImageData(payload.imageId(), payload.data()));
        ClientPlayNetworking.registerGlobalReceiver(ImagePayloads.ImageRemoved.TYPE,
                (payload, context) -> ClientImageCache.onImageRemoved(payload.imageId()));
        ClientPlayNetworking.registerGlobalReceiver(ImagePayloads.OpenGui.TYPE,
                (payload, context) -> ImageScreens.open(payload.mode(), payload.entityId(), payload.slot()));

        ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> {
            // Another world may have another library, and the pictures of the last one are gone.
            ClientImageCache.clear();
            requestList();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) ->
                // This event runs on the network thread, and releasing a texture touches OpenGL.
                client.execute(ClientImageCache::clear));
    }

    /** Asks the server for the library contents. */
    public static void requestList() {
        if (ClientPlayNetworking.canSend(ImagePayloads.RequestImageList.TYPE)) {
            ClientPlayNetworking.send(new ImagePayloads.RequestImageList());
        }
    }
}
