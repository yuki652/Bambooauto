package com.autobamboo;

/** Everything {@link Planter} needs from the game. Kept free of Minecraft types so it can be simulated. */
public interface Body {
	int NO_FLOOR = Integer.MIN_VALUE;

	enum Hand { READY, WAIT, EMPTY }

	double x();

	double y();

	double z();

	Cell scan(int x, int z);

	/** Height of the player's feet when standing in this column, within one block of {@code nearY}, or {@link #NO_FLOOR}. */
	int feetLevel(int x, int z, int nearY);

	/** Is there lava or a long fall right in front of the player in this direction? */
	boolean dangerTowards(double x, double z);

	/** Face the point and hold "forward" (jumping up steps when needed). */
	void walkTowards(double x, double z);

	void stopWalking();

	void lookAtTop(Cell cell);

	boolean canReach(Cell cell);

	/** Put bamboo in the main hand. */
	Hand holdBamboo();

	void place(Cell cell);
}
