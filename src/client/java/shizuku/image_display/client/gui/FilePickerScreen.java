package shizuku.image_display.client.gui;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.image.ImageMeta;

/**
 * A small file browser that runs inside the game, so the mod needs no native dialogs.
 *
 * <p>It only ever lists directories and reads the file the player picks; nothing is written.
 */
@NullMarked
public class FilePickerScreen extends Screen {

    private static final Set<String> EXTENSIONS = Objects.requireNonNull(
            Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp"));

    private static final int MARGIN = 8;
    private static final int TITLE_HEIGHT = 18;
    private static final int PATH_HEIGHT = 13;
    private static final int DRIVE_ROW_HEIGHT = 22;
    private static final int FOOTER_HEIGHT = 26;
    private static final int MAX_PANEL_WIDTH = 440;
    private static final int MAX_PANEL_HEIGHT = 240;
    private static final int ENTRY_HEIGHT = 18;
    private static final int BUTTON_GAP = 4;
    private static final int MAX_DRIVE_WIDTH = 60;

    /** Where the player was last browsing, so the next import starts in the same folder. */
    private static @Nullable Path lastDirectory;

    private final Screen parent;
    private final Consumer<Path> callback;

    private Path directory;
    /** The highlighted entry: a folder or a file. Only a file can be confirmed. */
    private @Nullable Item selected;
    /** The reason the current directory could not be listed, or {@code null} when it was. */
    private @Nullable Component error;

    private @Nullable FileList list;
    private @Nullable Button upButton;
    private @Nullable Button selectButton;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int pathY;
    private int listX;
    private int listY;
    private int listWidth;
    private int listHeight;

    /**
     * @param parent   the screen to return to
     * @param callback receives the file the player confirmed
     */
    public FilePickerScreen(Screen parent, Consumer<Path> callback) {
        super(Component.translatable("image_display.gui.picker.title"));
        this.parent = parent;
        this.callback = callback;

        Path previous = lastDirectory;
        this.directory = previous != null && Files.isDirectory(previous)
                ? previous
                : Objects.requireNonNull(Minecraft.getInstance().gameDirectory.toPath());
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(this.width - 2 * MARGIN, MAX_PANEL_WIDTH);
        this.panelHeight = Math.min(this.height - 2 * MARGIN, MAX_PANEL_HEIGHT);
        this.panelX = (this.width - this.panelWidth) / 2;
        this.panelY = (this.height - this.panelHeight) / 2;

        int y = this.panelY + TITLE_HEIGHT;
        this.pathY = y;
        y += PATH_HEIGHT;

        // One root per drive on Windows; a single "/" on other systems, where the row is pointless.
        List<Path> roots = new ArrayList<>();

        for (Path root : FileSystems.getDefault().getRootDirectories()) {
            roots.add(root);
        }

        if (roots.size() > 1) {
            int free = this.panelWidth - 2 * MARGIN - (roots.size() - 1) * BUTTON_GAP;
            int buttonWidth = Math.max(24, Math.min(MAX_DRIVE_WIDTH, free / roots.size()));

            for (int i = 0; i < roots.size(); i++) {
                Path root = roots.get(i);
                int x = this.panelX + MARGIN + i * (buttonWidth + BUTTON_GAP);
                this.addRenderableWidget(Button.builder(
                        Component.literal(Objects.requireNonNull(root.toString())), button -> this.navigate(root))
                        .bounds(x, y, buttonWidth, Button.DEFAULT_HEIGHT)
                        .build());
            }

            y += DRIVE_ROW_HEIGHT;
        }

        this.listX = this.panelX + MARGIN;
        this.listY = y;
        this.listWidth = this.panelWidth - 2 * MARGIN;
        this.listHeight = this.panelY + this.panelHeight - FOOTER_HEIGHT - y;

        this.list = new FileList(this.minecraft, this.listWidth, this.listHeight, this.listY);
        this.list.updateSizeAndPosition(this.listWidth, this.listHeight, this.listX, this.listY);
        this.addRenderableWidget(this.list);
        this.reload();

        int buttonY = this.panelY + this.panelHeight - FOOTER_HEIGHT + 3;
        int buttonWidth = (this.panelWidth - 2 * MARGIN - 2 * BUTTON_GAP) / 3;

        this.upButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("image_display.gui.button.up"), button -> this.goUp())
                .bounds(this.panelX + MARGIN, buttonY, buttonWidth, Button.DEFAULT_HEIGHT)
                .build());
        this.selectButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("image_display.gui.button.select"), button -> this.confirm())
                .bounds(this.panelX + MARGIN + buttonWidth + BUTTON_GAP, buttonY, buttonWidth, Button.DEFAULT_HEIGHT)
                .build());
        this.addRenderableWidget(Button.builder(Component.translatable("image_display.gui.button.cancel"),
                        button -> this.onClose())
                .bounds(this.panelX + MARGIN + 2 * (buttonWidth + BUTTON_GAP), buttonY,
                        this.panelWidth - 2 * MARGIN - 2 * (buttonWidth + BUTTON_GAP), Button.DEFAULT_HEIGHT)
                .build());

        this.updateButtons();
    }

    // ------------------------------------------------------------------ browsing

    private void navigate(Path directory) {
        this.directory = directory;
        this.selected = null;
        lastDirectory = directory;
        this.reload();
        this.updateButtons();
    }

    private void goUp() {
        Path parent = this.directory.getParent();

        // A file system root has no parent, and the button is disabled there.
        if (parent != null) {
            this.navigate(parent);
        }
    }

    private void updateButtons() {
        if (this.upButton != null) {
            this.upButton.active = this.directory.getParent() != null;
        }

        if (this.selectButton != null) {
            this.selectButton.active = this.selected != null && !this.selected.directory();
        }
    }

    /** Lists the current directory again: folders first, then picture files, both by name. */
    private void reload() {
        List<Item> items = new ArrayList<>();
        this.error = null;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(this.directory)) {
            for (Path entry : stream) {
                Path path = Objects.requireNonNull(entry);
                if (Files.isDirectory(path)) {
                    items.add(new Item(path, true));
                } else if (Files.isRegularFile(path) && isPicture(path)) {
                    items.add(new Item(path, false));
                }
            }
        } catch (IOException | SecurityException e) {
            items.clear();
            this.error = Component.translatable("image_display.gui.picker.unreadable",
                    e.getMessage() == null ? this.directory.toString() : e.getMessage());
        }

        items.sort(Comparator.comparing((Item item) -> item.directory()).reversed()
                .thenComparing(item -> item.path().getFileName().toString(), String.CASE_INSENSITIVE_ORDER));

        if (this.list != null) {
            this.list.rebuild(items);
        }
    }

    private static boolean isPicture(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');

        if (dot < 0) {
            return false;
        }

        return EXTENSIONS.contains(name.substring(dot + 1));
    }

    /** What Enter does: opens the highlighted folder, or confirms the highlighted file. */
    private void activate() {
        Item selected = this.selected;
        if (selected == null) {
            return;
        }

        if (selected.directory()) {
            this.navigate(Objects.requireNonNull(selected.path()));
        } else {
            this.confirm();
        }
    }

    private void confirm() {
        Item selected = this.selected;
        if (selected == null || selected.directory()) {
            return;
        }

        lastDirectory = this.directory;
        this.callback.accept(Objects.requireNonNull(selected.path()));
        this.minecraft.gui.setScreen(this.parent);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation()) {
            this.activate();
            return true;
        }

        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        // The server keeps running while a file is picked.
        return false;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractBackground(graphics, mouseX, mouseY, a);

        ImageGui.panel(graphics, this.panelX, this.panelY, this.panelWidth, this.panelHeight);
        graphics.centeredText(this.font, this.title, this.width / 2, this.panelY + 5, ImageGui.COLOR_TEXT);

        String path = ImageGui.truncateStart(this.font, Objects.requireNonNull(this.directory.toString()),
                this.panelWidth - 2 * MARGIN);
        graphics.text(this.font, path, this.panelX + MARGIN, this.pathY, ImageGui.COLOR_DIM);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);

        // Drawn after the list, which would otherwise cover the message with its own background.
        if (this.error != null) {
            graphics.centeredText(this.font, Objects.requireNonNull(this.error), this.listX + this.listWidth / 2,
                    this.listY + this.listHeight / 2 - 4, ImageGui.COLOR_ERROR);
        }
    }

    // ------------------------------------------------------------------ list

    private record Item(Path path, boolean directory) {
    }

    private final class FileList extends ObjectSelectionList<FileEntry> {

        FileList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, ENTRY_HEIGHT);
        }

        @Override
        public int getRowWidth() {
            // Vanilla rows are a fixed 220 wide; keep them inside the panel and leave room for the
            // scrollbar instead.
            return this.width - 14;
        }

        @Override
        public void setSelected(@Nullable FileEntry entry) {
            super.setSelected(entry);
            FilePickerScreen.this.selected = entry == null ? null : entry.item;
            FilePickerScreen.this.updateButtons();
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            FileEntry entry = this.getEntryAtPosition(event.x(), event.y());
            boolean handled = super.mouseClicked(event, doubleClick);

            // Navigating after the list has finished its own focus handling keeps the rebuilt list
            // from holding on to an entry that no longer exists.
            if (entry != null && entry.item.directory()) {
                FilePickerScreen.this.navigate(entry.item.path());
            }

            return handled;
        }

        void rebuild(List<Item> items) {
            this.setFocused(null);
            this.clearEntries();

            for (Item item : items) {
                this.addEntry(new FileEntry(FilePickerScreen.this, Objects.requireNonNull(item)));
            }
        }
    }

    private static final class FileEntry extends ObjectSelectionList.Entry<FileEntry> {

        private final FilePickerScreen screen;
        private final Item item;

        FileEntry(FilePickerScreen screen, Item item) {
            this.screen = screen;
            this.item = item;
        }

        @Override
        public Component getNarration() {
            return Component.literal(Objects.requireNonNull(
                    Objects.requireNonNull(this.item.path().getFileName()).toString()));
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
            int x = this.getContentX();
            int y = this.getContentY();
            int height = this.getContentHeight();
            Font font = this.screen.font;
            String name = Objects.requireNonNull(
                    Objects.requireNonNull(this.item.path().getFileName()).toString());

            if (this.item.directory()) {
                // A small folder shape instead of a glyph the default font may not have.
                graphics.fill(x, y + 2, x + 10, y + height, ImageGui.COLOR_FOLDER);
                graphics.fill(x, y, x + 5, y + 2, ImageGui.COLOR_FOLDER);
            }

            int textX = x + 14;
            int textWidth = this.getContentWidth() - 14;

            if (!this.item.directory()) {
                String size = ImageGui.truncate(font, ImageMeta.formatSize(sizeOf(this.item.path())), textWidth / 3);
                textWidth -= font.width(size) + 6;
                graphics.text(font, size, this.getContentRight() - font.width(size), y + 2, ImageGui.COLOR_DIM);
            }

            graphics.text(font, ImageGui.truncate(font, name, textWidth), textX, y + 2,
                    this.item.directory() ? ImageGui.COLOR_FOLDER : ImageGui.COLOR_TEXT);
        }

        private static long sizeOf(Path path) {
            try {
                return Files.size(path);
            } catch (IOException | SecurityException e) {
                return 0L;
            }
        }
    }
}
