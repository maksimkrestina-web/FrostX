package dev.nitrogenium.render.region;

/** Implemented by mixin on a compiled section mesh: its layers in region arenas, and whether it has any others. */
public interface ArenaMesh {
	/** Per arena layer, null where there is none; null if the mesh has no layer in an arena. */
	ArenaSlice[] nitrogenium$arenaSlices();

	void nitrogenium$setArenaSlice(int layer, ArenaSlice slice);

	/** Whether some layer is drawn the game's way. */
	boolean nitrogenium$hasOtherLayers();
}
