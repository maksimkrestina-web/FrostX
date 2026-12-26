package dev.nitrogenium.config;

import dev.nitrogenium.config.NitrogeniumConfig.FarDetail;
import dev.nitrogenium.config.NitrogeniumConfig.FarHaze;
import dev.nitrogenium.config.NitrogeniumConfig.FarPlants;

/** Settings of the far world that go together. */
public enum FarProfile {
	PHONE(64, FarDetail.LOW, false, false, false, false, FarPlants.NEAR, FarHaze.NORMAL),
	BALANCED(64, FarDetail.MEDIUM, true, true, true, true, FarPlants.NEAR, FarHaze.NORMAL),
	BEAUTIFUL(128, FarDetail.HIGH, true, true, true, true, FarPlants.FAR, FarHaze.NORMAL),
	MAXIMUM(256, FarDetail.ULTRA, true, true, true, true, FarPlants.FAR, FarHaze.LIGHT);

	private final int distance;
	private final FarDetail detail;
	private final boolean shapes, water, corners, smooth;
	private final FarPlants plants;
	private final FarHaze haze;

	FarProfile(int distance, FarDetail detail, boolean shapes, boolean water, boolean corners, boolean smooth, FarPlants plants, FarHaze haze) {
		this.distance = distance;
		this.detail = detail;
		this.shapes = shapes;
		this.water = water;
		this.corners = corners;
		this.smooth = smooth;
		this.plants = plants;
		this.haze = haze;
	}

	public void apply(NitrogeniumConfig c) {
		c.farDistance = distance;
		c.farDetail = detail;
		c.farShapes = shapes;
		c.farWater = water;
		c.farCorners = corners;
		c.farSmooth = smooth;
		c.farTextures = true;
		c.farShadows = shapes;
		c.farPlants = plants;
		c.farHaze = haze;
	}

	/** The one these settings are, or null. */
	public static FarProfile of(NitrogeniumConfig c) {
		for (FarProfile p : values()) {
			if (c.farDistance == p.distance && c.farDetail == p.detail && c.farShapes == p.shapes && c.farWater == p.water && c.farCorners == p.corners && c.farSmooth == p.smooth
					&& c.farTextures && c.farShadows == p.shapes && c.farPlants == p.plants && c.farHaze == p.haze) return p;
		}
		return null;
	}
}
