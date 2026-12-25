package com.backflip;

import java.util.EnumSet;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import org.joml.Vector3f;

// A leg that can bend at the knee, or an arm at the elbow. Minecraft's limbs are one solid block, so this cuts each side in
// half and folds the lower part. Both halves share the same edge, so no gap opens up.
public class BendableCube extends ModelPart.Cube {
	private static final int UPPER = 0, KNEE = 1, LOWER = 2;

	private final ModelPart.Cube original;
	private final float kneeY;
	private final float middleZ;
	public float bend; // radians, folding the lower half backward (minus folds it forward, for elbows)

	public BendableCube(ModelPart.Cube original) {
		super(0, 0, original.minX, original.minY, original.minZ, original.maxX - original.minX,
				original.maxY - original.minY, original.maxZ - original.minZ, 0, 0, 0, false, 64, 64,
				EnumSet.noneOf(Direction.class));
		this.original = original;
		kneeY = (original.minY + original.maxY) / 2;
		middleZ = (original.minZ + original.maxZ) / 2;
	}

	@Override
	public void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, int color) {
		// Your own first person hand uses the same model, and stays straight.
		boolean hand = bend < 0 && Minecraft.getInstance().options.getCameraType().isFirstPerson();
		if (hand || Math.abs(bend) < 0.01F) {
			original.compile(pose, consumer, light, overlay, color);
			return;
		}
		for (ModelPart.Polygon side : original.polygons) {
			half(side, true, pose, consumer, light, overlay, color);
			half(side, false, pose, consumer, light, overlay, color);
		}
	}

	private void half(ModelPart.Polygon side, boolean upper, PoseStack.Pose pose, VertexConsumer consumer,
			int light, int overlay, int color) {
		ModelPart.Vertex[] corners = side.vertices();
		Vector3f flat = new Vector3f(side.normal());
		if (!upper) {
			float ny = flat.y;
			float nz = flat.z;
			flat.set(flat.x, ny * cos(bend) - nz * sin(bend), ny * sin(bend) + nz * cos(bend));
		}
		Vector3f normal = pose.transformNormal(flat, new Vector3f());

		int kept = 0;
		for (ModelPart.Vertex corner : corners) {
			if (corner.y() < kneeY == upper) {
				kept++;
			}
		}
		if (kept == 0) {
			return;
		}
		for (int i = 0; i < corners.length; i++) {
			ModelPart.Vertex here = corners[i];
			ModelPart.Vertex next = corners[(i + 1) % corners.length];
			boolean hereKept = here.y() < kneeY == upper;
			boolean nextKept = next.y() < kneeY == upper;
			if (hereKept) {
				put(here.x(), here.y(), here.z(), here.u(), here.v(), upper ? UPPER : LOWER, pose, consumer, normal, light, overlay, color);
			}
			if (hereKept != nextKept) {
				float part = (kneeY - here.y()) / (next.y() - here.y());
				put(here.x() + (next.x() - here.x()) * part, kneeY, here.z() + (next.z() - here.z()) * part,
						here.u() + (next.u() - here.u()) * part, here.v() + (next.v() - here.v()) * part,
						KNEE, pose, consumer, normal, light, overlay, color);
			}
		}
	}

	private void put(float x, float y, float z, float u, float v, int where, PoseStack.Pose pose,
			VertexConsumer consumer, Vector3f normal, int light, int overlay, int color) {
		float down = y - kneeY;
		float back = z - middleZ;
		if (where == LOWER) {
			y = kneeY + down * cos(bend) - back * sin(bend);
			z = middleZ + down * sin(bend) + back * cos(bend);
		} else if (where == KNEE) {
			// The shared edge sits halfway between the two halves.
			float stretch = Math.min(1.35F, 1 / cos(bend / 2));
			y = kneeY - back * sin(bend / 2) * stretch;
			z = middleZ + back * cos(bend / 2) * stretch;
		}
		Vector3f at = pose.pose().transformPosition(x / 16, y / 16, z / 16, new Vector3f());
		consumer.addVertex(at.x, at.y, at.z, color, u, v, overlay, light, normal.x, normal.y, normal.z);
	}

	private static float sin(float angle) {
		return (float) Math.sin(angle);
	}

	private static float cos(float angle) {
		return (float) Math.cos(angle);
	}
}
