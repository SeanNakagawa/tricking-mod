package com.backflip;

import org.joml.Quaternionf;

// Turns the first person view with your body. Angles match tools/make_twists.py:
// minus flips forward, plus twists left.
public final class TrickCamera {
	private static final int EASE_TICKS = 5;
	private static final float[][] NONE = {{0, 0}};

	// Each list is {tick, value}. Heights are in model pixels.
	public record Track(float[][] flip, float[][] twist, float[][] tilt, float[][] height) {
	}

	public static final Track ROUNDOFF = new Track(
			new float[][] {{0, 0}, {3, -60}, {6, -180}, {9, -300}, {12, -360}},
			new float[][] {{0, 0}, {3, 20}, {6, 90}, {9, 160}, {12, 180}}, NONE, NONE);
	public static final Track RAIZ = new Track(
			new float[][] {{0, 0}, {3, -70}, {6, -180}, {9, -290}, {12, -360}},
			new float[][] {{0, 0}, {2, 80}, {4, 150}, {6, 180}, {12, 180}},
			new float[][] {{0, 0}, {3, -22}, {6, -44}, {9, -20}, {12, 0}},
			new float[][] {{0, 0}, {3, 2}, {5, 9}, {7, 9}, {9, 4}, {12, 0}});
	public static final Track FALL = new Track(
			new float[][] {{0, 0}, {5, 90}, {7, 80}, {9, 90}, {19, 90}, {25, 15}, {29, -10}, {33, -35}, {38, -20}, {44, 0}},
			NONE, NONE,
			new float[][] {{0, 0}, {5, -10}, {7, -8}, {9, -10}, {25, -10}, {29, -9}, {33, -5}, {38, -3}, {44, 0}});
	public static final Track NECK = neck(1);
	public static final Track NECK_FRONT = neck(-1);

	private static boolean enabled = true;
	private static TrickAnimation air;
	private static Track track;
	private static int ticks; // since the track began, or since the last ease
	private static int easeTicks = EASE_TICKS;

	// The last view drawn, so a landing can glide from it instead of snapping.
	private static final Quaternionf LAST = new Quaternionf();
	private static final Quaternionf OFFSET = new Quaternionf();
	private static float lastHeight, heightOffset;
	private static boolean drewLast, captureOffset, easing;
	private static int undrawn; // game ticks since the view was last used, for third person

	private TrickCamera() {
	}

	private static Track neck(int way) {
		return new Track(new float[][] {{0, 180 * way}, {4, 170 * way}, {9, 200 * way}, {15, 270 * way}, {30, 270 * way},
				{37, 290 * way}, {44, 335 * way}, {54, 360 * way}}, NONE, NONE,
				new float[][] {{0, 5}, {4, 2}, {9, 3}, {15, -10}, {30, -10}, {37, -7}, {44, -4}, {54, 0}});
	}

	public static void play(Track next) {
		track = next;
		ticks = -1; // tick() runs later in this same game tick
		ease();
	}

	/** Blend from the current view over the next few ticks. */
	public static void ease() {
		captureOffset = drewLast;
		easing = false;
		easeTicks = -1;
	}

	public static void reset() {
		air = null;
		track = null;
		easeTicks = EASE_TICKS;
		drewLast = captureOffset = easing = false;
	}

	/** Once per game tick. airborne is null unless a flip is in the air. */
	public static void tick(boolean on, TrickAnimation airborne, boolean setupOrFall) {
		enabled = on;
		air = airborne;
		if (airborne != null || !setupOrFall) {
			track = null;
		}
		ticks++;
		if (++easeTicks >= EASE_TICKS) {
			easing = false;
		}
		if (++undrawn > 4) {
			drewLast = captureOffset = easing = false;
		}
	}

	/**
	 * Which way the view should face, or null to leave the camera alone.
	 * yaw is the player's own, in degrees. Looking up and down is added on by the caller.
	 */
	public static Quaternionf view(float yaw, float partial) {
		undrawn = 0;
		if (!enabled || air == null && track == null && !easing && !captureOffset) {
			drewLast = captureOffset = easing = false;
			return null;
		}
		Quaternionf turn = air != null ? air.orientation(partial) : new Quaternionf();
		float height = air != null ? air.lift() : 0;
		if (air == null && track != null) {
			float t = Math.max(0, ticks + partial);
			turn.rotateZ(radians(track.tilt, t)).rotateX(radians(track.flip, t)).rotateY(radians(track.twist, t));
			height = at(track.height, t);
		}
		Quaternionf view = new Quaternionf().rotationY((float) (Math.PI - Math.toRadians(yaw))).mul(turn);
		if (captureOffset) {
			OFFSET.set(LAST).mul(new Quaternionf(view).conjugate());
			heightOffset = lastHeight - height;
			captureOffset = false;
			easing = true;
		}
		if (easing) {
			float left = 1 - Math.min(1, Math.max(0, (easeTicks + partial) / EASE_TICKS));
			left = left * left * (3 - 2 * left);
			view = new Quaternionf().slerp(OFFSET, left).mul(view);
			height += heightOffset * left;
		}
		LAST.set(view);
		lastHeight = height;
		drewLast = true;
		return view;
	}

	/** How far the body has been lifted or dropped, in blocks. Call after view. */
	public static float lift() {
		return lastHeight / 16 * 0.9375F;
	}

	private static float radians(float[][] keys, float t) {
		return (float) Math.toRadians(at(keys, t));
	}

	private static float at(float[][] keys, float t) {
		for (int i = 1; i < keys.length; i++) {
			if (t <= keys[i][0]) {
				float from = keys[i - 1][0];
				return keys[i - 1][1] + (keys[i][1] - keys[i - 1][1]) * (t - from) / (keys[i][0] - from);
			}
		}
		return keys[keys.length - 1][1];
	}
}
