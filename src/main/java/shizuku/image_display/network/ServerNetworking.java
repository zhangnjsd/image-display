package shizuku.image_display.network;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.ImageDisplay;
import shizuku.image_display.ModContent;
import shizuku.image_display.entity.ImageDisplayEntity;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.image.ImageStore;
import shizuku.image_display.item.ImageDisplayItem;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * The server half of the image protocol. Every request is checked here: the library may only be
 * changed by players with the gamemaster permission, and a picture may only be bound by the owner
 * of the entity or by such a player.
 */
@NullMarked
public final class ServerNetworking {

    private static final byte KNOWN_FLAGS = ImageDisplayEntity.FLAG_EMISSIVE
            | ImageDisplayEntity.FLAG_DOUBLE_SIDED
            | ImageDisplayEntity.FLAG_ANIMATED;

    private ServerNetworking() {
    }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.RequestImageList.TYPE,
                (payload, context) -> context.server().execute(() -> sendImageList(context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.UploadImage.TYPE,
                (payload, context) -> context.server().execute(() -> onUpload(Objects.requireNonNull(payload), context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.RequestImage.TYPE,
                (payload, context) -> context.server().execute(() -> onRequestImage(Objects.requireNonNull(payload), context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.DeleteImage.TYPE,
                (payload, context) -> context.server().execute(() -> onDeleteImage(Objects.requireNonNull(payload), context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.RenameImage.TYPE,
                (payload, context) -> context.server().execute(() -> onRenameImage(Objects.requireNonNull(payload), context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.ReportFrames.TYPE,
                (payload, context) -> context.server().execute(() -> onReportFrames(Objects.requireNonNull(payload), context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.UpdateEntity.TYPE,
                (payload, context) -> context.server().execute(() -> onUpdateEntity(Objects.requireNonNull(payload), context.player())));

        ServerPlayNetworking.registerGlobalReceiver(ImagePayloads.BindItem.TYPE,
                (payload, context) -> context.server().execute(() -> onBindItem(Objects.requireNonNull(payload), context.player())));
    }

    /** Whether the player may add, rename and delete pictures. */
    public static boolean canManageLibrary(Player player) {
        return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    /** Whether the player may change the picture of the given entity. */
    public static boolean canEdit(Player player, ImageDisplayEntity entity) {
        return entity.isOwner(player) || canManageLibrary(player);
    }

    public static void sendOpenGui(ServerPlayer player, int mode, int entityId, int slot) {
        ServerPlayNetworking.send(player, new ImagePayloads.OpenGui(mode, entityId, slot));
    }

    public static void sendImageList(ServerPlayer player) {
        ServerPlayNetworking.send(player, new ImagePayloads.ImageList(ImageStore.get(player.level().getServer()).list()));
    }

    /** Keeps every open screen in step with the library, whoever changed it. */
    private static void broadcastImageList(MinecraftServer server) {
        ImagePayloads.ImageList payload = new ImagePayloads.ImageList(ImageStore.get(server).list());

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(Objects.requireNonNull(player), payload);
        }
    }

    private static void broadcast(MinecraftServer server, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(Objects.requireNonNull(player), Objects.requireNonNull(payload));
        }
    }

    /** Sends the current list to every client; call it after the library changed in any way. */
    public static void announceLibrary(MinecraftServer server) {
        broadcastImageList(server);
    }

    /** Tells every client that a picture is gone, then sends the current list. */
    public static void announceRemoved(MinecraftServer server, String imageId) {
        broadcast(server, new ImagePayloads.ImageRemoved(imageId));
        broadcastImageList(server);
    }

    private static void onUpload(ImagePayloads.UploadImage payload, ServerPlayer player) {
        if (!canManageLibrary(player)) {
            player.sendSystemMessage(Component.translatable("image_display.message.no_permission"));
            return;
        }

        MinecraftServer server = player.level().getServer();
        ImageStore store = ImageStore.get(server);

        try {
            ImageMeta meta = store.add(payload.id(), payload.name(), player.getScoreboardName(), payload.data());
            ImageDisplay.LOGGER.info("{} imported image {}", player.getScoreboardName(), meta.describe());
            player.sendSystemMessage(Component.translatable("image_display.upload.success", meta.name()));
            broadcastImageList(server);
        } catch (ImageStore.RejectedException e) {
            player.sendSystemMessage(e.component());
        } catch (IOException e) {
            ImageDisplay.LOGGER.error("Could not store an image uploaded by {}", player.getScoreboardName(), e);
            player.sendSystemMessage(Component.translatable("image_display.upload.failed",
                    String.valueOf(e.getMessage())));
        }
    }

    private static void onRequestImage(ImagePayloads.RequestImage payload, ServerPlayer player) {
        ImageStore store = ImageStore.get(player.level().getServer());

        if (store.get(payload.imageId()) == null) {
            return;
        }

        try {
            byte[] data = store.read(payload.imageId());

            if (data != null) {
                ServerPlayNetworking.send(player, new ImagePayloads.ImageData(payload.imageId(), data));
            }
        } catch (IOException e) {
            ImageDisplay.LOGGER.warn("Could not read image {}", payload.imageId(), e);
        }
    }

    private static void onDeleteImage(ImagePayloads.DeleteImage payload, ServerPlayer player) {
        if (!canManageLibrary(player)) {
            player.sendSystemMessage(Component.translatable("image_display.message.no_permission"));
            return;
        }

        MinecraftServer server = player.level().getServer();
        ImageStore store = ImageStore.get(server);
        ImageMeta meta = store.get(payload.imageId());

        if (meta == null || !store.remove(payload.imageId())) {
            player.sendSystemMessage(Component.translatable("image_display.message.unknown_image"));
            return;
        }

        player.sendSystemMessage(Component.translatable("image_display.message.deleted", meta.name()));
        announceRemoved(server, payload.imageId());
    }

    private static void onRenameImage(ImagePayloads.RenameImage payload, ServerPlayer player) {
        if (!canManageLibrary(player)) {
            player.sendSystemMessage(Component.translatable("image_display.message.no_permission"));
            return;
        }

        MinecraftServer server = player.level().getServer();
        ImageMeta renamed = ImageStore.get(server).rename(payload.imageId(), payload.name());

        if (renamed == null) {
            player.sendSystemMessage(Component.translatable("image_display.message.unknown_image"));
            return;
        }

        player.sendSystemMessage(Component.translatable("image_display.message.renamed", renamed.name()));
        announceLibrary(server);
    }

    private static void onReportFrames(ImagePayloads.ReportFrames payload, ServerPlayer player) {
        ImageStore store = ImageStore.get(player.level().getServer());
        ImageMeta meta = store.get(payload.imageId());

        // Any viewer may report, but only a count that actually changes the listing is worth a broadcast.
        if (meta == null || payload.frames() < 2 || meta.frames() == payload.frames()) {
            return;
        }

        store.setFrames(payload.imageId(), payload.frames());
        broadcastImageList(player.level().getServer());
    }

    private static void onUpdateEntity(ImagePayloads.UpdateEntity payload, ServerPlayer player) {
        Entity entity = player.level().getEntity(payload.entityId());

        if (!(entity instanceof ImageDisplayEntity image)) {
            player.sendSystemMessage(Component.translatable("image_display.message.not_image_display"));
            return;
        }

        if (!canEdit(player, image)) {
            player.sendSystemMessage(Component.translatable("image_display.message.no_permission"));
            return;
        }

        if (payload.imageId().isEmpty()) {
            image.setImageId(null);
        } else {
            ImageMeta meta = ImageStore.get(player.level().getServer()).get(payload.imageId());

            if (meta == null) {
                player.sendSystemMessage(Component.translatable("image_display.message.unknown_image"));
                return;
            }

            image.setImageId(meta.id());
        }

        image.setSize(payload.width(), payload.height());
        image.setFlags((byte) (payload.flags() & KNOWN_FLAGS));

        Display.BillboardConstraints billboard = billboardOf(payload.billboard());

        if (billboard != null) {
            image.setBillboard(billboard);
        }

        image.setFrameRate(payload.frameRate());
    }

    /**
     * The constraint a client asked for, as the ordinal of the vanilla enum. A value outside the
     * enum is {@code null}, which keeps the constraint the entity already has.
     */
    private static Display.@Nullable BillboardConstraints billboardOf(byte ordinal) {
        Display.BillboardConstraints[] values = Display.BillboardConstraints.values();
        int index = ordinal;
        return index >= 0 && index < values.length ? values[index] : null;
    }

    private static void onBindItem(ImagePayloads.BindItem payload, ServerPlayer player) {
        Inventory inventory = player.getInventory();
        int slot = payload.slot();

        if (slot < 0 || slot >= inventory.getContainerSize()) {
            player.sendSystemMessage(Component.translatable("image_display.message.invalid_item"));
            return;
        }

        ItemStack stack = inventory.getItem(slot);

        if (!(stack.getItem() instanceof ImageDisplayItem)) {
            player.sendSystemMessage(Component.translatable("image_display.message.invalid_item"));
            return;
        }

        if (payload.imageId().isEmpty()) {
            stack.remove(ModContent.IMAGE_ID);
        } else {
            ImageMeta meta = ImageStore.get(player.level().getServer()).get(payload.imageId());

            if (meta == null) {
                player.sendSystemMessage(Component.translatable("image_display.message.unknown_image"));
                return;
            }

            stack.set(ModContent.IMAGE_ID, meta.id());
        }

        inventory.setItem(slot, stack);
    }

    /** The pictures of the library, newest first; used by the command listing. */
    public static List<ImageMeta> listImages(MinecraftServer server) {
        return ImageStore.get(server).list();
    }
}
