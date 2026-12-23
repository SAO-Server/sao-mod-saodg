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

/** Personal, server-authoritative return trigger. No item, inventory, or vanilla dimension routing. */
public final class ExitPortalBlock extends Block {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public ExitPortalBlock() {
        super(Properties.of().noCollission().noOcclusion().strength(-1, 3600000).lightLevel(state -> 13).noLootTable());
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(AXIS); }
    @Override public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return state.getValue(AXIS) == Direction.Axis.X ? Block.box(0, 0, 7, 16, 16, 9) : Block.box(7, 0, 0, 9, 16, 16);
    }
    /** Neighbouring panes are one surface; drawing the sides between them shows up as seams through the translucency. */
    @Override public boolean skipRendering(BlockState state, BlockState neighbour, Direction side) {
        return neighbour.is(this) && neighbour.getValue(AXIS) == state.getValue(AXIS) || super.skipRendering(state, neighbour, side);
    }
    @Override public void entityInside(BlockState state, Level world, BlockPos pos, Entity entity) {
        if (!(entity instanceof ServerPlayer player) || world.isClientSide) { return; }
        var runtime = InstanceService.find(player.server); if (runtime == null) { return; }
        try { runtime.settlement().enterExitPortal(player, pos); }
        catch (Exception error) {
            Saodg.LOGGER.error("SAODG victory gate return pending for {}", player.getUUID(), error);
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("saodg.error.return_pending"), false);
        }
    }
    @Override public void animateTick(BlockState state, Level world, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (random.nextInt(6) != 0) { return; }
        world.addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD, pos.getX() + random.nextDouble(), pos.getY() + random.nextDouble(), pos.getZ() + random.nextDouble(), 0, .025, 0);
    }
}
