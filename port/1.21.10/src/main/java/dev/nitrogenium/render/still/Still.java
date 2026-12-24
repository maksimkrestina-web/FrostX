package dev.nitrogenium.render.still;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A thing that stands still, finished: its vertices relative to its block, one part for each way of drawing. */
public final class Still {
	/** For things the game always draws itself. */
	static final Still NEVER = new Still(new Part[0]);

	/** Vertices of one render type. */
	static final class Part {
		final Bucket into;
		final int vertices;
		/** x y z of each vertex, and all that follows in it. */
		final float[] at;
		final long[] rest;

		Part(Bucket into, int vertices, float[] at, long[] rest) {
			this.into = into;
			this.vertices = vertices;
			this.at = at;
			this.rest = rest;
		}
	}

	final Part[] parts;
	/** Beyond this distance it is not drawn. */
	double far;
	/** What it was made from: a change means that it has to be made again. */
	Object first, second;
	boolean detail;
	BlockState state;
	int light, otherLight;
	/** The other half of a double chest or bed. */
	BlockEntity other;
	/** Its chunk was built anew: state and light have to be looked at once. */
	boolean doubtful;

	Still(Part[] parts) {
		this.parts = parts;
	}

	/** What is kept when a section with these things is built anew. */
	public static Still[] carry(BlockEntity[] old, Still[] had, BlockEntity[] now) {
		if (now == null) return null;
		Still[] keep = new Still[now.length];
		if (old == null || had == null) return keep;
		for (int i = 0, j = 0; i < now.length; i++) {
			// the order hardly ever changes
			for (int k = 0; k < old.length; k++, j++) {
				if (j >= old.length) j = 0;
				if (old[j] != now[i]) continue;
				Still s = had[j];
				if (s != null && s != NEVER) s.doubtful = true;
				keep[i] = s;
				break;
			}
		}
		return keep;
	}
}
