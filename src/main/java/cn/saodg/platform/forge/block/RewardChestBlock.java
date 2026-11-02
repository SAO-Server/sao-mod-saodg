package cn.saodg.platform.forge.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** No stored inventory or block entity: rewards belong exclusively to the per-player journal. */
public final class RewardChestBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<RewardChestTier> TIER = net.minecraft.world.level.block.state.properties.EnumProperty.create("tier", RewardChestTier.class);
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 14, 15);
    public RewardChestBlock() {
        super(Properties.of().strength(-1, 3600000).noLootTable().noOcclusion().lightLevel(state -> state.getValue(OPEN) ? 15 : Math.min(15, 9 + state.getValue(TIER).ordinal() * 2)));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false).setValue(TIER, RewardChestTier.COMMON));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING, OPEN, TIER); }
    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    @Override public void animateTick(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, RandomSource random) {
        cn.saodg.client.RewardChestEffects.track(level, pos);
        cn.saodg.platform.forge.RewardChestScene.animate(level, pos, state.getValue(TIER));
    }
    @Override public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(OPEN)) {
            level.setBlock(pos, state.setValue(OPEN, false), 3);
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.CHEST_CLOSE, net.minecraft.sounds.SoundSource.BLOCKS, .5F, 1);
        }
    }
    public void open(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, level.getBlockState(pos).setValue(OPEN, true), 3); level.scheduleTick(pos, this, 40);
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.CHEST_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, .7F, 1);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT, pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 12, .4, .2, .4, .2);
    }
}
