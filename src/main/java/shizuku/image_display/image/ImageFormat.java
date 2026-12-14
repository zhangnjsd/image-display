package shizuku.image_display.image;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * The image file formats the mod can store.
 *
 * <p>The server never decodes pixels: it only sniffs the file header so it can reject files that
 * are not images and record the pixel size of the ones it accepts. Clients do the real decoding.
 */
@NullMarked
public enum ImageFormat {
    PNG("png"),
    JPEG("jpg"),
    GIF("gif"),
    WEBP("webp"),
    BMP("bmp");

    private final String extension;

    ImageFormat(String extension) {
        this.extension = extension;
    }

    @SuppressWarnings("null")
    public static final com.mojang.serialization.Codec<ImageFormat> CODEC =
            com.mojang.serialization.Codec.STRING.xmap(name -> ImageFormat.byName(Objects.requireNonNull(name)),
                    format -> Objects.requireNonNull(format).name());

    public static ImageFormat byName(String name) {
        for (ImageFormat format : values()) {
            if (format.name().equalsIgnoreCase(name)) {
                return format;
            }
        }

        return PNG;
    }

    public String extension() {
        return this.extension;
    }

    public boolean mayBeAnimated() {
        return this == GIF || this == WEBP;
    }

    public static ImageFormat byId(int id) {
        ImageFormat[] values = values();
        return id >= 0 && id < values.length ? Objects.requireNonNull(values[id]) : PNG;
    }

    /** Sniffs the format from the leading bytes, or returns {@code null} when nothing matches. */
    public static @Nullable ImageFormat sniff(byte[] data) {
        if (startsWith(data, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return PNG;
        }

        if (data.length >= 3 && u8(data, 0) == 0xFF && u8(data, 1) == 0xD8 && u8(data, 2) == 0xFF) {
            return JPEG;
        }

        if (startsWith(data, 0, 'G', 'I', 'F', '8', '7', 'a') || startsWith(data, 0, 'G', 'I', 'F', '8', '9', 'a')) {
            return GIF;
        }

        if (data.length >= 12 && startsWith(data, 0, 'R', 'I', 'F', 'F') && u8(data, 8) == 'W' && u8(data, 9) == 'E'
                && u8(data, 10) == 'B' && u8(data, 11) == 'P') {
            return WEBP;
        }

        if (startsWith(data, 0, 'B', 'M') && data.length >= 26) {
            return BMP;
        }

        return null;
    }

    /**
     * Reads the pixel size from the file header.
     *
     * @return {@code {width, height}}, or {@code null} when the header is truncated or malformed
     */
    public static int @Nullable [] parseSize(byte[] data, ImageFormat format) {
        return switch (format) {
            case PNG -> data.length >= 24 && startsWith(data, 12, 'I', 'H', 'D', 'R')
                    ? new int[]{be32(data, 16), be32(data, 20)}
                    : null;
            case GIF -> data.length >= 10 ? new int[]{le16(data, 6), le16(data, 8)} : null;
            case BMP -> {
                if (data.length < 26) {
                    yield null;
                }

                int width = le32(data, 18);
                int height = Math.abs(le32(data, 22));
                yield width > 0 && height > 0 ? new int[]{width, height} : null;
            }
            case JPEG -> parseJpegSize(data);
            case WEBP -> parseWebpSize(data);
        };
    }

    private static int @Nullable [] parseJpegSize(byte[] data) {
        int i = 2;

        while (i + 8 < data.length) {
            if (u8(data, i) != 0xFF) {
                i++;
                continue;
            }

            int marker = u8(data, i + 1);

            // Standalone markers without a length field.
            if (marker == 0xFF || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD9)) {
                i += 2;
                continue;
            }

            int length = be16(data, i + 2);

            if (length < 2 || i + 2 + length > data.length) {
                return null;
            }

            boolean startOfFrame = marker >= 0xC0 && marker <= 0xCF
                    && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;

            if (startOfFrame) {
                return length >= 7 ? new int[]{be16(data, i + 7), be16(data, i + 5)} : null;
            }

            i += 2 + length;
        }

        return null;
    }

    private static int @Nullable [] parseWebpSize(byte[] data) {
        if (data.length < 20) {
            return null;
        }

        int fourCc = be32(data, 12);

        if (fourCc == fourCc('V', 'P', '8', ' ')) {
            if (data.length < 30) {
                return null;
            }

            // Lossy: a three byte frame tag, then the 0x9D 0x01 0x2A start code, then the size.
            if (u8(data, 23) != 0x9D || u8(data, 24) != 0x01 || u8(data, 25) != 0x2A) {
                return null;
            }

            return new int[]{le16(data, 26) & 0x3FFF, le16(data, 28) & 0x3FFF};
        }

        if (fourCc == fourCc('V', 'P', '8', 'L')) {
            if (data.length < 25 || u8(data, 20) != 0x2F) {
                return null;
            }

            int bits = le32(data, 21);
            return new int[]{(bits & 0x3FFF) + 1, ((bits >>> 14) & 0x3FFF) + 1};
        }

        if (fourCc == fourCc('V', 'P', '8', 'X')) {
            if (data.length < 30) {
                return null;
            }

            int widthMinusOne = u8(data, 24) | (u8(data, 25) << 8) | (u8(data, 26) << 16);
            int heightMinusOne = u8(data, 27) | (u8(data, 28) << 8) | (u8(data, 29) << 16);
            return new int[]{widthMinusOne + 1, heightMinusOne + 1};
        }

        return null;
    }

    private static boolean startsWith(byte[] data, int offset, int... bytes) {
        if (data.length < offset + bytes.length) {
            return false;
        }

        for (int i = 0; i < bytes.length; i++) {
            if (u8(data, offset + i) != bytes[i]) {
                return false;
            }
        }

        return true;
    }

    private static int fourCc(int a, int b, int c, int d) {
        return (a << 24) | (b << 16) | (c << 8) | d;
    }

    private static int u8(byte[] data, int index) {
        return data[index] & 0xFF;
    }

    private static int be16(byte[] data, int index) {
        return (u8(data, index) << 8) | u8(data, index + 1);
    }

    private static int be32(byte[] data, int index) {
        return (u8(data, index) << 24) | (u8(data, index + 1) << 16) | (u8(data, index + 2) << 8) | u8(data, index + 3);
    }

    private static int le16(byte[] data, int index) {
        return u8(data, index) | (u8(data, index + 1) << 8);
    }

    private static int le32(byte[] data, int index) {
        return u8(data, index) | (u8(data, index + 1) << 8) | (u8(data, index + 2) << 16) | (u8(data, index + 3) << 24);
    }
}
