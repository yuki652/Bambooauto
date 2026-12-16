package com.autobamboo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Breadth-first search over block columns, so the player walks around obstacles. */
final class PathFinder {
	private static final int MARGIN = 6;
	private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

	private record Node(int x, int z, int feetY, Node previous) { }

	private PathFinder() { }

	/** Corner points from the player to the target as {x, z}, or null when there is no way. */
	static List<int[]> find(Body body, Region region, int targetX, int targetZ) {
		int startX = (int) Math.floor(body.x());
		int startZ = (int) Math.floor(body.z());
		int minX = Math.min(Math.min(region.minX(), startX), targetX) - MARGIN;
		int maxX = Math.max(Math.max(region.maxX(), startX), targetX) + MARGIN;
		int minZ = Math.min(Math.min(region.minZ(), startZ), targetZ) - MARGIN;
		int maxZ = Math.max(Math.max(region.maxZ(), startZ), targetZ) + MARGIN;

		Map<Long, Node> seen = new HashMap<>();
		ArrayDeque<Node> queue = new ArrayDeque<>();
		Node start = new Node(startX, startZ, (int) Math.floor(body.y() + 0.2), null);
		seen.put(key(startX, startZ), start);
		queue.add(start);

		while (!queue.isEmpty()) {
			Node node = queue.poll();

			if (node.x == targetX && node.z == targetZ) {
				return corners(node);
			}

			for (int[] side : SIDES) {
				int x = node.x + side[0];
				int z = node.z + side[1];

				if (x < minX || x > maxX || z < minZ || z > maxZ || seen.containsKey(key(x, z))) {
					continue;
				}

				int feetY = body.feetLevel(x, z, node.feetY);

				if (feetY != Body.NO_FLOOR) {
					Node next = new Node(x, z, feetY, node);
					seen.put(key(x, z), next);
					queue.add(next);
				}
			}
		}

		return null;
	}

	private static List<int[]> corners(Node end) {
		List<int[]> points = new ArrayList<>();
		points.add(new int[] {end.x, end.z});

		for (Node node = end.previous; node != null && node.previous != null; node = node.previous) {
			int[] last = points.getLast();

			// Keep a point only where the walk changes direction.
			if (node.previous.x != last[0] && node.previous.z != last[1]) {
				points.add(new int[] {node.x, node.z});
			}
		}

		return points.reversed();
	}

	private static long key(int x, int z) {
		return ((long) x << 32) | (z & 0xFFFFFFFFL);
	}
}
