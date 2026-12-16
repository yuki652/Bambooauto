package com.autobamboo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Walks the region in lanes five blocks wide. For every row: step one block past it, turn around,
 * plant the middle block, two to the left and two to the right, then move on to the next row.
 */
public final class Planter {
	public enum State { RUNNING, DONE, OUT_OF_BAMBOO, STUCK }

	private static final int LANE_WIDTH = 5;
	/** Ticks between turning the head and placing, so the server has seen the new rotation. */
	private static final int AIM_TICKS = 2;
	private static final int MAX_TRIES = 5;
	private static final int MAX_PASSES = 5;
	private static final int STUCK_TICKS = 40;
	private static final int MAX_REROUTES = 3;
	private static final int MAX_FAILED_ROWS = 3;
	/** Wait before the final check, so that placements refused by the server have been rolled back. */
	private static final int SETTLE_TICKS = 30;

	private static final double ARRIVE = 0.3;
	private static final double DRIFTED = 0.7;

	/** a = coordinate along the walking direction, b = coordinate across it. */
	private record Row(int a, int dir, int minB, int maxB) {
		int centerB() {
			return (minB + maxB) / 2;
		}
	}

	private final Region region;
	private final Body body;
	private final boolean alongX;
	private final Map<Long, Integer> tries = new HashMap<>();

	private List<Row> rows;
	private int index;
	private int pass = 1;
	private State state = State.RUNNING;

	private boolean planting;
	private Cell aimed;
	private int timer;

	/** Corner points still to visit, as {x, z}; null when a route has to be worked out. */
	private Deque<int[]> route;
	private double bestDistance = Double.MAX_VALUE;
	private int ticksWithoutProgress;
	private int reroutes;
	private int failedRows;

	public Planter(Region region, Body body, boolean alongX) {
		this.region = region;
		this.body = body;
		this.alongX = alongX;
		this.rows = planRows();
	}

	public State state() {
		return state;
	}

	public void tick() {
		if (state != State.RUNNING) {
			return;
		}

		if (timer > 0) {
			timer--;
			return;
		}

		while (index < rows.size()) {
			Row row = rows.get(index);
			List<Cell> todo = new ArrayList<>();
			boolean unknown = false;

			for (int b : plantingOrder(row)) {
				Cell cell = scan(row.a, b);
				unknown |= cell.status() == Cell.Status.UNKNOWN;

				if (cell.status() == Cell.Status.PENDING && !gaveUp(cell)) {
					todo.add(cell);
				}
			}

			if (todo.isEmpty() && !unknown) {
				nextRow();
				continue;
			}

			int standA = unknown ? row.a + row.dir : chooseStand(row, todo.getFirst().y() + 1);

			if (standA == Body.NO_FLOOR) {
				todo.forEach(this::giveUp);
				continue;
			}

			work(row, todo, standA);
			return;
		}

		finishPass();
	}

	private void work(Row row, List<Cell> todo, int standA) {
		double targetA = standA + 0.5;
		double targetB = row.centerB() + 0.5;
		double distance = Math.hypot(targetA - posA(), targetB - posB());

		if (planting && distance > DRIFTED) {
			planting = false;
			aimed = null;
		}

		if (!planting) {
			if (distance > ARRIVE) {
				walk(todo, standA, row.centerB());
				return;
			}

			body.stopWalking();
			resetWalk();
			failedRows = 0;
			planting = true;
			// Turn round towards the row straight away.
			if (!todo.isEmpty()) {
				aim(todo.getFirst());
			}
			return;
		}

		if (todo.isEmpty()) {
			return; // standing next to a chunk that is still loading
		}

		Cell cell = todo.getFirst();

		if (!cell.equals(aimed)) {
			aim(cell);
			return;
		}

		if (!body.canReach(cell)) {
			giveUp(cell);
			return;
		}

		switch (body.holdBamboo()) {
			case EMPTY -> finish(State.OUT_OF_BAMBOO);
			case WAIT -> timer = 1;
			case READY -> {
				tries.merge(key(cell), 1, Integer::sum);
				body.place(cell);
				aimed = null;
			}
		}
	}

	private void aim(Cell cell) {
		body.lookAtTop(cell);
		aimed = cell;
		timer = AIM_TICKS;
	}

	private void walk(List<Cell> todo, int targetA, int targetB) {
		int targetX = alongX ? targetA : targetB;
		int targetZ = alongX ? targetB : targetA;

		if (route == null) {
			List<int[]> found = PathFinder.find(body, region, targetX, targetZ);
			// No known way (unloaded chunks, big steps...): just try the straight line.
			route = new ArrayDeque<>(found != null ? found : List.of(new int[] {targetX, targetZ}));
			bestDistance = Double.MAX_VALUE;
			ticksWithoutProgress = 0;
		}

		while (route.size() > 1 && distanceTo(route.getFirst()) <= ARRIVE) {
			route.removeFirst();
			bestDistance = Double.MAX_VALUE;
		}

		int[] point = route.getFirst();
		double distance = distanceTo(point);

		if (distance < bestDistance - 0.2) {
			bestDistance = distance;
			ticksWithoutProgress = 0;
		} else {
			ticksWithoutProgress++;
		}

		if (ticksWithoutProgress <= STUCK_TICKS && !body.dangerTowards(point[0] + 0.5, point[1] + 0.5)) {
			body.walkTowards(point[0] + 0.5, point[1] + 0.5);
			return;
		}

		body.stopWalking();
		route = null;

		if (++reroutes > MAX_REROUTES) {
			// Leave this row; several in a row means the player is really stuck.
			todo.forEach(this::giveUp);

			if (++failedRows >= MAX_FAILED_ROWS || todo.isEmpty()) {
				finish(State.STUCK);
			} else {
				nextRow();
			}
		}
	}

	private double distanceTo(int[] point) {
		return Math.hypot(point[0] + 0.5 - body.x(), point[1] + 0.5 - body.z());
	}

	private void resetWalk() {
		route = null;
		reroutes = 0;
	}

	private void nextRow() {
		index++;
		planting = false;
		aimed = null;
		resetWalk();
	}

	private void finishPass() {
		body.stopWalking();

		if (index == rows.size()) {
			index++;
			timer = SETTLE_TICKS;
			return;
		}

		boolean left = false;

		for (Row row : rows) {
			for (int b = row.minB; b <= row.maxB && !left; b++) {
				Cell cell = scan(row.a, b);
				left = cell.status() == Cell.Status.PENDING && !gaveUp(cell);
			}
		}

		if (!left || pass >= MAX_PASSES) {
			finish(State.DONE);
			return;
		}

		pass++;
		index = 0;
		rows = planRows();
	}

	private void finish(State result) {
		body.stopWalking();
		state = result;
	}

	/** Lanes in a zig-zag, starting from the corner nearest to the player. */
	private List<Row> planRows() {
		int minA = alongX ? region.minX() : region.minZ();
		int maxA = alongX ? region.maxX() : region.maxZ();
		int minB = alongX ? region.minZ() : region.minX();
		int maxB = alongX ? region.maxZ() : region.maxX();

		List<int[]> lanes = new ArrayList<>();

		for (int b = minB; b <= maxB; b += LANE_WIDTH) {
			lanes.add(new int[] {b, Math.min(b + LANE_WIDTH - 1, maxB)});
		}

		if (posB() > (minB + maxB + 1) / 2.0) {
			lanes = lanes.reversed();
		}

		int dir = posA() > (minA + maxA + 1) / 2.0 ? -1 : 1;
		List<Row> result = new ArrayList<>();

		for (int[] lane : lanes) {
			for (int i = 0; i <= maxA - minA; i++) {
				result.add(new Row(dir > 0 ? minA + i : maxA - i, dir, lane[0], lane[1]));
			}

			dir = -dir;
		}

		return result;
	}

	/** Middle, left, left, right, right - as seen by the player after turning round. */
	private List<Integer> plantingOrder(Row row) {
		int facing = -row.dir;
		int left = alongX ? -facing : facing;
		int center = row.centerB();
		List<Integer> order = new ArrayList<>();

		for (int offset : new int[] {0, left, 2 * left, -left, -2 * left}) {
			int b = center + offset;

			if (b >= row.minB && b <= row.maxB) {
				order.add(b);
			}
		}

		return order;
	}

	/** Normally one block past the row; on the row itself when there is a wall or water behind it. */
	private int chooseStand(Row row, int feetY) {
		for (int a : new int[] {row.a + row.dir, row.a, row.a - row.dir}) {
			if (body.feetLevel(alongX ? a : row.centerB(), alongX ? row.centerB() : a, feetY) != Body.NO_FLOOR) {
				return a;
			}
		}

		return Body.NO_FLOOR;
	}

	private Cell scan(int a, int b) {
		return alongX ? body.scan(a, b) : body.scan(b, a);
	}

	private double posA() {
		return alongX ? body.x() : body.z();
	}

	private double posB() {
		return alongX ? body.z() : body.x();
	}

	private boolean gaveUp(Cell cell) {
		return tries.getOrDefault(key(cell), 0) >= MAX_TRIES;
	}

	private void giveUp(Cell cell) {
		tries.put(key(cell), MAX_TRIES);
	}

	private static long key(Cell cell) {
		return ((long) cell.x() << 32) | (cell.z() & 0xFFFFFFFFL);
	}
}
