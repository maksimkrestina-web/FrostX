package dev.frostx.core.detect;

import dev.frostx.config.FrostXConfig;

/**
 * Driver workarounds derived from the detected environment. Render subsystems must consult this
 * instead of probing GL capabilities themselves, because several mobile translators advertise
 * extensions they implement incorrectly.
 *
 * @param allowMultiDrawIndirect  glMultiDrawElementsIndirect is trustworthy
 * @param allowPersistentMapping  GL_ARB_buffer_storage persistent/coherent maps are trustworthy
 * @param preferRingBufferStreaming stream with orphaned glBufferSubData ring buffers instead of maps
 * @param suppressGlErrors        never call glGetError in hot paths (each call flushes the GLES bridge)
 * @param maxMipmapLevels         highest mipmap level that is cheap on this GPU
 * @param disableAnisotropy       anisotropic filtering costs too much bandwidth here
 * @param reason                  human readable summary of what was applied and why
 */
public record DriverProfile(
		boolean allowMultiDrawIndirect,
		boolean allowPersistentMapping,
		boolean preferRingBufferStreaming,
		boolean suppressGlErrors,
		int maxMipmapLevels,
		boolean disableAnisotropy,
		String reason) {

	public static final DriverProfile DESKTOP_DEFAULT =
			new DriverProfile(true, true, false, false, 4, false, "desktop OpenGL");

	/** Profile used before the GL context exists: assume the most conservative mobile path. */
	public static final DriverProfile MOBILE_SAFE =
			new DriverProfile(false, false, true, true, 2, true, "mobile (GL not probed yet)");

	static DriverProfile derive(boolean android, GraphicsBackend backend, GpuVendor vendor,
			boolean hasMdi, boolean hasBufferStorage) {
		if (!android && backend == GraphicsBackend.DESKTOP_GL) {
			return new DriverProfile(hasMdi, hasBufferStorage, !hasBufferStorage, false, 4, false, "desktop OpenGL");
		}

		StringBuilder why = new StringBuilder();
		boolean mdiCapableBackend = backend == GraphicsBackend.ZINK || backend == GraphicsBackend.ANGLE
				|| backend == GraphicsBackend.DESKTOP_GL;
		boolean mdi = hasMdi && mdiCapableBackend && vendor != GpuVendor.MALI && vendor != GpuVendor.POWERVR;
		if (hasMdi && !mdi) why.append("MDI off (").append(backend.displayName()).append('/').append(vendor.displayName()).append("); ");

		boolean persistent = hasBufferStorage && (backend == GraphicsBackend.ZINK || backend == GraphicsBackend.DESKTOP_GL)
				&& vendor != GpuVendor.MALI;
		if (!persistent) why.append("ring-buffer streaming; ");

		int mipmaps = switch (backend) {
			case GL4ES, VIRGL -> 2;
			default -> vendor == GpuVendor.POWERVR ? 2 : 4;
		};
		boolean noAniso = backend == GraphicsBackend.GL4ES || vendor == GpuVendor.MALI || vendor == GpuVendor.POWERVR
				|| vendor == GpuVendor.UNKNOWN;
		if (noAniso) why.append("anisotropy off; ");
		why.append("mipmaps<=").append(mipmaps).append("; glGetError suppressed");

		return new DriverProfile(mdi, persistent, !persistent, true, mipmaps, noAniso, why.toString());
	}

	/** Resolves the user's draw-backend choice against what this driver can safely do. */
	public FrostXConfig.DrawBackend resolve(FrostXConfig.DrawBackend requested) {
		if (requested == FrostXConfig.DrawBackend.MDI && !allowMultiDrawIndirect) {
			return FrostXConfig.DrawBackend.BATCHED_GLES;
		}
		if (requested == FrostXConfig.DrawBackend.AUTO) {
			return allowMultiDrawIndirect ? FrostXConfig.DrawBackend.MDI : FrostXConfig.DrawBackend.BATCHED_GLES;
		}
		return requested;
	}
}
