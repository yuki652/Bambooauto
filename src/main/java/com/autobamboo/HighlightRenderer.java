package com.autobamboo;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

/** Draws a translucent blue square on top of every block that still has to be planted. */
final class HighlightRenderer {
	private static final int COLOR = 0x60208CFF; // ARGB
	private static final double LIFT = 0.02;
	private static final double INSET = 0.04;
	private static final double MAX_DISTANCE_SQ = 96.0 * 96.0;

	/** Immutable snapshot: rendering must not read live game data. */
	private static volatile List<Cell> cells = List.of();

	private HighlightRenderer() { }

	static void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(HighlightRenderer::render);
	}

	static void show(List<Cell> newCells) {
		cells = List.copyOf(newCells);
	}

	private static void render(LevelRenderContext context) {
		List<Cell> snapshot = cells;

		if (snapshot.isEmpty()) {
			return;
		}

		Vec3 camera = context.levelState().cameraRenderState.pos;
		context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RenderTypes.debugFilledBox(), (pose, buffer) -> {
			for (Cell cell : snapshot) {
				double x = cell.x() - camera.x;
				double y = cell.y() + 1 + LIFT - camera.y;
				double z = cell.z() - camera.z;

				if (x * x + z * z <= MAX_DISTANCE_SQ) {
					square(pose, buffer, (float) (x + INSET), (float) y, (float) (z + INSET),
							(float) (x + 1 - INSET), (float) (z + 1 - INSET));
				}
			}
		});
	}

	private static void square(PoseStack.Pose pose, VertexConsumer buffer, float x1, float y, float z1, float x2, float z2) {
		// Both windings, so it is visible whether or not the render type culls back faces.
		vertex(pose, buffer, x1, y, z1);
		vertex(pose, buffer, x1, y, z2);
		vertex(pose, buffer, x2, y, z2);
		vertex(pose, buffer, x2, y, z1);

		vertex(pose, buffer, x1, y, z1);
		vertex(pose, buffer, x2, y, z1);
		vertex(pose, buffer, x2, y, z2);
		vertex(pose, buffer, x1, y, z2);
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z) {
		buffer.addVertex(pose, x, y, z).setColor(COLOR);
	}
}
