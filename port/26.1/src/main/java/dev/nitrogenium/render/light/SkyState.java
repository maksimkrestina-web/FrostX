package dev.nitrogenium.render.light;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.BlockLightColors;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

/** What the lighting takes from the game this frame: the sun, the weather, what the eye is in, the light in the hand. */
final class SkyState {
	/** The sun does not pass overhead: shadows never point straight down, and noon still has a side. */
	private static final double TILT = Math.toRadians(28);
	static final Vector3f AXIS = new Vector3f(0, (float) -Math.sin(TILT), (float) Math.cos(TILT));

	static final int AIR = 0, WATER = 1, LAVA = 2, SNOW = 3, BLIND = 4;

	final Vector3f sun = new Vector3f(0, 1, 0);
	/** Direction to what casts the shadows: the sun, or the moon after sunset. */
	final Vector3f light = new Vector3f(0, 1, 0);
	boolean day;
	float angle, fade, rain, thunder, moonPhase;
	/** 0 a world under a sky, 1 the Nether, 2 the End, 3 another one without a sky. */
	int dimension;
	int medium;
	/** Light level of the sky at the eye, 0..1, follows slowly: leaving a cave does not switch the air on. */
	float eyeSky = 1f;
	float nightVision;
	/** Level 0..1 and colour (linear) of the light in the player's hands. */
	float held;
	final float[] heldColor = {1f, 0.8f, 0.5f};
	/** Seconds of game time, for waves, wind and clouds; stands still while the game is paused. */
	float seconds;

	private Level world;
	private final BlockPos.MutableBlockPos eye = new BlockPos.MutableBlockPos();

	/** {@code dt}: seconds since the last frame. */
	void update(Minecraft client, LightSettings settings, float partial, float dt) {
		ClientLevel level = client.level;
		if (level == null) return;
		boolean fresh = level != world;
		world = level;
		seconds = (float) ((level.getGameTime() % 1_200_000L + (double) partial) / 20.0);

		dimension = level.dimension() == Level.END ? 2 : level.dimensionType().hasSkyLight() ? 0
				: level.dimensionType().hasCeiling() ? 1 : 3;
		rain = level.getRainLevel(partial);
		thunder = level.getThunderLevel(partial);
		long time = level.getOverworldClockTime();
		moonPhase = Math.floorMod(time / 24000L, 8L);
		double f = ((Math.floorMod(time, 24000L) + (double) partial) / 24000.0) - 0.25;
		f -= Math.floor(f);
		double d = 0.5 - Math.cos(f * Math.PI) / 2.0;
		double a = (f * 2.0 + d) / 3.0 * Math.PI * 2.0;
		angle = (float) a;
		sun.set((float) -Math.sin(a), (float) (Math.cos(a) * Math.cos(TILT)), (float) (Math.cos(a) * Math.sin(TILT)));
		day = sun.y > -0.03f;
		light.set(sun);
		if (!day) light.negate();
		fade = dimension == 0 ? smooth(-0.03f, 0.06f, light.y) : 0f;

		Camera camera = client.gameRenderer.getMainCamera();
		LocalPlayer player = client.player;
		FogType in = camera.getFluidInCamera();
		medium = in == FogType.WATER ? WATER : in == FogType.LAVA ? LAVA : in == FogType.POWDER_SNOW ? SNOW : AIR;
		if (player != null && medium != LAVA && medium != SNOW
				&& (player.hasEffect(MobEffects.BLINDNESS) || player.hasEffect(MobEffects.DARKNESS))) {
			medium = BLIND;
		}
		var at = camera.position();
		float sky = level.getBrightness(LightLayer.SKY, eye.set(at.x, at.y, at.z)) / 15f;
		eyeSky = fresh ? sky : eyeSky + (sky - eyeSky) * (1f - (float) Math.exp(-dt * 2.5f));

		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		nightVision = cfg.fullbright ? (float) cfg.fullbrightStrength
				: player != null && player.hasEffect(MobEffects.NIGHT_VISION) ? GameRenderer.getNightVisionScale(player, partial) : 0f;

		float want = 0f;
		if (settings.handLight && player != null && !player.isSpectator()) {
			want = Math.max(hand(player.getMainHandItem()), hand(player.getOffhandItem()));
		}
		held = fresh ? want : held + (want - held) * (1f - (float) Math.exp(-dt * 12f));
		if (held < 0.02f) held = 0f;
	}

	/** Light level 0..1 of an item in the hand; a brighter one than before sets the colour. */
	private float hand(ItemStack stack) {
		if (stack.isEmpty()) return 0f;
		int level = 0;
		var block = Blocks.LAVA;
		if (stack.getItem() instanceof BlockItem item) {
			block = item.getBlock();
			level = block.defaultBlockState().getLightEmission();
		} else if (stack.is(Items.LAVA_BUCKET) || stack.is(Items.BLAZE_ROD) || stack.is(Items.BLAZE_POWDER)) {
			level = stack.is(Items.LAVA_BUCKET) ? 15 : 8;
		} else if (stack.is(Items.GLOWSTONE_DUST) || stack.is(Items.NETHER_STAR) || stack.is(Items.GLOW_INK_SAC)) {
			block = Blocks.GLOWSTONE;
			level = stack.is(Items.NETHER_STAR) ? 12 : 7;
		}
		if (level == 0) return 0f;
		// as lampTint() in lamp.glsl does it
		float[] c = BlockLightColors.of(block);
		float peak = Math.max(1e-3f, Math.max(c[0], Math.max(c[1], c[2])));
		float r = (float) Math.pow(c[0] / peak, 1.1), g = (float) Math.pow(c[1] / peak, 1.1), b = (float) Math.pow(c[2] / peak, 1.1);
		float k = 1f / Math.max(0.2126f * r + 0.7152f * g + 0.0722f * b, 0.28f);
		heldColor[0] = r * k;
		heldColor[1] = g * k;
		heldColor[2] = b * k;
		// held low in front of the body, it lights a little less than one on a wall
		return level * 0.93f / 15f;
	}

	static float smooth(float a, float b, float x) {
		float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
		return t * t * (3f - 2f * t);
	}
}
