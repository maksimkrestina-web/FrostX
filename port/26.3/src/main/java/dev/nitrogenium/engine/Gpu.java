package dev.nitrogenium.engine;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.backend.opengl.GlBuffer;

/** What the game's graphics device offers of the things the engine can do without, asked once. Vulkan or OpenGL. */
public final class Gpu {
	/** Draw commands that lie in a buffer, each with its own region: one call draws a whole layer. */
	public final boolean indirect;
	/** Several draws of one region in one call, their numbers in arrays (OpenGL) or in one row (Vulkan). */
	final boolean separate, interleaved;
	/** Draws in one call at most. */
	final int mostIndirect, mostInterleaved;
	final int uniformAlignment;
	final GpuDevice device;

	public Gpu(boolean allowIndirect, boolean allowMapped) {
		device = RenderSystem.getDevice();
		DeviceFeatures f = device.getDeviceInfo().features();
		var limits = device.getDeviceInfo().limits();
		indirect = allowIndirect && f.drawIndirect() && f.multiDrawIndirect() && f.nonZeroFirstInstance();
		separate = f.multiDrawDirectSeparate();
		interleaved = f.multiDrawDirectInterleaved();
		mostIndirect = Math.max(1, limits.maxDrawIndirectDrawCount());
		mostInterleaved = Math.max(1, limits.maxMultiDrawDirectInterleavedDrawCount());
		uniformAlignment = Math.max(16, limits.minUniformOffsetAlignment());
	}

	/** The name of a buffer in OpenGL; only the shadow maps ask, and there are none with Vulkan. */
	static int name(GpuBuffer b) {
		return ((GlBuffer) b).handle;
	}

	@Override
	public String toString() {
		return device.getDeviceInfo().backendName() + (indirect ? ", indirect" : ", direct");
	}
}
