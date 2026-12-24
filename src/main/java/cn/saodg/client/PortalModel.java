package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Draws all panes of one opening as a single swirl with a bright rim. Each pane shows its own part of one large animated
 * texture, worked out from the panes it touches when the chunk is built, so the blocks need no state or block entity.
 */
final class PortalModel extends BakedModelWrapper<BakedModel> {
    /** Openings are a handful of blocks wide; a larger patch of panes is cut off rather than searched. */
    private static final int LIMIT = 16;
    private static final double FRONT = 7 / 16D, BACK = 9 / 16D;
    private static final ModelProperty<Pane> PANE = new ModelProperty<>();
    /** Position inside the opening's bounds, their size, and which sides are open: 1 low, 2 high, 4 below, 8 above. */
    record Pane(int column, int row, int width, int height, int open) {}

    private final ResourceLocation swirl;
    private final int rimColor;

    private PortalModel(BakedModel original, String swirl, int rimColor) { super(original); this.swirl = new ResourceLocation(Saodg.MOD_ID, "block/" + swirl); this.rimColor = rimColor; }

    static void install(ModelEvent.ModifyBakingResult event) {
        event.getModels().replaceAll((id, model) -> {
            if (!(id instanceof ModelResourceLocation) || !id.getNamespace().equals(Saodg.MOD_ID)) { return model; }
            return switch (id.getPath()) {
                case "blood_portal" -> new PortalModel(model, "blood_portal_swirl", 0xFF9CF0); case "exit_portal" -> new PortalModel(model, "exit_portal_swirl", 0xA8FFF6); default -> model;
            };
        });
    }
    /** Where one pane sits in its opening. */
    static Pane pane(BlockGetter level, BlockPos pos, BlockState state) {
        boolean alongX = alongX(state); int low = 0, high = 0, bottom = 0, top = 0, edges = 0; var sides = sides(state);
        for (int i = 0; i < 4; i++) { if (level.getBlockState(pos.relative(sides[i])) != state) { edges |= 1 << i; } }
        for (var at : cells(level, pos, state)) {
            int across = alongX ? at.getX() - pos.getX() : at.getZ() - pos.getZ(), up = at.getY() - pos.getY();
            low = Math.min(low, across); high = Math.max(high, across); bottom = Math.min(bottom, up); top = Math.max(top, up);
        }
        return new Pane(-low, -bottom, high - low + 1, top - bottom + 1, edges);
    }
    static boolean alongX(BlockState state) { return state.getValue(BlockStateProperties.HORIZONTAL_AXIS) == Direction.Axis.X; }
    /** Towards the low and the high end, down and up, in the order of {@link Pane#open}. */
    static Direction[] sides(BlockState state) { var low = alongX(state) ? Direction.WEST : Direction.NORTH; return new Direction[] {low, low.getOpposite(), Direction.DOWN, Direction.UP}; }
    /** All panes of the opening a pane belongs to. */
    static Set<BlockPos> cells(BlockGetter level, BlockPos pos, BlockState state) {
        Set<BlockPos> seen = new HashSet<>(); var open = new ArrayDeque<BlockPos>(); seen.add(pos.immutable()); open.add(pos.immutable()); var sides = sides(state);
        while (!open.isEmpty()) {
            var at = open.poll();
            for (var side : sides) {
                var next = at.relative(side);
                if (Math.abs(next.getY() - pos.getY()) <= LIMIT && Math.abs(next.getX() - pos.getX()) + Math.abs(next.getZ() - pos.getZ()) <= LIMIT && !seen.contains(next) && level.getBlockState(next) == state) { seen.add(next); open.add(next); }
            }
        }
        return seen;
    }
    @Override public ModelData getModelData(BlockAndTintGetter region, BlockPos pos, BlockState state, ModelData data) {
        // The region handed to chunk builders ends just past the section; an opening may cross that line.
        var level = Minecraft.getInstance().level; return data.derive().with(PANE, pane(level == null ? region : level, pos, state)).build();
    }
    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) { return getQuads(state, side, random, ModelData.EMPTY, null); }
    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
        if (state == null || side != null) { return List.of(); }
        var pane = data.has(PANE) ? data.get(PANE) : new Pane(0, 0, 1, 1, 0); boolean alongX = state.getValue(BlockStateProperties.HORIZONTAL_AXIS) == Direction.Axis.X;
        var quads = new ArrayList<BakedQuad>(10); var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS); var surface = atlas.apply(swirl); var rim = atlas.apply(new ResourceLocation(Saodg.MOD_ID, "block/portal_rim"));
        // Fitted to the longer side and centred, so the swirl stays round in a doorway and in a hall gate.
        double span = Math.max(pane.width(), pane.height()), left = .5 + (pane.column() - pane.width() / 2D) / span, top = .5 + (pane.height() / 2D - pane.row() - 1) / span, part = 1 / span;
        for (int face = 0; face < 2; face++) {
            boolean back = face == 1; double depth = back ? BACK : FRONT, lifted = back ? BACK + .004 : FRONT - .004;
            quad(quads, surface, alongX, back, depth, 0xFFFFFF, new double[][] {{left, top + part}, {left + part, top + part}, {left + part, top}, {left, top}});
            // Each rim covers the whole pane and is clear away from its edge. Translucent quads are sorted by their middle, so
            // a narrow strip could be drawn before the swirl it lies on and punch a hole into it.
            if ((pane.open() & 1) != 0) { quad(quads, rim, alongX, back, lifted, rimColor, new double[][] {{0, 0}, {0, 1}, {1, 1}, {1, 0}}); }
            if ((pane.open() & 2) != 0) { quad(quads, rim, alongX, back, lifted, rimColor, new double[][] {{0, 1}, {0, 0}, {1, 0}, {1, 1}}); }
            if ((pane.open() & 4) != 0) { quad(quads, rim, alongX, back, lifted, rimColor, new double[][] {{0, 0}, {1, 0}, {1, 1}, {0, 1}}); }
            if ((pane.open() & 8) != 0) { quad(quads, rim, alongX, back, lifted, rimColor, new double[][] {{0, 1}, {1, 1}, {1, 0}, {0, 0}}); }
        }
        return quads;
    }
    /** Full-bright pane facing one way. {@code uv} follows the corners low-low, high-low, high-high, low-high. */
    private static void quad(List<BakedQuad> out, TextureAtlasSprite sprite, boolean alongX, boolean back, double depth, int color, double[][] uv) {
        double[][] corners = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        var facing = alongX ? back ? Direction.SOUTH : Direction.NORTH : back ? Direction.EAST : Direction.WEST;
        // Counted anticlockwise from the side it faces: that is low to high only for south and west.
        boolean forward = facing == Direction.SOUTH || facing == Direction.WEST; var baker = new QuadBakingVertexConsumer(out::add);
        baker.setSprite(sprite); baker.setDirection(facing); baker.setShade(false); baker.setHasAmbientOcclusion(false);
        for (int i = 0; i < 4; i++) {
            int corner = forward ? i : 3 - i; double a = corners[corner][0], y = corners[corner][1];
            baker.vertex(alongX ? a : depth, y, alongX ? depth : a).color(color >> 16 & 255, color >> 8 & 255, color & 255, 255)
                    .uv(sprite.getU(uv[corner][0] * 16), sprite.getV(uv[corner][1] * 16)).uv2(LightTexture.FULL_BRIGHT).normal(facing.getStepX(), 0, facing.getStepZ()).endVertex();
        }
    }
}
