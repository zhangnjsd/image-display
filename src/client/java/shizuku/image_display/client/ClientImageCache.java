package shizuku.image_display.client;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import shizuku.image_display.image.ImageMeta;

import java.util.List;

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

	private ClientImageCache() {
	}

	/** The library as last sent by the server, newest first. */
	public static List<ImageMeta> list() {
		throw new UnsupportedOperationException();
	}

	/** The metadata of one picture, or {@code null} when the library does not contain it. */
	public static @Nullable ImageMeta meta(String id) {
		throw new UnsupportedOperationException();
	}

	/**
	 * Asks the server for a picture that is not cached yet. Does nothing when the picture is
	 * already cached, already requested, or unknown to the library. Safe to call every frame.
	 */
	public static void request(String id) {
		throw new UnsupportedOperationException();
	}

	/** The texture of a frame, or {@code null} while it is loading, missing or undecodable. */
	public static @Nullable Identifier frameTexture(String id, int frame) {
		throw new UnsupportedOperationException();
	}

	/** The texture of the first frame, a shortcut for {@link #frameTexture(String, int)}. */
	public static @Nullable Identifier texture(String id) {
		return frameTexture(id, 0);
	}

	/** The number of frames once decoded (1 for still pictures), or 0 while not decoded yet. */
	public static int frames(String id) {
		throw new UnsupportedOperationException();
	}

	/** Whether the picture was requested and its bytes have not arrived or decoded yet. */
	public static boolean isLoading(String id) {
		throw new UnsupportedOperationException();
	}

	/** Whether the picture could not be decoded or the server does not have it any more. */
	public static boolean isBroken(String id) {
		throw new UnsupportedOperationException();
	}

	/**
	 * Decodes and caches bytes the client already has, such as a file it is uploading itself.
	 *
	 * @return {@code false} when the bytes are not a picture this client can decode
	 */
	public static boolean put(String id, byte[] data) {
		throw new UnsupportedOperationException();
	}

	/**
	 * A counter that changes whenever the library list or any decoded picture changes. Screens
	 * compare it with the value they last drew to know when to rebuild their contents.
	 */
	public static int revision() {
		throw new UnsupportedOperationException();
	}

	/** Drops every picture and the library list, for example when leaving a world. */
	public static void clear() {
		throw new UnsupportedOperationException();
	}
}
