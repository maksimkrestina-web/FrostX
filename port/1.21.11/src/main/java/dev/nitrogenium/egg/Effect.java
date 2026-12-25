package dev.nitrogenium.egg;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.Nitrogenium;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.OptionalInt;

/** One effect at a time over the finished picture of the world, below the interface. Costs nothing while there is none. */
public final class Effect {
	/** Time stands still; the way up from the deep; a jerk of the picture; green light at the horizon. */
	public static final int STOP = 1, CURSE = 2, JERK = 3, FLASH = 4;
	private static final float[] LENGTH = {0, 4.6f, 3.2f, 0.45f, 3.5f};

	private static int kind;
	private static long began;
	private static boolean failed;
	private static RenderPipeline pipeline;
	private static GpuTexture copy;
	private static GpuTextureView copyView;
	private static GpuBuffer numbers;

	private Effect() {
	}

	/** False if there is one already. */
	public static boolean start(int what) {
		if (failed || kind != 0) return false;
		kind = what;
		began = System.nanoTime();
		return true;
	}

	public static boolean running() {
		return kind != 0;
	}

	/** The world is drawn, the interface is not. */
	public static void draw(Minecraft client) {
		if (kind == 0) return;
		float t = (System.nanoTime() - began) / 1e9f;
		if (t >= LENGTH[kind] || client.level == null) {
			kind = 0;
			free();
			return;
		}
		ByteBuffer b = MemoryUtil.memAlloc(32);
		try {
			RenderTarget main = client.getMainRenderTarget();
			var device = RenderSystem.getDevice();
			if (pipeline == null) {
				pipeline = RenderPipeline.builder().withLocation(id("pipeline/egg")).withVertexShader(id("far/finish")).withFragmentShader(id("egg/effect"))
						.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withUniform("Egg", UniformType.UNIFORM_BUFFER).withSampler("Picture")
						.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withoutBlend().build();
			}
			if (copy == null || copy.getWidth(0) != main.width || copy.getHeight(0) != main.height) {
				free();
				copy = device.createTexture(() -> "nitrogenium egg", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, main.width, main.height, 1, 1);
				copyView = device.createTextureView(copy);
				numbers = device.createBuffer(() -> "nitrogenium egg", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 32);
			}
			float pitch = client.gameRenderer.getMainCamera().xRot(), fov = client.options.fov().get();
			float horizon = 0.5f + 0.5f * (float) (Math.tan(Math.toRadians(Math.max(-60, Math.min(60, pitch)))) / Math.tan(Math.toRadians(fov / 2)));
			b.putFloat(kind).putFloat(t).putFloat(LENGTH[kind]).putFloat((float) main.width / main.height).putFloat(horizon).putFloat(main.height).putFloat(0f).putFloat(0f).flip();
			CommandEncoder c = device.createCommandEncoder();
			c.writeToBuffer(numbers.slice(), b);
			c.copyTextureToTexture(main.getColorTexture(), copy, 0, 0, 0, 0, 0, main.width, main.height);
			try (RenderPass p = c.createRenderPass(() -> "nitrogenium egg", main.getColorTextureView(), OptionalInt.empty())) {
				p.setPipeline(pipeline);
				p.setUniform("Egg", numbers.slice());
				p.bindTexture("Picture", copyView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				p.draw(0, 3);
			}
		} catch (Throwable e) {
			failed = true;
			kind = 0;
			Nitrogenium.LOGGER.warn("[Nitrogenium] An effect is switched off", e);
		} finally {
			MemoryUtil.memFree(b);
		}
	}

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, name);
	}

	private static void free() {
		if (copy == null) return;
		copyView.close();
		copy.close();
		numbers.close();
		copy = null;
		copyView = null;
		numbers = null;
	}
}
