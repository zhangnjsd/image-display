package shizuku.image_display.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.ModContent;
import shizuku.image_display.entity.ImageDisplayEntity;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.image.ImageStore;
import shizuku.image_display.network.ImagePayloads;
import shizuku.image_display.network.ServerNetworking;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Places an {@link ImageDisplayEntity}. Right-clicking in the air, or sneaking while right-clicking
 * a block, opens the picture picker for the held stack instead.
 */
@NullMarked
public class ImageDisplayItem extends Item {

    public static final int OFF_HAND_SLOT = 40;

    public ImageDisplayItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();

        if (player != null && player.isShiftKeyDown()) {
            if (!context.getLevel().isClientSide()) {
                ServerNetworking.sendOpenGui((ServerPlayer) player, ImagePayloads.MODE_ITEM, 0,
                        slotOf(player, context.getHand()));
            }

            return InteractionResult.SUCCESS;
        }

        if (context.getLevel().isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        Level level = context.getLevel();
        MinecraftServer server = level.getServer();

        if (server == null) {
            return InteractionResult.FAIL;
        }

        ItemStack stack = context.getItemInHand();
        @Nullable String imageId = stack.get(ModContent.IMAGE_ID);
        ImageMeta meta = imageId == null ? null : ImageStore.get(server).get(imageId);

        ImageDisplayEntity entity = new ImageDisplayEntity(ModContent.IMAGE_DISPLAY_ENTITY, level);
        entity.applyImage(meta, 1.0F);

        BlockPos clicked = context.getClickedPos();
        Vec3 pos = Vec3.atCenterOf(clicked.relative(context.getClickedFace()));

        if (context.getClickedFace() == Direction.UP) {
            // Stand the picture on the block instead of sinking its lower half into it.
            pos = pos.add(0.0, entity.getImageHeight() * 0.5F, 0.0);
        }

        entity.setPos(pos.x, pos.y, pos.z);

        if (player != null) {
            // The picture's front faces the player who placed it.
            entity.setYRot(player.getYRot() + 180.0F);
            entity.setOwner(player.getUUID());
        }

        level.addFreshEntity(entity);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.ITEM_FRAME_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);

        if (player == null || !player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide()) {
            ServerNetworking.sendOpenGui((ServerPlayer) player, ImagePayloads.MODE_ITEM, 0, slotOf(player, hand));
        }

        return InteractionResult.SUCCESS;
    }

    /** The inventory slot of the given hand, which is what the picker writes its choice back to. */
    public static int slotOf(Player player, InteractionHand hand) {
        if (hand == InteractionHand.OFF_HAND) {
            return OFF_HAND_SLOT;
        }

        Inventory inventory = player.getInventory();
        return inventory.getSelectedSlot();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
            Consumer<Component> builder, TooltipFlag flag) {
        @Nullable String imageId = stack.get(ModContent.IMAGE_ID);
        builder.accept(imageId == null
                ? Component.translatable("image_display.tooltip.unbound")
                : Component.translatable("image_display.tooltip.bound", shortId(imageId)));
        builder.accept(Component.translatable("image_display.tooltip.place_hint"));
    }

    private static String shortId(@Nullable String id) {
        return id == null ? "" : Objects.requireNonNull(id.substring(0, 8));
    }
}
