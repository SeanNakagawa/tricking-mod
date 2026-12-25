package com.backflip;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

// During a trick the mouse moves only the camera. You keep facing, and going, the same way.
public final class TrickLook {
	private static final float RETURN = 0.72F; // how much of the offset is left after each tick

	public static boolean active; // set each tick by BackflipClient
	private static float yaw, lastYaw;
	private static float pitch;
	private static float turning; // the player is turning this far over the coming tick

	private TrickLook() {
	}

	/** Mouse movement, in degrees. */
	public static void turn(LocalPlayer player, float yawChange, float pitchChange) {
		yaw += yawChange;
		lastYaw += yawChange;
		pitch = Mth.clamp(player.getXRot() + pitch + pitchChange, -90, 90) - player.getXRot();
	}

	/** A landing turned the player. In third person, keep the camera where it was. */
	public static void playerTurned(float degrees) {
		if (!Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
			yaw -= degrees;
			lastYaw -= degrees;
		}
	}

	/** Like playerTurned, but for a turn that is spread smoothly over the coming tick. */
	public static void playerTurning(float degrees) {
		if (!Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
			turning -= degrees;
		}
	}

	public static void tick(LocalPlayer player, boolean tricking) {
		active = tricking;
		lastYaw = yaw;
		yaw += turning;
		turning = 0;
		if (tricking) {
			return;
		}
		if (pitch != 0) {
			// Looking up or down simply carries over.
			player.setXRot(player.getXRot() + pitch);
			player.xRotO = player.getXRot();
			pitch = 0;
		}
		// Swing back behind the player the short way round.
		float wrapped = Mth.wrapDegrees(yaw);
		lastYaw += wrapped - yaw;
		yaw = Math.abs(wrapped) < 0.5F ? 0 : wrapped * RETURN;
	}

	public static void reset() {
		active = false;
		yaw = lastYaw = pitch = turning = 0;
	}

	public static float yaw(float partial) {
		return lastYaw + (yaw - lastYaw) * partial;
	}

	public static float pitch() {
		return pitch;
	}
}
