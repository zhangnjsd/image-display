package shizuku.image_display.image;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Everything the server knows about one stored image, without the pixels.
 *
 * @param id        opaque image id, also the file name on disk
 * @param name      display name chosen by the uploader
 * @param format    sniffed file format
 * @param width     pixel width
 * @param height    pixel height
 * @param frames    number of animation frames (1 for still images)
 * @param size      file size in bytes
 * @param createdAt upload time, epoch milliseconds
 * @param uploader  name of the player who uploaded it
 */
@NullMarked
public record ImageMeta(String id, String name, ImageFormat format, int width, int height, int frames, long size,
        long createdAt, String uploader) {

    public static final Codec<ImageMeta> CODEC = Objects.requireNonNull(RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(meta -> Objects.requireNonNull(meta).id()),
            Codec.STRING.fieldOf("name").forGetter(meta -> Objects.requireNonNull(meta).name()),
            ImageFormat.CODEC.fieldOf("format").forGetter(meta -> Objects.requireNonNull(meta).format()),
            Codec.INT.fieldOf("width").forGetter(meta -> Objects.requireNonNull(meta).width()),
            Codec.INT.fieldOf("height").forGetter(meta -> Objects.requireNonNull(meta).height()),
            Codec.INT.optionalFieldOf("frames", 1).forGetter(meta -> Objects.requireNonNull(meta).frames()),
            Codec.LONG.fieldOf("size").forGetter(meta -> Objects.requireNonNull(meta).size()),
            Codec.LONG.fieldOf("created_at").forGetter(meta -> Objects.requireNonNull(meta).createdAt()),
            Codec.STRING.optionalFieldOf("uploader", "").forGetter(meta -> Objects.requireNonNull(meta).uploader())
    ).apply(instance, (id, name, format, width, height, frames, size, createdAt, uploader) ->
            new ImageMeta(Objects.requireNonNull(id), Objects.requireNonNull(name), Objects.requireNonNull(format),
                    Objects.requireNonNull(width).intValue(), Objects.requireNonNull(height).intValue(),
                    Objects.requireNonNull(frames).intValue(), Objects.requireNonNull(size).longValue(),
                    Objects.requireNonNull(createdAt).longValue(), Objects.requireNonNull(uploader)))));

    public static final StreamCodec<@NonNull ByteBuf, @NonNull ImageMeta> STREAM_CODEC =
            StreamCodec.of(ImageMeta::encode, ImageMeta::decode);

    private static void encode(ByteBuf buf, ImageMeta meta) {
        ByteBufCodecs.STRING_UTF8.encode(buf, meta.id());
        ByteBufCodecs.STRING_UTF8.encode(buf, meta.name());
        ByteBufCodecs.VAR_INT.encode(buf, meta.format().ordinal());
        ByteBufCodecs.VAR_INT.encode(buf, meta.width());
        ByteBufCodecs.VAR_INT.encode(buf, meta.height());
        ByteBufCodecs.VAR_INT.encode(buf, meta.frames());
        ByteBufCodecs.LONG.encode(buf, meta.size());
        ByteBufCodecs.LONG.encode(buf, meta.createdAt());
        ByteBufCodecs.STRING_UTF8.encode(buf, meta.uploader());
    }

    private static ImageMeta decode(ByteBuf buf) {
        return new ImageMeta(
                Objects.requireNonNull(ByteBufCodecs.STRING_UTF8.decode(buf)),
                Objects.requireNonNull(ByteBufCodecs.STRING_UTF8.decode(buf)),
                Objects.requireNonNull(ImageFormat.byId(ByteBufCodecs.VAR_INT.decode(buf))),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.LONG.decode(buf),
                ByteBufCodecs.LONG.decode(buf),
                Objects.requireNonNull(ByteBufCodecs.STRING_UTF8.decode(buf))
        );
    }

    /** Aspect ratio of the pixels, or 1 when the size is unknown. */
    public float aspect() {
        return this.height > 0 ? (float) this.width / this.height : 1.0F;
    }

    public String describe() {
        return this.name() + " (" + this.format().extension().toUpperCase() + " " + this.width() + "×" + this.height
                + (this.frames() > 1 ? ", " + this.frames() + " frames" : "") + ", " + formatSize(this.size()) + ")";
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }

        if (bytes < 1024 * 1024) {
            return Objects.requireNonNull(String.format("%.1f KiB", bytes / 1024.0));
        }

        return Objects.requireNonNull(String.format("%.1f MiB", bytes / (1024.0 * 1024.0)));
    }

    /** Only ids the server itself generated are accepted, so they can never escape the image folder. */
    public static boolean isValidId(@Nullable String id) {
        if (id == null || id.length() != 36) {
            return false;
        }

        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            boolean dash = c == '-' && (i == 8 || i == 13 || i == 18 || i == 23);

            if (!hex && !dash) {
                return false;
            }
        }

        return true;
    }

    /** Trims a display name to something safe to store and show. */
    public static String sanitizeName(@Nullable String name) {
        if (name == null) {
            return "image";
        }

        String cleaned = Objects.requireNonNull(name.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]", "_").trim());

        if (cleaned.isEmpty()) {
            cleaned = "image";
        }

        return cleaned.length() > 64 ? Objects.requireNonNull(cleaned.substring(0, 64)) : cleaned;
    }
}
