package shizuku.image_display.client.gui;

import java.util.Locale;
import java.util.Objects;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NullMarked;
import shizuku.image_display.client.ClientImageCache;
import shizuku.image_display.image.ImageMeta;

/**
 * Drawing helpers shared by the image screens: picture thumbnails and text that has to fit a box.
 */
@NullMarked
final class ImageGui {

    static final int COLOR_TEXT = 0xFFFFFFFF;
    static final int COLOR_DIM = 0xFFA0A0A0;
    static final int COLOR_ERROR = 0xFFFF5555;
    static final int COLOR_OK = 0xFF55FF55;
    static final int COLOR_FOLDER = 0xFFFFD866;
    static final int COLOR_PANEL = 0xC8101010;
    static final int COLOR_PANEL_BORDER = 0xFF000000;
    static final int COLOR_BOX = 0xFF1E1E1E;
    static final int COLOR_BOX_BORDER = 0xFF6A6A6A;
    static final int COLOR_BROKEN = 0xFF5A1A1A;

    private ImageGui() {
    }

    /** A dark panel with a border, used as the background of every screen. */
    static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, COLOR_PANEL);
        graphics.outline(x, y, width, height, COLOR_PANEL_BORDER);
    }

    /** An empty framed box, drawn behind pictures so their bounds are visible. */
    static void box(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, COLOR_BOX);
        graphics.outline(x, y, width, height, COLOR_BOX_BORDER);
    }

    /**
     * Draws a library picture scaled to fit a box with its aspect ratio preserved, centered in the
     * box. While the picture is not available a placeholder or an error marker is drawn instead.
     */
    static void drawPicture(GuiGraphicsExtractor graphics, Font font, ImageMeta meta, int x, int y, int boxWidth,
            int boxHeight) {
        String id = meta.id();
        // Asking again is harmless, and covers pictures that nobody asked for yet.
        ClientImageCache.request(id);
        Identifier texture = ClientImageCache.texture(id);

        if (texture == null) {
            boolean broken = ClientImageCache.isBroken(id);
            graphics.fill(x, y, x + boxWidth, y + boxHeight, broken ? COLOR_BROKEN : COLOR_BOX);
            graphics.centeredText(font, broken ? "!" : "…", x + boxWidth / 2, y + (boxHeight - font.lineHeight) / 2,
                    broken ? COLOR_ERROR : COLOR_DIM);
            return;
        }

        float aspect = meta.width() > 0 && meta.height() > 0 ? (float) meta.width() / meta.height() : 1.0F;
        int width = boxWidth;
        int height = Math.round(boxWidth / aspect);

        if (height > boxHeight) {
            height = boxHeight;
            width = Math.round(boxHeight * aspect);
        }

        width = Math.max(1, width);
        height = Math.max(1, height);
        int left = x + (boxWidth - width) / 2;
        int top = y + (boxHeight - height) / 2;
        graphics.blit(texture, left, top, left + width, top + height, 0.0F, 1.0F, 0.0F, 1.0F);
    }

    /** Shortens text to fit a width, cutting off the end. */
    static String truncate(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }

        int ellipsis = font.width("…");
        return Objects.requireNonNull(font.plainSubstrByWidth(text, Math.max(0, maxWidth - ellipsis))) + "…";
    }

    /** Shortens text to fit a width, cutting off the beginning; used for long paths. */
    static String truncateStart(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }

        int ellipsis = font.width("…");
        return "…" + Objects.requireNonNull(font.plainSubstrByWidth(text, Math.max(0, maxWidth - ellipsis), true));
    }

    /** The one-line summary of a picture: format, pixel size and file size. */
    static Component summary(ImageMeta meta) {
        return Component.literal(meta.format().extension().toUpperCase(Locale.ROOT) + " · " + meta.width() + "×" + meta.height()
                + " · " + ImageMeta.formatSize(meta.size()));
    }
}
