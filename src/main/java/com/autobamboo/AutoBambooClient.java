package com.autobamboo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class AutoBambooClient implements ClientModInitializer {
	private static final double MARK_DISTANCE = 20.0;
	private static final int MAX_AREA = 20_000;
	private static final int MAX_HEIGHT = 16;
	private static final int DEFAULT_SPEED = 5;
	private static final int REFRESH_TICKS = 5;

	private final BlockPos[] marks = new BlockPos[2];

	private ClientLevel markedLevel;
	private Region region;
	private PlayerBody body;
	private Planter planter;
	/** The planter is kept while stopped, so /plant start can carry on from the same place. */
	private boolean running;
	private int speed = DEFAULT_SPEED;
	private int refreshTimer;

	@Override
	public void onInitializeClient() {
		speed = loadSpeed();
		HighlightRenderer.register();
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> registerCommands(dispatcher));
		LevelExtractionEvents.END_EXTRACTION.register(context -> {
			if (running) {
				body.updateTurn(); // once per frame, so the view turns smoothly
			}
		});
		ClientTickEvents.START_LEVEL_TICK.register(this::tick);
		ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
			// Left the world, or changed dimension: the marks no longer mean anything.
			if (markedLevel != null && minecraft.level != markedLevel) {
				clear();
			}
		});
	}

	private void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(ClientCommands.literal("mark")
				.then(ClientCommands.literal("1").executes(context -> mark(context.getSource(), 0)))
				.then(ClientCommands.literal("2").executes(context -> mark(context.getSource(), 1)))
				.then(ClientCommands.literal("clear").executes(context -> {
					clear();
					context.getSource().sendFeedback(Component.literal("[ไผ่] ล้างมาร์คแล้ว"));
					return 1;
				})));

		dispatcher.register(ClientCommands.literal("plant")
				.then(ClientCommands.literal("start").executes(context -> start(context.getSource())))
				.then(ClientCommands.literal("stop").executes(context -> {
					boolean wasRunning = running;
					pause();
					context.getSource().sendFeedback(Component.literal(wasRunning
							? "[ไผ่] หยุดแล้ว พิมพ์ /plant start เพื่อปลูกต่อจากจุดเดิม" : "[ไผ่] ไม่ได้กำลังปลูกอยู่"));
					return 1;
				}))
				.then(ClientCommands.literal("speed")
						.then(ClientCommands.argument("1-10", IntegerArgumentType.integer(1, 10)).executes(context ->
								changeSpeed(context.getSource(), IntegerArgumentType.getInteger(context, "1-10"))))));
	}

	private int mark(FabricClientCommandSource source, int index) {
		stop();
		markedLevel = source.getLevel();
		marks[index] = findMarkedBlock(source.getPlayer());
		BlockPos pos = marks[index];
		source.sendFeedback(Component.literal("[ไผ่] มาร์คจุด " + (index + 1) + " ที่ "
				+ pos.getX() + " " + pos.getY() + " " + pos.getZ()));

		region = null;

		if (marks[0] != null && marks[1] != null) {
			Region marked = Region.of(marks[0].getX(), marks[0].getY(), marks[0].getZ(),
					marks[1].getX(), marks[1].getY(), marks[1].getZ());

			if (marked.area() > MAX_AREA) {
				source.sendError(Component.literal("[ไผ่] พื้นที่ใหญ่เกินไป (" + marked.area() + " บล็อก สูงสุด " + MAX_AREA + ")"));
			} else if (marked.maxY() - marked.minY() >= MAX_HEIGHT) {
				source.sendError(Component.literal("[ไผ่] สองจุดสูงต่างกันเกินไป (สูงสุด " + MAX_HEIGHT + " บล็อก)"));
			} else {
				region = marked;
				source.sendFeedback(Component.literal("[ไผ่] พื้นที่ " + region.sizeX() + " x " + region.sizeZ()
						+ " ต้องปลูก " + pendingCells().size() + " บล็อก พิมพ์ /plant start เพื่อเริ่ม"));
			}
		}

		refreshHighlight();
		return 1;
	}

	/** The block in the crosshair, or the block under the player when not aiming at anything. */
	private BlockPos findMarkedBlock(LocalPlayer player) {
		BlockPos pos = player.pick(MARK_DISTANCE, 1.0F, false) instanceof BlockHitResult hit
				&& hit.getType() == HitResult.Type.BLOCK
				? hit.getBlockPos()
				: BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());

		// Aiming at grass, a flower or bamboo means the ground below it.
		for (int i = 0; i < 16; i++) {
			BlockPos below = pos.below(i);

			if (WorldScanner.isGround(player.level(), below)) {
				return below;
			}
		}

		return pos;
	}

	private int start(FabricClientCommandSource source) {
		if (region == null) {
			source.sendError(Component.literal("[ไผ่] ต้อง /mark 1 และ /mark 2 ก่อน"));
			return 0;
		}

		if (running) {
			source.sendFeedback(Component.literal("[ไผ่] กำลังปลูกอยู่แล้ว"));
			return 1;
		}

		if (planter != null) {
			planter.resume();
			running = true;
			source.sendFeedback(Component.literal("[ไผ่] ปลูกต่อจากจุดเดิม (เริ่มใหม่ทั้งหมด: /mark ใหม่)"));
			return 1;
		}

		// Walk along the axis the player is facing; the planter picks the nearest corner itself.
		double yaw = Math.toRadians(source.getPlayer().getYRot());
		boolean alongX = Math.abs(Math.sin(yaw)) > Math.abs(Math.cos(yaw));
		body = new PlayerBody(source.getClient(), region, speed);
		planter = new Planter(region, body, alongX);
		running = true;
		source.sendFeedback(Component.literal("[ไผ่] เริ่มปลูก (หยุดด้วย /plant stop)"));
		return 1;
	}

	private int changeSpeed(FabricClientCommandSource source, int newSpeed) {
		speed = newSpeed;

		if (body != null) {
			body.setSpeed(speed);
		}

		try {
			Files.writeString(speedFile(), Integer.toString(speed));
		} catch (IOException e) {
			source.sendError(Component.literal("[ไผ่] บันทึกค่าไม่ได้ ใช้ได้แค่รอบนี้"));
		}

		source.sendFeedback(Component.literal("[ไผ่] ความเร็วหันกล้อง: " + speed + " (1 = ช้านุ่ม, 10 = เร็ว)"));
		return 1;
	}

	private static int loadSpeed() {
		try {
			return Math.clamp(Integer.parseInt(Files.readString(speedFile()).trim()), 1, 10);
		} catch (IOException | NumberFormatException e) {
			return DEFAULT_SPEED; // no setting saved yet
		}
	}

	private static Path speedFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("autobamboo-speed.txt");
	}

	private void tick(ClientLevel level) {
		LocalPlayer player = Minecraft.getInstance().player;

		if (level != markedLevel || player == null) {
			return;
		}

		if (running) {
			if (!player.isAlive()) {
				pause();
			} else if (player.containerMenu != player.inventoryMenu) {
				body.stopWalking(); // a chest or similar is open: wait
			} else {
				body.updateTurn();
				planter.tick();
				reportIfFinished(player);
			}
		}

		if (--refreshTimer <= 0) {
			int left = refreshHighlight();

			if (running) {
				player.sendOverlayMessage(Component.literal("ปลูกไผ่: เหลือ " + left + " บล็อก"));
			}
		}
	}

	private void reportIfFinished(LocalPlayer player) {
		Planter.State state = planter.state();

		if (state == Planter.State.RUNNING) {
			return;
		}

		if (state == Planter.State.DONE) {
			stop();
		} else {
			pause();
		}

		int left = refreshHighlight();
		player.sendSystemMessage(Component.literal(switch (state) {
			case OUT_OF_BAMBOO -> "[ไผ่] ไผ่หมด เหลืออีก " + left + " บล็อก เติมไผ่แล้วพิมพ์ /plant start เพื่อทำต่อ";
			case STUCK -> "[ไผ่] เดินต่อไม่ได้ (มีสิ่งกีดขวาง ลาวา หรือเหว) เหลืออีก " + left + " บล็อก";
			default -> left == 0 ? "[ไผ่] ปลูกเสร็จแล้ว!" : "[ไผ่] จบแล้ว แต่มี " + left + " บล็อกที่ปลูกไม่ได้ (ยังเป็นสีฟ้าอยู่)";
		}));
	}

	/** Rebuilds the blue squares from what is really in the world; returns how many are left. */
	private int refreshHighlight() {
		refreshTimer = REFRESH_TICKS;
		List<Cell> cells = pendingCells();
		HighlightRenderer.show(cells);
		return cells.size();
	}

	private List<Cell> pendingCells() {
		List<Cell> cells = new ArrayList<>();

		if (region == null) {
			// Only one corner so far: show just that block.
			for (BlockPos mark : marks) {
				if (mark != null) {
					cells.add(new Cell(mark.getX(), mark.getY(), mark.getZ(), Cell.Status.PENDING));
				}
			}

			return cells;
		}

		for (int x = region.minX(); x <= region.maxX(); x++) {
			for (int z = region.minZ(); z <= region.maxZ(); z++) {
				Cell cell = WorldScanner.scan(markedLevel, region, x, z);

				if (cell.status() == Cell.Status.PENDING) {
					cells.add(cell);
				}
			}
		}

		return cells;
	}

	private void pause() {
		if (body != null) {
			body.stopWalking();
		}

		running = false;
	}

	/** Stops and forgets the position. */
	private void stop() {
		pause();
		body = null;
		planter = null;
	}

	private void clear() {
		stop();
		marks[0] = null;
		marks[1] = null;
		markedLevel = null;
		region = null;
		HighlightRenderer.show(List.of());
	}
}
