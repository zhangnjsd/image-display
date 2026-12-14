package shizuku.image_display.client.image;

import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import shizuku.image_display.ImageDisplay;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

/**
 * Decodes the picture formats the mod accepts into plain ARGB frames.
 *
 * <p>Still pictures are read with the first ImageIO reader that understands the bytes. Animated
 * GIF and WebP need more than that: their readers hand out every frame as its own small image
 * without the pixels of the earlier frames, so the frames are put together here on a canvas the
 * way the file describes it.
 *
 * <p>All frames of a picture have the size of the canvas and are returned in display order.
 */
public final class ImageDecoder {

    /** The most frames read from one picture; longer animations loop after this many frames. */
    public static final int MAX_FRAMES = 512;
    /** The largest width or height of a picture in pixels; the server accepts the same size. */
    public static final int MAX_DIMENSION = 8192;
    /** The largest number of pixels of all frames of one picture together. */
    public static final long MAX_TOTAL_PIXELS = 4096L * 4096L;

    private static final String GIF_STREAM_FORMAT = "javax_imageio_gif_stream_1.0";
    private static final String GIF_IMAGE_FORMAT = "javax_imageio_gif_image_1.0";
    private static final String GIF_DISPOSAL_NONE = "none";
    private static final String GIF_DISPOSAL_BACKGROUND = "restoretobackgroundcolor";
    private static final String GIF_DISPOSAL_PREVIOUS = "restoretoprevious";

    private static final int FOUR_CC_VP8X = fourCc('V', 'P', '8', 'X');
    private static final int FOUR_CC_ANIM = fourCc('A', 'N', 'I', 'M');
    private static final int FOUR_CC_ANMF = fourCc('A', 'N', 'M', 'F');

    private ImageDecoder() {
    }

    /**
     * Decodes a picture into its frames.
     *
     * @param data the bytes of a PNG, JPEG, GIF, BMP or WebP picture
     * @return the frames in display order, never empty; a still picture has exactly one frame
     * @throws IOException when the bytes are not a supported picture, when no reader for them is
     *                     installed, or when a side of the picture is longer than
     *                     {@link #MAX_DIMENSION} pixels
     */
    public static List<BufferedImage> decode(byte[] data) throws IOException {
        if (data == null || data.length == 0) {
            throw new IOException("The picture is empty");
        }

        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException(isWebp(data)
                        ? "No WebP ImageIO reader is installed"
                        : "The picture format is not supported");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(input, false, false);
                int count = frameCount(reader);
                if (count == 1) {
                    // The common case; going through the stream metadata for it would only cost time.
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    checkSize(width, height);
                    return fit(List.of(toArgb(reader.read(0))), width, height);
                }
                if (isGif(data)) {
                    return readGif(reader, count);
                }
                if (isWebp(data)) {
                    return readWebp(reader, data, count);
                }
                return readPlain(reader, count);
            } finally {
                reader.dispose();
            }
        }
    }

    private static int frameCount(ImageReader reader) throws IOException {
        int count;
        try {
            count = reader.getNumImages(true);
        } catch (UnsupportedOperationException e) {
            // A reader that cannot count its images is treated as a still picture.
            count = 1;
        }
        if (count < 1) {
            count = 1;
        }
        if (count > MAX_FRAMES) {
            ImageDisplay.LOGGER.warn("A picture has more than {} frames; only the first {} are read", MAX_FRAMES, MAX_FRAMES);
            count = MAX_FRAMES;
        }
        return count;
    }

    private static List<BufferedImage> readPlain(ImageReader reader, int count) throws IOException {
        List<BufferedImage> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            checkSize(reader.getWidth(i), reader.getHeight(i));
            frames.add(toArgb(reader.read(i)));
        }
        return fit(frames, frames.get(0).getWidth(), frames.get(0).getHeight());
    }

    /**
     * Reads an animated GIF. The reader returns every frame as an image of the frame's own size, so
     * the position and the disposal method are taken from the standard metadata tree and the
     * frames are put together in {@link #compose(int, int, List)}.
     */
    private static List<BufferedImage> readGif(ImageReader reader, int count) throws IOException {
        IIOMetadata streamMetadata = reader.getStreamMetadata();
        Node stream = streamMetadata == null ? null : streamMetadata.getAsTree(GIF_STREAM_FORMAT);
        int width = intAttribute(stream, "LogicalScreenDescriptor", "logicalScreenWidth", 0);
        int height = intAttribute(stream, "LogicalScreenDescriptor", "logicalScreenHeight", 0);

        List<Frame> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            IIOMetadata imageMetadata = reader.getImageMetadata(i);
            Node metadata = imageMetadata == null ? null : imageMetadata.getAsTree(GIF_IMAGE_FORMAT);
            int left = intAttribute(metadata, "ImageDescriptor", "imageLeftPosition", 0);
            int top = intAttribute(metadata, "ImageDescriptor", "imageTopPosition", 0);
            int frameWidth = intAttribute(metadata, "ImageDescriptor", "imageWidth", 0);
            int frameHeight = intAttribute(metadata, "ImageDescriptor", "imageHeight", 0);
            checkSize(frameWidth, frameHeight);

            BufferedImage image = toArgb(reader.read(i));
            // The logical screen is the canvas, and a frame that sticks out of it is cut off as the
            // format requires. Only a file without a screen size gets a canvas grown to fit its frames.
            if (width <= 0) {
                width = left + image.getWidth();
            }
            if (height <= 0) {
                height = top + image.getHeight();
            }

            String disposal = stringAttribute(metadata, "GraphicControlExtension", "disposalMethod", GIF_DISPOSAL_NONE);
            frames.add(new Frame(image, left, top, true, after(disposal), 0));
        }
        checkSize(width, height);
        return fit(compose(width, height, frames), width, height);
    }

    private static After after(String disposal) {
        // The values are the ones the standard GIF metadata defines; they are compared without case
        // because readers are free to spell them differently.
        String value = disposal.toLowerCase(Locale.ROOT);
        if (GIF_DISPOSAL_BACKGROUND.equals(value)) {
            return After.CLEAR;
        }
        if (GIF_DISPOSAL_PREVIOUS.equals(value)) {
            return After.RESTORE;
        }
        return After.KEEP;
    }

    /**
     * Reads an animated WebP. The reader returns every frame as an image of the frame's own size
     * and does not expose where a frame sits on the canvas, so the canvas and the frame layout are
     * read from the RIFF container itself: a {@code VP8X} chunk holds the canvas size, an
     * {@code ANIM} chunk the background colour and every {@code ANMF} chunk one frame.
     */
    private static List<BufferedImage> readWebp(ImageReader reader, byte[] data, int count) throws IOException {
        int canvasWidth = 0;
        int canvasHeight = 0;
        int background = 0;
        List<int[]> layout = new ArrayList<>(count);

        int position = 12;
        while (position + 8 <= data.length) {
            int fourCc = readInt32(data, position);
            long size = readUint32(data, position + 4);
            int start = position + 8;
            if (size < 0 || start + size > data.length) {
                break;
            }
            if (fourCc == FOUR_CC_VP8X && size >= 10) {
                canvasWidth = 1 + readUint24(data, start + 4);
                canvasHeight = 1 + readUint24(data, start + 7);
            } else if (fourCc == FOUR_CC_ANIM && size >= 4) {
                // Stored as blue, green, red, alpha; the frames use packed ARGB.
                background = (data[start + 2] & 0xFF) << 16 | (data[start + 1] & 0xFF) << 8 | (data[start] & 0xFF)
                        | (data[start + 3] & 0xFF) << 24;
            } else if (fourCc == FOUR_CC_ANMF && size >= 16) {
                // Offsets are in units of two pixels. The last byte holds the blending and the
                // disposal flag.
                layout.add(new int[] {
                        2 * readUint24(data, start),
                        2 * readUint24(data, start + 3),
                        1 + readUint24(data, start + 6),
                        1 + readUint24(data, start + 9),
                        data[start + 15] & 0xFF
                });
            }
            // Chunks are padded to an even size.
            position = start + (int) size + ((int) size & 1);
        }

        List<Frame> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int[] frame = i < layout.size() ? layout.get(i) : new int[5];
            if (frame[2] > 0 && frame[3] > 0) {
                checkSize(frame[2], frame[3]);
            }

            BufferedImage image = toArgb(reader.read(i));
            int left = frame[2] > 0 && frame[3] > 0 ? frame[0] : Math.max(0, (canvasWidth - image.getWidth()) / 2);
            int top = frame[2] > 0 && frame[3] > 0 ? frame[1] : Math.max(0, (canvasHeight - image.getHeight()) / 2);
            canvasWidth = Math.max(canvasWidth, left + image.getWidth());
            canvasHeight = Math.max(canvasHeight, top + image.getHeight());

            int flags = frame[4];
            boolean blend = (flags & 2) == 0;
            After disposal = (flags & 1) != 0 ? After.CLEAR : After.KEEP;
            frames.add(new Frame(image, left, top, blend, disposal, background));
        }
        checkSize(canvasWidth, canvasHeight);
        return fit(compose(canvasWidth, canvasHeight, frames), canvasWidth, canvasHeight);
    }

    /**
     * Puts the frames on one canvas and returns a copy of the canvas after every frame.
     */
    private static List<BufferedImage> compose(int width, int height, List<Frame> frames) {
        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        List<BufferedImage> result = new ArrayList<>(frames.size());
        for (Frame frame : frames) {
            int frameWidth = frame.image().getWidth();
            int frameHeight = frame.image().getHeight();
            BufferedImage previous = frame.after() == After.RESTORE ? copy(canvas) : null;

            Graphics2D graphics = canvas.createGraphics();
            try {
                if (frame.blend()) {
                    graphics.setComposite(AlphaComposite.SrcOver);
                } else {
                    // The frame replaces its rectangle; whatever was below it must not show through.
                    graphics.setComposite(AlphaComposite.Src);
                    graphics.setColor(new Color(frame.background(), true));
                    graphics.fillRect(frame.left(), frame.top(), frameWidth, frameHeight);
                }
                graphics.drawImage(frame.image(), frame.left(), frame.top(), null);
            } finally {
                graphics.dispose();
            }
            result.add(copy(canvas));

            if (frame.after() == After.CLEAR) {
                Graphics2D clear = canvas.createGraphics();
                try {
                    clear.setComposite(AlphaComposite.Src);
                    clear.setColor(new Color(frame.background(), true));
                    clear.fillRect(frame.left(), frame.top(), frameWidth, frameHeight);
                } finally {
                    clear.dispose();
                }
            } else if (frame.after() == After.RESTORE) {
                canvas = Objects.requireNonNull(previous);
            }
        }
        return result;
    }

    private static BufferedImage copy(BufferedImage image) {
        BufferedImage copy = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }

    /**
     * Keeps the decoded frames within the pixel budget. Frames beyond what the budget allows are
     * dropped, so the animation loops over the frames that are left, and a canvas that is too
     * large on its own is scaled down to the budget instead of being refused.
     */
    private static List<BufferedImage> fit(List<BufferedImage> frames, int width, int height) {
        long pixels = (long) width * height;
        if (pixels <= 0) {
            return frames;
        }

        int allowed = (int) Math.max(1L, MAX_TOTAL_PIXELS / pixels);
        List<BufferedImage> kept = frames;
        if (frames.size() > allowed) {
            ImageDisplay.LOGGER.warn("A picture of {} x {} pixels with {} frames was cut to {} frames to stay within the memory budget",
                    width, height, frames.size(), allowed);
            kept = List.copyOf(frames.subList(0, allowed));
        }
        if (pixels <= MAX_TOTAL_PIXELS) {
            return kept;
        }

        double scale = Math.sqrt((double) MAX_TOTAL_PIXELS / pixels);
        int scaledWidth = Math.max(1, (int) Math.round(width * scale));
        int scaledHeight = Math.max(1, (int) Math.round(height * scale));
        ImageDisplay.LOGGER.info("A picture of {} x {} pixels is shown at {} x {}", width, height, scaledWidth, scaledHeight);
        List<BufferedImage> scaled = new ArrayList<>(kept.size());
        for (BufferedImage frame : kept) {
            scaled.add(resize(frame, scaledWidth, scaledHeight));
        }
        return scaled;
    }

    private static BufferedImage resize(BufferedImage image, int width, int height) {
        BufferedImage resized = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = resized.createGraphics();
        try {
            // Src keeps the alpha of the picture as it is instead of blending it over a background.
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return resized;
    }

    /**
     * Converts a decoded image to packed ARGB, which makes reading its pixels a plain copy.
     */
    private static BufferedImage toArgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) {
            return image;
        }
        return copy(image);
    }

    /**
     * Rejects pictures that are wider or taller than {@link #MAX_DIMENSION}. The check runs before
     * the pixels are read, so a small file that claims a huge size cannot exhaust the heap.
     */
    private static void checkSize(int width, int height) throws IOException {
        if (width <= 0 || height <= 0) {
            return;
        }
        if (width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw new IOException("The picture is " + width + " x " + height
                    + " pixels; at most " + MAX_DIMENSION + " pixels per side are supported");
        }
    }

    private static String stringAttribute(Node parent, String childName, String attribute, String fallback) {
        if (parent == null) {
            return fallback;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeName().equals(childName)) {
                NamedNodeMap attributes = child.getAttributes();
                Node value = attributes == null ? null : attributes.getNamedItem(attribute);
                return value == null ? fallback : value.getNodeValue();
            }
        }
        return fallback;
    }

    private static int intAttribute(Node parent, String childName, String attribute, int fallback) {
        String value = stringAttribute(parent, childName, attribute, null);
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean isGif(byte[] data) {
        return data.length >= 4 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8';
    }

    private static boolean isWebp(byte[] data) {
        return data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P';
    }

    private static int fourCc(char a, char b, char c, char d) {
        // Packed the way readInt32 reads a chunk name: the first letter is the lowest byte.
        return a | (b << 8) | (c << 16) | (d << 24);
    }

    private static int readInt32(byte[] data, int offset) {
        // RIFF stores every number least significant byte first.
        return (data[offset] & 0xFF) | (data[offset + 1] & 0xFF) << 8 | (data[offset + 2] & 0xFF) << 16
                | (data[offset + 3] & 0xFF) << 24;
    }

    private static long readUint32(byte[] data, int offset) {
        return readInt32(data, offset) & 0xFFFFFFFFL;
    }

    private static int readUint24(byte[] data, int offset) {
        return (data[offset] & 0xFF) | (data[offset + 1] & 0xFF) << 8 | (data[offset + 2] & 0xFF) << 16;
    }

    /** What happens to the canvas below a frame once the frame has been shown. */
    private enum After {
        /** The frame stays on the canvas. */
        KEEP,
        /** The rectangle of the frame is filled with the background colour. */
        CLEAR,
        /** The canvas goes back to what it was before the frame was drawn. */
        RESTORE
    }

    /**
     * One frame of an animation before it has been put on the canvas.
     *
     * @param image      the pixels of the frame
     * @param left       the offset of the frame on the canvas
     * @param top        the offset of the frame on the canvas
     * @param blend      whether the frame is drawn over the canvas instead of replacing its rectangle
     * @param after      what happens to the canvas below the frame afterwards
     * @param background the background colour in packed ARGB
     */
    private record Frame(BufferedImage image, int left, int top, boolean blend, After after, int background) {
    }
}
