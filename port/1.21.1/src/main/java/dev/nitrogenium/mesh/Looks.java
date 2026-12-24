package dev.nitrogenium.mesh;

import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.compat.Mixed;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.render.terrain.TerrainMaterial;
import dev.nitrogenium.terrain.TerrainPass;
import dev.nitrogenium.terrain.TerrainPass;
import dev.nitrogenium.terrain.TerrainPass;
import dev.nitrogenium.terrain.TerrainPass;
import dev.nitrogenium.terrain.TerrainPass;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.client.resources.model.WeightedBakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedEntry;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.commons.lang3.tuple.Pair;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Predicate;
import java.util.function.Predicate;
import java.util.function.Predicate;
import java.util.function.Predicate;

/**
 * What the mesher has to know about block states and their models, asked of the game once and kept. One for a world: when
 * models or video settings change the world gets a new one.
 */
public final class Looks {
	static final Direction[] DIRECTIONS = Direction.values();
	private static final Part[][] NOTHING = {};

	final ClientLevel level;
	final BlockColors colors;
	/** Smooth lighting; nothing is drawn between two blocks of leaves; another mod has a say in which sides are drawn. */
	final boolean smooth, leavesJoined, askSides;
	/** The fixed shade of a side: twice its direction, one more if the model wants shade. */
	final float[] shade = new float[12];
	/** Textures of the liquids: u, v of the near and the far corner of still, flowing, and what one sees through glass. */
	final TextureAtlasSprite[] still = new TextureAtlasSprite[3], flowing = new TextureAtlasSprite[3];
	final TextureAtlasSprite overlay;
	/** Bits of their animations. */
	final long[] stillAnimation = new long[3], flowingAnimation = new long[3];

	private final BlockRenderDispatcher models;
	private final Map<BakedModel, Part> parts = new IdentityHashMap<>();
	private int count;

	/** A model of a kind that only the game (or another mod) knows how to draw. */
	private static final class Foreign extends RuntimeException {
		Foreign(String what) {
			super(what, null, false, false);
		}
	}

	public Looks(ClientLevel level) {
		this.level = level;
		Minecraft client = Minecraft.getInstance();
		models = client.getBlockRenderer();
		colors = client.getBlockColors();
		smooth = Minecraft.useAmbientOcclusion();
		leavesJoined = NitrogeniumConfig.get().leavesCulling;
		askSides = Mixed.other(Block.class, Direction.class) != null;
		for (Direction d : DIRECTIONS) {
			shade[d.ordinal() * 2] = level.getShade(d, false);
			shade[d.ordinal() * 2 + 1] = level.getShade(d, true);
		}
		LiquidBlockRenderer liquids = models.liquidBlockRenderer;
		still[1] = liquids.waterIcons[0];
		flowing[1] = liquids.waterIcons[1];
		still[2] = liquids.lavaIcons[0];
		flowing[2] = liquids.lavaIcons[1];
		overlay = liquids.waterOverlay;
		for (int i = 1; i < 3; i++) {
			stillAnimation[i] = Animations.mask(still[i]);
			flowingAnimation[i] = Animations.mask(flowing[i]);
		}
	}

	/** Notes a block entity that something is drawn for; the last list is for those drawn wherever one looks. */
	<E extends BlockEntity> void sort(E e, List<BlockEntity> near, List<BlockEntity> everywhere) {
		BlockEntityRenderer<E> r = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(e);
		if (r != null) (r.shouldRenderOffScreen(e) ? everywhere : near).add(e);
	}

	/** Any thread. */
	Look of(BlockState s) {
		Look l = ((LookHolder) (Object) s).nitrogenium$look();
		return l != null && l.owner == this ? l : make(s);
	}

	private synchronized Look make(BlockState s) {
		LookHolder holder = (LookHolder) (Object) s;
		Look l = holder.nitrogenium$look();
		if (l != null && l.owner == this) return l;
		l = build(s, ++count);
		holder.nitrogenium$look(l);
		return l;
	}

	/** For somebody else than the mesher: not kept. */
	synchronized Look fresh(BlockState s) {
		return build(s, 0);
	}

	/** How many there are. */
	synchronized int count() {
		return count;
	}

	private Look build(BlockState s, int id) {
		Block block = s.getBlock();
		boolean ask = s.hasBlockEntity() || block.hasDynamicShape() || !"minecraft".equals(BuiltInRegistries.BLOCK.getKey(block).getNamespace());
		FluidState liquid = s.getFluidState();
		boolean model = s.getRenderShape() == RenderShape.MODEL, foreign = false, hides = true;
		Part[][] parts = NOTHING;
		int[] upTo = null;
		Part[][] pieces = null;
		int[][] pieceUpTo = null;
		boolean smooth = false;
		if (model) {
			try {
				BakedModel m = models.getBlockModel(s);
				smooth = m.useAmbientOcclusion();
				if (m.getClass() != MultiPartBakedModel.class) {
					Part[] variants = variants(m);
					parts = new Part[variants.length][];
					for (int i = 0; i < parts.length; i++) parts[i] = new Part[]{variants[i]};
					upTo = weights(m);
				} else {
					List<Part[]> all = new ArrayList<>();
					List<int[]> weights = new ArrayList<>();
					boolean fixed = true;
					for (Pair<Predicate<BlockState>, BakedModel> piece : ((MultiPartBakedModel) m).selectors) {
						if (!piece.getLeft().test(s)) continue;
						all.add(variants(piece.getRight()));
						int[] w = weights(piece.getRight());
						weights.add(w);
						fixed &= w == null;
					}
					if (fixed) {
						parts = new Part[1][all.size()];
						for (int i = 0; i < all.size(); i++) parts[0][i] = all.get(i)[0];
					} else {
						pieces = all.toArray(new Part[0][]);
						pieceUpTo = weights.toArray(new int[0][]);
						hides = false;
					}
				}
				for (Part[] line : parts) for (Part p : line) if (p.sides[Part.ALWAYS].length != 0) hides = false;
			} catch (Foreign e) {
				foreign = true;
			}
		}
		int covers = 0, bare = 0, thin = 0;
		for (int d = 0; d < 6; d++) {
			VoxelShape shape = side(s, DIRECTIONS[d]);
			if (shape == Shapes.block() || Block.isShapeFullBlock(shape)) covers |= 1 << d;
			else if (shape.isEmpty()) bare |= 1 << d;
			if (s.getFaceOcclusionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, DIRECTIONS[d]).isEmpty()) thin |= 1 << d;
		}
		int kind = 0;
		if (!liquid.isEmpty()) {
			Fluid f = liquid.getType();
			kind = f == Fluids.WATER || f == Fluids.FLOWING_WATER ? 1 : f == Fluids.LAVA || f == Fluids.FLOWING_LAVA ? 2 : 0;
			if (kind == 0 || FluidRenderHandlerRegistry.INSTANCE.getOverride(f) != null) foreign = true;
			hides = false;
		}
		boolean entity = s.hasBlockEntity(), drawn = pieces != null || upTo != null || parts.length != 0 && parts[0].length != 0;
		int cell = id;
		if (s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) cell |= Look.SOLID;
		if (covers == 63) cell |= Look.COVERS;
		if (s.isAir()) cell |= Look.AIR;
		if (drawn || foreign || kind != 0 || entity) cell |= Look.SHOWN;
		if (hides && !entity && !foreign) cell |= Look.HIDES;
		if (ask) cell |= Look.ASK;
		if (foreign) cell |= Look.FOREIGN;
		if (!ask && (!s.isViewBlocking(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) || s.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) == 0)) cell |= Look.PASSES;
		Look l = new Look(this, s, cell);
		l.covers = covers;
		l.bare = bare;
		l.thin = thin;
		l.emission = s.getLightEmission();
		if (!ask) {
			l.open = s.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			l.glows = s.emissiveRendering(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			l.whole = s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		}
		l.moved = s.hasOffsetFunction();
		l.leaves = block instanceof LeavesBlock;
		l.entity = entity;
		l.layer = TerrainPass.index(ItemBlockRenderTypes.getChunkRenderType(s));
		l.material = TerrainMaterial.classify(s);
		l.parts = drawn && pieces == null ? parts : null;
		l.upTo = upTo;
		l.pieces = pieces;
		l.pieceUpTo = pieceUpTo;
		l.smooth = smooth;
		l.wall = s.isSolid();
		l.stops = s.blocksMotion();
		if (kind != 0) {
			l.liquid = kind;
			l.liquidLayer = TerrainPass.index(ItemBlockRenderTypes.getRenderLayer(liquid));
			l.height = liquid.getOwnHeight();
			for (int d = 0; d < 6; d++) if (Liquids.hides(s, d ^ 1, 1f)) l.holds |= 1 << d;
		}
		return l;
	}

	/** The variants of a model, one for models that look the same everywhere. */
	private Part[] variants(BakedModel m) {
		if (m.getClass() != WeightedBakedModel.class) return new Part[]{part(m)};
		List<WeightedEntry.Wrapper<BakedModel>> list = ((WeightedBakedModel) m).list;
		Part[] all = new Part[list.size()];
		for (int i = 0; i < all.length; i++) all[i] = part(list.get(i).data());
		return all;
	}

	/** Weights of the variants added up, null if there is only one. */
	private static int[] weights(BakedModel m) {
		if (m.getClass() != WeightedBakedModel.class) return null;
		List<WeightedEntry.Wrapper<BakedModel>> list = ((WeightedBakedModel) m).list;
		int[] all = new int[list.size()];
		for (int i = 0, sum = 0; i < all.length; i++) all[i] = sum += list.get(i).weight().asInt();
		return all;
	}

	/** A model as the mesher wants it. */
	private Part part(BakedModel from) {
		Part p = parts.get(from);
		if (p != null) return p;
		if (from.getClass() != SimpleBakedModel.class) throw new Foreign(from.getClass().getName());
		Side[][] sides = new Side[7][];
		RandomSource any = RandomSource.create(42L);
		for (int d = 0; d < 7; d++) {
			List<BakedQuad> quads = from.getQuads(null, d == Part.ALWAYS ? null : DIRECTIONS[d], any);
			sides[d] = new Side[quads.size()];
			for (int i = 0; i < sides[d].length; i++) sides[d][i] = side(quads.get(i));
		}
		parts.put(from, p = new Part(sides, from.useAmbientOcclusion()));
		return p;
	}

	/** What a block hides of the block at this side of it. */
	static VoxelShape side(BlockState s, Direction d) {
		return s.canOcclude() ? s.getFaceOcclusionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, d) : Shapes.empty();
	}

	private static Side side(BakedQuad q) {
		int[] from = q.getVertices();
		if (from.length != 32) throw new Foreign("quads of another form");
		float[] at = new float[12];
		int[] uv = new int[4];
		for (int v = 0; v < 4; v++) {
			int n = v * 8;
			for (int a = 0; a < 3; a++) at[v * 3 + a] = Float.intBitsToFloat(from[n + a]);
			if (from[n + 3] != -1) throw new Foreign("a coloured model");
			uv[v] = Packer.texture(Float.intBitsToFloat(from[n + 4])) | Packer.texture(Float.intBitsToFloat(from[n + 5])) << 16;
			for (int i = v * 3; i < v * 3 + 3; i++) if (!(at[i] > -7f && at[i] < 8f)) throw new Foreign("a very large model");
		}
		return new Side(at, uv, q.getDirection().ordinal(), q.isShade(), q.getTintIndex(), 0, Animations.mask(q.getSprite()));
	}
}
