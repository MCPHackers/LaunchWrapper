package org.mcphackers.launchwrapper.protocol.skin;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mcphackers.launchwrapper.util.Util;

public class SkinRequestsTest {

	private Path tempDirectory;

	@BeforeEach
	public void setUp() throws IOException {
		tempDirectory = Files.createTempDirectory("launchwrapper-skin-requests");
	}

	@AfterEach
	public void tearDown() throws IOException {
		if (tempDirectory == null || !Files.exists(tempDirectory)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(tempDirectory)) {
			walk.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException ignored) {
				}
			});
		}
	}

	@Test
	public void cachedSkinAvoidsNetworkRead() throws IOException {
		byte[] skinBytes = new byte[] { 1, 2, 3, 4 };
		String hash = Util.getSHA256(new ByteArrayInputStream(skinBytes));
		File cachedFile = new File(tempDirectory.toFile(), "skins/" + hash.substring(0, 2) + "/" + hash);
		cachedFile.getParentFile().mkdirs();
		try (FileOutputStream outputStream = new FileOutputStream(cachedFile)) {
			outputStream.write(skinBytes);
		}

		TrackingSkin remoteSkin = new TrackingSkin(hash, "https://example.invalid/" + hash, true, skinBytes);
		SkinRequests requests = new SkinRequests(
			tempDirectory.toFile(),
			Collections.<SkinOption>emptyList(),
			SkinFormat.DEFAULT,
			Collections.<SkinProvider>singletonList((uuid, username, type) -> remoteSkin));

		Skin resolved = requests.getSkin("uuid", "TestUser", SkinTexture.SKIN);
		assertNotNull(resolved);
		assertTrue(resolved instanceof LocalSkin);
		assertTrue(resolved.isSlim());
		assertEquals(0, remoteSkin.dataCalls.get());
		assertArrayEquals(skinBytes, Util.readStream(resolved.getData()));
	}

	@Test
	public void downloadSkinReadsOnceAndClosesStream() throws IOException {
		byte[] skinBytes = new byte[] { 10, 20, 30, 40, 50 };
		TrackingSkin remoteSkin = new TrackingSkin(null, "https://example.invalid/skin.png", true, skinBytes);
		SkinRequests requests = new SkinRequests(
			tempDirectory.toFile(),
			Collections.<SkinOption>emptyList(),
			SkinFormat.DEFAULT,
			Collections.<SkinProvider>singletonList((uuid, username, type) -> remoteSkin));

		Skin downloaded = requests.downloadSkin("uuid", "TestUser", SkinTexture.SKIN);
		assertNotNull(downloaded);
		assertTrue(downloaded instanceof LocalSkin);
		assertTrue(downloaded.isSlim());
		assertEquals(1, remoteSkin.dataCalls.get());
		assertTrue(remoteSkin.lastStreamClosed.get());
		assertArrayEquals(skinBytes, Util.readStream(downloaded.getData()));
	}

	@Test
	public void convertedSkinReadsOnceAndClosesStream() throws IOException {
		byte[] pngBytes = createPng(64, 64);
		TrackingSkin remoteSkin = new TrackingSkin(null, "https://example.invalid/skin.png", false, pngBytes);
		SkinRequests requests = new SkinRequests(
			tempDirectory.toFile(),
			Collections.<SkinOption>emptyList(),
			SkinFormat.PRE_1_8,
			Collections.<SkinProvider>singletonList((uuid, username, type) -> remoteSkin));

		byte[] converted = requests.getConvertedSkin("uuid", "TestUser", SkinTexture.SKIN);
		assertNotNull(converted);
		assertEquals(1, remoteSkin.dataCalls.get());
		assertTrue(remoteSkin.lastStreamClosed.get());

		BufferedImage image = ImageIO.read(new ByteArrayInputStream(converted));
		assertNotNull(image);
		assertEquals(64, image.getWidth());
		assertEquals(32, image.getHeight());
	}

	@Test
	public void fallsBackAcrossProvidersAndClosesFailingStream() throws IOException {
		AtomicBoolean failedStreamClosed = new AtomicBoolean(false);
		Skin failingSkin = new Skin() {
			public String getSHA256() {
				return "a";
			}

			public InputStream getData() {
				return new InputStream() {
					@Override
					public int read() throws IOException {
						throw new IOException("simulated failure");
					}

					@Override
					public void close() throws IOException {
						failedStreamClosed.set(true);
					}
				};
			}

			public String getURL() {
				return "https://example.invalid/broken";
			}

			public boolean isSlim() {
				return false;
			}
		};

		MojangSkinProvider.Profile profileWithoutCape = new MojangSkinProvider.Profile(
			"TestUser",
			"uuid",
			Collections.singletonMap(SkinTexture.SKIN, "https://example.invalid/skin.png"),
			false);
		MojangSkinProvider.MojangSkin missingCape = new MojangSkinProvider.MojangSkin(profileWithoutCape, SkinTexture.CAPE);
		assertNull(missingCape.getSHA256());
		assertNull(missingCape.getData());

		byte[] capeBytes = new byte[] { 7, 8, 9 };
		TrackingSkin fallbackCape = new TrackingSkin(null, "https://example.invalid/cape.png", false, capeBytes);
		List<SkinProvider> providers = Arrays.<SkinProvider>asList(
			(uuid, username, type) -> null,
			(uuid, username, type) -> missingCape,
			(uuid, username, type) -> failingSkin,
			(uuid, username, type) -> fallbackCape);

		SkinRequests requests = new SkinRequests(
			tempDirectory.toFile(),
			Collections.<SkinOption>emptyList(),
			SkinFormat.DEFAULT,
			providers);

		byte[] resolved = requests.getConvertedSkin("uuid", "TestUser", SkinTexture.CAPE);
		assertTrue(failedStreamClosed.get());
		assertEquals(1, fallbackCape.dataCalls.get());
		assertTrue(fallbackCape.lastStreamClosed.get());
		assertArrayEquals(capeBytes, resolved);
	}

	private static byte[] createPng(int width, int height) throws IOException {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		ImageIO.write(image, "png", outputStream);
		return outputStream.toByteArray();
	}

	private static final class TrackingSkin implements Skin {
		private final String hash;
		private final String url;
		private final boolean slim;
		private final byte[] data;
		private final AtomicInteger dataCalls = new AtomicInteger();
		private final AtomicBoolean lastStreamClosed = new AtomicBoolean();

		private TrackingSkin(String hash, String url, boolean slim, byte[] data) {
			this.hash = hash;
			this.url = url;
			this.slim = slim;
			this.data = data;
		}

		public String getSHA256() {
			return hash;
		}

		public InputStream getData() {
			dataCalls.incrementAndGet();
			lastStreamClosed.set(false);
			return new ByteArrayInputStream(data) {
				@Override
				public void close() throws IOException {
					lastStreamClosed.set(true);
					super.close();
				}
			};
		}

		public String getURL() {
			return url;
		}

		public boolean isSlim() {
			return slim;
		}
	}
}
