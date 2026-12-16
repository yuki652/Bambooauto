package com.autobamboo;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Read-only questions about the blocks in the world. */
final class WorldScanner {
	private WorldScanner() { }

	static Cell scan(Level level, Region region, int x, int z) {
		if (!level.isLoaded(new BlockPos(x, region.minY(), z))) {
			return new Cell(x, region.minY(), z, Cell.Status.UNKNOWN);
		}

		for (int y = region.maxY(); y >= region.minY(); y--) {
			BlockPos pos = new BlockPos(x, y, z);

			if (!isSoil(level.getBlockState(pos))) {
				continue;
			}

			BlockState above = level.getBlockState(pos.above());

			if (isBamboo(above)) {
				return new Cell(x, y, z, Cell.Status.PLANTED);
			}

			if (above.canBeReplaced() && above.getFluidState().isEmpty()) {
				return new Cell(x, y, z, Cell.Status.PENDING);
			}
		}

		return new Cell(x, region.minY(), z, Cell.Status.BLOCKED);
	}

	static boolean isSoil(BlockState state) {
		// The tag also contains bamboo itself, which must not count as ground.
		return state.is(BlockTags.SUPPORTS_BAMBOO) && !isBamboo(state);
	}

	/** Anything a player would call the ground: soil or another solid block, but not bamboo stalks. */
	static boolean isGround(Level level, BlockPos pos) {
		return isSolid(level, pos) && !isBamboo(level.getBlockState(pos));
	}

	private static boolean isBamboo(BlockState state) {
		return state.is(Blocks.BAMBOO) || state.is(Blocks.BAMBOO_SAPLING);
	}

	static int feetLevel(Level level, int x, int z, int nearY) {
		for (int y = nearY + 1; y >= nearY - 1; y--) {
			BlockPos feet = new BlockPos(x, y, z);

			if (isSolid(level, feet.below()) && isFree(level, feet) && isFree(level, feet.above())) {
				return y;
			}
		}

		return Body.NO_FLOOR;
	}

	/** Lava, or no floor within three blocks below. */
	static boolean isDangerous(Level level, BlockPos feet) {
		for (int i = 0; i <= 4; i++) {
			BlockPos pos = feet.below(i);

			if (level.getFluidState(pos).is(FluidTags.LAVA)) {
				return true;
			}

			if (isSolid(level, pos) || level.getFluidState(pos).is(FluidTags.WATER)) {
				return false;
			}
		}

		return true;
	}

	private static boolean isSolid(Level level, BlockPos pos) {
		return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}

	private static boolean isFree(Level level, BlockPos pos) {
		return !isSolid(level, pos) && level.getFluidState(pos).isEmpty();
	}
}
