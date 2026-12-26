package dev.nitrogenium.mesh;

import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.compat.Mixed;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.render.terrain.TerrainMaterial;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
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
import org.joml.Vector3fc;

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
	/** Their colours (null: none) and layers. */
	final BlockTintSource[] liquidTint = new BlockTintSource[3];
	private final int[] liquidLayer = new int[3];
	/** See-through leaves. */
	private final boolean cutoutLeaves;

	private final BlockStateModelSet models;
	private final FluidStateModelSet liquids;
	private final Map<BlockStateModelPart, Part> parts = new IdentityHashMap<>();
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
		models = client.getModelManager().getBlockStateModelSet();
		liquids = client.getModelManager().getFluidStateModelSet();
		cutoutLeaves = client.options.cutoutLeaves().get();
		colors = client.getBlockColors();
		smooth = client.options.ambientOcclusion().get();
		leavesJoined = NitrogeniumConfig.get().leavesCulling;
		askSides = Mixed.other(Block.class, Direction.class) != null;
		for (Direction d : DIRECTIONS) {
			shade[d.ordinal() * 2] = level.cardinalLighting().up();
			shade[d.ordinal() * 2 + 1] = level.cardinalLighting().byFace(d);
		}
		FluidModel water = liquids.get(Fluids.WATER.defaultFluidState());
		overlay = water.overlayMaterial() == null ? null : water.overlayMaterial().sprite();
		for (int i = 1; i < 3; i++) {
			FluidModel m = i == 1 ? water : liquids.get(Fluids.LAVA.defaultFluidState());
			still[i] = m.stillMaterial().sprite();
			flowing[i] = m.flowingMaterial().sprite();
			liquidTint[i] = m.tintSource();
			liquidLayer[i] = m.layer().ordinal();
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
				BlockStateModel m = models.get(s);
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
			if (kind == 0 || !liquids.get(liquid).equals(liquids.get(kind == 1 ? Fluids.WATER.defaultFluidState() : Fluids.LAVA.defaultFluidState()))) foreign = true;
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
		if (s.isLightPermeable()) cell |= Look.PASSES;
		Look l = new Look(this, s, cell);
		l.covers = covers;
		l.bare = bare;
		l.emission = s.getLightEmission();
		l.glows = s.emissiveRendering();
		if (!ask) {
			l.open = s.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			l.whole = s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		}
		l.moved = s.hasOffsetFunction();
		l.leaves = block instanceof LeavesBlock;
		l.entity = entity;
		l.layer = ModelBlockRenderer.forceOpaque(cutoutLeaves, s) ? ChunkSectionLayer.SOLID.ordinal() : -1;
		l.tints = colors.getTintSources(s).toArray(new BlockTintSource[0]);
		l.material = TerrainMaterial.classify(s);
		l.parts = drawn && asked == null ? parts : null;
		l.upTo = upTo;
		l.model = asked;
		l.wall = s.isSolid();
		l.stops = s.is(BlockTags.BLOCKS_FLUID_FLOW);
		if (kind != 0) {
			l.liquid = kind;
			l.liquidLayer = liquidLayer[kind];
			l.height = liquid.getOwnHeight();
			for (int d = 0; d < 6; d++) if (Liquids.hides(s, d ^ 1, 1f)) l.holds |= 1 << d;
		}
		return l;
	}

	/** The parts of a model that looks the same everywhere, null if it does not. */
	private Part[] same(BlockStateModel m) {
		if (m.getClass() == SingleVariant.class) return new Part[]{part(only(m))};
		if (m.getClass() != MultiPartModel.class) return null;
		m.collectParts(any, new ArrayList<>());
		List<Part> all = new ArrayList<>();
		for (BlockStateModel piece : ((MultiPartModel) m).models) {
			Part[] some = same(piece);
			if (some == null) return null;
			all.addAll(List.of(some));
		}
		return all.toArray(new Part[0]);
	}

	private BlockStateModelPart only(BlockStateModel m) {
		List<BlockStateModelPart> one = new ArrayList<>(1);
		m.collectParts(any, one);
		return one.getFirst();
	}

	/** Whether all pieces of a model are of the game's own kinds. */
	private void check(BlockStateModel m) {
		if (m.getClass() == SingleVariant.class) {
			part(only(m));
		} else if (m.getClass() == MultiPartModel.class) {
			m.collectParts(any, new ArrayList<>());
			for (BlockStateModel piece : ((MultiPartModel) m).models) check(piece);
		} else if (m.getClass() == WeightedVariants.class) {
			for (Weighted<BlockStateModel> w : ((WeightedVariants) m).list.unwrap()) check(w.value());
		} else {
			throw new Foreign(m.getClass().getName());
		}
	}

	/** The parts of a model that looks different at every place. Any thread. */
	Part[] parts(Look k, long seed) {
		List<BlockStateModelPart> list = new ArrayList<>();
		k.model.collectParts(RandomSource.create(seed), list);
		Part[] out = new Part[list.size()];
		for (int i = 0; i < out.length; i++) out[i] = part(list.get(i));
		return out;
	}

	/** A part of a model as the mesher wants it. Any thread. */
	synchronized Part part(BlockStateModelPart from) {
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
		float[] at = new float[12];
		int[] uv = new int[4];
		for (int v = 0; v < 4; v++) {
			Vector3fc p = q.position(v);
			at[v * 3] = p.x();
			at[v * 3 + 1] = p.y();
			at[v * 3 + 2] = p.z();
			long t = q.packedUV(v);
			uv[v] = Packer.texture(UVPair.unpackU(t)) | Packer.texture(UVPair.unpackV(t)) << 16;
			for (int i = v * 3; i < v * 3 + 3; i++) if (!(at[i] > -7f && at[i] < 8f)) throw new Foreign("a very large model");
		}
		BakedQuad.MaterialInfo m = q.materialInfo();
		Direction shade = m.shadeDirectionOverride() == null ? q.direction() : m.shadeDirectionOverride();
		return new Side(at, uv, q.direction().ordinal(), shade.ordinal(), m.layer().ordinal(), m.tintIndex(), m.lightEmission(), Animations.mask(m.sprite()));
	}
}
