package dev.nitrogenium.core.detect;

/**
 * Snapshot of everything Nitrogenium knows about the device. Created in two phases: {@link
 * EnvironmentDetector#detectEarly()} (JVM/OS only) and {@link EnvironmentDetector#probeGl()}
 * (needs the GL context, render thread only). Immutable; the detector swaps the reference.
 */
public record EnvironmentInfo(
		Launcher launcher,
		boolean android,
		String arch,
		int cpuCores,
		int bigCores,
		String soc,
		long heapMaxMb,
		long deviceRamMb,
		GraphicsBackend backend,
		GpuVendor gpuVendor,
		String glRenderer,
		String glVendor,
		String glVersion,
		boolean glProbed,
		DriverProfile driver) {

	public boolean isArm64() {
		return "aarch64".equals(arch) || "arm64".equals(arch);
	}

	/** Short GPU label for the GUI, e.g. "Adreno (TM) 740" or the vendor name. */
	public String gpuLabel() {
		if (glRenderer != null && !glRenderer.isBlank()) {
			String r = glRenderer;
			int paren = r.indexOf('(');
			// "ANGLE (Qualcomm, Adreno (TM) 740, OpenGL ES 3.2)" / "zink (Adreno ...)" -> keep the inner GPU part
			if (paren >= 0 && (backend == GraphicsBackend.ANGLE || backend == GraphicsBackend.ZINK)) {
				String inner = r.substring(paren + 1);
				int comma = inner.indexOf(',');
				if (backend == GraphicsBackend.ANGLE && comma >= 0) {
					inner = inner.substring(comma + 1).trim();
					int next = inner.indexOf(',');
					if (next >= 0) inner = inner.substring(0, next);
				}
				if (inner.endsWith(")")) inner = inner.substring(0, inner.length() - 1);
				r = inner.trim();
			}
			return r.length() > 40 ? r.substring(0, 40) : r;
		}
		return gpuVendor.displayName();
	}

	EnvironmentInfo withGl(GraphicsBackend backend, GpuVendor vendor, String renderer, String glVendor, String version,
			DriverProfile driver) {
		return new EnvironmentInfo(launcher, android, arch, cpuCores, bigCores, soc, heapMaxMb, deviceRamMb,
				backend, vendor, renderer, glVendor, version, true, driver);
	}
}
