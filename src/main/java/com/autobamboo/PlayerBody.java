package com.autobamboo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Drives the real player with the same actions as keyboard and mouse. */
final class PlayerBody implements Body {
	private static final double REACH = 4.4;
	private static final int HOTBAR_SIZE = 9;
	private static final int MAIN_INVENTORY_SIZE = 36;

	private final Minecraft client;
	private final Region region;
	private boolean walking;

	PlayerBody(Minecraft client, Region region) {
		this.client = client;
		this.region = region;
	}

	private LocalPlayer player() {
		return client.player;
	}

	@Override
	public double x() {
		return player().getX();
	}

	@Override
	public double y() {
		return player().getY();
	}

	@Override
	public double z() {
		return player().getZ();
	}

	@Override
	public Cell scan(int x, int z) {
		return WorldScanner.scan(client.level, region, x, z);
	}

	@Override
	public int feetLevel(int x, int z, int nearY) {
		return WorldScanner.feetLevel(client.level, x, z, nearY);
	}

	@Override
	public boolean dangerTowards(double x, double z) {
		double dx = x - x();
		double dz = z - z();
		double length = Math.hypot(dx, dz);

		if (length < 0.01) {
			return false;
		}

		double step = Math.min(0.9, length);
		// +0.2 so that farmland/mud, which are slightly lower than a full block, count as the floor.
		return WorldScanner.isDangerous(client.level,
				BlockPos.containing(x() + dx / length * step, y() + 0.2, z() + dz / length * step));
	}

	@Override
	public void walkTowards(double x, double z) {
		LocalPlayer player = player();
		player.setYRot(yawTo(x - x(), z - z()));
		player.setXRot(15.0F);
		player.setSprinting(false);
		client.options.keyUp.setDown(true);
		client.options.keyJump.setDown(player.isInWater() || player.horizontalCollision && player.onGround());
		walking = true;
	}

	@Override
	public void stopWalking() {
		if (walking) {
			client.options.keyUp.setDown(false);
			client.options.keyJump.setDown(false);
			walking = false;
		}
	}

	@Override
	public void lookAtTop(Cell cell) {
		Vec3 eye = player().getEyePosition();
		Vec3 target = topOf(cell);
		double dx = target.x - eye.x;
		double dy = target.y - eye.y;
		double dz = target.z - eye.z;
		player().setYRot(yawTo(dx, dz));
		player().setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
	}

	@Override
	public boolean canReach(Cell cell) {
		return player().getEyePosition().distanceTo(topOf(cell)) <= REACH;
	}

	@Override
	public Hand holdBamboo() {
		Inventory inventory = player().getInventory();

		if (inventory.getItem(inventory.getSelectedSlot()).is(Items.BAMBOO)) {
			return Hand.READY;
		}

		for (int slot = 0; slot < MAIN_INVENTORY_SIZE; slot++) {
			if (!inventory.getItem(slot).is(Items.BAMBOO)) {
				continue;
			}

			if (slot < HOTBAR_SIZE) {
				inventory.setSelectedSlot(slot);
				return Hand.READY;
			}

			// Slots 9-35 have the same number in the inventory menu; swap with the held hotbar slot.
			client.gameMode.handleContainerInput(player().inventoryMenu.containerId, slot,
					inventory.getSelectedSlot(), ContainerInput.SWAP, player());
			return Hand.WAIT;
		}

		return Hand.EMPTY;
	}

	@Override
	public void place(Cell cell) {
		LocalPlayer player = player();
		ItemStack stack = player.getMainHandItem();
		var swing = stack.getInteractAnimation();
		BlockHitResult hit = new BlockHitResult(topOf(cell), Direction.UP, new BlockPos(cell.x(), cell.y(), cell.z()), false);
		InteractionResult result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);

		if (result instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
			player.swing(InteractionHand.MAIN_HAND, swing, false);
		}
	}

	private static Vec3 topOf(Cell cell) {
		return new Vec3(cell.x() + 0.5, cell.y() + 1.0, cell.z() + 0.5);
	}

	private static float yawTo(double dx, double dz) {
		return (float) Math.toDegrees(Math.atan2(-dx, dz));
	}
}
