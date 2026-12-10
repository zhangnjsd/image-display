package shizuku.image_display.entity;

import com.mojang.math.Transformation;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.network.ImagePayloads;
import shizuku.image_display.network.ServerNetworking;

import java.util.Objects;
import java.util.UUID;

/**
 * A display entity that shows one picture from the save's image library.
 *
 * <p>Everything a vanilla display entity offers (transformation, billboard, brightness, glow,
 * shadow, interpolation) is inherited unchanged. On top of that the entity carries the image id
 * and its own size, which the client renderer turns into a textured quad.
 */
@NullMarked
public class ImageDisplayEntity extends Display {

	public static final float MIN_SIZE = 0.05F;
	public static final float MAX_SIZE = 64.0F;
	public static final float MIN_FRAME_RATE = 0.1F;
	public static final float MAX_FRAME_RATE = 60.0F;
	public static final float DEFAULT_FRAME_RATE = 10.0F;

	public static final byte FLAG_EMISSIVE = 1;
	public static final byte FLAG_DOUBLE_SIDED = 2;
	public static final byte FLAG_ANIMATED = 4;

	@SuppressWarnings("null")
	private static final EntityDataAccessor<@NonNull String> DATA_IMAGE_ID =
			SynchedEntityData.defineId(ImageDisplayEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Float> DATA_IMAGE_WIDTH =
			SynchedEntityData.defineId(ImageDisplayEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Float> DATA_IMAGE_HEIGHT =
			SynchedEntityData.defineId(ImageDisplayEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Byte> DATA_FLAGS =
			SynchedEntityData.defineId(ImageDisplayEntity.class, EntityDataSerializers.BYTE);
	private static final EntityDataAccessor<Float> DATA_FRAME_RATE =
			SynchedEntityData.defineId(ImageDisplayEntity.class, EntityDataSerializers.FLOAT);

	private @Nullable UUID owner;

	public ImageDisplayEntity(EntityType<? extends ImageDisplayEntity> type, Level level) {
		super(type, level);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(DATA_IMAGE_ID, "");
		builder.define(DATA_IMAGE_WIDTH, 1.0F);
		builder.define(DATA_IMAGE_HEIGHT, 1.0F);
		builder.define(DATA_FLAGS, FLAG_DOUBLE_SIDED);
		builder.define(DATA_FRAME_RATE, DEFAULT_FRAME_RATE);
	}

	public String getImageId() {
		return this.entityData.get(DATA_IMAGE_ID);
	}

	public float getImageWidth() {
		return this.entityData.get(DATA_IMAGE_WIDTH);
	}

	public float getImageHeight() {
		return this.entityData.get(DATA_IMAGE_HEIGHT);
	}

	public byte getFlags() {
		return this.entityData.get(DATA_FLAGS);
	}

	public boolean isEmissive() {
		return (this.getFlags() & FLAG_EMISSIVE) != 0;
	}

	public boolean isDoubleSided() {
		return (this.getFlags() & FLAG_DOUBLE_SIDED) != 0;
	}

	public boolean isAnimated() {
		return (this.getFlags() & FLAG_ANIMATED) != 0;
	}

	public float getFrameRate() {
		return this.entityData.get(DATA_FRAME_RATE);
	}

	public @Nullable UUID getOwner() {
		return this.owner;
	}

	public boolean isOwner(Player player) {
		return this.owner != null && this.owner.equals(player.getUUID());
	}

	public void setImageId(@Nullable String id) {
		String imageId = id == null ? "" : id;
		this.entityData.set(DATA_IMAGE_ID, imageId);
	}

	public void setSize(float width, float height) {
		this.entityData.set(DATA_IMAGE_WIDTH, clampSize(width));
		this.entityData.set(DATA_IMAGE_HEIGHT, clampSize(height));
	}

	public void setFlags(byte flags) {
		this.entityData.set(DATA_FLAGS, flags);
	}

	public void setFlag(byte flag, boolean enabled) {
		byte flags = this.getFlags();
		this.setFlags(enabled ? (byte) (flags | flag) : (byte) (flags & ~flag));
	}

	public void setFrameRate(float frameRate) {
		this.entityData.set(DATA_FRAME_RATE, Mth.clamp(frameRate, MIN_FRAME_RATE, MAX_FRAME_RATE));
	}

	public void setOwner(@Nullable UUID owner) {
		this.owner = owner;
	}

	/**
	 * Binds an image and gives it the image's own proportions at the given width.
	 *
	 * @param meta the image, or {@code null} to show nothing
	 */
	public void applyImage(@Nullable ImageMeta meta, float width) {
		float aspect = meta == null ? 1.0F : Math.max(meta.aspect(), 0.001F);
		this.setImageId(meta == null ? null : meta.id());
		this.setSize(width, width / aspect);
	}

	/** Keeps the current width and restores the image's proportions. */
	public void fitTo(float aspect) {
		this.setSize(this.getImageWidth(), this.getImageWidth() / Math.max(aspect, 0.001F));
	}

	public static float clampSize(float size) {
		return Mth.clamp(size, MIN_SIZE, MAX_SIZE);
	}

	@Override
	public boolean affectedByCulling() {
		return true;
	}

	/**
	 * The quad has no collision box of its own, so this box only has to contain the rendered
	 * picture: the image size, enlarged by the display transformation's scale and offset.
	 */
	@Override
	public AABB getInterpolatedBoundingBox(float partialTicks) {
		float radius = Math.max(this.getImageWidth(), this.getImageHeight()) * 0.5F + 0.25F;
		Display.RenderState renderState = this.renderState();

		if (renderState != null) {
			Transformation transformation = renderState.transformation().get(partialTicks);

			if (transformation != null) {
				Vector3fc scale = transformation.scale();
				Vector3fc translation = transformation.translation();
				float maxScale = Math.max(Math.abs(scale.x()), Math.max(Math.abs(scale.y()), Math.abs(scale.z())));
				float maxOffset = Math.max(Math.abs(translation.x()),
						Math.max(Math.abs(translation.y()), Math.abs(translation.z())));
				radius = (radius + 0.5F) * maxScale + maxOffset;
			}
		}

		Vec3 pos = this.getPosition(partialTicks);
		return new AABB(pos.x - radius, pos.y - radius, pos.z - radius,
				pos.x + radius, pos.y + radius, pos.z + radius);
	}

	@Override
	public boolean isPickable() {
		return true;
	}

	/** Grows the small default hit box so that large pictures can be clicked anywhere on them. */
	@Override
	public float getPickRadius() {
		return Math.max(0.0F, (Math.max(this.getImageWidth(), this.getImageHeight()) - 0.5F) * 0.5F);
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
		if (this.level().isClientSide()) {
			return InteractionResult.SUCCESS;
		}

		if (!ServerNetworking.canEdit(player, this)) {
			return InteractionResult.PASS;
		}

		ServerNetworking.sendOpenGui((ServerPlayer) player, ImagePayloads.MODE_ENTITY, this.getId(), 0);
		return InteractionResult.SUCCESS_SERVER;
	}

	@Override
	protected void updateRenderSubState(boolean shouldInterpolate, float progress) {
		// The picture is read from the entity data by the renderer every frame, so there is no
		// separate sub-state to refresh here.
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
		super.addAdditionalSaveData(output);
		output.putString("image_id", this.getImageId());
		output.putFloat("image_width", this.getImageWidth());
		output.putFloat("image_height", this.getImageHeight());
		output.putByte("flags", this.getFlags());
		output.putFloat("frame_rate", this.getFrameRate());

		UUID owner = this.owner;
		if (owner != null) {
			output.store("owner", UUIDUtil.CODEC, Objects.requireNonNull(owner));
		}
	}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
		super.readAdditionalSaveData(input);
		this.setImageId(input.getStringOr("image_id", ""));
		this.setSize(input.getFloatOr("image_width", 1.0F), input.getFloatOr("image_height", 1.0F));
		this.setFlags(input.getByteOr("flags", FLAG_DOUBLE_SIDED));
		this.setFrameRate(input.getFloatOr("frame_rate", DEFAULT_FRAME_RATE));
		this.owner = input.read("owner", UUIDUtil.CODEC).orElse(null);
	}
}
