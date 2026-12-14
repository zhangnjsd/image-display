package shizuku.image_display.image;

import com.mojang.serialization.Codec;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import shizuku.image_display.ImageDisplay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The image library of a save: the metadata lives in the level's saved data, the files themselves
 * sit next to it in {@code <world>/image_display/images/}. Both travel with the save when it is
 * copied or moved, so a picture bound to an entity keeps working.
 *
 * <p>Only the server touches this class. Clients receive images through {@code ImageData} payloads.
 */
@NullMarked
public class ImageStore extends SavedData {

    public static final int MAX_IMAGE_BYTES = 16 * 1024 * 1024;
    public static final int MAX_DIMENSION = 8192;
    public static final int MAX_IMAGES = 512;
    public static final long MAX_TOTAL_BYTES = 512L * 1024 * 1024;

    @SuppressWarnings("null")
    private static final Codec<ImageStore> CODEC = Codec.list(ImageMeta.CODEC)
            .xmap(list -> fromList(Objects.requireNonNull(List.copyOf(list))), store -> store.toList());

    private static final SavedDataType<ImageStore> TYPE = new SavedDataType<>(
            ImageDisplay.id("images"), ImageStore::new, CODEC, DataFixTypes.LEVEL);

    private final Map<String, ImageMeta> images = new LinkedHashMap<>();
    private long totalBytes;
    private @Nullable Path directory;

    public ImageStore() {
    }

    private static ImageStore fromList(List<ImageMeta> list) {
        ImageStore store = new ImageStore();

        for (ImageMeta meta : list) {
            store.images.put(meta.id(), meta);
            store.totalBytes += meta.size();
        }

        return store;
    }

    private List<ImageMeta> toList() {
        return Objects.requireNonNull(List.copyOf(this.images.values()));
    }

    /** Thrown when an upload breaks one of the library limits. The message is a translation key. */
    public static class RejectedException extends Exception {
        private final String key;
        private final Object[] args;

        public RejectedException(String key, Object... args) {
            super(key);
            this.key = key;
            this.args = args;
        }

        public Component component() {
            return Component.translatable(this.key, this.args);
        }
    }

    /** Returns the library of the given server's save, loading it on first use. */
    public static ImageStore get(MinecraftServer server) {
        ImageStore store = server.getDataStorage().computeIfAbsent(TYPE);
        store.directory = server.getWorldPath(LevelResource.ROOT).resolve("image_display").resolve("images");
        return store;
    }

    public List<ImageMeta> list() {
        List<ImageMeta> result = new ArrayList<>(this.images.values());
        result.sort(Comparator.comparingLong((ImageMeta meta) -> meta.createdAt()).reversed());
        return result;
    }

    public @Nullable ImageMeta get(String id) {
        return ImageMeta.isValidId(id) ? this.images.get(id) : null;
    }

    public int count() {
        return this.images.size();
    }

    public long totalBytes() {
        return this.totalBytes;
    }

    /** Reads the stored bytes of an image, or {@code null} when the file is gone. */
    public byte @Nullable [] read(String id) throws IOException {
        Path file = this.fileOf(id);

        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }

        return Files.readAllBytes(file);
    }

    /**
     * Validates and stores a new image.
     *
     * @return the metadata of the stored image
     * @throws RejectedException when the file is not an image or breaks a limit
     * @throws IOException       when the file cannot be written
     */
    public ImageMeta add(String name, String uploader, byte[] data) throws RejectedException, IOException {
        return this.add(Objects.requireNonNull(UUID.randomUUID().toString()), name, uploader, data);
    }

    /**
     * Validates and stores a new image under an id chosen by the client, so the uploader can cache
     * the decoded picture under that id without waiting for the server to name it.
     */
    public ImageMeta add(String id, String name, String uploader, byte[] data) throws RejectedException, IOException {
        if (!ImageMeta.isValidId(id) || this.images.containsKey(id)) {
            throw new RejectedException("image_display.upload.try_again");
        }

        if (data.length == 0) {
            throw new RejectedException("image_display.upload.empty");
        }

        if (data.length > MAX_IMAGE_BYTES) {
            throw new RejectedException("image_display.upload.too_large", ImageMeta.formatSize(MAX_IMAGE_BYTES));
        }

        if (this.images.size() >= MAX_IMAGES) {
            throw new RejectedException("image_display.upload.too_many", MAX_IMAGES);
        }

        if (this.totalBytes + data.length > MAX_TOTAL_BYTES) {
            throw new RejectedException("image_display.upload.library_full", ImageMeta.formatSize(MAX_TOTAL_BYTES));
        }

        Path file = this.fileOf(id);

        if (file == null) {
            throw new IOException("Image directory is not available yet");
        }

        ImageFormat format = ImageFormat.sniff(data);

        if (format == null) {
            throw new RejectedException("image_display.upload.unsupported_format");
        }

        int[] size = ImageFormat.parseSize(data, format);

        if (size == null || size[0] <= 0 || size[1] <= 0) {
            throw new RejectedException("image_display.upload.broken_file");
        }

        if (size[0] > MAX_DIMENSION || size[1] > MAX_DIMENSION) {
            throw new RejectedException("image_display.upload.too_big_pixels", MAX_DIMENSION);
        }

        Files.createDirectories(file.getParent());
        Files.write(file, data);

        ImageMeta meta = new ImageMeta(id, ImageMeta.sanitizeName(name), format, size[0], size[1], 1, data.length,
                System.currentTimeMillis(), uploader);
        this.images.put(id, meta);
        this.totalBytes += data.length;
        this.setDirty();
        return meta;
    }

    /** Deletes an image. Returns {@code false} when no such image exists. */
    public boolean remove(String id) {
        ImageMeta meta = this.get(id);

        if (meta == null) {
            return false;
        }

        Path file = this.fileOf(id);

        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                ImageDisplay.LOGGER.warn("Could not delete image file {}", file, e);
            }
        }

        this.images.remove(id);
        this.totalBytes -= meta.size();
        this.setDirty();
        return true;
    }

    /** Renames an image. Returns the new metadata, or {@code null} when no such image exists. */
    public @Nullable ImageMeta rename(String id, String name) {
        ImageMeta meta = this.get(id);

        if (meta == null) {
            return null;
        }

        ImageMeta renamed = new ImageMeta(meta.id(), ImageMeta.sanitizeName(name), meta.format(), meta.width(),
                meta.height(), meta.frames(), meta.size(), meta.createdAt(), meta.uploader());
        this.images.put(id, renamed);
        this.setDirty();
        return renamed;
    }

    /**
     * Records the frame count a client decoded. Animated formats are only counted on the client, so
     * the server stores what the first viewer reports; a wrong value only affects playback speed.
     */
    public void setFrames(String id, int frames) {
        ImageMeta meta = this.get(id);

        if (meta == null || frames < 1 || meta.frames() == frames) {
            return;
        }

        this.images.put(id, new ImageMeta(meta.id(), meta.name(), meta.format(), meta.width(), meta.height(), frames,
                meta.size(), meta.createdAt(), meta.uploader()));
        this.setDirty();
    }

    private @Nullable Path fileOf(String id) {
        return ImageMeta.isValidId(id) && this.directory != null ? this.directory.resolve(id + ".img") : null;
    }
}
