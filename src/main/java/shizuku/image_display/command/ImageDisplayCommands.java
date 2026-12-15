package shizuku.image_display.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.ModContent;
import shizuku.image_display.entity.ImageDisplayEntity;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.image.ImageStore;
import shizuku.image_display.network.ImagePayloads;
import shizuku.image_display.network.ServerNetworking;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;

/** The {@code /idp} command: everything the GUI can do, for scripts and operators. */
@NullMarked
public final class ImageDisplayCommands {

    private static final SimpleCommandExceptionType ERROR_NOT_IMAGE_DISPLAY =
            new SimpleCommandExceptionType(Component.translatable("image_display.message.not_image_display"));
    private static final SimpleCommandExceptionType ERROR_NO_PERMISSION =
            new SimpleCommandExceptionType(Component.translatable("image_display.message.no_permission"));
    private static final SimpleCommandExceptionType ERROR_UNKNOWN_IMAGE =
            new SimpleCommandExceptionType(Component.translatable("image_display.message.unknown_image"));
    private static final SimpleCommandExceptionType ERROR_UNKNOWN_BILLBOARD =
            new SimpleCommandExceptionType(Component.translatable("image_display.message.unknown_billboard"));

    /** The names the vanilla billboard constraint is stored under, which the command takes. */
    @SuppressWarnings("null")
    private static final List<String> BILLBOARD_MODES = Arrays.stream(Display.BillboardConstraints.values())
            .map(Display.BillboardConstraints::getSerializedName)
            .toList();

    private static final Predicate<CommandSourceStack> GAMEMASTER =
            source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);

    @SuppressWarnings("null")
    private static final SuggestionProvider<CommandSourceStack> IMAGE_IDS = (context, builder) ->
            SharedSuggestionProvider.suggest(
                    ImageStore.get(context.getSource().getServer()).list().stream().map(ImageMeta::id).toList(),
                    builder);

    private ImageDisplayCommands() {
    }

    @SuppressWarnings("null")
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("idp")
                .then(Commands.literal("gui").executes(ImageDisplayCommands::openGui))
                .then(Commands.literal("images").requires(GAMEMASTER).executes(ImageDisplayCommands::listImages))

                .then(Commands.literal("spawn").requires(GAMEMASTER)
                        .then(Commands.argument("image", StringArgumentType.word())
                                .suggests(IMAGE_IDS)
                                .executes(ImageDisplayCommands::spawn)))

                .then(Commands.literal("image")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.literal("clear").executes(context -> setImage(context, null)))
                                .then(Commands.argument("image", StringArgumentType.word())
                                        .suggests(IMAGE_IDS)
                                        .executes(context -> setImage(context, StringArgumentType.getString(context, "image"))))))

                .then(Commands.literal("size")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("width", FloatArgumentType.floatArg(ImageDisplayEntity.MIN_SIZE, ImageDisplayEntity.MAX_SIZE))
                                        .then(Commands.argument("height", FloatArgumentType.floatArg(ImageDisplayEntity.MIN_SIZE, ImageDisplayEntity.MAX_SIZE))
                                                .executes(ImageDisplayCommands::setSize)))))

                .then(Commands.literal("width")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("width", FloatArgumentType.floatArg(ImageDisplayEntity.MIN_SIZE, ImageDisplayEntity.MAX_SIZE))
                                        .executes(ImageDisplayCommands::scaleWidth))))

                .then(Commands.literal("height")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("height", FloatArgumentType.floatArg(ImageDisplayEntity.MIN_SIZE, ImageDisplayEntity.MAX_SIZE))
                                        .executes(ImageDisplayCommands::scaleHeight))))

                .then(Commands.literal("fit")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .executes(ImageDisplayCommands::fit)))

                .then(Commands.literal("emissive")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(context -> setFlag(context, ImageDisplayEntity.FLAG_EMISSIVE,
                                                "image_display.flag.emissive")))))

                .then(Commands.literal("doubleSided")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(context -> setFlag(context, ImageDisplayEntity.FLAG_DOUBLE_SIDED,
                                                "image_display.flag.double_sided")))))

                .then(Commands.literal("openUi")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(ImageDisplayCommands::setUiOpen))))

                .then(Commands.literal("animate")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .then(Commands.argument("fps", FloatArgumentType.floatArg(ImageDisplayEntity.MIN_FRAME_RATE, ImageDisplayEntity.MAX_FRAME_RATE))
                                                .executes(ImageDisplayCommands::setAnimateWithRate))
                                        .executes(ImageDisplayCommands::setAnimate))))

                .then(Commands.literal("billboard")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(BILLBOARD_MODES, builder))
                                        .executes(ImageDisplayCommands::setBillboard))))

                .then(Commands.literal("delete").requires(GAMEMASTER)
                        .then(Commands.argument("image", StringArgumentType.word())
                                .suggests(IMAGE_IDS)
                                .executes(ImageDisplayCommands::deleteImage)))

                .then(Commands.literal("rename").requires(GAMEMASTER)
                        .then(Commands.argument("image", StringArgumentType.word())
                                .suggests(IMAGE_IDS)
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(ImageDisplayCommands::renameImage)))));
    }

    private static int openGui(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = Objects.requireNonNull(context.getSource()).getPlayerOrException();
        ServerNetworking.sendOpenGui(player, ImagePayloads.MODE_LIBRARY, 0, 0);
        return 1;
    }

    private static int listImages(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageStore store = ImageStore.get(source.getServer());
        List<ImageMeta> images = store.list();

        source.sendSuccess(() -> Component.translatable("image_display.message.list_header",
                images.size(), ImageMeta.formatSize(store.totalBytes())), false);

        for (ImageMeta meta : images) {
            source.sendSystemMessage(Component.translatable("image_display.message.list_entry",
                            meta.name(), meta.format().extension().toUpperCase(Locale.ROOT), meta.width(), meta.height(),
                            ImageMeta.formatSize(meta.size()))
                    .append(" ")
                    .append(Component.translatable("image_display.message.list_id", meta.id())
                            .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                                    .withClickEvent(new ClickEvent.CopyToClipboard(meta.id()))
                                    .withHoverEvent(new HoverEvent.ShowText(
                                            Component.translatable("image_display.message.copy_id"))))));
        }

        return images.size();
    }

    private static int spawn(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageMeta meta = requireImage(source, Objects.requireNonNull(StringArgumentType.getString(context, "image")));
        ServerLevel level = source.getLevel();
        Vec3 pos = source.getPosition();

        ImageDisplayEntity entity = new ImageDisplayEntity(ModContent.IMAGE_DISPLAY_ENTITY, level);
        entity.applyImage(meta, 1.0F);
        entity.setPos(pos.x, pos.y, pos.z);
        // The picture's front faces whoever ran the command.
        entity.setYRot(source.getRotation().y + 180.0F);

        ServerPlayer player = source.getPlayer();

        if (player != null) {
            entity.setOwner(player.getUUID());
        }

        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.translatable("image_display.message.spawned", meta.name()), true);
        return 1;
    }

    private static int setImage(CommandContext<CommandSourceStack> context, @Nullable String id)
            throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageDisplayEntity entity = getTarget(context);
        ImageMeta meta = id == null ? null : requireImage(source, id);

        if (meta == null) {
            entity.setImageId(null);
        } else {
            // A new picture gets its own proportions at the width the entity already has.
            entity.applyImage(meta, entity.getImageWidth());
        }

        source.sendSuccess(() -> meta == null
                ? Component.translatable("image_display.message.cleared")
                : Component.translatable("image_display.message.bound", meta.name()), true);
        return 1;
    }

    private static int setSize(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ImageDisplayEntity entity = getTarget(context);
        entity.setSize(FloatArgumentType.getFloat(context, "width"), FloatArgumentType.getFloat(context, "height"));
        reportSize(Objects.requireNonNull(context.getSource()), entity);
        return 1;
    }

    private static int scaleWidth(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ImageDisplayEntity entity = getTarget(context);
        float width = FloatArgumentType.getFloat(context, "width");
        entity.setSize(width, width / aspectOf(Objects.requireNonNull(context.getSource()), entity));
        reportSize(Objects.requireNonNull(context.getSource()), entity);
        return 1;
    }

    private static int scaleHeight(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ImageDisplayEntity entity = getTarget(context);
        float height = FloatArgumentType.getFloat(context, "height");
        entity.setSize(height * aspectOf(Objects.requireNonNull(context.getSource()), entity), height);
        reportSize(Objects.requireNonNull(context.getSource()), entity);
        return 1;
    }

    private static int fit(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ImageDisplayEntity entity = getTarget(context);
        entity.fitTo(aspectOf(Objects.requireNonNull(context.getSource()), entity));
        reportSize(Objects.requireNonNull(context.getSource()), entity);
        return 1;
    }

    private static int setFlag(CommandContext<CommandSourceStack> context, byte flag, String flagKey)
            throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageDisplayEntity entity = getTarget(context);
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        entity.setFlag(flag, enabled);

        source.sendSuccess(() -> Component.translatable(
                enabled ? "image_display.message.flag_on" : "image_display.message.flag_off",
                Component.translatable(flagKey)), true);
        return 1;
    }

    private static int setUiOpen(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageDisplayEntity entity = getTarget(context);
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        entity.setUiOpen(enabled);

        source.sendSuccess(() -> Component.translatable(
                enabled ? "image_display.message.flag_on" : "image_display.message.flag_off",
                Component.translatable("image_display.flag.open_ui")), true);
        return 1;
    }

    private static int setAnimate(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return setFlag(context, ImageDisplayEntity.FLAG_ANIMATED, "image_display.flag.animated");
    }

    private static int setAnimateWithRate(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageDisplayEntity entity = getTarget(context);
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        float frameRate = FloatArgumentType.getFloat(context, "fps");
        entity.setFlag(ImageDisplayEntity.FLAG_ANIMATED, enabled);
        entity.setFrameRate(frameRate);

        source.sendSuccess(() -> Component.translatable(enabled ? "image_display.message.flag_on"
                : "image_display.message.flag_off", Component.translatable("image_display.flag.animated")), true);
        source.sendSuccess(() -> Component.translatable("image_display.message.frame_rate_set",
                String.format(Locale.ROOT, "%.1f", entity.getFrameRate())), true);
        return 1;
    }

    private static int setBillboard(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        ImageDisplayEntity entity = getTarget(context);
        String mode = Objects.requireNonNull(StringArgumentType.getString(context, "mode"));

        for (Display.BillboardConstraints constraint : Display.BillboardConstraints.values()) {
            if (constraint.getSerializedName().equals(mode)) {
                entity.setBillboard(constraint);
                source.sendSuccess(() -> Component.translatable("image_display.message.billboard_set",
                        Component.translatable("image_display.gui.billboard." + mode)), true);
                return 1;
            }
        }

        throw ERROR_UNKNOWN_BILLBOARD.create();
    }

    private static int deleteImage(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        String id = Objects.requireNonNull(StringArgumentType.getString(context, "image"));
        ImageMeta meta = requireImage(source, id);
        ImageStore.get(source.getServer()).remove(id);
        ServerNetworking.announceRemoved(source.getServer(), id);

        source.sendSuccess(() -> Component.translatable("image_display.message.deleted", meta.name()), true);
        return 1;
    }

    private static int renameImage(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        String id = Objects.requireNonNull(StringArgumentType.getString(context, "image"));
        requireImage(source, id);
        ImageMeta renamed = ImageStore.get(source.getServer()).rename(id,
                Objects.requireNonNull(StringArgumentType.getString(context, "name")));

        if (renamed == null) {
            throw ERROR_UNKNOWN_IMAGE.create();
        }

        source.sendSuccess(() -> Component.translatable("image_display.message.renamed", renamed.name()), true);
        ServerNetworking.announceLibrary(source.getServer());
        return 1;
    }

    private static ImageDisplayEntity getTarget(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        CommandSourceStack source = Objects.requireNonNull(context.getSource());
        Entity entity = EntityArgument.getEntity(context, "entity");

        if (!(entity instanceof ImageDisplayEntity image)) {
            throw ERROR_NOT_IMAGE_DISPLAY.create();
        }

        ServerPlayer player = source.getPlayer();

        if (player != null && !ServerNetworking.canEdit(player, image)) {
            throw ERROR_NO_PERMISSION.create();
        }

        return image;
    }

    private static ImageMeta requireImage(CommandSourceStack source, String id) throws CommandSyntaxException {
        ImageMeta meta = ImageStore.get(source.getServer()).get(id);

        if (meta == null) {
            throw ERROR_UNKNOWN_IMAGE.create();
        }

        return meta;
    }

    /** The picture's own proportions, or the entity's current ones when the picture is gone. */
    private static float aspectOf(CommandSourceStack source, ImageDisplayEntity entity) {
        ImageMeta meta = ImageStore.get(source.getServer()).get(Objects.requireNonNull(entity.getImageId()));
        return meta != null ? meta.aspect() : entity.getImageWidth() / entity.getImageHeight();
    }

    private static void reportSize(CommandSourceStack source, ImageDisplayEntity entity) {
        source.sendSuccess(() -> Component.translatable("image_display.message.size_set",
                String.format(Locale.ROOT, "%.2f", entity.getImageWidth()),
                String.format(Locale.ROOT, "%.2f", entity.getImageHeight())), true);
    }
}
