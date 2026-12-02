package net.cama.livelylighting.source;

import net.minecraft.core.Rotations;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * Where a laser an armor stand holds points (0.12.2), worked out the way the game draws the stand: its body's yaw, the arm's pose
 * (the stand's own arm rotations, set with commands or a pose mod), the hand's place on the arm and an item held the way the pack's
 * laser pointer and flashlight are ({@code thirdperson_righthand}: turned 90 degrees about x, lens at the front of the model). Common
 * code, for the server as well; in the stand's own coordinates (shipyard ones for a stand on a ship). A client that has drawn the
 * stand takes the drawn item instead ({@code client.dynamic.HeldPoses}), which also follows a turn only clients draw (Physgun
 * Unbound's). A stand used to point its beam along its head's yaw, which a placed stand never sets (always south).
 */
public final class ArmorStandAim {
    private ArmorStandAim() {}

    /** The lens of the pack's laser models from their centre, blocks (z 2.9 of 16, the model's middle at 8). */
    private static final double LENS = -(8.0 - 2.9) / 16.0;
    /** The models' third-person hand transform: 1.5 and 1 sixteenths up and back, scale 0.85. */
    private static final double HELD_UP = 1.5 / 16.0, HELD_BACK = 1.0 / 16.0, HELD_SCALE = 0.85;

    /** The way the held item points, a unit vector. */
    public static Vec3 direction(ArmorStand stand, boolean rightHand, float pt) {
        Vector3d d = frame(stand, rightHand, pt).transformDirection(new Vector3d(0, 0, -1));
        double len = d.length();
        return len < 1.0e-9 ? stand.getForward() : new Vec3(d.x / len, d.y / len, d.z / len);
    }

    /** Where the held item's lens is. */
    public static Vec3 hand(ArmorStand stand, boolean rightHand, float pt) {
        Vector3d p = frame(stand, rightHand, pt).transformPosition(new Vector3d(0, 0, LENS));
        Vec3 at = pt >= 1.0f ? stand.position() : stand.getPosition(pt);
        return new Vec3(at.x + p.x, at.y + p.y, at.z + p.z);
    }

    /** The way the stand's head faces (a laser worn on the head): its body's yaw and its head's pose. */
    public static Vec3 headDirection(ArmorStand stand, float pt) {
        float yaw = pt >= 1.0f ? stand.yBodyRot : Mth.rotLerp(pt, stand.yBodyRotO, stand.yBodyRot);
        Rotations pose = stand.getHeadPose();
        Matrix4d m = new Matrix4d().rotateY(Math.toRadians(180.0 - yaw)).scale(-1.0, -1.0, 1.0)
                .rotate(new Quaterniond().rotationZYX(Math.toRadians(pose.getZ()), Math.toRadians(pose.getY()), Math.toRadians(pose.getX())));
        Vector3d d = m.transformDirection(new Vector3d(0, 0, -1));
        double len = d.length();
        return len < 1.0e-9 ? stand.getForward() : new Vec3(d.x / len, d.y / len, d.z / len);
    }

    /**
     * The item's frame from the stand's feet, as {@code LivingEntityRenderer}, {@code ItemInHandLayer} and the item's display
     * transform build it (the item's centre at the origin, its front along -z).
     */
    private static Matrix4d frame(ArmorStand stand, boolean right, float pt) {
        float yaw = pt >= 1.0f ? stand.yBodyRot : Mth.rotLerp(pt, stand.yBodyRotO, stand.yBodyRot);
        Rotations pose = right ? stand.getRightArmPose() : stand.getLeftArmPose();
        Matrix4d m = new Matrix4d().rotateY(Math.toRadians(180.0 - yaw)).scale(-1.0, -1.0, 1.0).translate(0.0, -1.501, 0.0);
        if (stand.isSmall()) m.translate(0.0, 0.75, 0.0).scale(0.5);
        // the arm's pivot (ArmorStandModel: x -5 for the right arm, 5 for the left, y 2), turned z, y, x as ModelPart does
        m.translate((right ? -5.0 : 5.0) / 16.0, 2.0 / 16.0, 0.0);
        m.rotate(new Quaterniond().rotationZYX(Math.toRadians(pose.getZ()), Math.toRadians(pose.getY()), Math.toRadians(pose.getX())));
        // ItemInHandLayer: the hand at the arm's end
        m.rotateX(Math.toRadians(-90.0)).rotateY(Math.toRadians(180.0)).translate((right ? 1.0 : -1.0) / 16.0, 0.125, -0.625);
        // the item's own third-person transform (mirrored for the left hand, which changes nothing for a turn about x)
        m.translate(0.0, HELD_UP, HELD_BACK).rotateX(Math.toRadians(90.0)).scale(HELD_SCALE);
        return m;
    }
}
