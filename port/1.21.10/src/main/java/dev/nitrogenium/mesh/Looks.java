package dev.nitrogenium.mesh;

import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.compat.Mixed;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.render.terrain.TerrainMaterial;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.SimpleModelWrapper;
import net.minecraft.client.renderer.block.model.SingleVariant;
import net.minecraft.client.renderer.block.model.multipart.MultiPartModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.QuadCollection;
import net.minecraft.client.resources.model.WeightedVariants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the mesher has to know about block states and their models, asked of the game once and kept. One for a world: when
 * models or video settings change the world gets a new one.
 */
public final class Looks {
	static final Direction[] DIRECTIONS = Direction.values();
	private static final Part[][] NOTHING = {};

	final ClientLevel level;
	final BlockColors colors;
	/** Smooth lighting; deep inside a crown nothing is drawn between two blocks of leaves; another mod has a say in which sides are drawn. */
	final boolean smooth, leavesJoined, askSides;
	/** The fixed shade of a side: twice its direction, one more if the model wants shade. */
	final float[] shade = new float[12];
	/** Textures of the liquids: u, v of the near and the far corner of still, flowing, and what one sees through glass. */
	final TextureAtlasSprite[] still = new TextureAtlasSprite[3], flowing = new TextureAtlasSprite[3];
	final TextureAtlasSprite overlay;
	/** Bits of their animations. */
	final long[] stillAnimation = new long[3], flowingAnimation = new long[3];

	private final BlockRenderDispatcher models;
	private final Map<BlockModelPart, Part> parts = new IdentityHashMap<>();
	private final RandomSource any = RandomSource.create(42L);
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

	/** Whether the engine keeps a block entity for its section. */
	<E extends BlockEntity> boolean renders(E e) {
		BlockEntityRenderer<E, ?> r = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(e);
		return r != null && !r.shouldRenderOffScreen();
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
		BlockStateModel asked = null;
		if (model) {
			try {
				BlockStateModel m = models.getBlockModel(s);
				if (m.getClass() == WeightedVariants.class) {
					List<Weighted<BlockStateModel>> list = ((WeightedVariants) m).list.unwrap();
					parts = new Part[list.size()][];
					upTo = new int[list.size()];
					int sum = 0;
					for (int i = 0; i < parts.length; i++) {
						parts[i] = same(list.get(i).value());
						if (parts[i] == null) asked = m;
						upTo[i] = sum += list.get(i).weight();
					}
				} else {
					parts = new Part[][]{same(m)};
					if (parts[0] == null) asked = m;
				}
				if (asked != null) {
					check(asked);
					parts = NOTHING;
					upTo = null;
					hides = false;
				}
				for (Part[] line : parts) for (Part p : line) if (p.sides[Part.ALWAYS].length != 0) hides = false;
			} catch (Foreign e) {
				foreign = true;
			}
		}
		int covers = 0, bare = 0;
		for (int d = 0; d < 6; d++) {
			VoxelShape shape = s.getFaceOcclusionShape(DIRECTIONS[d]);
			if (shape == Shapes.block()) covers |= 1 << d;
			else if (shape == Shapes.empty()) bare |= 1 << d;
		}
		int kind = 0;
		if (!liquid.isEmpty()) {
			Fluid f = liquid.getType();
			kind = f == Fluids.WATER || f == Fluids.FLOWING_WATER ? 1 : f == Fluids.LAVA || f == Fluids.FLOWING_LAVA ? 2 : 0;
			if (kind == 0 || FluidRenderHandlerRegistry.INSTANCE.getOverride(f) != null) foreign = true;
			hides = false;
		}
		boolean entity = s.hasBlockEntity(), drawn = asked != null || upTo != null || parts.length != 0 && parts[0].length != 0;
		int cell = id;
		if (s.isSolidRender()) cell |= Look.SOLID;
		if (covers == 63) cell |= Look.COVERS;
		if (s.isAir()) cell |= Look.AIR;
		if (drawn || foreign || kind != 0 || entity) cell |= Look.SHOWN;
		if (hides && !entity && !foreign) cell |= Look.HIDES;
		if (ask) cell |= Look.ASK;
		if (foreign) cell |= Look.FOREIGN;
		if (!ask && (!s.isViewBlocking(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) || s.getLightBlock() == 0)) cell |= Look.PASSES;
		Look l = new Look(this, s, cell);
		l.covers = covers;
		l.bare = bare;
		l.emission = s.getLightEmission();
		if (!ask) {
			l.open = s.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			l.glows = s.emissiveRendering(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			l.whole = s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		}
		l.moved = s.hasOffsetFunction();
		l.leaves = block instanceof LeavesBlock;
		l.entity = entity;
		l.layer = ItemBlockRenderTypes.getChunkRenderType(s).ordinal();
		l.material = TerrainMaterial.classify(s);
		l.parts = drawn && asked == null ? parts : null;
		l.upTo = upTo;
		l.model = asked;
		l.wall = s.isSolid();
		l.stops = s.blocksMotion();
		if (kind != 0) {
			l.liquid = kind;
			l.liquidLayer = ItemBlockRenderTypes.getRenderLayer(liquid).ordinal();
			l.height = liquid.getOwnHeight();
			for (int d = 0; d < 6; d++) if (Liquids.hides(s, d ^ 1, 1f)) l.holds |= 1 << d;
		}
		return l;
	}

	/** The parts of a model that looks the same everywhere, null if it does not. */
	private Part[] same(BlockStateModel m) {
		if (m.getClass() == SingleVariant.class) return new Part[]{part(m.collectParts(any).getFirst())};
		if (m.getClass() != MultiPartModel.class) return null;
		m.collectParts(any);
		List<Part> all = new ArrayList<>();
		for (BlockStateModel piece : ((MultiPartModel) m).models) {
			Part[] some = same(piece);
			if (some == null) return null;
			all.addAll(List.of(some));
		}
		return all.toArray(new Part[0]);
	}

	/** Whether all pieces of a model are of the game's own kinds. */
	private void check(BlockStateModel m) {
		if (m.getClass() == SingleVariant.class) {
			part(m.collectParts(any).getFirst());
		} else if (m.getClass() == MultiPartModel.class) {
			m.collectParts(any);
			for (BlockStateModel piece : ((MultiPartModel) m).models) check(piece);
		} else if (m.getClass() == WeightedVariants.class) {
			for (Weighted<BlockStateModel> w : ((WeightedVariants) m).list.unwrap()) check(w.value());
		} else {
			throw new Foreign(m.getClass().getName());
		}
	}

	/** The parts of a model that looks different at every place. Any thread. */
	Part[] parts(Look k, long seed) {
		List<BlockModelPart> list = k.model.collectParts(RandomSource.create(seed));
		Part[] out = new Part[list.size()];
		for (int i = 0; i < out.length; i++) out[i] = part(list.get(i));
		return out;
	}

	/** A part of a model as the mesher wants it. Any thread. */
	synchronized Part part(BlockModelPart from) {
		Part p = parts.get(from);
		if (p != null) return p;
		if (from.getClass() != SimpleModelWrapper.class || ((SimpleModelWrapper) from).quads().getClass() != QuadCollection.class) throw new Foreign(from.getClass().getName());
		Side[][] sides = new Side[7][];
		for (int d = 0; d < 7; d++) {
			List<BakedQuad> quads = from.getQuads(d == Part.ALWAYS ? null : DIRECTIONS[d]);
			sides[d] = new Side[quads.size()];
			for (int i = 0; i < sides[d].length; i++) sides[d][i] = side(quads.get(i));
		}
		parts.put(from, p = new Part(sides, from.useAmbientOcclusion()));
		return p;
	}

	private static Side side(BakedQuad q) {
		int[] from = q.vertices();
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
		return new Side(at, uv, q.direction().ordinal(), q.shade(), q.tintIndex(), q.lightEmission(), Animations.mask(q.sprite()));
	}
}
