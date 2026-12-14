package shizuku.image_display.client.gui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.ModContent;
import shizuku.image_display.client.ClientImageCache;
import shizuku.image_display.entity.ImageDisplayEntity;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.image.ImageStore;
import shizuku.image_display.network.ImagePayloads;

/**
 * The picture screen of the mod: the library list on the left and, on the right, either the
 * library tools, the settings of an image display entity or the binding of the item in a slot.
 *
 * <p>All three modes share one list implementation. Nothing here talks to the world directly:
 * every change is a packet, and the server's answer arrives through {@link ClientImageCache}.
 */
@NullMarked
public class ImageDisplayScreen extends Screen {

    private static final int MODE_ENTITY = ImagePayloads.MODE_ENTITY;
    private static final int MODE_ITEM = ImagePayloads.MODE_ITEM;

    private static final int MARGIN = 8;
    private static final int TITLE_HEIGHT = 18;
    private static final int STATUS_HEIGHT = 11;
    private static final int FOOTER_HEIGHT = 26;
    private static final int MAX_PANEL_WIDTH = 440;
    private static final int MAX_PANEL_HEIGHT = 240;
    private static final int ENTRY_HEIGHT = 36;
    private static final int THUMBNAIL = 32;
    private static final int MIN_PREVIEW = 24;
    private static final int BUTTON_GAP = 4;
    private static final int ROW_GAP = 2;
    private static final int MIN_BOX_WIDTH = 32;
    private static final int MAX_BOX_WIDTH = 64;
    /** How long an imported picture stays selected while the server has not confirmed it. */
    private static final int UPLOAD_TIMEOUT_TICKS = 100;

    private final int mode;
    private final int entityId;
    private final int slot;

    /** The entity being edited; looked up again every tick because entities can be replaced. */
    private @Nullable ImageDisplayEntity entity;
    private @Nullable String selectedId;
    /** The picture that was just sent to the server and is not in the library list yet. */
    private @Nullable String pendingUploadId;
    /** Ticks waited for the server to accept the pending upload. */
    private int pendingTicks;
    /** The pictures the list was last built from, to tell a real list change from a texture change. */
    private final List<ImageMeta> listedMetas = new ArrayList<>();
    private int revision = -1;

    private boolean canManage;
    private boolean lockAspect = true;
    private boolean emissive;
    private boolean doubleSided;
    private boolean animated;
    // Named apart from Screen.width / Screen.height, which these would otherwise shadow.
    private float imageWidth = 1.0F;
    private float imageHeight = 1.0F;
    private float frameRate = ImageDisplayEntity.DEFAULT_FRAME_RATE;
    private Display.BillboardConstraints billboard = Display.BillboardConstraints.FIXED;

    private @Nullable ImageList list;
    private @Nullable EditBox widthBox;
    private @Nullable EditBox heightBox;
    private @Nullable EditBox frameRateBox;
    private @Nullable Button renameButton;
    private @Nullable Button deleteButton;
    private @Nullable Button applyButton;
    /** True while the code itself writes into the boxes, so their responders do not feed back. */
    private boolean syncingFields;

    private @Nullable Component status;
    private int statusColor;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int listX;
    private int listY;
    private int listWidth;
    private int listHeight;
    private int rightX;
    private int rightY;
    private int rightWidth;
    private int rightHeight;
    private int previewX;
    private int previewY;
    private int previewWidth;
    private int previewHeight;
    private int widthLabelX = -1;
    private int widthLabelY;
    private int heightLabelX = -1;
    private int heightLabelY;
    private int frameRateLabelX = -1;
    private int frameRateLabelY;

    /**
     * @param mode     one of the {@code MODE_*} constants of {@link ImagePayloads}
     * @param entityId the entity to edit in entity mode
     * @param slot     the inventory slot of the item to bind in item mode
     */
    public ImageDisplayScreen(int mode, int entityId, int slot) {
        super(titleFor(mode));
        this.mode = mode;
        this.entityId = entityId;
        this.slot = slot;

        Minecraft client = Minecraft.getInstance();

        if (mode == MODE_ENTITY) {
            Entity found = client.level == null ? null : client.level.getEntity(entityId);

            if (found instanceof ImageDisplayEntity image) {
                this.entity = image;
                this.selectedId = image.getImageId().isEmpty() ? null : image.getImageId();
                this.imageWidth = image.getImageWidth();
                this.imageHeight = image.getImageHeight();
                this.frameRate = image.getFrameRate();
                this.emissive = image.isEmissive();
                this.doubleSided = image.isDoubleSided();
                this.animated = image.isAnimated();
                this.billboard = image.getBillboard();
            }
        } else if (mode == MODE_ITEM) {
            LocalPlayer player = client.player;

            if (player != null) {
                String bound = player.getInventory().getItem(slot).get(ModContent.IMAGE_ID);

                if (bound != null && !bound.isEmpty()) {
                    this.selectedId = bound;
                }
            }
        }

        // The cached list may be stale, for example when another player uploaded a picture.
        if (client.getConnection() != null) {
            ClientPlayNetworking.send(new ImagePayloads.RequestImageList());
        }
    }

    private static Component titleFor(int mode) {
        String key = switch (mode) {
            case MODE_ENTITY -> "image_display.gui.title.entity";
            case MODE_ITEM -> "image_display.gui.title.item";
            default -> "image_display.gui.title.library";
        };

        return Component.translatable(key);
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        this.panelWidth = Math.min(this.width - 2 * MARGIN, MAX_PANEL_WIDTH);
        this.panelHeight = Math.min(this.height - 2 * MARGIN, MAX_PANEL_HEIGHT);
        this.panelX = (this.width - this.panelWidth) / 2;
        this.panelY = (this.height - this.panelHeight) / 2;

        this.listX = this.panelX + MARGIN;
        this.listY = this.panelY + TITLE_HEIGHT;
        this.listWidth = (this.panelWidth - 3 * MARGIN) / 2;
        this.listHeight = this.panelHeight - TITLE_HEIGHT - STATUS_HEIGHT - FOOTER_HEIGHT;
        this.rightX = this.listX + this.listWidth + MARGIN;
        this.rightY = this.listY;
        this.rightWidth = this.panelWidth - 3 * MARGIN - this.listWidth;
        this.rightHeight = this.listHeight;

        // Widgets are rebuilt on resize, so nothing from the previous layout may linger.
        this.list = null;
        this.widthBox = null;
        this.heightBox = null;
        this.frameRateBox = null;
        this.renameButton = null;
        this.deleteButton = null;
        this.applyButton = null;
        this.widthLabelX = -1;
        this.heightLabelX = -1;
        this.frameRateLabelX = -1;

        this.canManage = this.playerCanManage();

        this.list = new ImageList(this.minecraft, this.listWidth, this.listHeight, this.listY);
        this.list.updateSizeAndPosition(this.listWidth, this.listHeight, this.listX, this.listY);
        this.addRenderableWidget(this.list);

        // The widget is new and empty, so it is filled no matter what the library did since the
        // last time: coming back from a prompt re-initialises the screen without any change.
        this.fillList(Objects.requireNonNull(ClientImageCache.list()));
        this.revision = ClientImageCache.revision();

        switch (this.mode) {
            case MODE_ENTITY -> this.initEntityPanel();
            case MODE_ITEM -> this.initItemPanel();
            default -> this.initLibraryPanel();
        }

        this.updateButtons();
    }

    private void initLibraryPanel() {
        this.initPreviewPanel();

        if (this.canManage) {
            this.addFooterButton("image_display.gui.button.import", 0, 4, button -> this.openImport());
            this.renameButton = this.addFooterButton("image_display.gui.button.rename", 1, 4,
                    button -> this.openRename());
            this.deleteButton = this.addFooterButton("image_display.gui.button.delete", 2, 4,
                    button -> this.openDelete());
            this.addFooterButton("image_display.gui.button.done", 3, 4, button -> this.onClose());
        } else {
            this.addFooterButton("image_display.gui.button.done", 0, 1, button -> this.onClose());
        }
    }

    private void initItemPanel() {
        this.initPreviewPanel();
        this.applyButton = this.addFooterButton("image_display.gui.button.apply", 0, 3, button -> this.apply());
        this.addFooterButton("image_display.gui.button.clear", 1, 3, button -> this.clear());
        this.addFooterButton("image_display.gui.button.cancel", 2, 3, button -> this.onClose());
    }

    /** The preview with the three detail lines under it, shared by the library and item modes. */
    private void initPreviewPanel() {
        this.previewX = this.rightX;
        this.previewY = this.rightY;
        this.previewWidth = this.rightWidth;
        this.previewHeight = Math.max(MIN_PREVIEW, this.rightHeight - 3 * 10 - 6);
    }

    @SuppressWarnings("null")
    private void initEntityPanel() {
        int x = this.rightX;
        int y = this.rightY;

        // The labels differ in width per language, so the rows are laid out from the measured text
        // and fall back to one widget per row when the panel is too narrow for two.
        int widthLabel = this.labelWidth("image_display.gui.field.width");
        int heightLabel = this.labelWidth("image_display.gui.field.height");
        int half = (this.rightWidth - widthLabel - heightLabel - 6) / 2;
        int boxWidth = Math.max(MIN_BOX_WIDTH, Math.min(MAX_BOX_WIDTH, half));

        this.widthLabelX = x;
        this.widthLabelY = y + 6;
        EditBox widthBox = this.numberBox(x + widthLabel, y, boxWidth, "image_display.gui.field.width");
        this.widthBox = widthBox;
        EditBox heightBox;

        if (half >= MIN_BOX_WIDTH) {
            int second = x + widthLabel + boxWidth + 6;
            this.heightLabelX = second;
            this.heightLabelY = y + 6;
            heightBox = this.numberBox(second + heightLabel, y, boxWidth, "image_display.gui.field.height");
        } else {
            boxWidth = Math.min(MAX_BOX_WIDTH, this.rightWidth - Math.max(widthLabel, heightLabel));
            widthBox.setWidth(boxWidth);
            y += 20 + ROW_GAP;
            this.heightLabelX = x;
            this.heightLabelY = y + 6;
            heightBox = this.numberBox(x + heightLabel, y, boxWidth, "image_display.gui.field.height");
        }
        this.heightBox = heightBox;

        y += 20 + ROW_GAP;

        Checkbox lock = this.checkbox("image_display.gui.field.lock_aspect", x, y, this.lockAspect, value -> {
            this.lockAspect = value;
            this.refitToSelection();
        });
        y += lock.getHeight() + ROW_GAP;

        Checkbox emissiveBox = this.checkbox("image_display.gui.toggle.emissive", x, y, this.emissive,
                value -> this.emissive = value);
        Checkbox doubleSidedBox = this.checkbox("image_display.gui.toggle.double_sided", x, y, this.doubleSided,
                value -> this.doubleSided = value);
        y = this.placePair(emissiveBox, doubleSidedBox, y);

        Checkbox animatedBox = this.checkbox("image_display.gui.toggle.animated", x, y, this.animated, value -> {
            this.animated = value;
            this.updateButtons();
        });

        int frameLabel = this.labelWidth("image_display.gui.field.frame_rate");
        int frameX = x + animatedBox.getWidth() + 8;

        if (frameX + frameLabel + boxWidth > x + this.rightWidth) {
            y += animatedBox.getHeight() + ROW_GAP;
            frameX = x;
        }

        this.frameRateLabelX = frameX;
        this.frameRateLabelY = y + 6;
        this.frameRateBox = this.numberBox(frameX + frameLabel, y, boxWidth, "image_display.gui.field.frame_rate");
        y += 20 + ROW_GAP;

        this.addRenderableWidget(CycleButton.<Display.BillboardConstraints>builder(
                        value -> Component.translatable("image_display.gui.billboard." + value.getSerializedName()),
                        this.billboard)
                .withValues(Display.BillboardConstraints.values())
                .create(x, y, this.rightWidth, 20, Component.translatable("image_display.gui.field.billboard"),
                        (button, value) -> this.billboard = Objects.requireNonNull(value)));
        y += 20;

        widthBox.setResponder(text -> this.onWidthEdited(Objects.requireNonNull(text)));
        heightBox.setResponder(text -> this.onHeightEdited(Objects.requireNonNull(text)));
        this.syncFields();

        // The settings take whatever height they need; the preview gets the rest.
        this.previewX = x;
        this.previewY = y + 2;
        this.previewWidth = this.rightWidth;
        this.previewHeight = Math.max(0, this.rightY + this.rightHeight - this.previewY);

        this.applyButton = this.addFooterButton("image_display.gui.button.apply", 0, 3, button -> this.apply());
        this.addFooterButton("image_display.gui.button.clear", 1, 3, button -> this.clear());
        this.addFooterButton("image_display.gui.button.cancel", 2, 3, button -> this.onClose());
    }

    /** Puts two toggles on one row when both fit, otherwise on two rows; returns the next row's y. */
    private int placePair(Checkbox first, Checkbox second, int y) {
        if (first.getWidth() + 6 + second.getWidth() <= this.rightWidth) {
            second.setX(first.getX() + first.getWidth() + 6);
            return y + first.getHeight() + ROW_GAP;
        }

        int next = y + first.getHeight() + ROW_GAP;
        second.setX(this.rightX);
        second.setY(next);
        return next + second.getHeight() + ROW_GAP;
    }

    private int labelWidth(String key) {
        return this.font.width(Component.translatable(key)) + 4;
    }

    private Checkbox checkbox(String key, int x, int y, boolean selected, Consumer<Boolean> onChange) {
        return this.addRenderableWidget(Checkbox.builder(Component.translatable(key), this.font)
                .pos(x, y)
                .maxWidth(this.rightWidth)
                .selected(selected)
                .onValueChange((box, value) -> onChange.accept(value))
                .build());
    }

    /** An edit box that only accepts what a decimal number is made of. */
    private EditBox numberBox(int x, int y, int width, String narrationKey) {
        EditBox box = new EditBox(this.font, x, y, width, 20, Component.translatable(narrationKey)) {
            @Override
            public void insertText(String input) {
                StringBuilder filtered = new StringBuilder(input.length());

                for (int i = 0; i < input.length(); i++) {
                    char c = input.charAt(i);

                    if ((c >= '0' && c <= '9') || c == '.' || c == '-') {
                        filtered.append(c);
                    }
                }

                super.insertText(Objects.requireNonNull(filtered.toString()));
            }
        };

        box.setMaxLength(12);
        return this.addRenderableWidget(box);
    }

    private Button addFooterButton(String key, int index, int count, Consumer<Button> onPress) {
        int total = this.panelWidth - 2 * MARGIN;
        int buttonWidth = (total - (count - 1) * BUTTON_GAP) / count;
        int x = this.panelX + MARGIN + index * (buttonWidth + BUTTON_GAP);
        int y = this.panelY + this.panelHeight - FOOTER_HEIGHT + 3;

        return this.addRenderableWidget(Button.builder(Component.translatable(key), onPress::accept)
                .bounds(x, y, buttonWidth, Button.DEFAULT_HEIGHT)
                .build());
    }

    // ------------------------------------------------------------------ state

    @Override
    public void tick() {
        super.tick();

        if (this.mode == MODE_ENTITY) {
            // While the world is being left the client closes the screen itself.
            if (this.minecraft.level == null) {
                return;
            }

            Entity found = this.minecraft.level.getEntity(this.entityId);

            if (!(found instanceof ImageDisplayEntity image)) {
                this.onClose();
                return;
            }

            this.entity = image;
        }

        this.refreshList();
        this.checkPendingUpload();
        this.updateButtons();
    }

    /** Keeps a freshly imported picture selected until the server confirms it, but not forever. */
    private void checkPendingUpload() {
        if (this.pendingUploadId == null) {
            return;
        }

        if (this.isListed(this.pendingUploadId)) {
            this.pendingUploadId = null;
        } else if (++this.pendingTicks > UPLOAD_TIMEOUT_TICKS) {
            // The server refused it; its own message tells the player why.
            this.pendingUploadId = null;
            this.selectedId = null;
        }
    }

    /** Rebuilds the list when the library changed; textures alone are drawn live by the entries. */
    private void refreshList() {
        int revision = ClientImageCache.revision();

        if (revision != this.revision) {
            this.revision = revision;
            List<ImageMeta> images = ClientImageCache.list();

            // The same pictures in a different order, or with a new name, need new entries too.
            if (!images.equals(this.listedMetas)) {
                this.fillList(images);
            }
        }

        this.dropUnknownSelection();
    }

    /** Puts the given pictures into the list widget, replacing the ones it was built from. */
    private void fillList(List<ImageMeta> images) {
        this.listedMetas.clear();
        this.listedMetas.addAll(images);

        if (this.list != null) {
            this.list.rebuild(images, this.selectedId);
        }
    }

    private boolean isListed(String id) {
        for (ImageMeta meta : this.listedMetas) {
            if (meta.id().equals(id)) {
                return true;
            }
        }

        return false;
    }

    private void onSelectionChanged(@Nullable ImageMeta meta) {
        String id = meta == null ? null : meta.id();

        if (Objects.equals(id, this.selectedId)) {
            return;
        }

        // A picture that was just uploaded stays selected until the server has answered.
        if (id == null && this.selectedId != null && this.selectedId.equals(this.pendingUploadId)) {
            return;
        }

        this.selectedId = id;
        this.refitToSelection();
        this.updateButtons();
    }

    /** Forgets a selection the library does not contain, such as a picture that was deleted. */
    private void dropUnknownSelection() {
        String selectedId = this.selectedId;

        if (selectedId != null && !selectedId.equals(this.pendingUploadId) && !this.isListed(selectedId)) {
            this.selectedId = null;
        }
    }

    private void updateButtons() {
        boolean hasSelection = this.selectedId != null;

        if (this.renameButton != null) {
            this.renameButton.active = hasSelection;
        }

        if (this.deleteButton != null) {
            this.deleteButton.active = hasSelection;
        }

        if (this.applyButton != null) {
            // Binding an item needs a picture; an entity simply loses its picture without one.
            this.applyButton.active = this.mode != MODE_ITEM || hasSelection;
        }

        if (this.frameRateBox != null) {
            this.frameRateBox.setEditable(this.animated);
        }
    }

    private void setStatus(Component message, int color) {
        this.status = message;
        this.statusColor = color;
    }

    private @Nullable ImageMeta selectedMeta() {
        return this.selectedId == null ? null : ClientImageCache.meta(this.selectedId);
    }

    private boolean playerCanManage() {
        LocalPlayer player = this.minecraft.player;
        return player != null && player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    // ------------------------------------------------------------------ size fields

    private void syncFields() {
        this.syncingFields = true;

        if (this.widthBox != null) {
            this.widthBox.setValue(format(this.imageWidth));
        }

        if (this.heightBox != null) {
            this.heightBox.setValue(format(this.imageHeight));
        }

        if (this.frameRateBox != null) {
            this.frameRateBox.setValue(format(this.frameRate));
        }

        this.syncingFields = false;
    }

    private void onWidthEdited(String text) {
        if (this.syncingFields) {
            return;
        }

        Float value = parse(text);

        if (value == null) {
            return;
        }

        this.imageWidth = value;
        ImageMeta meta = this.selectedMeta();

        if (this.lockAspect && meta != null) {
            this.imageHeight = value / Math.max(meta.aspect(), 0.001F);
            this.setFieldSilently(this.heightBox, this.imageHeight);
        }
    }

    private void onHeightEdited(String text) {
        if (this.syncingFields) {
            return;
        }

        Float value = parse(text);

        if (value == null) {
            return;
        }

        this.imageHeight = value;
        ImageMeta meta = this.selectedMeta();

        if (this.lockAspect && meta != null) {
            this.imageWidth = value * Math.max(meta.aspect(), 0.001F);
            this.setFieldSilently(this.widthBox, this.imageWidth);
        }
    }

    /** Gives the selected picture its proportions while keeping the current width. */
    private void refitToSelection() {
        ImageMeta meta = this.selectedMeta();

        if (!this.lockAspect || meta == null) {
            return;
        }

        this.imageHeight = this.imageWidth / Math.max(meta.aspect(), 0.001F);
        this.setFieldSilently(this.heightBox, this.imageHeight);
    }

    private void setFieldSilently(@Nullable EditBox box, float value) {
        if (box == null) {
            return;
        }

        this.syncingFields = true;
        box.setValue(format(value));
        this.syncingFields = false;
    }

    private static @Nullable Float parse(String text) {
        try {
            float value = Float.parseFloat(text.trim());
            return Float.isFinite(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Formats a size with at most three decimals, without trailing zeros. */
    private static String format(float value) {
        String text = String.format(Locale.ROOT, "%.3f", value);

        if (text.contains(".")) {
            int end = text.length();

            while (end > 0 && text.charAt(end - 1) == '0') {
                end--;
            }

            if (end > 0 && text.charAt(end - 1) == '.') {
                end--;
            }

            text = text.substring(0, end);
        }

        return text.isEmpty() || text.equals("-0") ? "0" : text;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float readBox(@Nullable EditBox box, float fallback) {
        Float value = box == null ? null : parse(box.getValue());
        return value == null ? fallback : value;
    }

    // ------------------------------------------------------------------ actions

    private void apply() {
        if (this.mode == MODE_ENTITY) {
            this.applyEntity();
        } else if (this.mode == MODE_ITEM) {
            if (this.selectedId != null) {
                ClientPlayNetworking.send(new ImagePayloads.BindItem(this.slot, this.selectedId));
            }

            this.onClose();
        }
    }

    private void applyEntity() {
        ImageDisplayEntity target = this.entity;

        if (target == null) {
            this.onClose();
            return;
        }

        // A box that does not hold a number keeps the value the entity already has.
        float width = clamp(readBox(this.widthBox, target.getImageWidth()), ImageDisplayEntity.MIN_SIZE,
                ImageDisplayEntity.MAX_SIZE);
        float height = clamp(readBox(this.heightBox, target.getImageHeight()), ImageDisplayEntity.MIN_SIZE,
                ImageDisplayEntity.MAX_SIZE);
        float frameRate = clamp(readBox(this.frameRateBox, target.getFrameRate()),
                ImageDisplayEntity.MIN_FRAME_RATE, ImageDisplayEntity.MAX_FRAME_RATE);

        byte flags = 0;

        if (this.emissive) {
            flags |= ImageDisplayEntity.FLAG_EMISSIVE;
        }

        if (this.doubleSided) {
            flags |= ImageDisplayEntity.FLAG_DOUBLE_SIDED;
        }

        if (this.animated) {
            flags |= ImageDisplayEntity.FLAG_ANIMATED;
        }

        ClientPlayNetworking.send(new ImagePayloads.UpdateEntity(this.entityId,
                this.selectedId == null ? "" : this.selectedId, width, height, flags, (byte) this.billboard.ordinal(),
                frameRate));
        this.onClose();
    }

    private void clear() {
        if (this.mode == MODE_ENTITY) {
            ImageDisplayEntity target = this.entity;

            if (target == null) {
                this.onClose();
                return;
            }

            // Only the picture goes; the size, the flags and the facing stay as the entity has them.
            ClientPlayNetworking.send(new ImagePayloads.UpdateEntity(this.entityId, "", target.getImageWidth(),
                    target.getImageHeight(), target.getFlags(), (byte) target.getBillboard().ordinal(),
                    target.getFrameRate()));
        } else if (this.mode == MODE_ITEM) {
            ClientPlayNetworking.send(new ImagePayloads.BindItem(this.slot, ""));
        }

        this.onClose();
    }

    private void openImport() {
        this.minecraft.gui.setScreen(new FilePickerScreen(this, path -> this.importFile(Objects.requireNonNull(path))));
    }

    private void importFile(Path path) {
        try {
            if (Files.size(path) > ImageStore.MAX_IMAGE_BYTES) {
                this.setStatus(Component.translatable("image_display.gui.status.too_large",
                        ImageMeta.formatSize(ImageStore.MAX_IMAGE_BYTES)), ImageGui.COLOR_ERROR);
                return;
            }

            byte[] bytes = Files.readAllBytes(path);

            if (bytes.length > ImageStore.MAX_IMAGE_BYTES) {
                this.setStatus(Component.translatable("image_display.gui.status.too_large",
                        ImageMeta.formatSize(ImageStore.MAX_IMAGE_BYTES)), ImageGui.COLOR_ERROR);
                return;
            }

            // The client picks the id so that it can show the decoded picture right away.
            String id = Objects.requireNonNull(UUID.randomUUID().toString());

            if (!ClientImageCache.put(id, bytes)) {
                this.setStatus(Component.translatable("image_display.gui.status.undecodable"), ImageGui.COLOR_ERROR);
                return;
            }

            String name = ImageMeta.sanitizeName(fileNameWithoutExtension(
                    Objects.requireNonNull(Objects.requireNonNull(path.getFileName()).toString())));
            ClientPlayNetworking.send(new ImagePayloads.UploadImage(id, name, bytes));
            this.selectedId = id;
            this.pendingUploadId = id;
            this.pendingTicks = 0;
            this.setStatus(Component.translatable("image_display.gui.status.uploading", name), ImageGui.COLOR_DIM);
        } catch (IOException | SecurityException e) {
            this.setStatus(Component.translatable("image_display.gui.status.read_failed",
                    e.getMessage() == null ? path.toString() : e.getMessage()), ImageGui.COLOR_ERROR);
        }
    }

    private static String fileNameWithoutExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? Objects.requireNonNull(fileName.substring(0, dot)) : fileName;
    }

    private void openRename() {
        ImageMeta meta = this.selectedMeta();

        if (meta != null) {
            this.minecraft.gui.setScreen(new RenameScreen(this, meta));
        }
    }

    private void openDelete() {
        ImageMeta meta = this.selectedMeta();

        if (meta == null) {
            return;
        }

        this.minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                ClientPlayNetworking.send(new ImagePayloads.DeleteImage(meta.id()));
                this.selectedId = null;
                this.setStatus(Component.translatable("image_display.gui.status.deleting", meta.name()),
                        ImageGui.COLOR_DIM);
            }

            this.minecraft.gui.setScreen(this);
        }, Component.translatable("image_display.gui.delete.title"),
                Component.translatable("image_display.gui.delete.message", meta.name())));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractBackground(graphics, mouseX, mouseY, a);

        ImageGui.panel(graphics, this.panelX, this.panelY, this.panelWidth, this.panelHeight);
        graphics.centeredText(this.font, this.title, this.width / 2, this.panelY + 5, ImageGui.COLOR_TEXT);

        ImageMeta meta = this.selectedMeta();

        if (this.previewWidth > 0 && this.previewHeight >= MIN_PREVIEW) {
            ImageGui.box(graphics, this.previewX, this.previewY, this.previewWidth, this.previewHeight);

            if (meta == null) {
                graphics.centeredText(this.font, Component.translatable("image_display.gui.preview.empty"),
                        this.previewX + this.previewWidth / 2,
                        this.previewY + (this.previewHeight - this.font.lineHeight) / 2, ImageGui.COLOR_DIM);
            } else {
                ImageGui.drawPicture(graphics, this.font, meta, this.previewX + 2, this.previewY + 2,
                        this.previewWidth - 4, this.previewHeight - 4);
            }
        }

        if (this.mode == MODE_ENTITY) {
            this.drawFieldLabels(graphics);
        } else {
            this.drawDetails(graphics, meta);
        }

        Component status = this.status;
        if (status != null) {
            int y = this.panelY + this.panelHeight - FOOTER_HEIGHT - STATUS_HEIGHT + 1;
            graphics.text(this.font, ImageGui.truncate(this.font, Objects.requireNonNull(status.getString()),
                    this.panelWidth - 2 * MARGIN),
                    this.panelX + MARGIN, y, this.statusColor);
        }
    }

    private void drawFieldLabels(GuiGraphicsExtractor graphics) {
        if (this.widthLabelX >= 0) {
            graphics.text(this.font, Component.translatable("image_display.gui.field.width"), this.widthLabelX,
                    this.widthLabelY, ImageGui.COLOR_TEXT);
        }

        if (this.heightLabelX >= 0) {
            graphics.text(this.font, Component.translatable("image_display.gui.field.height"), this.heightLabelX,
                    this.heightLabelY, ImageGui.COLOR_TEXT);
        }

        if (this.frameRateLabelX >= 0) {
            graphics.text(this.font, Component.translatable("image_display.gui.field.frame_rate"),
                    this.frameRateLabelX, this.frameRateLabelY,
                    this.animated ? ImageGui.COLOR_TEXT : ImageGui.COLOR_DIM);
        }
    }

    private void drawDetails(GuiGraphicsExtractor graphics, @Nullable ImageMeta meta) {
        if (meta == null) {
            return;
        }

        int x = this.previewX;
        int y = this.previewY + this.previewHeight + 4;
        int width = this.rightWidth;
        graphics.text(this.font, ImageGui.truncate(this.font, meta.name(), width), x, y, ImageGui.COLOR_TEXT);
        graphics.text(this.font, ImageGui.truncate(this.font, ImageGui.summary(meta).getString(), width), x, y + 10,
                ImageGui.COLOR_DIM);
        graphics.text(this.font, ImageGui.truncate(this.font, "ID: " + meta.id(), width), x, y + 20, ImageGui.COLOR_DIM);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);

        // Drawn after the list, which would otherwise cover the hint with its own background.
        if (this.listedMetas.isEmpty()) {
            graphics.centeredText(this.font, Component.translatable("image_display.gui.library.empty"),
                    this.listX + this.listWidth / 2, this.listY + this.listHeight / 2 - 4, ImageGui.COLOR_DIM);
        }
    }

    @Override
    public boolean isPauseScreen() {
        // The server keeps running while pictures are imported.
        return false;
    }

    // ------------------------------------------------------------------ list

    private final class ImageList extends ObjectSelectionList<ImageEntry> {

        ImageList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, ENTRY_HEIGHT);
        }

        @Override
        public int getRowWidth() {
            // Vanilla rows are a fixed 220 wide; keep them inside the panel and leave room for the
            // scrollbar instead.
            return this.width - 14;
        }

        @Override
        public void setSelected(@Nullable ImageEntry entry) {
            super.setSelected(entry);
            ImageDisplayScreen.this.onSelectionChanged(entry == null ? null : entry.meta);
        }

        void rebuild(List<ImageMeta> images, @Nullable String selectedId) {
            double scroll = this.scrollAmount();
            this.clearEntries();
            ImageEntry match = null;

            for (ImageMeta meta : images) {
                ImageEntry entry = new ImageEntry(ImageDisplayScreen.this, Objects.requireNonNull(meta));
                this.addEntry(entry);

                if (meta.id().equals(selectedId)) {
                    match = entry;
                }
            }

            this.setSelected(match);
            // Selecting scrolls the entry into view, which would undo the player's own scrolling.
            this.setScrollAmount(scroll);
        }
    }

    private static final class ImageEntry extends ObjectSelectionList.Entry<ImageEntry> {

        private final ImageDisplayScreen screen;
        private final ImageMeta meta;

        ImageEntry(ImageDisplayScreen screen, ImageMeta meta) {
            this.screen = screen;
            this.meta = meta;
        }

        @Override
        public Component getNarration() {
            return Component.literal(this.meta.name());
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
            int x = this.getContentX();
            int y = this.getContentY();
            ImageGui.drawPicture(graphics, this.screen.font, this.meta, x, y, THUMBNAIL, THUMBNAIL);

            int textX = x + THUMBNAIL + 4;
            int textWidth = this.getContentWidth() - THUMBNAIL - 6;
            String pixels = this.meta.format().extension().toUpperCase(Locale.ROOT) + " " + this.meta.width() + "×"
                    + this.meta.height();
            graphics.text(this.screen.font, ImageGui.truncate(this.screen.font, this.meta.name(), textWidth), textX, y + 1,
                    ImageGui.COLOR_TEXT);
            graphics.text(this.screen.font, ImageGui.truncate(this.screen.font, pixels, textWidth), textX, y + 12,
                    ImageGui.COLOR_DIM);
            graphics.text(this.screen.font, ImageGui.truncate(this.screen.font, ImageMeta.formatSize(this.meta.size()),
                    textWidth), textX, y + 23, ImageGui.COLOR_DIM);

            if (hovered) {
                graphics.setTooltipForNextFrame(Component.literal(this.meta.describe()), mouseX, mouseY);
            }
        }
    }

    // ------------------------------------------------------------------ rename prompt

    /** Asks for a new name and returns to the library screen; no extra dependency is needed. */
    private static final class RenameScreen extends Screen {

        private final ImageDisplayScreen parent;
        private final String imageId;
        private final String originalName;
        private @Nullable EditBox nameBox;
        private int boxX;
        private int boxY;
        private int boxWidth;

        RenameScreen(ImageDisplayScreen parent, ImageMeta meta) {
            super(Component.translatable("image_display.gui.rename.title"));
            this.parent = parent;
            this.imageId = meta.id();
            this.originalName = meta.name();
        }

        @Override
        protected void init() {
            this.boxWidth = Math.min(this.width - 2 * MARGIN, 260);
            this.boxX = (this.width - this.boxWidth) / 2;
            this.boxY = this.height / 2 - 10;

            EditBox nameBox = new EditBox(this.font, this.boxX, this.boxY, this.boxWidth, 20,
                    Component.translatable("image_display.gui.rename.hint"));
            this.nameBox = nameBox;
            nameBox.setMaxLength(64);
            nameBox.setValue(this.originalName);
            this.addRenderableWidget(nameBox);
            this.setInitialFocus(nameBox);

            int buttonWidth = (this.boxWidth - BUTTON_GAP) / 2;
            this.addRenderableWidget(Button.builder(Component.translatable("image_display.gui.button.confirm"),
                            button -> this.confirm())
                    .bounds(this.boxX, this.boxY + 26, buttonWidth, Button.DEFAULT_HEIGHT)
                    .build());
            this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose())
                    .bounds(this.boxX + buttonWidth + BUTTON_GAP, this.boxY + 26, this.boxWidth - buttonWidth - BUTTON_GAP,
                            Button.DEFAULT_HEIGHT)
                    .build());
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (event.isConfirmation()) {
                this.confirm();
                return true;
            }

            return super.keyPressed(event);
        }

        private void confirm() {
            String name = ImageMeta.sanitizeName(this.nameBox == null ? this.originalName : this.nameBox.getValue());

            if (!name.equals(this.originalName)) {
                ClientPlayNetworking.send(new ImagePayloads.RenameImage(this.imageId, name));
                this.parent.setStatus(Component.translatable("image_display.gui.status.renaming", name),
                        ImageGui.COLOR_DIM);
            }

            this.minecraft.gui.setScreen(this.parent);
        }

        @Override
        public void onClose() {
            this.minecraft.gui.setScreen(this.parent);
        }

        @Override
        public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
            super.extractBackground(graphics, mouseX, mouseY, a);
            ImageGui.panel(graphics, this.boxX - MARGIN, this.boxY - 30, this.boxWidth + 2 * MARGIN, 84);
            graphics.centeredText(this.font, this.title, this.width / 2, this.boxY - 22, ImageGui.COLOR_TEXT);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
