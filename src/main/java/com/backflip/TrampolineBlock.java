package com.backflip;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

// One item places a whole 5x5 trampoline. Each piece remembers where it sits in the square.
// The bouncing itself is in BackflipClient, since the game lets each player move themselves.
public class TrampolineBlock extends Block {
	public static final int SIZE = 5;
	private static final int MIDDLE = SIZE / 2;
	public static final IntegerProperty X = IntegerProperty.create("x", 0, SIZE - 1);
	public static final IntegerProperty Z = IntegerProperty.create("z", 0, SIZE - 1);
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 15.5, 16);

	public TrampolineBlock(BlockBehaviour.Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(X, MIDDLE).setValue(Z, MIDDLE));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(X, Z);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	// The spot you click becomes the middle of the near edge, so it always goes down in front of you.
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		Direction facing = context.getHorizontalDirection();
		BlockState state = defaultBlockState()
				.setValue(X, MIDDLE - MIDDLE * facing.getStepX())
				.setValue(Z, MIDDLE - MIDDLE * facing.getStepZ());
		Level level = context.getLevel();
		BlockPos corner = corner(context.getClickedPos(), state);
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				BlockPos pos = corner.offset(x, 0, z);
				if (level.isOutsideBuildHeight(pos) || !level.getBlockState(pos).canBeReplaced(context)
						|| !level.isUnobstructed(state, pos, CollisionContext.empty())) {
					if (level.isClientSide() && context.getPlayer() != null) {
						context.getPlayer().sendOverlayMessage(Component.translatable("block.backflip.trampoline.no_room"));
					}
					return null;
				}
			}
		}
		return state;
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (level.isClientSide()) {
			return;
		}
		BlockPos corner = corner(pos, state);
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				BlockPos part = corner.offset(x, 0, z);
				if (!part.equals(pos)) {
					// Skip shape updates here, or half built pieces would think they're broken.
					level.setBlock(part, state.setValue(X, x).setValue(Z, z), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
				}
			}
		}
	}

	// Lose one piece and the whole thing comes down. Only the middle piece drops the item.
	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
			Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
		int x = state.getValue(X) + direction.getStepX();
		int z = state.getValue(Z) + direction.getStepZ();
		if (direction.getAxis().isHorizontal() && x >= 0 && x < SIZE && z >= 0 && z < SIZE
				&& !(neighbor.is(this) && neighbor.getValue(X) == x && neighbor.getValue(Z) == z)) {
			return Blocks.AIR.defaultBlockState();
		}
		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random);
	}

	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		if (!level.isClientSide() && player.preventsBlockDrops()) {
			// Creative: take the middle out quietly so nothing drops.
			BlockPos middle = corner(pos, state).offset(MIDDLE, 0, MIDDLE);
			if (!middle.equals(pos) && level.getBlockState(middle).is(this)) {
				level.setBlock(middle, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
			}
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	// No fall damage on the bed.
	@Override
	public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, double fallDistance) {
	}

	private static BlockPos corner(BlockPos pos, BlockState state) {
		return pos.offset(-state.getValue(X), 0, -state.getValue(Z));
	}
}
