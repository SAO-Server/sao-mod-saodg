package cn.saodg.platform.forge.block;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A same-instance party trigger, never a vanilla dimension portal. No block item or block entity. */
public final class BloodPortalBlock extends Block {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public BloodPortalBlock() {
        super(Properties.of().noCollission().noOcclusion().strength(-1, 3600000).lightLevel(state -> 11).noLootTable());
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(AXIS); }
    @Override public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return state.getValue(AXIS) == Direction.Axis.X ? Block.box(0, 0, 6, 16, 16, 10) : Block.box(6, 0, 0, 10, 16, 16);
    }
    /** Neighbouring panes are one surface; drawing the sides between them shows up as seams through the translucency. */
    @Override public boolean skipRendering(BlockState state, BlockState neighbour, Direction side) {
        return neighbour.is(this) && neighbour.getValue(AXIS) == state.getValue(AXIS) || super.skipRendering(state, neighbour, side);
    }
    @Override public void animateTick(BlockState state, Level world, BlockPos pos, net.minecraft.util.RandomSource random) {
        // Portal motes start away from their position and fly to it, so these are drawn into the opening from both sides.
        boolean alongX = state.getValue(AXIS) == Direction.Axis.X; double pull = (random.nextBoolean() ? 1 : -1) * (.7 + random.nextDouble() * .9), drift = random.nextDouble() - .5;
        double x = pos.getX() + (alongX ? random.nextDouble() : .5), y = pos.getY() + random.nextDouble(), z = pos.getZ() + (alongX ? .5 : random.nextDouble());
        world.addParticle(net.minecraft.core.particles.ParticleTypes.PORTAL, x, y, z, alongX ? drift : pull, drift * .5, alongX ? pull : drift);
        if (random.nextBoolean()) {
            world.addParticle(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1, .55F, 1), 1),
                    x + (alongX ? 0 : pull * .4), y, z + (alongX ? pull * .4 : 0), 0, 0, 0);
        }
    }
    @Override public void entityInside(BlockState state, Level world, BlockPos pos, Entity entity) {
        if (!(entity instanceof ServerPlayer player) || world.isClientSide) { return; }
        var runtime = InstanceService.find(player.server); if (runtime == null) { return; }
        try { runtime.encounters().enterBossPortal(player, pos); }
        catch (Exception error) {
            if (error instanceof IllegalStateException) { Saodg.LOGGER.debug("SAODG blood portal is not ready for {}", player.getUUID(), error); }
            else { Saodg.LOGGER.error("SAODG blood portal could not complete for {}", player.getUUID(), error); }
            String reason = error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : "saodg.portal.failed";
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(reason), false);
        }
    }
}
