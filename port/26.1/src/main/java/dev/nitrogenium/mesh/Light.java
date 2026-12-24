package dev.nitrogenium.mesh;

import dev.nitrogenium.compat.Mixed;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.BlockLightEngine;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.lighting.SkyLightEngine;
import net.minecraft.world.level.lighting.SkyLightSectionStorage;

import java.util.Arrays;

/** Lamp light and sky light of a section and the 26 around it, read from the game's arrays instead of being asked for block by block. */
final class Light {
	/** Another mod changes the light of single blocks (lamps in the hand): the game has to be asked for every one. */
	final boolean byGame;
	private final LayerLightEventListener lampLight, skyLight;
	/** The game's own light engine, whose arrays can be read. */
	private final boolean direct;
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private int x, y, z;

	/** Per section: its arrays; without one the light is the same everywhere. */
	private final DataLayer[] lamps = new DataLayer[27], skies = new DataLayer[27];
	private final int[] sky = new int[27];
	/** The array is that of a section above: its lowest layer counts. */
	private final boolean[] above = new boolean[27], ready = new boolean[27];

	Light(ClientLevel level) {
		lampLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
		skyLight = level.getLightEngine().getLayerListener(LightLayer.SKY);
		direct = (lampLight.getClass() == BlockLightEngine.class || lampLight == LayerLightEventListener.DummyLightLayerEventListener.INSTANCE)
				&& (skyLight.getClass() == SkyLightEngine.class || skyLight == LayerLightEventListener.DummyLightLayerEventListener.INSTANCE);
		byGame = Mixed.other(LevelRenderer.class, BlockAndTintGetter.class) != null;
	}

	/** The section is about to be made. */
	void begin(int x, int y, int z) {
		this.x = x - 1;
		this.y = y - 1;
		this.z = z - 1;
		Arrays.fill(ready, false);
	}

	/** Light of a block of one of the 27 sections, as a vertex carries it. */
	int at(int section, int x, int y, int z) {
		if (!direct) {
			pos.set((this.x + section % 3 << 4) + x, (this.y + section / 9 << 4) + y, (this.z + section / 3 % 3 << 4) + z);
			return lampLight.getLightValue(pos) << 4 | skyLight.getLightValue(pos) << 20;
		}
		if (!ready[section]) find(section);
		DataLayer l = lamps[section], s = skies[section];
		return (l == null ? 0 : l.get(x, y, z) << 4) | (s == null ? sky[section] : s.get(x, above[section] ? 0 : y, z)) << 20;
	}

	private void find(int section) {
		ready[section] = true;
		int level = y + section / 9;
		long node = SectionPos.asLong(x + section % 3, level, z + section / 3 % 3);
		lamps[section] = lampLight instanceof LightEngine<?, ?> e ? ((DataLayerStorageMap<?>) e.storage.visibleSectionData).getLayer(node) : null;
		skies[section] = null;
		above[section] = false;
		sky[section] = 0;
		if (!(skyLight instanceof LightEngine<?, ?> e)) return;
		sky[section] = 15;
		SkyLightSectionStorage.SkyDataLayerStorageMap map = (SkyLightSectionStorage.SkyDataLayerStorageMap) (Object) e.storage.visibleSectionData;
		int top = map.topSections.get(SectionPos.getZeroNode(node));
		if (top == map.currentLowestY || level >= top) return;
		DataLayer found = map.getLayer(node);
		while (found == null) {
			if (++level >= top) return;
			node = SectionPos.offset(node, Direction.UP);
			found = map.getLayer(node);
			above[section] = true;
		}
		skies[section] = found;
	}
}
