package org.mcphackers.launchwrapper.protocol.skin;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.mcphackers.launchwrapper.util.ImageUtils;
import org.mcphackers.launchwrapper.util.Util;

public class SkinRequests {

	private static SkinRequests INSTANCE;
	private SkinFormat skinFormat;
	private List<SkinOption> skinOptions;
	private File assetsDir;
	private List<SkinProvider> providers = new ArrayList<SkinProvider>();

	public static SkinRequests getInstance() {
		return INSTANCE;
	}

	public SkinRequests(File gameDir, File assetsDir, List<SkinOption> options, SkinFormat format, List<String> skinProviders) {
		this.assetsDir = assetsDir;
		this.skinOptions = options;
		this.skinFormat = format;
		for (String provider : skinProviders) {
			SkinProvider skinProvider = getSkinProvider(provider, gameDir);
			if (skinProvider != null) {
				providers.add(skinProvider);
			}
		}
		if (providers.isEmpty()) {
			providers.add(new MojangSkinProvider());
		}
		INSTANCE = this;
	}

	SkinRequests(File assetsDir, List<SkinOption> options, SkinFormat format, List<SkinProvider> providers) {
		this.assetsDir = assetsDir;
		this.skinOptions = options;
		this.skinFormat = format;
		this.providers.addAll(providers);
	}

	private static SkinProvider getSkinProvider(String name, File gameDir) {
		if (name == null) {
			return null;
		}
		name = name.toLowerCase();
		if (name.equals("mojang")) {
			return new MojangSkinProvider();
		} else if (name.equals("elyby")) {
			return new ElyBySkinProvider();
		} else if (name.equals("craftar")) {
			return new CraftarSkinProvider();
		} else if (name.equals("minecraftcapes")) {
			return new MinecraftCapesProvider();
		} else if (name.equals("cloaksplus")) {
			return new CloaksPlusCapeProvider();
		} else if (name.equals("skinmc")) {
			return new SkinMCCapeProvider();
		} else if (name.equals("optifine")) {
			return new OptifineCapeProvider();
		} else if (name.equals("betacraft")) {
			return new BetacraftSkinProvider();
		} else if (name.equals("local")) {
			return new LocalSkinProvider(new File(gameDir, "skins"));
		}
		return null;
	}

	public Skin downloadSkin(String id, String username, SkinTexture type) {
		Skin skin = getSkin(id, username, type);
		if (skin == null) {
			return null;
		}
		String hash = skin.getSHA256();
		byte[] skinData = null;
		try {
			// Default (modern) skins should not be modified unless the remove hat option is specified
			if (type != SkinTexture.ELYTRA && (skinFormat != SkinFormat.DEFAULT || skinOptions.contains(SkinOption.REMOVE_HAT))) {
				skinData = (type == SkinTexture.SKIN ? convertSkin(skin) : convertCape(skin));
			}
			if (skinData == null) {
				InputStream skinStream = skin.getData();
				if (skinStream != null) {
					skinData = Util.readStream(skinStream);
				}
			}
			if (skinData == null) {
				return null;
			}
			String newHash = Util.getSHA256(new ByteArrayInputStream(skinData));
			if (newHash != null) {
				hash = newHash;
			}
		} catch (IOException exception) {
			return null;
		}
		File cachedFile = getCachedSkinFile(hash);
		if (cachedFile == null) {
			return null;
		}
		if (cachedFile.isFile() && cachedFile.canRead()) {
			return new LocalSkin(cachedFile, skin.isSlim());
		}
		File directory = cachedFile.getParentFile();
		if (directory != null) {
			directory.mkdirs();
		}
		cachedFile.delete();
		try {
			Util.copyStream(new ByteArrayInputStream(skinData), new FileOutputStream(cachedFile));
			return new LocalSkin(cachedFile, skin.isSlim());
		} catch (IOException exception) {
			return null;
		}
	}

	public Skin getSkin(String id, String username, SkinTexture type) {
		if (MojangSkinProvider.isBlacklistedName(username)) {
			return null;
		}
		for (SkinProvider provider : providers) {
			Skin skin = provider.getSkin(id, username, type);
			if (skin == null) {
				continue;
			}
			File cachedFile = getCachedSkinFile(skin.getSHA256());
			if (cachedFile != null && cachedFile.isFile() && cachedFile.canRead()) {
				return new LocalSkin(cachedFile, skin.isSlim());
			}
			byte[] data;
			try {
				InputStream stream = skin.getData();
				if (stream == null) {
					continue;
				}
				data = Util.readStream(stream);
			} catch (IOException exception) {
				continue;
			}
			return new BufferedSkin(skin, data);
		}
		return null;
	}

	private File getCachedSkinFile(String hash) {
		if (hash == null || hash.length() < 2) {
			return null;
		}
		return new File(assetsDir, "skins/" + hash.substring(0, 2) + "/" + hash);
	}

	private static final class BufferedSkin implements Skin {
		private final Skin delegate;
		private final byte[] data;

		private BufferedSkin(Skin delegate, byte[] data) {
			this.delegate = delegate;
			this.data = data;
		}

		public String getSHA256() {
			return delegate.getSHA256();
		}

		public InputStream getData() {
			return new ByteArrayInputStream(data);
		}

		public String getURL() {
			return delegate.getURL();
		}

		public boolean isSlim() {
			return delegate.isSlim();
		}
	}

	public byte[] getConvertedSkin(String id, String username, SkinTexture type) {
		Skin skin = getSkin(id, username, type);
		if (skin == null) {
			return null;
		}
		try {
			return (type == SkinTexture.SKIN ? convertSkin(skin) : convertCape(skin));
		} catch (IOException exception) {
			exception.printStackTrace();
			return null;
		}
	}

	private byte[] convertCape(Skin skin) throws IOException {
		InputStream stream = skin.getData();
		if (stream == null) {
			return null;
		}
		return Util.readStream(stream);
	}

	private byte[] convertSkin(Skin skin) throws IOException {
		InputStream stream = skin.getData();
		if (stream == null) {
			return null;
		}
		byte[] data = Util.readStream(stream);
		if (data == null) {
			return null;
		}
		ByteArrayInputStream bis = new ByteArrayInputStream(data);
		ImageUtils imgu = new ImageUtils(bis);
		switch (skinFormat) {
			case PRE_19A:
			case CLASSIC:
			case PRE_B1_9:
			case PRE_1_8:
			case PRE_1_9:
				if (skinOptions.contains(SkinOption.REMOVE_HAT))
					imgu.clearArea(32, 0, 32, 16);
				if (!skinOptions.contains(SkinOption.IGNORE_LAYERS))
					fixLayerAlpha(imgu);
				break;
			case DEFAULT:
				if (skinOptions.contains(SkinOption.REMOVE_HAT))
					imgu.clearArea(32, 0, 32, 16);
				break;
		}

		switch (skinFormat) {
			case PRE_19A:
			case CLASSIC:
				if (!skinOptions.contains(SkinOption.IGNORE_LAYERS))
					overlayHeadLayer(imgu);
			case PRE_B1_9:
			case PRE_1_8:
				if (skinOptions.contains(SkinOption.USE_LEFT_ARM))
					useLeftArm(imgu, true);
				if (skinOptions.contains(SkinOption.USE_LEFT_LEG))
					useLeftLeg(imgu, true);
				if (imgu.getImage().getHeight() == 64 && !skinOptions.contains(SkinOption.IGNORE_LAYERS))
					overlayBodyLayers(imgu);
				if (skin.isSlim() && !skinOptions.contains(SkinOption.IGNORE_ALEX))
					alexToSteve(imgu);
				if (skinFormat == SkinFormat.PRE_B1_9 || skinFormat == SkinFormat.CLASSIC || skinFormat == SkinFormat.PRE_19A)
					rotateBottomTX(imgu);
				if (skinFormat == SkinFormat.PRE_19A)
					flipSkin(imgu);
				imgu = imgu.crop(0, 0, 64, 32);
			case PRE_1_9:
			case DEFAULT:
				break;
		}
		return imgu.getInByteForm();
	}

	private static void fixLayerAlpha(ImageUtils imgu) {
		BufferedImage img = imgu.getImage();
		// Head
		for (int i = 0; i < 32; i++) {
			for (int j = 0; j < 16; j++) {
				int color1 = img.getRGB(i, j);
				int color2 = img.getRGB(i + 32, j);
				int alpha = color2 >> 24;
				if (alpha != -1 && alpha != 0x00) {
					img.setRGB(i, j, ImageUtils.mergeColor(color1, color2));
					img.setRGB(i + 32, j, 0);
				}
			}
		}
		if (img.getHeight() <= 32) {
			return;
		}
		// Body
		for (int i = 0; i < 56; i++) {
			for (int j = 16; j < 32; j++) {
				int color1 = img.getRGB(i, j);
				int color2 = img.getRGB(i, j + 16);
				int alpha = color2 >> 24;
				if (alpha != -1 && alpha != 0x00) {
					img.setRGB(i, j, ImageUtils.mergeColor(color1, color2));
					img.setRGB(i, j + 16, 0);
				}
			}
		}
		// Left leg
		for (int i = 0; i < 16; i++) {
			for (int j = 48; j < 64; j++) {
				int color1 = img.getRGB(i + 16, j);
				int color2 = img.getRGB(i, j);
				int alpha = color2 >> 24;
				if (alpha != -1 && alpha != 0x00) {
					img.setRGB(i + 16, j, ImageUtils.mergeColor(color1, color2));
					img.setRGB(i, j, 0);
				}
			}
		}
		// Left arm
		for (int i = 0; i < 16; i++) {
			for (int j = 48; j < 64; j++) {
				int color1 = img.getRGB(i + 16, j);
				int color2 = img.getRGB(i, j);
				int alpha = color2 >> 24;
				if (alpha != -1 && alpha != 0x00) {
					img.setRGB(i + 16, j, ImageUtils.mergeColor(color1, color2));
					img.setRGB(i, j, 0);
				}
			}
		}
	}

	private static void flipSkin(ImageUtils imgu) {
		BufferedImage sideLeft;
		BufferedImage sideRight;
		// head
		imgu.setArea(8, 0, imgu.crop(8, 0, 8, 16).flip(true, false).getImage());
		imgu.setArea(16, 0, imgu.crop(16, 0, 8, 8).flip(true, false).getImage());
		imgu.setArea(24, 8, imgu.crop(24, 8, 8, 8).flip(true, false).getImage());
		sideLeft = imgu.crop(0, 8, 8, 8).flip(true, false).getImage();
		sideRight = imgu.crop(16, 8, 8, 8).flip(true, false).getImage();
		imgu.setArea(16, 8, sideLeft);
		imgu.setArea(0, 8, sideRight);
		// body
		imgu.setArea(20, 16, imgu.crop(20, 16, 8, 16).flip(true, false).getImage());
		imgu.setArea(28, 16, imgu.crop(28, 16, 8, 4).flip(true, false).getImage());
		imgu.setArea(32, 20, imgu.crop(32, 20, 8, 12).flip(true, false).getImage());
		sideLeft = imgu.crop(16, 20, 4, 12).flip(true, false).getImage();
		sideRight = imgu.crop(28, 20, 4, 12).flip(true, false).getImage();
		imgu.setArea(28, 20, sideLeft);
		imgu.setArea(16, 20, sideRight);
		// leg
		imgu.setArea(4, 16, imgu.crop(4, 16, 4, 16).flip(true, false).getImage());
		imgu.setArea(8, 16, imgu.crop(8, 16, 4, 4).flip(true, false).getImage());
		imgu.setArea(12, 20, imgu.crop(12, 20, 4, 12).flip(true, false).getImage());
		sideLeft = imgu.crop(0, 20, 4, 12).flip(true, false).getImage();
		sideRight = imgu.crop(8, 20, 4, 12).flip(true, false).getImage();
		imgu.setArea(8, 20, sideLeft);
		imgu.setArea(0, 20, sideRight);
		// arm
		imgu.setArea(44, 16, imgu.crop(44, 16, 4, 16).flip(true, false).getImage());
		imgu.setArea(48, 16, imgu.crop(48, 16, 4, 4).flip(true, false).getImage());
		imgu.setArea(52, 20, imgu.crop(52, 20, 4, 12).flip(true, false).getImage());
		sideLeft = imgu.crop(40, 20, 4, 12).flip(true, false).getImage();
		sideRight = imgu.crop(48, 20, 4, 12).flip(true, false).getImage();
		imgu.setArea(48, 20, sideLeft);
		imgu.setArea(40, 20, sideRight);
	}

	public static void rotateBottomTX(ImageUtils imgu) {
		// bottom head
		imgu.setArea(16, 0, imgu.crop(16, 0, 8, 8).flip(false, true).getImage());
		// bottom head layer
		imgu.setArea(48, 0, imgu.crop(48, 0, 8, 8).flip(false, true).getImage());

		// bottom feet
		imgu.setArea(8, 16, imgu.crop(8, 16, 4, 4).flip(false, true).getImage());
		// bottom hand
		imgu.setArea(48, 16, imgu.crop(48, 16, 4, 4).flip(false, true).getImage());
		// bottom torso
		imgu.setArea(28, 16, imgu.crop(28, 16, 8, 4).flip(false, true).getImage());
	}

	public static void overlayBodyLayers(ImageUtils imgu) {
		// 32-64 body
		imgu.setArea(0, 16, imgu.crop(0, 32, 56, 16).getImage(), false);
		imgu.clearArea(0, 32, 56, 16);
	}

	public static void overlayHeadLayer(ImageUtils imgu) {
		imgu.setArea(0, 0, imgu.crop(32, 0, 32, 16).getImage(), false);
		imgu.clearArea(32, 0, 32, 16);
	}

	public static void useLeftLeg(ImageUtils imgu, boolean flipped) {
		// leg layer
		imgu.setArea(0, 32, imgu.crop(0, 48, 16, 16).flip(false, false).getImage());
		// leg

		imgu.setArea(0, 16, imgu.crop(16, 48, 16, 16).flip(false, false).getImage());
		imgu.setArea(4, 16, imgu.crop(4, 16, 4, 16).flip(true, false).getImage());
		imgu.setArea(8, 16, imgu.crop(8, 16, 4, 4).flip(true, false).getImage());
		imgu.setArea(12, 20, imgu.crop(12, 20, 4, 12).flip(true, false).getImage());
		BufferedImage sideLeft = imgu.crop(0, 20, 4, 12).flip(true, false).getImage();
		BufferedImage sideRight = imgu.crop(8, 20, 4, 12).flip(true, false).getImage();
		imgu.setArea(8, 20, sideLeft);
		imgu.setArea(0, 20, sideRight);
	}

	public static void useLeftArm(ImageUtils imgu, boolean flipped) {
		// arm layer
		imgu.setArea(40, 16, imgu.crop(32, 48, 16, 16).flip(false, false).getImage());
		// arm

		imgu.setArea(40, 32, imgu.crop(48, 48, 16, 16).flip(false, false).getImage());
		imgu.setArea(44, 16, imgu.crop(44, 16, 4, 16).flip(true, false).getImage());
		imgu.setArea(48, 16, imgu.crop(48, 16, 4, 4).flip(true, false).getImage());
		imgu.setArea(52, 20, imgu.crop(52, 20, 4, 12).flip(true, false).getImage());
		BufferedImage sideLeft = imgu.crop(40, 20, 4, 12).flip(true, false).getImage();
		BufferedImage sideRight = imgu.crop(48, 20, 4, 12).flip(true, false).getImage();
		imgu.setArea(48, 20, sideLeft);
		imgu.setArea(40, 20, sideRight);
	}

	public static void alexToSteve(ImageUtils imgu) {
		imgu.setArea(46, 16, imgu.crop(45, 16, 9, 16).getImage());
		imgu.setArea(50, 16, imgu.crop(49, 16, 2, 4).getImage());
		imgu.setArea(54, 20, imgu.crop(53, 20, 2, 12).getImage());
	}
}
