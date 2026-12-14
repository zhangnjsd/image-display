package shizuku.image_display;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import shizuku.image_display.entity.ImageDisplayEntity;
import shizuku.image_display.item.ImageDisplayItem;

/** The registry objects of the mod: one entity type, one item and one data component. */
@NullMarked
public final class ModContent {

    @SuppressWarnings("null")
    public static final ResourceKey<@NonNull EntityType<?>> IMAGE_DISPLAY_ENTITY_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, ImageDisplay.id("image_display"));

    @SuppressWarnings("null")
    public static final EntityType<ImageDisplayEntity> IMAGE_DISPLAY_ENTITY = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            IMAGE_DISPLAY_ENTITY_KEY,
            EntityType.Builder.of(ImageDisplayEntity::new, MobCategory.MISC)
                    .noLootTable()
                    .sized(1.0F, 1.0F)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .build(IMAGE_DISPLAY_ENTITY_KEY)
    );

    @SuppressWarnings("null")
    public static final ResourceKey<@NonNull Item> IMAGE_DISPLAY_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, ImageDisplay.id("image_display"));

    @SuppressWarnings("null")
    public static final Item IMAGE_DISPLAY_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            IMAGE_DISPLAY_ITEM_KEY,
            new ImageDisplayItem(new Item.Properties().setId(IMAGE_DISPLAY_ITEM_KEY))
    );

    /** The id of the image bound to an {@link ImageDisplayItem} stack. */
    @SuppressWarnings("null")
    public static final DataComponentType<@NonNull String> IMAGE_ID = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            ImageDisplay.id("image_id"),
            DataComponentType.<String>builder()
                    .persistent(Codec.STRING)
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                    .build()
    );

    private ModContent() {
    }

    public static void register() {
        // The creative tab keys are private in vanilla, so the tab is addressed by its known id.
        ResourceKey<CreativeModeTab> toolsTab = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.withDefaultNamespace("tools_and_utilities"));

        CreativeModeTabEvents.modifyOutputEvent(toolsTab).register(output ->
                output.accept(new ItemStack(IMAGE_DISPLAY_ITEM), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS));
    }
}
