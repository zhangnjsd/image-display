package shizuku.image_display.network;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import shizuku.image_display.ImageDisplay;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.image.ImageStore;

import java.util.List;
import java.util.Objects;

/**
 * The packets exchanged between client and server.
 *
 * <p>The client owns the picture picker, the GUI and the decoding; the server owns the library and
 * checks every request against the player's permissions. The large payloads (image bytes) are
 * registered as such so that Fabric splits them into packets the vanilla connection can carry.
 */
@NullMarked
public final class ImagePayloads {

    /** Opens the library screen, without a target. */
    public static final int MODE_LIBRARY = 0;
    /** Opens the settings screen of an image display entity. */
    public static final int MODE_ENTITY = 1;
    /** Opens the picker that binds a picture to the item in the given inventory slot. */
    public static final int MODE_ITEM = 2;

    /**
     * Room for the id, the name and the length prefixes that travel with the picture bytes.
     *
     * <p>The size given to {@code registerLarge} limits the whole payload, not one packet: Fabric
     * cuts a payload of up to that size into packets the vanilla connection can carry on its own,
     * and refuses to send anything larger.
     */
    private static final int TRANSFER_HEADROOM = 4096;
    private static final int MAX_TRANSFER_BYTES = ImageStore.MAX_IMAGE_BYTES + TRANSFER_HEADROOM;

    private ImagePayloads() {
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(RequestImageList.TYPE, RequestImageList.CODEC);
        // registerLarge registers the type itself; registering it again here would fail.
        PayloadTypeRegistry.serverboundPlay().registerLarge(UploadImage.TYPE, UploadImage.CODEC, MAX_TRANSFER_BYTES);
        PayloadTypeRegistry.serverboundPlay().register(RequestImage.TYPE, RequestImage.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DeleteImage.TYPE, DeleteImage.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RenameImage.TYPE, RenameImage.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ReportFrames.TYPE, ReportFrames.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(UpdateEntity.TYPE, UpdateEntity.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(BindItem.TYPE, BindItem.CODEC);

        PayloadTypeRegistry.clientboundPlay().register(ImageList.TYPE, ImageList.CODEC);
        PayloadTypeRegistry.clientboundPlay().registerLarge(ImageData.TYPE, ImageData.CODEC, MAX_TRANSFER_BYTES);
        PayloadTypeRegistry.clientboundPlay().register(ImageRemoved.TYPE, ImageRemoved.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpenGui.TYPE, OpenGui.CODEC);
    }

    // ---------------------------------------------------------------- client to server

    /** Asks for the library contents, sent when the player opens the library screen. */
    public record RequestImageList() implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull RequestImageList> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("request_image_list"));

        public static final StreamCodec<ByteBuf, @NonNull RequestImageList> CODEC =
                StreamCodec.of((buf, value) -> {
                }, buf -> new RequestImageList());

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Adds a picture to the library. The id is chosen by the client so that it can cache the
     * decoded picture right away; the server rejects ids that are malformed or already taken.
     */
    public record UploadImage(String id, String name, byte[] data) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull UploadImage> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("upload_image"));

        public static final StreamCodec<ByteBuf, @NonNull UploadImage> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.id(),
                ByteBufCodecs.stringUtf8(256), value -> value.name(),
                ByteBufCodecs.byteArray(ImageStore.MAX_IMAGE_BYTES), value -> value.data(),
                (id, name, data) -> new UploadImage(Objects.requireNonNull(id), Objects.requireNonNull(name),
                        Objects.requireNonNull(data))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Asks for the bytes of one picture, answered with {@link ImageData}. */
    public record RequestImage(String imageId) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull RequestImage> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("request_image"));

        public static final StreamCodec<ByteBuf, @NonNull RequestImage> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                imageId -> new RequestImage(Objects.requireNonNull(imageId))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record DeleteImage(String imageId) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull DeleteImage> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("delete_image"));

        public static final StreamCodec<ByteBuf, @NonNull DeleteImage> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                imageId -> new DeleteImage(Objects.requireNonNull(imageId))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record RenameImage(String imageId, String name) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull RenameImage> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("rename_image"));

        public static final StreamCodec<ByteBuf, @NonNull RenameImage> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                ByteBufCodecs.stringUtf8(256), value -> value.name(),
                (imageId, name) -> new RenameImage(Objects.requireNonNull(imageId), Objects.requireNonNull(name))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Tells the server how many frames a picture really has. Animated formats are only counted on
     * the client, and the count only affects the speed the server suggests in its listing.
     */
    public record ReportFrames(String imageId, int frames) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull ReportFrames> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("report_frames"));

        public static final StreamCodec<ByteBuf, @NonNull ReportFrames> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                ByteBufCodecs.VAR_INT, value -> value.frames(),
                (imageId, frames) -> new ReportFrames(Objects.requireNonNull(imageId), frames)
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The full picture state of one entity; an empty image id clears its picture. */
    public record UpdateEntity(int entityId, String imageId, float width, float height, byte flags,
            byte billboard, float frameRate) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull UpdateEntity> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("update_entity"));

        public static final StreamCodec<ByteBuf, @NonNull UpdateEntity> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, value -> value.entityId(),
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                ByteBufCodecs.FLOAT, value -> value.width(),
                ByteBufCodecs.FLOAT, value -> value.height(),
                ByteBufCodecs.BYTE, value -> value.flags(),
                ByteBufCodecs.BYTE, value -> value.billboard(),
                ByteBufCodecs.FLOAT, value -> value.frameRate(),
                (entityId, imageId, width, height, flags, billboard, frameRate) ->
                        new UpdateEntity(entityId, Objects.requireNonNull(imageId), width, height, flags, billboard,
                                frameRate)
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Binds a picture to the item in the given inventory slot; an empty image id clears it. */
    public record BindItem(int slot, String imageId) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull BindItem> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("bind_item"));

        public static final StreamCodec<ByteBuf, @NonNull BindItem> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, value -> value.slot(),
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                (slot, imageId) -> new BindItem(slot, Objects.requireNonNull(imageId))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ---------------------------------------------------------------- server to client

    /** The whole library, without pixels, newest first. */
    public record ImageList(List<ImageMeta> images) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull ImageList> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("image_list"));

        @SuppressWarnings("null")
        public static final StreamCodec<ByteBuf, @NonNull ImageList> CODEC = StreamCodec.composite(
                ByteBufCodecs.<@NonNull ByteBuf, @NonNull ImageMeta>list(ImageStore.MAX_IMAGES)
                        .apply(ImageMeta.STREAM_CODEC.map(Objects::requireNonNull, value -> value))
                        .map(images -> Objects.requireNonNull(List.copyOf(images)), value -> value),
                value -> value.images(),
                images -> new ImageList(Objects.requireNonNull(List.copyOf(images)))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The bytes of one picture, exactly as they were uploaded. */
    public record ImageData(String imageId, byte[] data) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull ImageData> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("image_data"));

        public static final StreamCodec<ByteBuf, @NonNull ImageData> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                ByteBufCodecs.byteArray(ImageStore.MAX_IMAGE_BYTES), value -> value.data(),
                (imageId, data) -> new ImageData(Objects.requireNonNull(imageId), Objects.requireNonNull(data))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** A picture was deleted from the library. */
    public record ImageRemoved(String imageId) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull ImageRemoved> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("image_removed"));

        public static final StreamCodec<ByteBuf, @NonNull ImageRemoved> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), value -> value.imageId(),
                imageId -> new ImageRemoved(Objects.requireNonNull(imageId))
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Tells the client to open one of the image screens. */
    public record OpenGui(int mode, int entityId, int slot) implements CustomPacketPayload {

        public static final CustomPacketPayload.Type<@NonNull OpenGui> TYPE =
                new CustomPacketPayload.Type<>(ImageDisplay.id("open_gui"));

        public static final StreamCodec<ByteBuf, @NonNull OpenGui> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, value -> value.mode(),
                ByteBufCodecs.VAR_INT, value -> value.entityId(),
                ByteBufCodecs.VAR_INT, value -> value.slot(),
                (mode, entityId, slot) -> new OpenGui(mode, entityId, slot)
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
