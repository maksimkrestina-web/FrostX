package dev.nitrogenium.mesh;

import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.world.level.block.state.BlockState;

/** A block state as the mesher sees it. Made once, see {@link Looks}. */
public final class Look {
	/** A cell of the mesher: the number of the look below, what is asked most often above. */
	static final int ID = (1 << 20) - 1;
	/** Nothing can be seen through it; it fills all sides of its block; light gets around its corner; the empty block. */
	static final int SOLID = 1 << 20, COVERS = 1 << 21, PASSES = 1 << 22, AIR = 1 << 23;
	/** There is something to draw or to note; that all disappears if the six blocks around cover it. */
	static final int SHOWN = 1 << 24, HIDES = 1 << 25;
	/** Some of the answers depend on the place. */
	static final int ASK = 1 << 26;
	/** The game has to draw it, with the whole section. */
	static final int FOREIGN = 1 << 27;

	final Looks owner;
	final BlockState state;
	final int cell;
	/** Sides (a bit for each) that it fills completely, and those where it leaves everything open. */
	int covers, bare;
	/** How bright a corner next to it is. */
	float open = 1f;
	int emission;
	/** Shines on its own whatever the light is; its collision shape is a whole block; it is moved a little by its place. */
	boolean glows, whole, moved, leaves, entity;
	/** The layer of all its quads; -1: each has its own. */
	int layer;
	/** For the shaders. */
	int material;

	/** The parts of its model. More than one line: one of them is drawn, chosen by the place. */
	Part[][] parts;
	/** For the choice: weights added up. */
	int[] upTo;
	/** A model that has to be asked for its parts at every place. */
	BlockStateModel model;

	/** Colours of its quads. */
	BlockTintSource[] tints;

	/** Water 1, lava 2, 0 without a liquid. */
	int liquid, liquidLayer;
	float height;
	/** Sides where the block itself hides its liquid. */
	int holds;
	/** Counts as a wall for the surface of a liquid; and stops its flow. */
	boolean wall, stops;

	Look(Looks owner, BlockState state, int cell) {
		this.owner = owner;
		this.state = state;
		this.cell = cell;
	}
}
