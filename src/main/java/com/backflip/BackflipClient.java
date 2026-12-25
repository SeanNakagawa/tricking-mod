package com.backflip;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import com.zigythebird.playeranim.animation.PlayerAnimationController;
import com.zigythebird.playeranim.api.PlayerAnimationAccess;
import com.zigythebird.playeranim.api.PlayerAnimationFactory;
import com.zigythebird.playeranimcore.enums.PlayState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class BackflipClient implements ClientModInitializer {
	private enum State { IDLE, ROUNDOFF, AIR, SWING, STUMBLE, FALL, FLUNG, LANDED, KICK }

	// Moves you do on the ground to set up a flip. Each ends in a skill check.
	private enum Setup {
		ROUNDOFF(16, 12, 9, 3, 2, null, false),
		RAIZ(16, 12, 9, 3, 1, null, true),
		SCOOT(20, 14, 15, 2, 2, Clip.SCOOT, false),
		HANDSPRING(20, 14, 15, 2, 2, Clip.HANDSPRING, false),
		SWITCH(20, 14, 15, 2, 1, Clip.GAINER_SWITCH, true);

		final int bar; // ticks for the marker to climb the bar
		final int ends; // earliest takeoff
		final int zone, spread; // the middle of the zone, and how much it moves around
		final int early; // ticks of leeway before the middle
		final Clip clip;
		final boolean oneLeg; // leads into gainers and corks

		Setup(int bar, int ends, int zone, int spread, int early, Clip clip, boolean oneLeg) {
			this.bar = bar;
			this.ends = ends;
			this.zone = zone;
			this.spread = spread;
			this.early = early;
			this.clip = clip;
			this.oneLeg = oneLeg;
		}
	}

	// Shapes you can hit in the middle of a flip, in the same order as shapeDown().
	private enum Shape {
		SHURIKEN("shuriken"), SWIPE("swipe"), XOUT("X-out"), DLEG("D-leg"), COBRA("cobra");

		final String label;

		Shape(String label) {
			this.label = label;
		}
	}

	private static final int FLIP = 1, LINK = 2, ROUND = 3; // which button answered a skill check
	// How fast the world runs at the moments that matter.
	private static final float SLOW_TAKEOFF = 0.4F, SLOW_SHAPE = 0.4F, SLOW_SWING = 0.4F;
	private static final int SHAPE_WINDOW = 10; // most ticks the shape slow motion can last
	// Extra height for a handspring or gainer switch. Only the best one counts.
	private static final double OKAY_BONUS = 0.10, PERFECT_BONUS = 0.35;

	// Takeoff power. More power means more air time to twist in.
	private static final double GOOD_SET = 0.66; // up to a double full
	private static final double PERFECT_SET = 0.80; // triple full
	private static final double CENTER_SET = 1.08; // quad full
	private static final double SPRING_BONUS = 0.10;
	// Swinging: the bar comes back blue while you're still in the air.
	private static final int SWING_TICKS = 10;
	private static final int SWING_LAND = 8; // where touchdown sits on the blue bar
	private static final double SWING_SET = 0.60;
	private static final double MOMENTUM_BONUS = 0.04; // per link, up to four
	private static final double AIR_SPEED = 0.12; // slight forward travel, enough to clear a ledge
	// Fastest you can flip, in degrees per tick. Too little air means you come up short.
	private static final float MAX_FLIP_PER_TICK = 36;
	// Falling past a normal jump, your flip carries on and slowly builds to this speed.
	private static final float DRIFT_FLIP_PER_TICK = 16;
	// Sprint straight into it, with no setup: much lower.
	private static final double GAINER_SET = 0.50;
	// Out of a touchdown raiz: gainers and corks with more height.
	private static final double RAIZ_GOOD_SET = 0.60;
	private static final double RAIZ_PERFECT_SET = 0.68;
	private static final double RAIZ_CENTER_SET = 0.80;
	// Twisting and landing, in degrees.
	private static final float TWIST_PER_TICK = 55;
	private static final float CLEAN_LANDING = 60; // shrinks a little with each extra twist

	private static final Identifier ROUNDOFF = Identifier.fromNamespaceAndPath("backflip", "roundoff");
	private static final Identifier FALL = Identifier.fromNamespaceAndPath("backflip", "fall");
	private static final Identifier GAINER_LAND = Identifier.fromNamespaceAndPath("backflip", "gainer_land");
	private static final Identifier RAIZ = Identifier.fromNamespaceAndPath("backflip", "raiz");
	private static final Identifier NECK = Identifier.fromNamespaceAndPath("backflip", "neck");
	private static final Identifier NECK_FRONT = Identifier.fromNamespaceAndPath("backflip", "neck_front");
	private static final Identifier STUMBLE = Identifier.fromNamespaceAndPath("backflip", "stumble");
	private static final Identifier AIR_LAYER = Identifier.fromNamespaceAndPath("backflip", "air");

	public static boolean movementLocked; // read by TravelMixin
	public static boolean leftClicked, rightClicked; // set by MinecraftMixin during a trick

	private State state = State.IDLE;
	private int ticks;
	private Setup setup = Setup.ROUNDOFF;
	private int answer; // FLIP or LINK
	private double bonus;
	private int verdict; // 0 = not pressed yet, 1 = good, 2 = perfect, 3 = dead center, -1 = missed
	private int zoneTick;
	private Vec3 direction = Vec3.ZERO;
	private KeyMapping twistKey, frontKey;
	private int secondChime;

	// The current trick in the air
	private float flip, twist, twistIn;
	private static final int WRAP_HOLD = 5;
	private int wrapTicks; // how long the arms stay wrapped after you let go
	private int flips, airTime;
	private double setPower;
	private boolean gainer;
	private boolean front; // front flipping instead of back
	private int swingPress, links; // swingPress: 0 = not yet, 1 = locked in, -1 = missed
	private int swingClock = -1; // how far the blue bar has run, -1 = not showing
	private int toGround = 99; // predicted ticks until touchdown
	private String combo = "";
	private boolean twistInSet, stopSpin;
	private float driftSpeed;
	private double airSpeed;
	private KeyMapping backKey, linkKey, shapeKey;
	private Shape shape; // the shape you're holding, if any
	private int shapeTicks, slowTicks;
	private Shape nextShape; // pressed a little early
	private boolean shapeTapped;
	private boolean[] shapeWasDown = new boolean[Shape.values().length];
	private final List<Shape> shapes = new ArrayList<>(); // for naming the trick
	private int swingAnswer, swingQuality;
	private KeyMapping flipKey; // hold to keep flipping on a drop
	private int downTicks; // how long it takes to get back up
	private float swipeTwist; // how far you had twisted when the swipe started, -1 = no swipe
	private float pivot; // degrees left to turn on the way into a linked round off
	private boolean turned; // the setup left you facing backward
	private boolean backOut, forwardWasDown;

	// Trampoline: each bounce goes higher than the drop into it, up to the limit.
	private static final double MIN_DROP = 0.9; // small hops don't bounce
	private static final double MAX_BOUNCE = 30;
	private static final int MIN_FLIP_TICKS = 16; // too close to the bed to start a flip
	private double peakY, bounceY;
	private boolean bounced; // in the air off a trampoline
	private boolean tramp; // this trick came off a trampoline
	private boolean comboAlive; // the last trampoline trick was landed clean
	private boolean justLanded; // a clean trick landed this tick
	private boolean landingOnTramp;
	private int queued; // pressed just before the bed: 1 = back, 2 = front

	// Flipping on a trampoline: hold to stay tucked, let go and you come loose.
	private static final float TUCK_SPIN = 24, LOOSE_SPIN = 6; // degrees a tick
	private static final float FEET_UNDER = 35; // degrees either side of upright
	private float spin;
	private int releases;
	private boolean wasTucked;
	private double flingSpeed;
	private static TrickAnimation mine; // your own animation, for the knees

	// Kicks: run up, plant the right foot, then twist for as long as you hold.
	private static final int PLANT_TICKS = 4;
	private static final double KICK_HEIGHT = 2.23; // blocks
	private static final float KICK_SPIN = 38; // degrees a tick
	private static final int KICKS_QUEUED = 3;
	private float kickSpin, kickSpeed, kickEnd; // kickEnd: where the turn will finish, -1 = not settled yet
	private Kick kick;
	private int kickTicks;
	private final List<Kick> kickQueue = new ArrayList<>();
	private final List<Kick> kicksDone = new ArrayList<>();
	private float firstKickAt; // how far around you were when you threw it

	private enum Kick { HOOK, ROUND } // left leg, right leg

	private final ComboRecap recap = new ComboRecap();
	private float pressedAt; // where the beat was when you pressed

	private boolean spinView = true; // first person spins with you

	// How high the flip jumps. A normal jump is 0.42.
	private static final double JUMP_POWER = 0.55;

	private static final Identifier LAYER = Identifier.fromNamespaceAndPath("backflip", "tricks");

	@Override
	public void onInitializeClient() {
		PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(LAYER, 1500,
				player -> new PlayerAnimationController(player, (controller, state, setter) -> PlayState.STOP));

		PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(AIR_LAYER, 1600, player -> new TrickAnimation());

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("backflip", "tricking"));
		KeyMapping doubleKey = flipKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.double", InputConstants.KEY_C, category));
		backKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.back", InputConstants.KEY_B, category));
		frontKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.frontflip", InputConstants.KEY_Z, category));
		twistKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.twist", InputConstants.KEY_R, category));

		KeyMapping roundoffKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.roundoff", InputConstants.KEY_V, category));

		KeyMapping raizKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.raiz", InputConstants.KEY_H, category));

		KeyMapping viewKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.view", InputConstants.KEY_J, category));

		KeyMapping scootKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.scoot", InputConstants.KEY_N, category));
		// At a skill check: back handspring off two feet, gainer switch off one.
		linkKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.link", InputConstants.KEY_G, category));
		shapeKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.shape", InputConstants.KEY_X, category));
		KeyMapping slowKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.backflip.slow", InputConstants.KEY_K, category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			LocalPlayer player = client.player;
			if (player == null) {
				state = State.IDLE;
				movementLocked = false;
				bounced = tramp = false;
				peakY = -1000;
				TrickCamera.reset();
				mine = null;
				TrickLook.reset();
				SlowMotion.tick(client, 1);
				recap.reset();
				return;
			}
			if (client.isPaused()) {
				return;
			}
			boolean busy = state == State.ROUNDOFF || state == State.SWING || state == State.AIR || state == State.STUMBLE || state == State.FALL || state == State.FLUNG || state == State.KICK;
			while (slowKey.consumeClick()) {
				SlowMotion.enabled = !SlowMotion.enabled;
				player.sendOverlayMessage(Component.literal("Slow motion " + (SlowMotion.enabled ? "on" : "off")));
			}
			while (viewKey.consumeClick()) {
				spinView = !spinView;
				player.sendOverlayMessage(Component.literal("First person spin " + (spinView ? "on" : "off")));
			}
			while (roundoffKey.consumeClick()) {
				if (answerCheck(player, ROUND)) {
					continue;
				}
				if (!busy) {
					busy = startSetup(player, Setup.ROUNDOFF);
				}
			}
			while (scootKey.consumeClick()) {
				if (!busy) {
					busy = startSetup(player, Setup.SCOOT);
				}
			}
			while (raizKey.consumeClick()) {
				if (!busy) {
					busy = startSetup(player, Setup.RAIZ);
				}
			}
			while (backKey.consumeClick()) {
				if (answerCheck(player, FLIP)) {
					continue;
				}
				if (!busy) {
					state = State.IDLE;
					if (bounced && !player.onGround()) {
						takeOffBounce(player, false);
					} else if (player.isSprinting() && !onTrampoline(player)) {
						takeOffGainer(player);
					} else {
						takeOffStanding(player, false);
					}
				}
			}
			while (frontKey.consumeClick()) {
				if (!busy) {
					state = State.IDLE;
					if (bounced && !player.onGround()) {
						takeOffBounce(player, true);
					} else {
						takeOffStanding(player, true);
					}
				}
			}
			while (twistKey.consumeClick()) {
				// In the air R is held, not pressed. On the run it starts a kick.
				if ((state == State.IDLE || state == State.LANDED) && player.isSprinting()) {
					startKick(player);
				}
			}
			while (linkKey.consumeClick()) {
				answerCheck(player, LINK);
			}
			while (shapeKey.consumeClick()) {
				shapeTapped = true;
			}
			while (doubleKey.consumeClick()) {
				// Twisting done before this press is the "in", anything after is the "out".
				if (state == State.AIR && !tramp && flips == 1) {
					flips = 2;
					twistIn = twist;
					twistInSet = true;
				}
			}
			if (secondChime > 0 && --secondChime == 0) {
				chime(player, 1.5F);
			}
			update(client, player);
			bounce(player);
			boolean linking = state == State.AIR || state == State.SWING || state == State.ROUNDOFF || state == State.KICK || comboAlive;
			if (!linking && recap.isOpen()) {
				recap.finish();
			}
			recap.tick(client, client.level.tickRateManager().tickrate());
			shapeTapped = leftClicked = rightClicked = false;
			updateView(player);
			SlowMotion.tick(client, worldSpeed());
			movementLocked = state == State.SWING || state == State.AIR || state == State.STUMBLE || state == State.FALL
					|| state == State.FLUNG || state == State.KICK || state == State.ROUNDOFF && setup.clip != null;
			TrickLook.tick(player, movementLocked || state == State.ROUNDOFF);
		});

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("backflip", "timing_bar"), this::drawHud);
	}

	private void update(Minecraft client, LocalPlayer player) {
		if (state == State.IDLE) {
			return;
		}
		ticks++;
		switch (state) {
			case ROUNDOFF -> {
				if (pivot != 0) {
					float step = Math.max(-45, Math.min(45, pivot));
					pivot = Math.abs(pivot - step) < 0.01F ? 0 : pivot - step;
					float yaw = player.getYRot() + step;
					player.setYRot(yaw);
					player.yBodyRot = yaw;
					player.yHeadRot = yaw;
					TrickLook.playerTurning(step);
				}
				TrickAnimation animation = animation(player);
				if (setup.clip != null && animation != null) {
					animation.stepClip();
				}
				push(player, setup.clip == null ? 0.35 : setup.clip.travel(ticks), player.getDeltaMovement().y);
				if (ticks < setup.ends) {
					return;
				}
				if (verdict == 0 && ticks > zoneTick + 2) {
					// No answer: a small bounce, no flip, no fall.
					faceLanding(player, 0);
					endAnimation(player);
					TrickCamera.ease();
					stop(player);
					push(player, 0, 0.4);
					thud(player);
				} else if (verdict == -1) {
					fall(player, "Missed it!");
				} else if (verdict > 0 && answer == LINK) {
					startLink(player, setup.oneLeg ? Setup.SWITCH : Setup.HANDSPRING, verdict);
				} else if (verdict > 0) {
					takeOff(player);
				}
			}
			case AIR -> updateAir(client, player);
			case KICK -> updateKick(client, player);
			case SWING -> {
				push(player, airSpeed, player.getDeltaMovement().y);
				TrickAnimation settling = animation(player);
				if (settling != null) {
					settling.step(0, 0, 0, pose(-60, 12, -8, gainer ? 25 : -8));
				}
				if (ticks >= 3) {
					standUp(player); // no swing
				}
			}
			case FLUNG -> updateFlung(player);
			case STUMBLE -> {
				push(player, 0, player.getDeltaMovement().y);
				if (ticks >= 14) {
					start(State.LANDED);
				}
			}
			case FALL -> {
				push(player, 0, player.getDeltaMovement().y);
				if (ticks >= downTicks) {
					start(State.LANDED);
				}
			}
			// Hold the landing, facing backward, until you move.
			case LANDED -> {
				var keys = client.options;
				if (ticks > 8 && (keys.keyUp.isDown() || keys.keyDown.isDown() || keys.keyLeft.isDown()
						|| keys.keyRight.isDown() || keys.keyJump.isDown())) {
					stop(player);
				}
			}
			default -> {
			}
		}
	}

	private static TrickAnimation animation(LocalPlayer player) {
		return PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation ? animation : null;
	}

	private static void endAnimation(LocalPlayer player) {
		TrickAnimation animation = animation(player);
		if (animation != null) {
			animation.end();
		}
	}

	/** How bent your elbow is, in degrees. Read by PlayerModelMixin. */
	public static float elbow(boolean right) {
		return mine == null ? 0 : mine.elbow(right);
	}

	/** How bent your knee is, in degrees. Read by PlayerModelMixin. */
	public static float knee(boolean right) {
		return mine == null ? 0 : mine.knee(right);
	}

	// B or G at a skill check. Only your first press counts. False if there was nothing to answer.
	private boolean answerCheck(LocalPlayer player, int button) {
		if (state == State.ROUNDOFF) {
			if (verdict == 0 && button != ROUND) {
				pressedAt = ticks + 0.5F;
				int off = Math.abs(ticks - zoneTick);
				verdict = off > 2 || ticks < zoneTick - setup.early ? -1 : 3 - off;
				answer = button;
			}
			return true;
		}
		if ((state == State.AIR || state == State.KICK) && swingClock >= 0) {
			if (!fits(player, button)) {
				return true;
			}
			// Locks in now, fires the moment you touch down.
			if (swingPress == 0) {
				pressedAt = swingClock + 0.5F;
				if (toGround <= swingWidth()) {
					swingPress = 1;
					swingAnswer = button;
					swingQuality = toGround <= 1 ? 2 : 1;
					chime(player, 1.2F);
				} else {
					swingPress = -1;
					buzz(player, 0.8F);
				}
			}
			return true;
		}
		if (state == State.SWING) {
			if (!fits(player, button)) {
				return true;
			}
			// A couple of ticks of grace for pressing just after touchdown.
			swingAnswer = button;
			swingQuality = 1;
			swingThrough(player);
			return true;
		}
		return false;
	}

	// Did you land in complete? You can only swing from there. A gainer with no twist doesn't get
	// there, and neither does finishing on a swipe. A twist after the swipe (a snapu) does.
	private boolean complete() {
		if (swipeTwist >= 0) {
			return Math.round((twist - swipeTwist) / 360) >= 1;
		}
		return !gainer || Math.round(twist / 360) >= 1;
	}

	// B and G swing out of a complete landing. V rounds off out of the others.
	private boolean fits(LocalPlayer player, int button) {
		if ((button != ROUND) == complete()) {
			return true;
		}
		if (button != ROUND && swingPress == 0) {
			player.sendOverlayMessage(Component.literal("Can't swing out of that, round off instead"));
		}
		return false;
	}

	private void swingThrough(LocalPlayer player) {
		if (swingAnswer == ROUND) {
			roundOffOut(player);
		} else if (swingAnswer == LINK) {
			turned = false; // the landing already turned you
			startLink(player, Setup.SWITCH, swingQuality);
		} else {
			takeOffSwing(player);
		}
	}

	private boolean startSetup(LocalPlayer player, Setup next) {
		TrickAnimation animation = animation(player);
		if (!player.isSprinting() || !player.onGround() || animation == null) {
			return false;
		}
		if (next.clip == null) {
			animation.end();
			if (!play(player, next == Setup.RAIZ ? RAIZ : ROUNDOFF)) {
				return false;
			}
			TrickCamera.play(next == Setup.RAIZ ? TrickCamera.RAIZ : TrickCamera.ROUNDOFF);
		} else {
			stop(player);
			animation.play(next.clip, 0);
		}
		newCombo();
		pivot = 0;
		turned = true;
		float yaw = (float) Math.toRadians(player.getYRot());
		direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		push(player, 0.35, next == Setup.ROUNDOFF ? 0.3 : next == Setup.RAIZ ? 0.2 : 0);
		beginSetup(player, next);
		return true;
	}

	// Straight into a round off from a landing. The combo carries on.
	private void roundOffOut(LocalPlayer player) {
		swingClock = -1;
		endAnimation(player);
		if (!play(player, ROUNDOFF)) {
			start(State.IDLE);
			return;
		}
		TrickCamera.play(TrickCamera.ROUNDOFF);
		if (direction.x == 0 && direction.z == 0) {
			float yaw = (float) Math.toRadians(player.getYRot());
			direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		}
		// If you landed facing away from where you're going, turn into it. Half turns go left.
		float ahead = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
		pivot = Mth.wrapDegrees(ahead - player.getYRot());
		if (pivot > 170) {
			pivot -= 360;
		}
		turned = true;
		combo += " > Round off";
		recap.add("Round off", 60, ComboRecap.Landing.CLEAN);
		push(player, 0.35, 0.3);
		beginSetup(player, Setup.ROUNDOFF);
		chime(player, swingQuality >= 2 ? 1.6F : 1.2F);
	}

	// A back handspring or gainer switch: more height for the flip after it.
	private void startLink(LocalPlayer player, Setup next, int quality) {
		TrickAnimation animation = animation(player);
		if (animation == null) {
			start(State.IDLE);
			return;
		}
		stop(player);
		swingClock = -1;
		bonus = Math.max(bonus, quality >= 2 ? PERFECT_BONUS : OKAY_BONUS);
		// The clips face backward, which is where a setup leaves you. After a landing you already do.
		animation.play(next.clip, turned ? 0 : 180);
		if (next == Setup.SWITCH) {
			links++;
			combo = combo.isEmpty() ? "Gainer switch" : combo + " > Gainer switch";
			recap.add("Gainer switch", 150, ComboRecap.Landing.CLEAN);
		}
		beginSetup(player, next);
		chime(player, quality >= 2 ? 1.6F : 1.2F);
		String name = next == Setup.SWITCH ? "gainer switch" : "handspring";
		player.sendOverlayMessage(Component.literal((quality >= 2 ? "Perfect " : "Good ") + name));
	}

	private void beginSetup(LocalPlayer player, Setup next) {
		start(State.ROUNDOFF);
		setup = next;
		gainer = next.oneLeg;
		verdict = answer = 0;
		// The zone moves a little each time so you can't go on muscle memory.
		zoneTick = next.zone + (int) (Math.random() * next.spread);
		thud(player);
	}

	// The whole world slows down at the moments that matter: takeoffs, shapes and swings.
	private float worldSpeed() {
		if (state == State.ROUNDOFF && verdict == 0 && ticks >= zoneTick - setup.early - 3) {
			return SLOW_TAKEOFF;
		}
		if (state == State.SWING) {
			return SLOW_SWING;
		}
		if (state != State.AIR && state != State.KICK || state == State.AIR && tramp) {
			return 1;
		}
		if (swingClock >= 0 && swingPress == 0 && toGround <= swingWidth() + 2) {
			return SLOW_SWING;
		}
		if (state == State.KICK) {
			if (ticks > PLANT_TICKS && kick == null && kicksDone.isEmpty() && toGround > 6 && slowTicks < SHAPE_WINDOW) {
				slowTicks++;
				return SLOW_SHAPE;
			}
			return 1;
		}
		float progress = (float) ticks / airTime;
		boolean deciding = progress > 0.28F && progress < 0.65F && slowTicks < SHAPE_WINDOW && (shape == null || shapeTicks <= 3);
		if (deciding) {
			slowTicks++;
			return SLOW_SHAPE;
		}
		return 1;
	}

	private void takeOff(LocalPlayer player) {
		if (!(PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation)) {
			start(State.IDLE);
			return;
		}
		setPower = setup.oneLeg
				? (verdict == 3 ? RAIZ_CENTER_SET : verdict == 2 ? RAIZ_PERFECT_SET : RAIZ_GOOD_SET)
				: (verdict == 3 ? CENTER_SET : verdict == 2 ? PERFECT_SET : GOOD_SET);
		boolean spring = onSpringFloor(player);
		if (spring) {
			setPower += SPRING_BONUS;
		}
		if (setup == Setup.SWITCH) {
			setPower += MOMENTUM_BONUS * Math.min(links, 4);
		}
		if (bonus > 0) {
			setPower = powerFor(heightOf(setPower) * (1 + bonus));
			bonus = 0;
		}
		setPower = boosted(player, setPower);
		stopLayer(player);
		beginAir(animation);
		start(State.AIR);
		push(player, AIR_SPEED, setPower);
		thud(player);
		if (verdict >= 2) {
			chime(player, verdict == 3 ? 1.6F : 1.2F);
		}
		player.sendOverlayMessage(Component.literal(verdict == 3 ? "Dead center!" : verdict == 2 ? "Perfect set!" : "Good set"));
	}

	// Swing gainer: a one leg takeoff straight out of a sprint. R makes it a cork.
	// Flip from a stand or a walk: B backward, R forward.
	private void takeOffStanding(LocalPlayer player, boolean isFront) {
		if (!player.onGround() || player.isPassenger() || player.isInWater()
				|| !(PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation)) {
			return;
		}
		stop(player);
		newCombo();
		gainer = false;
		turned = false;
		boolean onBed = onTrampoline(player);
		setPower = onBed ? powerFor(3.2) : JUMP_POWER + (onSpringFloor(player) ? SPRING_BONUS : 0);
		// Keep a little of whatever way you were already moving.
		Vec3 motion = player.getDeltaMovement();
		double speed = Math.sqrt(motion.x * motion.x + motion.z * motion.z);
		direction = speed > 0.01 ? new Vec3(motion.x / speed, 0, motion.z / speed) : Vec3.ZERO;
		setPower = boosted(player, setPower);
		beginAir(animation);
		tramp = onBed;
		bounceY = player.getY();
		front = isFront;
		airSpeed = Math.min(speed, AIR_SPEED);
		start(State.AIR);
		push(player, airSpeed, setPower);
		thud(player);
	}

	private void takeOffGainer(LocalPlayer player) {
		if (!player.onGround() || player.isPassenger() || player.isInWater()
				|| !(PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation)) {
			return;
		}
		stop(player);
		newCombo();
		gainer = true;
		turned = false;
		boolean spring = onSpringFloor(player);
		setPower = GAINER_SET + (spring ? SPRING_BONUS : 0);
		float yaw = (float) Math.toRadians(player.getYRot());
		direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		setPower = boosted(player, setPower);
		beginAir(animation);
		start(State.AIR);
		push(player, AIR_SPEED, setPower);
		thud(player);
	}

	private void beginAir(TrickAnimation animation) {
		flip = twist = twistIn = 0;
		flips = 1;
		backOut = false;
		forwardWasDown = true;
		front = false;
		twistInSet = stopSpin = false;
		driftSpeed = 0;
		swingPress = 0;
		swingClock = -1;
		toGround = 99;
		airSpeed = AIR_SPEED;
		tramp = landingOnTramp = false;
		spin = 0;
		releases = wrapTicks = 0;
		wasTucked = true;
		shape = nextShape = null;
		swipeTwist = -1;
		shapes.clear();
		shapeTicks = slowTicks = 0;
		shapeWasDown = shapeDown(Minecraft.getInstance()); // a key you were already holding doesn't count
		airTime = airTicks(0, setPower);
		animation.start(turned ? 180 : 0);
	}

	// How long until you're back at the level you left, using the game's gravity.
	private static int airTicks(double height, double power) {
		double speed = power;
		int time = 0;
		do {
			height += speed;
			speed = (speed - 0.08) * 0.98;
			time++;
		} while (height > 0);
		return time;
	}

	// How high a jump with this much power goes, in blocks.
	private static double heightOf(double power) {
		double height = 0;
		for (double speed = power; speed > 0; speed = (speed - 0.08) * 0.98) {
			height += speed;
		}
		return height;
	}

	// The power needed to go this high.
	private static double powerFor(double height) {
		double low = 0;
		double high = 5;
		for (int i = 0; i < 40; i++) {
			double middle = (low + high) / 2;
			if (heightOf(middle) < height) {
				low = middle;
			} else {
				high = middle;
			}
		}
		return high;
	}

	// The energy drink: one more block on every flip for each level.
	private static double boosted(LocalPlayer player, double power) {
		MobEffectInstance effect = player.getEffect(BackflipMod.HEIGHT);
		return effect == null || power <= 0 ? power : powerFor(heightOf(power) + effect.getAmplifier() + 1);
	}

	private static boolean onTrampoline(LocalPlayer player) {
		return player.onGround() && player.getBlockStateOn().getBlock() instanceof TrampolineBlock;
	}

	// Runs last each tick. The higher you drop from, the higher you go. Sneak to stop.
	private void bounce(LocalPlayer player) {
		double y = player.getY();
		if (player.getAbilities().flying || player.isInWater() || player.isPassenger()) {
			peakY = y;
			bounced = false;
			comboAlive = false;
			queued = 0;
			return;
		}
		if (!player.onGround()) {
			peakY = Math.max(peakY, y);
			return;
		}
		double drop = peakY - y;
		peakY = y;
		if (state == State.AIR || state == State.ROUNDOFF || state == State.FLUNG) {
			return; // just taking off, or in the middle of a setup
		}
		int next = queued;
		queued = 0;
		comboAlive = comboAlive && justLanded; // an empty bounce ends the combo
		justLanded = false;
		bounced = false;
		if (!onTrampoline(player) || player.isShiftKeyDown() || drop < MIN_DROP) {
			comboAlive = false;
			return;
		}
		double height = Math.min(MAX_BOUNCE, 1.5 + 1.25 * drop);
		if (state == State.FALL) {
			if (ticks > 0) {
				return; // already flopped once
			}
			height = Math.min(height, 2);
		} else if (state == State.STUMBLE) {
			height *= 0.7;
		}
		Vec3 motion = player.getDeltaMovement();
		player.setDeltaMovement(motion.x, powerFor(height), motion.z);
		player.playSound(SoundEvents.SLIME_BLOCK_FALL, 0.5F, 0.8F);
		bounced = true;
		bounceY = y;
		if (next != 0 && (next == 2 ? frontKey : backKey).isDown() && (state == State.IDLE || state == State.LANDED)) {
			takeOffBounce(player, next == 2);
		}
	}

	// A flip started in the air off a trampoline.
	private void takeOffBounce(LocalPlayer player, boolean isFront) {
		Vec3 motion = player.getDeltaMovement();
		double height = Math.max(0, player.getY() - bounceY);
		if (airTicks(height, motion.y) < MIN_FLIP_TICKS) {
			queued = isFront ? 2 : 1; // nearly down already, so save it for the next bounce
			return;
		}
		if (!(PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation)) {
			return;
		}
		stop(player);
		if (!comboAlive) {
			newCombo();
		}
		comboAlive = false;
		gainer = false;
		turned = false;
		double speed = Math.sqrt(motion.x * motion.x + motion.z * motion.z);
		direction = speed > 0.01 ? new Vec3(motion.x / speed, 0, motion.z / speed) : Vec3.ZERO;
		setPower = boosted(player, motion.y);
		beginAir(animation);
		airTime = airTicks(height, setPower);
		tramp = true;
		front = isFront;
		// Long air time, so only drift about a block or you'd miss the bed.
		airSpeed = Math.min(speed, Math.min(AIR_SPEED, 1.2 / airTime));
		start(State.AIR);
		push(player, airSpeed, setPower);
	}

	private void updateView(LocalPlayer player) {
		TrickAnimation animation = mine = animation(player);
		boolean live = animation != null && animation.isActive();
		TrickCamera.tick(spinView, live ? animation : null, state == State.ROUNDOFF || state == State.FALL);
	}

	private void updateAir(Minecraft client, LocalPlayer player) {
		if (!(PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation)) {
			start(State.IDLE);
			return;
		}
		if (ticks > 4 && (player.onGround() || player.isInWater())) {
			if (tramp && onTrampoline(player)) {
				landOnBed(player, animation);
			} else {
				land(player, animation);
			}
			return;
		}
		if (tramp) {
			updateBounceFlip(player, animation);
			return;
		}
		push(player, airSpeed, player.getDeltaMovement().y);
		updateSwingBar(client, player);

		boolean dropping = ticks >= airTime + 3;
		// Hold the key on a drop to commit to more full speed flips.
		while (flips >= 2 && flipKey.isDown() && ticks >= airTime && flip > 360 * flips - 40) {
			flips++;
		}
		float before = flip;
		if (flip < 360 * flips) {
			// Spread what's left of the flip over what's left of the air time.
			float step = (360 * flips - flip) / Math.max(1, airTime - ticks);
			driftSpeed = Math.min(MAX_FLIP_PER_TICK, step);
			flip += driftSpeed;
		} else if (dropping) {
			// Momentum doesn't just vanish. Tap W to open up at the next landing position.
			driftSpeed = Math.min(DRIFT_FLIP_PER_TICK, Math.max(8, driftSpeed) + 1);
			float limit = stopSpin ? (float) Math.ceil(flip / 360) * 360 : Float.MAX_VALUE;
			flip = Math.min(limit, flip + driftSpeed);
		}
		if (!twistInSet && before < 360 && flip >= 360) {
			twistIn = twist; // twisting during the first flip counts as the "in"
		}

		boolean twisting = twistKey.isDown();
		if (twisting) {
			twist += TWIST_PER_TICK;
			wrapTicks = WRAP_HOLD;
		} else if (wrapTicks > 0) {
			wrapTicks--;
			twisting = true; // the arms stay in a moment longer than the twist
		}
		// Only a fresh tap of W counts, since you were holding it to sprint.
		boolean forward = client.options.keyUp.isDown();
		if (!forward) {
			forwardWasDown = false; // let go since the sprint, so W counts now
		}
		if (forward && !forwardWasDown) {
			backOut = true;
			if (dropping) {
				stopSpin = true;
			}
		}
		float progress = (float) ticks / airTime;
		boolean spinning = dropping && !stopSpin;
		updateShape(client, progress > 0.12F, progress < 0.86F || spinning);
		float[] target = null; // a full pose, or else the simple one below
		float armLift = -40;
		float armSpread = 0;
		float rightLeg = 0;
		float leftLeg = 0;
		boolean open = backOut && flip > 360 * flips - 270;
		if (gainer) {
			// No tuck: the right leg swings through and leads, and reaches the ground first.
			if (progress < 0.2F) {
				armLift = -160;
				rightLeg = -110;
				leftLeg = 15;
			} else if (progress > 0.75F && !spinning && 360 * flips - flip < 60) {
				armLift = -70;
				rightLeg = -10;
				leftLeg = 50;
			} else if (twisting || flips > 1 && !open || flips == 1 && twist > 180) {
				target = flips > 1 ? tuck(twisting) : crossed();
			} else {
				armLift = -90;
				armSpread = open ? 85 : 35;
				rightLeg = -130;
				leftLeg = -20;
			}
		} else if (progress < 0.15F) {
			armLift = -170; // set
		} else if (progress > 0.85F && !spinning && 360 * flips - flip < 60) {
			armLift = -80; // reach for the landing
			rightLeg = leftLeg = -25;
		} else if (twisting) {
			target = flips > 1 ? tuck(true) : crossed();
		} else if (open) {
			armLift = -20;
			armSpread = 85;
			rightLeg = leftLeg = 15;
		} else if (flips > 1 || twist < 180) {
			target = tuck(false);
		}
		float tilt = gainer && twist > 0 ? 35 : 0;
		if (shape != null) {
			target = shapePose();
		} else if (target == null) {
			target = pose(armLift, armSpread, rightLeg, leftLeg);
		}
		animation.step(front ? -flip : flip, twist, tilt, target);
	}

	private static float[] pose(float armLift, float armSpread, float rightLeg, float leftLeg) {
		float[] pose = new float[TrickAnimation.CHANNELS];
		pose[TrickAnimation.RIGHT_ARM] = pose[TrickAnimation.LEFT_ARM] = armLift;
		pose[TrickAnimation.RIGHT_ARM + 1] = armSpread;
		pose[TrickAnimation.LEFT_ARM + 1] = -armSpread;
		pose[TrickAnimation.RIGHT_LEG] = rightLeg;
		pose[TrickAnimation.LEFT_LEG] = leftLeg;
		return pose;
	}

	// Pulling for a twist: right arm across the chest, left forearm crossing under it, all to the left.
	private static float[] wrap(float rightLeg, float leftLeg) {
		float[] pose = pose(0, 0, rightLeg, leftLeg);
		pose[TrickAnimation.RIGHT_ARM] = -66;
		pose[TrickAnimation.RIGHT_ARM_TURN] = -66;
		pose[TrickAnimation.RIGHT_ELBOW] = 34;
		pose[TrickAnimation.LEFT_ARM] = 6;
		pose[TrickAnimation.LEFT_ARM_TURN] = 60;
		pose[TrickAnimation.LEFT_ELBOW] = 92;
		pose[TrickAnimation.HIPS] = 14;
		return pose;
	}

	// Wrapped with the legs squeezed together, left ankle over the right.
	private static float[] crossed() {
		float[] pose = wrap(5, -14);
		pose[TrickAnimation.RIGHT_LEG + 2] = -4;
		pose[TrickAnimation.LEFT_LEG + 2] = 12;
		return pose;
	}

	// Knees apart and pulled in, hands down on the shins. Twisting pulls both hands to the left knee.
	private static float[] tuck(boolean twisting) {
		float[] pose = pose(-40, 6, -122, -122);
		pose[TrickAnimation.RIGHT_LEG + 1] = 32;
		pose[TrickAnimation.LEFT_LEG + 1] = -32;
		pose[TrickAnimation.RIGHT_LEG + 3] = pose[TrickAnimation.LEFT_LEG + 3] = 124;
		pose[TrickAnimation.RIGHT_ARM_TURN] = -8;
		pose[TrickAnimation.LEFT_ARM_TURN] = 8;
		pose[TrickAnimation.RIGHT_ELBOW] = pose[TrickAnimation.LEFT_ELBOW] = 22;
		pose[TrickAnimation.ARCH] = -16;
		pose[TrickAnimation.HEAD] = 26;
		if (twisting) {
			pose[TrickAnimation.RIGHT_ARM] = -48;
			pose[TrickAnimation.RIGHT_ARM + 1] = -8;
			pose[TrickAnimation.RIGHT_ARM_TURN] = -52;
			pose[TrickAnimation.LEFT_ARM + 1] = -10;
			pose[TrickAnimation.LEFT_ARM_TURN] = -4;
		}
		return pose;
	}

	private void startKick(LocalPlayer player) {
		TrickAnimation animation = animation(player);
		if (animation == null || !player.onGround() || player.isPassenger() || player.isInWater() || onTrampoline(player)) {
			return;
		}
		stop(player);
		newCombo();
		float yaw = (float) Math.toRadians(player.getYRot());
		direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		beginAir(animation); // clears what's left of the last trick
		animation.startKick();
		gainer = turned = false;
		kickSpin = kickSpeed = 0;
		kickEnd = -1;
		kick = null;
		kickTicks = 0;
		kickQueue.clear();
		kicksDone.clear();
		start(State.KICK);
		thud(player);
	}

	private void updateKick(Minecraft client, LocalPlayer player) {
		TrickAnimation animation = animation(player);
		if (animation == null) {
			start(State.IDLE);
			return;
		}
		// Clicks throw kicks. Early ones, and ones during another kick, wait their turn.
		boolean[] down = shapeDown(client);
		for (Kick option : Kick.values()) {
			int i = option.ordinal();
			if (down[i] && !shapeWasDown[i] && kickQueue.size() < KICKS_QUEUED) {
				kickQueue.add(option);
			}
			shapeWasDown[i] = down[i];
		}

		if (ticks <= PLANT_TICKS) {
			// The right foot plants while the left leg goes back and around.
			kickSpeed += (34 - kickSpeed) * 0.5F;
			kickSpin += kickSpeed;
			float[] pose;
			if (ticks <= 2) {
				pose = pose(-35, 30, -14, 46);
				pose[TrickAnimation.LEFT_ARM] = 40;
				pose[TrickAnimation.LEFT_ARM + 1] = -60;
				pose[TrickAnimation.RIGHT_LEG + 3] = 34;
				pose[TrickAnimation.LEFT_LEG + 1] = -34;
				pose[TrickAnimation.LEFT_LEG + 3] = 24;
				pose[TrickAnimation.HIPS] = -12;
			} else {
				pose = wrap(8, -46);
				pose[TrickAnimation.LEFT_LEG + 1] = -20;
				pose[TrickAnimation.LEFT_LEG + 3] = 78;
			}
			animation.stepKick(kickSpin, -4, 0, 1, pose, 0.5F);
			push(player, 0.14, player.getDeltaMovement().y);
			if (ticks == PLANT_TICKS) {
				setPower = boosted(player, powerFor(KICK_HEIGHT) + (onSpringFloor(player) ? SPRING_BONUS : 0));
				airSpeed = AIR_SPEED;
				push(player, airSpeed, setPower);
				thud(player);
			}
			return;
		}
		if (ticks > PLANT_TICKS + 2 && (player.onGround() || player.isInWater())) {
			landKick(player, animation);
			return;
		}
		push(player, airSpeed, player.getDeltaMovement().y);
		updateSwingBar(client, player);

		boolean holding = twistKey.isDown();
		if (toGround <= 5) {
			// Settle on the nearest half turn, so you come down facing along the line you're travelling.
			if (kickEnd < 0) {
				kickEnd = Math.max(1, Math.round((kickSpin + kickSpeed * toGround * 0.8F) / 180)) * 180;
			}
			kickSpeed = (kickEnd - kickSpin) / toGround;
		} else {
			kickEnd = -1;
			kickSpeed += ((holding ? KICK_SPIN : 8) - kickSpeed) * (holding ? 0.45F : 0.3F);
		}
		kickSpin += kickSpeed;

		if (kick != null && (++kickTicks > 7 || kickTicks > 5 && !kickQueue.isEmpty())) {
			kick = null;
		}
		if (kick == null && !kickQueue.isEmpty() && toGround > 4) {
			kick = kickQueue.remove(0);
			kickTicks = 1;
			if (kicksDone.isEmpty()) {
				firstKickAt = kickSpin;
			}
			kicksDone.add(kick);
			player.playSound(SoundEvents.PLAYER_ATTACK_WEAK, 0.35F, kick == Kick.ROUND ? 1.5F : 1.3F);
		}
		float lean = 0;
		float side = 0;
		float[] pose;
		if (kick != null) {
			pose = kickPose();
			lean = kick == Kick.ROUND ? 14 : 7;
			side = kick == Kick.ROUND ? 8 : -14;
		} else if (toGround <= 4) {
			pose = pose(-40, 28, -24, -14);
			pose[TrickAnimation.RIGHT_LEG + 3] = 18;
			pose[TrickAnimation.LEFT_LEG + 3] = 12;
		} else if (holding) {
			pose = wrap(-10, -34);
			pose[TrickAnimation.RIGHT_LEG + 3] = 28;
			pose[TrickAnimation.LEFT_LEG + 3] = 60;
		} else {
			pose = pose(-40, 40, -10, -20);
			pose[TrickAnimation.RIGHT_LEG + 3] = 20;
			pose[TrickAnimation.LEFT_LEG + 3] = 35;
		}
		float feet = Math.max(0, 1 - (ticks - PLANT_TICKS) / 3F);
		if (toGround <= 2) {
			feet = toGround == 1 ? 1 : 0.5F;
		}
		animation.stepKick(kickSpin, lean, side, feet, pose, kick != null ? 0.62F : 0.5F);
	}

	private float[] kickPose() {
		int rightArm = TrickAnimation.RIGHT_ARM, leftArm = TrickAnimation.LEFT_ARM;
		int rightLeg = TrickAnimation.RIGHT_LEG, leftLeg = TrickAnimation.LEFT_LEG;
		float[] pose = pose(-55, 25, 0, 0);
		if (kick == Kick.ROUND) {
			if (kickTicks <= 2) { // knee up first
				pose[rightArm] = 15;
				pose[rightArm + 1] = 35;
				pose[leftArm] = -70;
				pose[rightLeg] = -78;
				pose[rightLeg + 1] = 38;
				pose[rightLeg + 3] = 105;
				pose[leftLeg] = -28;
				pose[leftLeg + 3] = 70;
				pose[TrickAnimation.HIPS] = 10;
			} else if (kickTicks <= 5) { // top of the foot whips toward the left shoulder
				pose[rightArm] = pose[rightArm + 1] = 42;
				pose[leftArm] = -75;
				pose[leftArm + 1] = -10;
				pose[rightLeg] = -105;
				pose[rightLeg + 1] = -40;
				pose[leftLeg] = -20;
				pose[leftLeg + 3] = 62;
				pose[TrickAnimation.HIPS] = -24;
				pose[TrickAnimation.HEAD] = 4;
			} else { // and snaps back
				pose[rightLeg] = -70;
				pose[rightLeg + 1] = -20;
				pose[rightLeg + 3] = 95;
				pose[leftLeg] = -22;
				pose[leftLeg + 3] = 40;
				pose[TrickAnimation.HIPS] = -8;
			}
		} else if (kickTicks <= 2) { // straight leg starts across the body
			pose[rightArm] = -70;
			pose[leftArm] = -80;
			pose[leftLeg] = -75;
			pose[leftLeg + 1] = 30;
			pose[leftLeg + 3] = 10;
			pose[rightLeg] = -24;
			pose[rightLeg + 3] = 66;
			pose[TrickAnimation.HIPS] = 12;
		} else if (kickTicks <= 5) { // heel sweeps out and behind
			pose[rightArm] = -60;
			pose[rightArm + 1] = 20;
			pose[leftArm] = 30;
			pose[leftArm + 1] = -58;
			pose[leftLeg] = -88;
			pose[leftLeg + 1] = 30 - 35 * (kickTicks - 2);
			pose[rightLeg] = -20;
			pose[rightLeg + 3] = 58;
			pose[TrickAnimation.HIPS] = -14;
			pose[TrickAnimation.HEAD] = 4;
		} else { // and hooks in
			pose[leftArm] = 20;
			pose[leftArm + 1] = -40;
			pose[leftLeg] = -55;
			pose[leftLeg + 1] = -75;
			pose[leftLeg + 3] = 85;
			pose[rightLeg] = -18;
			pose[rightLeg + 3] = 36;
		}
		return pose;
	}

	private void landKick(LocalPlayer player, TrickAnimation animation) {
		TrickCamera.ease();
		thud(player);
		int degrees = Math.max(180, Math.round(kickSpin / 180) * 180);
		faceLanding(player, degrees);
		String name = kickName(degrees);
		combo = name;
		recap.add(name, kickPoints(degrees), ComboRecap.Landing.CLEAN);
		chime(player, 1.0F);
		secondChime = 3;
		player.sendOverlayMessage(Component.literal(name));
		kick = null;
		twist = 0;
		if (player.onGround() && swingPress == 1) {
			swingThrough(player);
		} else if (player.onGround() && swingPress == 0 && swingClock >= 0) {
			animation.start(0);
			start(State.SWING);
		} else {
			standUp(player);
		}
	}

	private String kickName(int degrees) {
		if (kicksDone.isEmpty()) {
			return degrees + " twist";
		}
		StringBuilder name = new StringBuilder(kicksDone.get(0) == Kick.HOOK ? "Cheat 720"
				: firstKickAt < 430 ? "Tornado kick" : "Cheat 900");
		for (int i = 1; i < kicksDone.size(); i++) {
			name.append(kicksDone.get(i) == Kick.HOOK ? " + hook" : " + round");
		}
		return name.toString();
	}

	private int kickPoints(int degrees) {
		if (kicksDone.isEmpty()) {
			return 20 * degrees / 180;
		}
		int first = kicksDone.get(0) == Kick.HOOK ? 150 : firstKickAt < 430 ? 80 : 260;
		return first + 120 * (kicksDone.size() - 1);
	}

	// Left and right click are your legs. The rest are one key each, since moving does nothing mid flip.
	private boolean[] shapeDown(Minecraft client) {
		return new boolean[] {
				client.options.keyAttack.isDown() || leftClicked,
				client.options.keyUse.isDown() || rightClicked,
				shapeKey.isDown() || shapeTapped,
				client.options.keyRight.isDown(),
				client.options.keyDown.isDown()
		};
	}

	// A tap gives you the whole shape. Hold it to keep it. Press too early and it waits for you.
	private void updateShape(Minecraft client, boolean started, boolean open) {
		boolean[] down = shapeDown(client);
		for (Shape option : Shape.values()) {
			int i = option.ordinal();
			if (down[i] && !shapeWasDown[i]) {
				nextShape = option;
			}
			shapeWasDown[i] = down[i];
		}
		if (nextShape != null && started && open) {
			if (nextShape != shape) {
				shape = nextShape;
				shapeTicks = 0;
				shapes.add(shape);
				if (shape == Shape.SWIPE) {
					swipeTwist = twist;
				}
			}
			nextShape = null;
		}
		// Holding R brings a swipe back in, to twist out of it.
		boolean pullIn = shape == Shape.SWIPE && shapeTicks > 5 && twistKey.isDown();
		if (shape != null && (++shapeTicks > 8 && !down[shape.ordinal()] || pullIn || !open)) {
			shape = null;
		}
	}

	private float[] shapePose() {
		float[] pose = new float[TrickAnimation.CHANNELS];
		int rightArm = TrickAnimation.RIGHT_ARM, leftArm = TrickAnimation.LEFT_ARM;
		int rightLeg = TrickAnimation.RIGHT_LEG, leftLeg = TrickAnimation.LEFT_LEG;
		boolean loading = shapeTicks <= 2;
		switch (shape) {
			case DLEG -> {
				pose[rightArm] = pose[leftArm] = -35;
				pose[rightArm + 1] = 20;
				pose[leftArm + 1] = -20;
				pose[rightLeg] = pose[leftLeg] = -90;
				pose[TrickAnimation.HEAD] = 12;
			}
			case XOUT -> {
				pose[rightArm + 1] = 130;
				pose[leftArm + 1] = -130;
				pose[rightLeg + 2] = 60;
				pose[leftLeg + 2] = -60;
			}
			case COBRA -> {
				pose[rightArm] = pose[leftArm] = 6;
				pose[rightArm + 1] = 6;
				pose[leftArm + 1] = -6;
				pose[rightLeg] = pose[leftLeg] = 50;
				pose[rightLeg + 3] = pose[leftLeg + 3] = 95;
				pose[TrickAnimation.ARCH] = 30;
				pose[TrickAnimation.HEAD] = -38;
			}
			case SWIPE -> {
				// Load the right leg out to the side, then whip it across.
				pose[rightArm] = loading ? -20 : 25;
				pose[rightArm + 1] = loading ? 55 : 45;
				pose[leftArm] = -50;
				pose[leftArm + 1] = loading ? -15 : -25;
				pose[rightLeg] = loading ? -52 : -95;
				pose[rightLeg + 1] = loading ? 40 : -45;
				pose[leftLeg] = -5;
				pose[leftLeg + 3] = 80;
				pose[TrickAnimation.HIPS] = loading ? 14 : -20;
				pose[TrickAnimation.HEAD] = loading ? 0 : 8;
			}
			case SHURIKEN -> {
				// Left leg out straight, then pulled a little to the side.
				pose[rightArm] = loading ? -50 : -40;
				pose[rightArm + 1] = loading ? 20 : 35;
				pose[leftArm] = loading ? -50 : 10;
				pose[leftArm + 1] = loading ? -20 : -50;
				pose[leftLeg] = loading ? -60 : -92;
				pose[leftLeg + 1] = loading ? 16 : -28 * Math.min(1, (shapeTicks - 2) / 3F);
				pose[rightLeg] = -9;
				pose[rightLeg + 3] = 85;
				pose[TrickAnimation.HIPS] = loading ? 10 : 12;
				pose[TrickAnimation.HEAD] = loading ? 0 : 8;
			}
		}
		return pose;
	}

	private static float fromUpright(float degrees) {
		float angle = (degrees % 360 + 360) % 360;
		return Math.min(angle, 360 - angle);
	}

	// Flipping on a trampoline. Hold the key to stay tucked and keep turning. Let go as your feet
	// come under you. Letting go too early loses the tuck, and pressing again only half gets it back.
	private void updateBounceFlip(LocalPlayer player, TrickAnimation animation) {
		push(player, airSpeed, player.getDeltaMovement().y);
		boolean tucked = backKey.isDown() || front && frontKey.isDown();
		if (wasTucked && !tucked) {
			releases++;
		}
		wasTucked = tucked;
		float target = tucked ? TUCK_SPIN / (1 + releases) : LOOSE_SPIN;
		spin += (target - spin) * (tucked ? 0.35F : 0.22F);
		float before = flip;
		flip += spin;
		if (!twistInSet && before < 360 && flip >= 360) {
			twistIn = twist;
			twistInSet = true;
		}
		boolean twisting = twistKey.isDown();
		if (twisting) {
			twist += TWIST_PER_TICK;
		}

		int left = airTicks(Math.max(0, player.getY() - bounceY), player.getDeltaMovement().y);
		boolean good = fromUpright(flip + spin * left) <= FEET_UNDER;
		updateShape(Minecraft.getInstance(), flip > 25, left > 4);
		float[] pose;
		if (shape != null) {
			pose = shapePose();
		} else if (tucked) {
			pose = twisting && flip < 300 ? crossed() : tuck(twisting);
		} else if (flip < 20) {
			pose = pose(-160, 0, 0, 0);
		} else if (good) {
			pose = pose(-90, 30, -12, -12);
		} else {
			pose = flopPose();
		}
		animation.step(front ? -flip : flip, twist, 0, pose);
	}

	private float[] flopPose() {
		float[] pose = pose(-75 + wobble(1, 60), 58 + wobble(3, 30), -20 + wobble(5, 45), 10 + wobble(6, 40));
		pose[TrickAnimation.LEFT_ARM] = -60 + wobble(2, 65);
		pose[TrickAnimation.RIGHT_LEG + 2] = 12;
		pose[TrickAnimation.LEFT_LEG + 2] = -12;
		pose[TrickAnimation.RIGHT_LEG + 3] = 20 + wobble(4, 20);
		pose[TrickAnimation.LEFT_LEG + 3] = 35 + wobble(7, 25);
		pose[TrickAnimation.HEAD] = wobble(8, 30);
		return pose;
	}

	private float wobble(int seed, float size) {
		return (float) Math.sin(ticks * 0.7 + seed * 2.1) * size;
	}

	private void landOnBed(LocalPlayer player, TrickAnimation animation) {
		if (fromUpright(flip) <= FEET_UNDER) {
			// Close enough to upright counts as all the way round.
			flip = Math.round(flip / 360) * 360;
			land(player, animation);
			return;
		}
		// Landed weird: the bed throws you off, harder the higher you came from.
		double drop = Math.max(1, peakY - player.getY());
		double angle = Math.random() * Math.PI * 2;
		direction = new Vec3(Math.cos(angle), 0, Math.sin(angle));
		flingSpeed = 0.10 + 0.011 * Math.min(drop, MAX_BOUNCE);
		start(State.FLUNG);
		push(player, flingSpeed, 0.42 + 0.012 * Math.min(drop, MAX_BOUNCE));
		player.playSound(SoundEvents.SLIME_BLOCK_FALL, 0.6F, 0.6F);
		buzz(player, 0.55F);
		combo = "";
		comboAlive = false;
		record(ComboRecap.Landing.CRASHED);
		player.sendOverlayMessage(Component.literal("Thrown off!"));
	}

	private void updateFlung(LocalPlayer player) {
		TrickAnimation animation = animation(player);
		if (animation == null || player.isInWater() || ticks > 200) {
			endAnimation(player);
			TrickCamera.ease();
			stop(player);
			return;
		}
		if (ticks > 2 && player.onGround()) {
			TrickCamera.ease();
			fall(player, "Thrown off!");
			return;
		}
		push(player, flingSpeed, player.getDeltaMovement().y);
		flip += 11;
		animation.step(front ? -flip : flip, twist, 0, flopPose());
	}

	private void land(LocalPlayer player, TrickAnimation animation) {
		TrickCamera.ease();
		thud(player);
		int twists = Math.round(twist / 360);
		float twistError = Math.abs(twist - 360 * twists);
		float clean = CLEAN_LANDING - 5 * Math.max(0, twists - 1);
		int done = Math.round(flip / 360);
		float flipError = Math.abs(flip - 360 * done);
		float angle = flip % 360; // 0 is upright, 180 is upside down

		// Everything you throw goes in the rundown, landed or not.
		boolean necked = angle > 135 && angle < 225;
		if (necked || flipError > 90) {
			record(ComboRecap.Landing.CRASHED);
		} else if (done > 0) {
			flips = done;
			record(twistError > clean ? ComboRecap.Landing.SLOPPY : ComboRecap.Landing.CLEAN);
		}

		// Feet under you means you land it. Twist only decides clean or sloppy.
		if (necked) {
			faceLanding(player, twist);
			animation.end();
			play(player, front ? NECK_FRONT : NECK);
			TrickCamera.play(front ? TrickCamera.NECK_FRONT : TrickCamera.NECK);
			start(State.FALL);
			downTicks = 54;
			buzz(player, 0.5F);
			player.sendOverlayMessage(Component.literal("Necked it!"));
		} else if (flipError > 90) {
			fall(player, "Under rotated!");
		} else if (done == 0) {
			faceLanding(player, twist);
			animation.end();
			comboAlive = false;
			stop(player);
		} else if (twistError > clean) {
			flips = done;
			faceLanding(player, twist);
			animation.end();
			play(player, STUMBLE);
			start(State.STUMBLE);
			buzz(player, 0.8F);
			player.sendOverlayMessage(Component.literal("Sloppy " + lowerFirst(trickName(twists))));
		} else {
			flips = done;
			faceLanding(player, twist);
			String name = trickName(twists);
			combo = combo.isEmpty() ? name : combo + " > " + name;
			// Two rising notes
			chime(player, 1.0F);
			secondChime = 3;
			player.sendOverlayMessage(Component.literal(shortCombo()));

			if (onTrampoline(player)) {
				animation.end();
				comboAlive = justLanded = true;
				stop(player); // free to flip again on the way up
			} else if (player.onGround() && swingPress == 1) {
				swingThrough(player); // carry the momentum straight through
			} else if (player.onGround() && swingPress == 0 && swingClock >= 0) {
				animation.start(0); // the landing turned the camera, so begin again from upright
				start(State.SWING);
			} else {
				standUp(player);
			}
		}
	}

	private void record(ComboRecap.Landing landing) {
		int twists = Math.round(twist / 360);
		recap.add(trickName(twists), ComboRecap.flipPoints(gainer, flips, twists, Math.min(3, shapes.size())), landing);
	}

	// Long lines show just the last four tricks.
	private String shortCombo() {
		String[] tricks = combo.split(" > ");
		if (tricks.length <= 4) {
			return combo;
		}
		return "... > " + String.join(" > ", Arrays.copyOfRange(tricks, tricks.length - 4, tricks.length));
	}

	private void newCombo() {
		if (recap.isOpen()) {
			recap.finish();
		}
		combo = "";
		links = 0;
		bonus = 0;
	}

	private void standUp(LocalPlayer player) {
		swingClock = -1;
		endAnimation(player);
		if (gainer) {
			// The left leg catches up after the right.
			play(player, GAINER_LAND);
			start(State.LANDED);
		} else {
			stop(player);
		}
	}

	// Bigger tricks leave a smaller window: from 5 ticks down to 1.
	private int swingWidth() {
		if (state == State.KICK) {
			return 4;
		}
		int twists = (int) Math.ceil((twist - CLEAN_LANDING) / 360);
		return Math.max(1, 5 - Math.max(0, twists) - 2 * (flips - 1));
	}

	private void updateSwingBar(Minecraft client, LocalPlayer player) {
		toGround = ticksToGround(client, player);
		// You can swing out of any flip, as long as you land it on solid ground.
		if (!landingOnTramp && (flip > 90 || state == State.KICK) && (swingClock >= 0 || toGround <= SWING_LAND)) {
			swingClock = Math.max(0, SWING_LAND - toGround);
		}
	}

	// Runs your fall forward a few ticks to see when you'll touch down.
	private int ticksToGround(Minecraft client, LocalPlayer player) {
		AABB box = player.getBoundingBox();
		double up = player.getDeltaMovement().y;
		double height = 0;
		landingOnTramp = false;
		for (int t = 1; t <= 12; t++) {
			height += up;
			up = (up - 0.08) * 0.98;
			if (height < 0 && !client.level.noCollision(player, box.move(direction.x * airSpeed * t, height, direction.z * airSpeed * t))) {
				BlockPos below = BlockPos.containing(player.getX() + direction.x * airSpeed * t, player.getY() + height,
						player.getZ() + direction.z * airSpeed * t);
				landingOnTramp = isTrampoline(client, below) || isTrampoline(client, below.below());
				return t;
			}
		}
		return 99;
	}

	private static boolean isTrampoline(Minecraft client, BlockPos pos) {
		return client.level.getBlockState(pos).getBlock() instanceof TrampolineBlock;
	}

	private static boolean onSpringFloor(LocalPlayer player) {
		Block block = player.getBlockStateOn().getBlock();
		return block instanceof SpringFloorBlock || block instanceof TrampolineBlock;
	}

	private void takeOffSwing(LocalPlayer player) {
		if (!(PlayerAnimationAccess.getPlayerAnimationLayer(player, AIR_LAYER) instanceof TrickAnimation animation)) {
			return;
		}
		stop(player);
		if (direction.x == 0 && direction.z == 0) {
			float yaw = (float) Math.toRadians(player.getYRot());
			direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		}
		links++;
		gainer = true;
		turned = false; // the last landing already turned you around
		setPower = SWING_SET + MOMENTUM_BONUS * Math.min(links, 4);
		if (onSpringFloor(player)) {
			setPower += SPRING_BONUS;
		}
		setPower = boosted(player, setPower);
		beginAir(animation); // keeps the same direction of travel
		start(State.AIR);
		push(player, AIR_SPEED, setPower);
		thud(player);
		chime(player, 1.4F);
	}

	private void fall(LocalPlayer player, String message) {
		// A missed skill check means no twist happened yet, only the round off.
		faceLanding(player, state == State.AIR || state == State.FLUNG ? twist : 0);
		endAnimation(player);
		play(player, FALL);
		TrickCamera.play(TrickCamera.FALL);
		start(State.FALL);
		downTicks = 44;
		buzz(player, 0.55F);
		push(player, 0, player.getDeltaMovement().y);
		player.sendOverlayMessage(Component.literal(message));
	}

	// Built-in game sounds, kept quiet. Only you hear them.
	private static void thud(LocalPlayer player) {
		player.playSound(SoundEvents.PLAYER_ATTACK_WEAK, 0.6F, 0.9F);
	}

	private static void chime(LocalPlayer player, float pitch) {
		player.playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.35F, pitch);
	}

	private static void buzz(LocalPlayer player, float pitch) {
		player.playSound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.45F, pitch);
	}

	// Turn the camera to match where you actually landed: the round off faces you
	// backward (180), then every degree of left twist turns you further.
	private void faceLanding(LocalPlayer player, float twisted) {
		float change = (turned ? 180 : 0) - (twisted % 360);
		float yaw = player.getYRot() + change;
		TrickAnimation animation = animation(player);
		if (animation != null) {
			animation.playerTurned(change);
		}
		TrickLook.playerTurned(change);
		player.setYRot(yaw);
		player.yRotO = yaw;
		player.yBodyRot = yaw;
		player.yBodyRotO = yaw;
		player.yHeadRot = yaw;
		player.yHeadRotO = yaw;
	}

	// Names the trick from what you actually did.
	private String trickName(int twists) {
		if (swipeTwist >= 0 && shapes.size() == 1 && flips == 1 && !front) {
			int after = Math.round((twist - swipeTwist) / 360);
			int before = twists - after;
			if (after >= 1 && before >= 0) {
				// Swiped first, then twisted out of it
				String name = before > 0 ? baseName(before) + " snapu" : gainer ? "Snapu" : "Swipe twist";
				String extra = gainer || before > 0 ? " twist" : "";
				return after == 1 ? name : after == 2 && !extra.isEmpty() ? name + extra : name + " x" + after;
			}
		}
		String name = baseName(twists);
		if (shapes.isEmpty()) {
			return name;
		}
		StringBuilder full = new StringBuilder(name.equals("Back tuck") || name.equals("Layout") ? "Back" : name);
		for (int i = 0; i < Math.min(3, shapes.size()); i++) {
			full.append(' ').append(shapes.get(i).label);
		}
		return full.toString();
	}

	private static final String[] TIMES = {"", "", "Double", "Triple", "Quad", "Quintuple", "Sextuple", "Septuple",
			"Octuple", "Nonuple", "Decuple", "Undecuple", "Duodecuple"};

	// "Full", "Double full", "Sextuple full" and so on.
	private static String times(int count, String what) {
		if (count <= 1) {
			return Character.toUpperCase(what.charAt(0)) + what.substring(1);
		}
		return (count < TIMES.length ? TIMES[count] : count + "x") + " " + what;
	}

	private static String withTwists(String name, int twists) {
		return twists == 0 ? name : name + " with a " + lowerFirst(times(twists, "full twist"));
	}

	private String baseName(int twists) {
		if (front) {
			if (flips > 1) {
				return withTwists(times(flips, "front"), twists);
			}
			return twists == 0 ? "Front flip" : "Front " + lowerFirst(times(twists, "full"));
		}
		if (flips >= 3) {
			return withTwists(times(flips, gainer ? "gainer" : "back"), twists);
		}
		if (flips == 1) {
			if (gainer) {
				return twists == 0 ? "Swing gainer" : times(twists, "cork");
			}
			return twists == 0 ? backOut ? "Layout" : "Back tuck" : times(twists, "full");
		}
		if (twists == 0) {
			return gainer ? "Double gainer" : "Double back";
		}
		int in = Math.min(twists, Math.round(twistIn / 360));
		if (gainer && in == 1 && twists == 1) {
			return "Snatchcannon"; // cork in back out
		}
		String first = gainer && in == 1 ? "Cork" : part(in);
		return first + " in " + lowerFirst(part(twists - in)) + " out";
	}

	private static String part(int twists) {
		return twists == 0 ? "Back" : times(twists, "full");
	}

	private static String lowerFirst(String name) {
		return Character.toLowerCase(name.charAt(0)) + name.substring(1);
	}

	// Slim bars slide in at the top and bottom while time is slow.
	private void drawSlowMotion(GuiGraphicsExtractor graphics) {
		float depth = SlowMotion.depth();
		if (depth <= 0.02F) {
			return;
		}
		int size = Math.round(graphics.guiHeight() * 0.09F * Math.min(1, depth / 0.55F));
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		graphics.fill(0, 0, width, size, 0xB0000000);
		graphics.fill(0, height - size, width, height, 0xB0000000);
	}

	private void drawHud(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		drawSlowMotion(graphics);
		float partial = delta.getGameTimeDeltaPartialTick(false);
		drawBeat(graphics, partial);
		Minecraft client = Minecraft.getInstance();
		if (client.player != null) {
			recap.draw(graphics, client, client.player, partial);
		}
	}

	// The skill check: ten lights count you in, and you press on the gold ones.
	// Green for setups and round offs, blue for swinging through.
	private static final int LIGHTS = 10, GOLD = 6; // the first of the two gold lights

	private void drawBeat(GuiGraphicsExtractor graphics, float partial) {
		boolean check = state == State.ROUNDOFF;
		if (!check && !((state == State.AIR || state == State.KICK || state == State.SWING) && swingClock >= 0)) {
			return;
		}
		int result = check ? verdict : swingPress;
		// Setups: two ticks a light, with dead center in the second half of the first gold light.
		// Swings: one tick a light, and touchdown is the second gold light.
		float now = result != 0 ? pressedAt : check ? ticks + partial : swingClock + (state == State.SWING ? ticks : 0) + partial;
		float beat = check ? (now - zoneTick + 1) / 2 + GOLD : now - SWING_LAND + 1 + GOLD;
		int current = (int) Math.floor(beat);
		boolean green = check || !complete(); // blue to swing, green for a round off
		int accent = green ? 0xFF5CFF8A : 0xFF4CC8FF;
		int width = check ? 0 : swingWidth(); // how many lights before touchdown still count

		int middle = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() * 2 / 3;
		for (int i = 0; i < LIGHTS; i++) {
			boolean gold = i == GOLD || i == GOLD + 1;
			boolean okay = !check && i > GOLD - width && i <= GOLD + 2;
			boolean lit = i < current;
			boolean on = i == current;
			int grow = on ? Math.round(3 * (1 - (beat - current))) : 0;
			int height = gold ? 12 : okay ? 9 : 6;
			int color;
			if (on) {
				color = result < 0 ? 0xFFFF5560 : 0xFFFFFFFF;
			} else if (gold) {
				color = lit ? 0xFFFFF3B0 : 0xFFFFD84A;
			} else if (okay) {
				color = green ? lit ? 0xFFB9FFCB : 0xFF2F9E58 : lit ? 0xFF9BF0FF : 0xFF2D7FC4;
			} else {
				color = lit ? 0xFFAAB4C4 : 0xFF3A4354;
			}
			int x = middle - 45 + i * 10;
			int top = y - height / 2 - grow;
			int bottom = y - height / 2 + height + grow;
			graphics.fill(x - 4, top - 1, x + 5, bottom + 1, 0xFF0B0E14);
			graphics.fill(x - 3, top, x + 4, bottom, color);
			if (gold) {
				graphics.fill(x - 1, y + height / 2 + 4, x + 2, y + height / 2 + 6, 0xFFFFD84A);
			}
		}
		if (result > 0) {
			// Two lines spread out when you hit it
			int spread = 10 + Math.round(Math.min(8, Math.max(0, (check ? ticks : swingClock) + partial - pressedAt) * 2));
			graphics.fill(middle - 50, y - spread, middle + 50, y - spread + 1, accent);
			graphics.fill(middle - 50, y + spread, middle + 50, y + spread + 1, accent);
		}
	}

	private void start(State next) {
		state = next;
		ticks = 0;
	}

	private void stop(LocalPlayer player) {
		stopLayer(player);
		start(State.IDLE);
	}

	private static void stopLayer(LocalPlayer player) {
		if (PlayerAnimationAccess.getPlayerAnimationLayer(player, LAYER) instanceof PlayerAnimationController controller) {
			controller.stopTriggeredAnimation();
		}
	}

	private static boolean play(LocalPlayer player, Identifier animation) {
		return PlayerAnimationAccess.getPlayerAnimationLayer(player, LAYER) instanceof PlayerAnimationController controller
				&& controller.triggerAnimation(animation);
	}

	private void push(LocalPlayer player, double speed, double up) {
		player.setDeltaMovement(direction.x * speed, up, direction.z * speed);
	}
}
