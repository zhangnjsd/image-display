package shizuku.image_display.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import shizuku.image_display.ImageDisplay;
import shizuku.image_display.client.image.ImageDecoder;
import shizuku.image_display.image.ImageMeta;
import shizuku.image_display.network.ImagePayloads;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The client's view of the save's image library: the list the server last sent, and the decoded
 * textures of the pictures that have been received so far.
 *
 * <p>Everything here runs on the client thread. Textures are created lazily: the first caller
 * that needs a picture asks for it, and the picture becomes available once the server has sent
 * its bytes and they have been decoded.
 *
 * <p>This file is the contract between the cache implementation and its users (the renderer and
 * the screens); the method signatures must not change.
 */
public final class ClientImageCache {

    /**
     * How often a picture that turned out broken is asked for again. A picture may fail to decode
     * because of a damaged transfer, so one more try is made; without a limit the renderer would
     * ask the server for it on every frame.
     */
    private static final int MAX_RETRIES = 1;

    private static final Map<String, ImageMeta> LIBRARY = new LinkedHashMap<>();
    private static final Map<String, Entry> ENTRIES = new HashMap<>();
    private static int revision;

    private ClientImageCache() {
    }

    /** The library as last sent by the server, newest first. */
    public static List<ImageMeta> list() {
        return List.copyOf(LIBRARY.values());
    }

    /** The metadata of one picture, or {@code null} when the library does not contain it. */
    public static @Nullable ImageMeta meta(String id) {
        return id == null ? null : LIBRARY.get(id);
    }

    /**
     * Asks the server for a picture that is not cached yet. Does nothing when the picture is
     * already cached, already requested, or unknown to the library. Safe to call every frame.
     */
    public static void request(String id) {
        try {
            if (id == null || id.isEmpty() || !LIBRARY.containsKey(id)) {
                return;
            }

            Entry entry = ENTRIES.get(id);
            if (entry != null && (entry.state != State.BROKEN || entry.retries >= MAX_RETRIES)) {
                return;
            }

            if (!ClientPlayNetworking.canSend(ImagePayloads.RequestImage.TYPE)) {
                // Nobody can answer right now; a later call asks again.
                return;
            }

            if (entry == null) {
                entry = new Entry();
                ENTRIES.put(id, entry);
            } else {
                // The only way to get here with an entry is a picture that is broken and has not
                // used up its retry yet.
                entry.retries++;
            }
            entry.state = State.REQUESTED;
            ClientPlayNetworking.send(new ImagePayloads.RequestImage(id));
            revision++;
        } catch (Exception e) {
            ImageDisplay.LOGGER.warn("Could not request picture {}", id, e);
        }
    }

    /** The texture of a frame, or {@code null} while it is loading, missing or undecodable. */
    public static @Nullable Identifier frameTexture(String id, int frame) {
        try {
            Entry entry = ENTRIES.get(id);
            if (entry == null || frame < 0 || frame >= entry.textures.size()) {
                return null;
            }
            return entry.textures.get(frame);
        } catch (Exception e) {
            return null;
        }
    }

    /** The texture of the first frame, a shortcut for {@link #frameTexture(String, int)}. */
    public static @Nullable Identifier texture(String id) {
        return frameTexture(id, 0);
    }

    /** The number of frames once decoded (1 for still pictures), or 0 while not decoded yet. */
    public static int frames(String id) {
        try {
            Entry entry = ENTRIES.get(id);
            return entry == null ? 0 : entry.textures.size();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Whether the picture was requested and its bytes have not arrived or decoded yet. */
    public static boolean isLoading(String id) {
        try {
            Entry entry = ENTRIES.get(id);
            return entry != null && entry.state == State.REQUESTED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Whether the picture could not be decoded or the server does not have it any more. */
    public static boolean isBroken(String id) {
        try {
            Entry entry = ENTRIES.get(id);
            return entry != null && entry.state == State.BROKEN;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Decodes and caches bytes the client already has, such as a file it is uploading itself.
     *
     * @return {@code false} when the bytes are not a picture this client can decode
     */
    public static boolean put(String id, byte[] data) {
        try {
            if (id == null || id.isEmpty() || data == null) {
                return false;
            }

            Entry entry = ENTRIES.computeIfAbsent(id, key -> new Entry());
            if (!store(entry, id, data)) {
                if (entry.textures.isEmpty()) {
                    // Nothing was ever decoded under this id, so the picture is simply broken.
                    entry.state = State.BROKEN;
                    entry.retries = MAX_RETRIES;
                    revision++;
                }
                return false;
            }

            entry.state = State.READY;
            entry.retries = 0;
            entry.reported = false;
            revision++;
            reportFrames(id, entry);
            return true;
        } catch (Exception e) {
            ImageDisplay.LOGGER.warn("Could not decode picture {}", id, e);
            return false;
        }
    }

    /**
     * A counter that changes whenever the library list or any decoded picture changes. Screens
     * compare it with the value they last drew to know when to rebuild their contents.
     */
    public static int revision() {
        return revision;
    }

    /** Drops every picture and the library list, for example when leaving a world. */
    public static void clear() {
        for (Entry entry : ENTRIES.values()) {
            release(entry);
        }
        ENTRIES.clear();
        LIBRARY.clear();
        revision++;
    }

    /**
     * Replaces the library with the list the server just sent.
     *
     * <p>Pictures that are no longer in the list have been deleted on the server, so their textures
     * are released right away. Pictures whose metadata changed are kept as long as their id is
     * still there; a changed picture is replaced when the server sends its bytes again.
     */
    static void onImageList(List<ImageMeta> images) {
        LIBRARY.clear();
        if (images != null) {
            for (ImageMeta meta : images) {
                if (meta != null) {
                    LIBRARY.put(meta.id(), meta);
                }
            }
        }

        Iterator<Map.Entry<String, Entry>> iterator = ENTRIES.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Entry> entry = iterator.next();
            if (!LIBRARY.containsKey(entry.getKey())) {
                release(entry.getValue());
                iterator.remove();
            }
        }
        revision++;
    }

    /**
     * Decodes the bytes the server sent for a picture. Bytes that cannot be decoded mark the
     * picture as broken; the renderer then shows the missing texture and asks for it once more.
     */
    static void onImageData(String id, byte[] data) {
        if (id == null || id.isEmpty()) {
            return;
        }

        Entry entry = ENTRIES.computeIfAbsent(id, key -> new Entry());
        if (!store(entry, id, data)) {
            entry.state = State.BROKEN;
            revision++;
            return;
        }

        entry.state = State.READY;
        revision++;
        reportFrames(id, entry);
    }

    /**
     * Forgets a picture the server has deleted. The picture is also taken out of the list, so
     * screens stop showing it before the next list arrives.
     */
    static void onImageRemoved(String id) {
        if (id == null) {
            return;
        }

        LIBRARY.remove(id);
        Entry entry = ENTRIES.remove(id);
        if (entry != null) {
            release(entry);
        }
        revision++;
    }

    /**
     * Decodes the bytes and uploads one texture per frame, replacing what the entry held before.
     *
     * @return whether the bytes could be decoded and uploaded
     */
    private static boolean store(Entry entry, String id, byte[] data) {
        if (!Identifier.isValidPath(Objects.requireNonNull(id))) {
            ImageDisplay.LOGGER.warn("Picture id '{}' cannot be used in a texture path", id);
            return false;
        }

        // Decode first: the textures that are still in use stay alive until the new ones exist.
        List<BufferedImage> frames;
        try {
            frames = ImageDecoder.decode(data);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            ImageDisplay.LOGGER.warn("Could not decode picture {}", id, e);
            return false;
        }

        release(entry);
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        List<Identifier> ids = new ArrayList<>(frames.size());
        List<DynamicTexture> created = new ArrayList<>(frames.size());
        try {
            for (int i = 0; i < frames.size(); i++) {
                Identifier textureId = ImageDisplay.id("dynamic/" + id + "/" + i);
                DynamicTexture texture = createTexture(textureId, frames.get(i));
                created.add(texture);
                textures.register(textureId, Objects.requireNonNull(texture));
                ids.add(textureId);
            }
        } catch (RuntimeException | OutOfMemoryError e) {
            // Upload as many frames as possible instead of losing the whole picture.
            for (int i = 0; i < created.size(); i++) {
                if (i < ids.size()) {
                    textures.release(Objects.requireNonNull(ids.get(i)));
                } else {
                    created.get(i).close();
                }
            }
            ImageDisplay.LOGGER.warn("Picture {} was cut off after {} of {} frames", id, ids.size(), frames.size());
            if (ids.isEmpty()) {
                return false;
            }
        }
        entry.textures.addAll(ids);
        return true;
    }

    private static DynamicTexture createTexture(Identifier textureId, BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();

        NativeImage nativeImage = new NativeImage(width, height, false);
        try {
            // One row at a time: a whole picture-sized array of pixels would double the memory a
            // large picture needs while it is being uploaded.
            int[] row = new int[width];
            for (int y = 0; y < height; y++) {
                image.getRGB(0, y, width, 1, row, 0, width);
                for (int x = 0; x < width; x++) {
                    nativeImage.setPixel(x, y, row[x]);
                }
            }
            return new DynamicTexture(() -> textureId.toString(), nativeImage);
        } catch (RuntimeException | OutOfMemoryError e) {
            nativeImage.close();
            throw e;
        }
    }

    /**
     * Tells the server how many frames a picture really has when that differs from the metadata,
     * so the server can correct its library. Sent once per picture.
     */
    private static void reportFrames(String id, Entry entry) {
        int frames = entry.textures.size();
        if (entry.reported || frames <= 1) {
            return;
        }

        ImageMeta meta = LIBRARY.get(id);
        if (meta == null || meta.frames() == frames) {
            return;
        }
        entry.reported = true;
        if (ClientPlayNetworking.canSend(ImagePayloads.ReportFrames.TYPE)) {
            ClientPlayNetworking.send(new ImagePayloads.ReportFrames(Objects.requireNonNull(id), frames));
        }
    }

    /**
     * Frees the GPU memory of the textures of an entry and forgets them.
     */
    private static void release(Entry entry) {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        for (Identifier textureId : entry.textures) {
            try {
                textures.release(Objects.requireNonNull(textureId));
            } catch (RuntimeException e) {
                ImageDisplay.LOGGER.warn("Could not release texture {}", textureId, e);
            }
        }
        entry.textures.clear();
    }

    private enum State {
        /** The bytes have been asked for and have not arrived yet. */
        REQUESTED,
        /** The textures are available. */
        READY,
        /** The bytes could not be decoded, or the server does not have the picture. */
        BROKEN
    }

    /**
     * What the client knows about one picture.
     */
    private static final class Entry {

        private State state = State.REQUESTED;
        private final List<Identifier> textures = new ArrayList<>();
        private int retries;
        private boolean reported;
    }
}
