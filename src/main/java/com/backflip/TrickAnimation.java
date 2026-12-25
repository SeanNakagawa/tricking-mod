package com.backflip;

import com.zigythebird.playeranimcore.animation.AnimationData;
import com.zigythebird.playeranimcore.animation.layered.IAnimation;
import com.zigythebird.playeranimcore.bones.PlayerAnimBone;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;

/**
 * Poses the player: live in the air, so twisting and shapes respond to your keys, or from a clip.
 * Flip and twist are in degrees: positive flip is backward, positive twist is to the left.
 */
public class TrickAnimation implements IAnimation {
	// Pose channels, in degrees unless noted. Minus lifts a limb forward.
	public static final int HEAD = 0, ARCH = 1, HIPS = 2;
	public static final int RIGHT_ARM = 3; // lift, sideways, then x y z offset in pixels
	public static final int LEFT_ARM = 8;
	public static final int RIGHT_LEG = 13; // lift, turn, sideways, knee
	public static final int LEFT_LEG = 17;
	public static final int RIGHT_ELBOW = 21, LEFT_ELBOW = 22, RIGHT_ARM_TURN = 23, LEFT_ARM_TURN = 24;
	public static final int CHANNELS = 25;
	private static final int BLEND_TICKS = 4;

	private boolean active;
	private float flip, lastFlip, twist, lastTwist, tilt, lastTilt;
	private float spin, lastSpin, roll, lastRoll; // kicks: turning upright, and leaning to the side
	private float planted, lastPlanted; // 1 keeps the feet on the floor as the legs bend
	private float[] pose = new float[CHANNELS];
	private float[] lastPose = new float[CHANNELS];
	private double facing; // 180 out of a round off, 0 when you run straight into it

	private Clip clip;
	private int clipTick;

	// Glides from whatever you were doing before, so nothing snaps.
	private final Quaternionf turnOffset = new Quaternionf();
	private final float[] blendFrom = new float[CHANNELS];
	private int blendTick = BLEND_TICKS;
	private float yawShift; // how far a landing turned the player since the last frame

	// What's being drawn this frame
	private final float[] shown = new float[CHANNELS];
	private final Quaternionf shownTurn = new Quaternionf();
	private float shownX, shownY;
	private final float[] row = new float[Clip.COLUMNS];

	/** Start a flip you control. */
	public void start(float facingDegrees) {
		boolean blend = remember();
		clip = null;
		facing = Math.toRadians(facingDegrees);
		flip = lastFlip = twist = lastTwist = tilt = lastTilt = 0;
		spin = lastSpin = roll = lastRoll = planted = lastPlanted = 0;
		if (blend) {
			System.arraycopy(blendFrom, 0, pose, 0, CHANNELS);
		} else {
			java.util.Arrays.fill(pose, 0);
			pose[RIGHT_ARM] = pose[LEFT_ARM] = -170; // arms up on the set
		}
		System.arraycopy(pose, 0, lastPose, 0, CHANNELS);
		begin(blend);
	}

	/** Start a kick from however you were standing. */
	public void startKick() {
		start(0);
		java.util.Arrays.fill(pose, 0);
		java.util.Arrays.fill(lastPose, 0);
		planted = lastPlanted = 1;
	}

	/** Called once per game tick during a kick. Turning is upright here, instead of inside a flip. */
	public void stepKick(float newSpin, float lean, float side, float feet, float[] target, float speed) {
		lastSpin = spin;
		lastRoll = roll;
		lastPlanted = planted;
		lastFlip = flip;
		spin = newSpin;
		planted = feet;
		roll += (side - roll) * 0.4F;
		flip += (lean - flip) * 0.4F;
		moveToward(target, speed);
	}

	/** Play a clip. facingDegrees turns the whole thing. */
	public void play(Clip next, float facingDegrees) {
		boolean blend = remember();
		clip = next;
		clipTick = 0;
		facing = Math.toRadians(facingDegrees);
		begin(blend);
	}

	/** The player was just turned to face their landing. */
	public void playerTurned(float degrees) {
		yawShift += degrees;
	}

	private boolean remember() {
		if (!active) {
			yawShift = 0;
			return false;
		}
		compute(1);
		System.arraycopy(shown, 0, blendFrom, 0, CHANNELS);
		turnOffset.rotationY((float) Math.toRadians(yawShift)).mul(shownTurn);
		yawShift = 0;
		return true;
	}

	private void begin(boolean blend) {
		active = true;
		blendTick = BLEND_TICKS;
		if (blend) {
			Quaternionf before = new Quaternionf(turnOffset);
			compute(0);
			turnOffset.set(before).mul(new Quaternionf(shownTurn).conjugate());
			blendTick = -1; // the first step of this same tick makes it 0
		}
	}

	public void end() {
		active = false;
		clip = null;
		yawShift = 0;
		blendTick = BLEND_TICKS;
		java.util.Arrays.fill(shown, 0);
	}

	/** Called once per game tick with the new rotation and the pose to move toward. */
	public void step(float newFlip, float newTwist, float newTilt, float[] target) {
		lastFlip = flip;
		lastTwist = twist;
		lastTilt = tilt;
		flip = newFlip;
		twist = newTwist;
		tilt += (newTilt - tilt) * 0.5F;
		moveToward(target, 0.5F);
	}

	private void moveToward(float[] target, float speed) {
		float[] swap = lastPose;
		lastPose = pose;
		pose = swap;
		for (int c = 0; c < CHANNELS; c++) {
			pose[c] = lastPose[c] + (target[c] - lastPose[c]) * speed;
		}
		blendTick++;
	}

	/** Called once per game tick while a clip plays. */
	public void stepClip() {
		clipTick++;
		blendTick++;
	}

	@Override
	public boolean isActive() {
		return active;
	}

	@Override
	public void setupAnim(AnimationData state) {
		if (active) {
			compute(state.getPartialTick());
		}
	}

	private void compute(float part) {
		if (clip != null) {
			clip.sample(clipTick - 1 + part, row);
			shownX = row[0];
			shownY = row[1];
			float length = (float) Math.sqrt(row[3] * row[3] + row[4] * row[4] + row[5] * row[5] + row[6] * row[6]);
			Quaternionf turn = new Quaternionf(row[3] / length, row[4] / length, row[5] / length, row[6] / length);
			shownTurn.rotationY((float) facing).mul(turn);
			java.util.Arrays.fill(shown, 0);
			System.arraycopy(row, 7, shown, 0, Clip.CHANNELS);
		} else {
			// The twist happens around your own spine, inside the flip. A cork also tilts off axis,
			// most at the middle of the flip.
			float f = (float) Math.toRadians(lastFlip + (flip - lastFlip) * part);
			float t = (float) Math.toRadians(lastTwist + (twist - lastTwist) * part);
			float lean = (float) (Math.toRadians(lastTilt + (tilt - lastTilt) * part) * Math.abs(Math.sin(f / 2)));
			float s = (float) Math.toRadians(lastSpin + (spin - lastSpin) * part);
			float side = (float) Math.toRadians(lastRoll + (roll - lastRoll) * part);
			shownTurn.rotationY((float) facing + s).rotateZ(lean + side).rotateX(f).rotateY(t);
			for (int c = 0; c < CHANNELS; c++) {
				shown[c] = lastPose[c] + (pose[c] - lastPose[c]) * part;
			}
			shownX = 0;
			shownY = (Math.max(reach(RIGHT_LEG), reach(LEFT_LEG)) - 12) * (lastPlanted + (planted - lastPlanted) * part);
		}
		if (blendTick < BLEND_TICKS) {
			float left = 1 - Math.max(0, Math.min(1, (blendTick + part) / BLEND_TICKS));
			left = left * left * (3 - 2 * left);
			Quaternionf offset = new Quaternionf().slerp(turnOffset, left);
			shownTurn.set(offset.mul(new Quaternionf(shownTurn)));
			if (clip != null) {
				for (int c = 0; c < CHANNELS; c++) {
					shown[c] += (blendFrom[c] - shown[c]) * left;
				}
			}
		}
	}

	// How far down a bent leg reaches, in model pixels.
	private float reach(int leg) {
		double lift = Math.toRadians(shown[leg]);
		return (float) (6 * Math.cos(lift) + 6 * Math.cos(lift + Math.toRadians(shown[leg + 3])));
	}

	/** Which way the body is turned, for the first person view. */
	public Quaternionf orientation(float part) {
		compute(part);
		return new Quaternionf(shownTurn);
	}

	/** How far the body is lifted off its usual spot, in model pixels. Call after orientation. */
	public float lift() {
		return shownY;
	}

	/** How bent a knee is right now, in degrees. */
	public float knee(boolean right) {
		return active ? shown[(right ? RIGHT_LEG : LEFT_LEG) + 3] : 0;
	}

	/** How bent an elbow is right now, in degrees. */
	public float elbow(boolean right) {
		return active ? shown[right ? RIGHT_ELBOW : LEFT_ELBOW] : 0;
	}

	@Override
	public void get3DTransform(@NotNull PlayerAnimBone bone) {
		switch (bone.getName()) {
			case "body" -> poseBody(bone);
			case "torso" -> rotate(bone, -shown[ARCH], shown[HIPS], 0);
			case "head" -> rotate(bone, shown[HEAD], 0, 0);
			case "right_arm" -> arm(bone, RIGHT_ARM, RIGHT_ARM_TURN);
			case "left_arm" -> arm(bone, LEFT_ARM, LEFT_ARM_TURN);
			case "right_leg" -> leg(bone, RIGHT_LEG);
			case "left_leg" -> leg(bone, LEFT_LEG);
			default -> {
			}
		}
	}

	private void arm(PlayerAnimBone bone, int at, int turn) {
		rotate(bone, shown[at], shown[turn], shown[at + 1]);
		bone.position.set(shown[at + 2], shown[at + 3], shown[at + 4]);
	}

	// Legs hang off the hips, so they follow an arched back forward.
	private void leg(PlayerAnimBone bone, int at) {
		rotate(bone, shown[at], shown[at + 1], shown[at + 2]);
		double arch = Math.toRadians(shown[ARCH]);
		bone.position.set(0, (float) (12 * (1 - Math.cos(arch))), (float) (-12 * Math.sin(arch)));
	}

	private static void rotate(PlayerAnimBone bone, float x, float y, float z) {
		bone.position.set(0, 0, 0);
		bone.rotation.set((float) Math.toRadians(x), (float) Math.toRadians(y), (float) Math.toRadians(z));
	}

	// Converts the turn into the Z, Y, X angles the library uses.
	private void poseBody(PlayerAnimBone bone) {
		Quaternionf q = shownTurn;
		double m20 = 2 * (q.x * q.z - q.w * q.y);
		double x, z;
		double y = Math.asin(Math.max(-1, Math.min(1, -m20)));
		if (Math.abs(m20) < 0.99999) {
			x = Math.atan2(2 * (q.y * q.z + q.w * q.x), 1 - 2 * (q.x * q.x + q.y * q.y));
			z = Math.atan2(2 * (q.x * q.y + q.w * q.z), 1 - 2 * (q.y * q.y + q.z * q.z));
		} else {
			x = Math.atan2(-2 * (q.y * q.z - q.w * q.x), 1 - 2 * (q.x * q.x + q.z * q.z));
			z = 0;
		}
		bone.position.set(-shownX, shownY, 0);
		bone.rotation.set((float) -x, (float) -y, (float) z);
	}
}
