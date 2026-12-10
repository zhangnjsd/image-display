package shizuku.image_display.network;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import shizuku.image_display.ImageDisplay;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.image.ImageStore;

import java.util.List;

/**
 * The packets exchanged between client and server.
 *
 * <p>The client owns the picture picker, the GUI and the decoding; the server owns the library and
 * checks every request against the player's permissions. The large payloads (image bytes) are
 * registered as such so that Fabric splits them into packets the vanilla connection can carry.
 */
public final class ImagePayloads {

	/** Opens the library screen, without a target. */
	public static final int MODE_LIBRARY = 0;
	/** Opens the settings screen of an image display entity. */
	public static final int MODE_ENTITY = 1;
	/** Opens the picker that binds a picture to the item in the given inventory slot. */
	public static final int MODE_ITEM = 2;

	/** Largest single packet of a split payload; the whole payload is limited by its codec. */
	private static final int SPLIT_SIZE = 1024 * 1024;

	private ImagePayloads() {
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(RequestImageList.TYPE, RequestImageList.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(UploadImage.TYPE, UploadImage.CODEC);
		PayloadTypeRegistry.serverboundPlay().registerLarge(UploadImage.TYPE, UploadImage.CODEC, SPLIT_SIZE);
		PayloadTypeRegistry.serverboundPlay().register(RequestImage.TYPE, RequestImage.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(DeleteImage.TYPE, DeleteImage.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(RenameImage.TYPE, RenameImage.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ReportFrames.TYPE, ReportFrames.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(UpdateEntity.TYPE, UpdateEntity.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(BindItem.TYPE, BindItem.CODEC);

		PayloadTypeRegistry.clientboundPlay().register(ImageList.TYPE, ImageList.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(ImageData.TYPE, ImageData.CODEC, SPLIT_SIZE);
		PayloadTypeRegistry.clientboundPlay().register(ImageRemoved.TYPE, ImageRemoved.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OpenGui.TYPE, OpenGui.CODEC);
	}

	// ---------------------------------------------------------------- client to server

	/** Asks for the library contents, sent when the player opens the library screen. */
	public record RequestImageList() implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<RequestImageList> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("request_image_list"));

		public static final StreamCodec<ByteBuf, RequestImageList> CODEC =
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

		public static final CustomPacketPayload.Type<UploadImage> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("upload_image"));

		public static final StreamCodec<ByteBuf, UploadImage> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), UploadImage::id,
				ByteBufCodecs.stringUtf8(256), UploadImage::name,
				ByteBufCodecs.byteArray(ImageStore.MAX_IMAGE_BYTES), UploadImage::data,
				UploadImage::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Asks for the bytes of one picture, answered with {@link ImageData}. */
	public record RequestImage(String imageId) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<RequestImage> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("request_image"));

		public static final StreamCodec<ByteBuf, RequestImage> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), RequestImage::imageId,
				RequestImage::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record DeleteImage(String imageId) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<DeleteImage> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("delete_image"));

		public static final StreamCodec<ByteBuf, DeleteImage> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), DeleteImage::imageId,
				DeleteImage::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record RenameImage(String imageId, String name) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<RenameImage> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("rename_image"));

		public static final StreamCodec<ByteBuf, RenameImage> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), RenameImage::imageId,
				ByteBufCodecs.stringUtf8(256), RenameImage::name,
				RenameImage::new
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

		public static final CustomPacketPayload.Type<ReportFrames> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("report_frames"));

		public static final StreamCodec<ByteBuf, ReportFrames> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), ReportFrames::imageId,
				ByteBufCodecs.VAR_INT, ReportFrames::frames,
				ReportFrames::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** The full picture state of one entity; an empty image id clears its picture. */
	public record UpdateEntity(int entityId, String imageId, float width, float height, byte flags,
			float frameRate) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<UpdateEntity> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("update_entity"));

		public static final StreamCodec<ByteBuf, UpdateEntity> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, UpdateEntity::entityId,
				ByteBufCodecs.stringUtf8(64), UpdateEntity::imageId,
				ByteBufCodecs.FLOAT, UpdateEntity::width,
				ByteBufCodecs.FLOAT, UpdateEntity::height,
				ByteBufCodecs.BYTE, UpdateEntity::flags,
				ByteBufCodecs.FLOAT, UpdateEntity::frameRate,
				UpdateEntity::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Binds a picture to the item in the given inventory slot; an empty image id clears it. */
	public record BindItem(int slot, String imageId) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<BindItem> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("bind_item"));

		public static final StreamCodec<ByteBuf, BindItem> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, BindItem::slot,
				ByteBufCodecs.stringUtf8(64), BindItem::imageId,
				BindItem::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	// ---------------------------------------------------------------- server to client

	/** The whole library, without pixels, newest first. */
	public record ImageList(List<ImageMeta> images) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<ImageList> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("image_list"));

		public static final StreamCodec<ByteBuf, ImageList> CODEC = StreamCodec.composite(
				ByteBufCodecs.<ImageMeta>list(ImageStore.MAX_IMAGES).apply(ImageMeta.STREAM_CODEC),
				ImageList::images,
				ImageList::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** The bytes of one picture, exactly as they were uploaded. */
	public record ImageData(String imageId, byte[] data) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<ImageData> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("image_data"));

		public static final StreamCodec<ByteBuf, ImageData> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), ImageData::imageId,
				ByteBufCodecs.byteArray(ImageStore.MAX_IMAGE_BYTES), ImageData::data,
				ImageData::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** A picture was deleted from the library. */
	public record ImageRemoved(String imageId) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<ImageRemoved> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("image_removed"));

		public static final StreamCodec<ByteBuf, ImageRemoved> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), ImageRemoved::imageId,
				ImageRemoved::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Tells the client to open one of the image screens. */
	public record OpenGui(int mode, int entityId, int slot) implements CustomPacketPayload {

		public static final CustomPacketPayload.Type<OpenGui> TYPE =
				new CustomPacketPayload.Type<>(ImageDisplay.id("open_gui"));

		public static final StreamCodec<ByteBuf, OpenGui> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, OpenGui::mode,
				ByteBufCodecs.VAR_INT, OpenGui::entityId,
				ByteBufCodecs.VAR_INT, OpenGui::slot,
				OpenGui::new
		);

		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}
}
