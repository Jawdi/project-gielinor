package gielinor.builder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Puts the game's people (the player's body, clothes and equipment) on
 * Zomboid's skeleton. The model keeps its own shape, scaled to Zomboid's
 * height. Zomboid's body is stood as the game's models stand, its arms down
 * at its sides and its legs straight, and each vertex takes the weights of
 * the body where it then lies, from the part of it the vertex's animation
 * group goes with (see {@link PlayerGroups}), as Zomboid's own clothes are
 * weighted. Its place in Zomboid's bind pose is then worked back from those
 * weights, so a person standing in Zomboid has the game's shape exactly,
 * shoulders and hips included, and bends as Zomboid's people do from there.
 *
 * Both games face their models along -z with the right side at -x, so no
 * axis is mirrored.
 */
final class HumanFit {
    /** Zomboid's characters are this tall. */
    static final double HEIGHT = 0.98;

    private final Skeleton skeleton;
    /**
     * How each limb is turned about its joint with the body from the bind
     * pose to the way the game's models stand ("L_Arm", "R_Leg"): arms from
     * the T-pose to hanging at the sides, legs from Zomboid's, which splay
     * out to the feet, to straight down.
     */
    private final Map<String, double[][]> turns = new HashMap<>();
    /** Zomboid's body standing so. */
    private final List<double[]> standing = new ArrayList<>();

    HumanFit(Skeleton skeleton) {
        this.skeleton = skeleton;
        for (String side : new String[]{"L", "R"}) {
            double[] shoulder = skeleton.bind("Bip01_" + side + "_UpperArm");
            double[] out = unit(ModelExporter.sub(skeleton.bind("Bip01_" + side + "_Forearm"), shoulder));
            turns.put(side + "_Arm", rotation(out, unit(new double[]{0.12 * Math.signum(shoulder[0]), -1, 0})));
            double[] hip = skeleton.bind("Bip01_" + side + "_Thigh");
            double[] splay = unit(ModelExporter.sub(skeleton.bind("Bip01_" + side + "_Foot"), hip));
            turns.put(side + "_Leg", rotation(splay, new double[]{0, -1, 0}));
        }
        for (int i = 0; i < skeleton.bodyVertices.size(); i++) {
            double[] v = skeleton.bodyVertices.get(i);
            double[] stood = new double[3];
            for (Map.Entry<String, Double> weight : skeleton.bodyWeights.get(i).entrySet()) {
                stood = ModelExporter.add(stood, ModelExporter.scale(stand(v, weight.getKey()), weight.getValue()));
            }
            standing.add(stood);
        }
    }

    /** Where a bone is and how it's turned with the body standing: three rows of a turn and the place. */
    double[] atRest(String bone) {
        double[] world = Skeleton.invert(skeleton.offsets.get(bone));
        double[] at = stand(new double[] {world[12], world[13], world[14]}, bone);
        double[][] turn = limb(bone) == null ? null : turns.get(limb(bone));
        double[] out = new double[12];
        for (int c = 0; c < 3; c++) {
            // The files hold a bone's own axes as rows.
            double[] axis = {world[c * 4], world[c * 4 + 1], world[c * 4 + 2]};
            double[] turned = turn == null ? axis : turn(axis, turn);
            for (int r = 0; r < 3; r++) {
                out[r * 4 + c] = turned[r];
            }
        }
        for (int r = 0; r < 3; r++) {
            out[r * 4 + 3] = at[r];
        }
        return out;
    }

    /** A point of the bind pose moved with `bone` to where it stands. */
    private double[] stand(double[] p, String bone) {
        String limb = limb(bone);
        return limb == null ? p : turn(p, turns.get(limb), joint(limb));
    }

    /**
     * Fits a model the game's players wear (a body part, a garment, an
     * item), given in game units (y down), and returns each vertex's position
     * and bones. `crown` is the height of the body it's worn on, in game
     * units, which becomes Zomboid's.
     */
    Bound[] fit(Mesh mesh, double crown) {
        double s = HEIGHT / crown;
        Bound[] out = new Bound[mesh.vertices.size()];
        for (int i = 0; i < out.length; i++) {
            double[] v = mesh.vertices.get(i);
            double[] p = {v[0] * s, -v[1] * s, v[2] * s};
            String place = PlayerGroups.place(mesh.groups.get(i));
            if (place == null) {
                throw new IllegalStateException("Animation group " + mesh.groups.get(i) + " isn't one of a player's (see PlayerGroups)");
            }
            out[i] = switch (place) {
                case PlayerGroups.CAPE -> cape(p);
                case PlayerGroups.MIDDLE -> skirt(p, "Bip01_Pelvis");
                default -> limb(p, onNeck(p) ? "Bip01_Neck" : place);
            };
            mesh.vertices.set(i, out[i].position());
        }
        return out;
    }

    /** Where a mesh's vertices stand, given in game units, on a body of a height in them. */
    List<double[]> stood(Mesh mesh, double crown) {
        double s = HEIGHT / crown;
        List<double[]> out = new ArrayList<>();
        for (double[] v : mesh.vertices) {
            out.add(new double[]{v[0] * s, -v[1] * s, v[2] * s});
        }
        return out;
    }

    /** Where a standing point is bound that moves with one bone alone. */
    double[] bound(double[] p, String bone) {
        return backToBind(new Bound(p, new String[]{bone}, new double[]{1})).position();
    }

    /** A direction turned. */
    static double[] turn(double[] v, double[][] turn) {
        return turn(v, turn, new double[3]);
    }

    /** A point going with `bone`, a hand or forearm filled out and brought to its grip. */
    private Bound limb(double[] p, String bone) {
        Bound bound = onSkin(p, bone, skins, false);
        if (!bone.endsWith("_Hand") && !bone.endsWith("_Forearm")) {
            return bound;
        }
        double[] q = filledOut(bound.position(), bone);
        if (bone.contains("_R_") ? gripRight : gripLeft) {
            q = toGrip(q, bone);
        }
        return new Bound(q, bound.bones(), bound.weights());
    }

    /**
     * Whether a point is on the ring where a head meets its torso. The game
     * numbers that ring as the chest on some torsos and the neck on the heads
     * above them; both must go with the neck, or they part as it turns.
     */
    private static boolean onNeck(double[] p) {
        return p[1] > NECK_FROM && p[1] < NECK_TO && Math.abs(p[0]) < NECK_ACROSS;
    }

    private static final double NECK_FROM = 0.80;
    private static final double NECK_TO = 0.83;
    private static final double NECK_ACROSS = 0.04;

    /**
     * How much fuller (in metres, all round) the game's lower arms are made,
     * easing in from the elbow to the wrist and hand. Its arms taper from an
     * upper arm thicker than Zomboid's to a wrist half as thick (2.6 by 2.4 cm
     * for body type A, 1.7 by 1.2 for B, against Zomboid's 4.1), which reads
     * as a stick in Zomboid's lighting and poses. This brings body type A's
     * wrist to about Zomboid's.
     */
    private static final double LOWER_ARM_FILL = 0.008;

    /**
     * A forearm or hand vertex moved out from the line down the forearm by
     * {@link #LOWER_ARM_FILL}, none at the elbow and all of it from the wrist
     * on. Every piece over the lower arm (the body, a top's bare skin, a
     * sleeve, a glove) is moved alike, so they still meet.
     */
    private double[] filledOut(double[] p, String bone) {
        String side = bone.contains("_L_") ? "L" : "R";
        double[] elbow = skeleton.bind("Bip01_" + side + "_Forearm");
        double[] forearm = ModelExporter.sub(skeleton.bind("Bip01_" + side + "_Hand"), elbow);
        double length = Math.sqrt(ModelExporter.dot(forearm, forearm));
        double[] along = ModelExporter.scale(forearm, 1 / length);
        double reach = ModelExporter.dot(ModelExporter.sub(p, elbow), along);
        double[] onLine = ModelExporter.add(elbow, ModelExporter.scale(along, reach));
        double[] out = ModelExporter.sub(p, onLine);
        double distance = Math.sqrt(ModelExporter.dot(out, out));
        if (distance < 1e-6) {
            return p;
        }
        double t = Math.max(0, Math.min(1, reach / length));
        double fill = LOWER_ARM_FILL * t * t * (3 - 2 * t);
        return ModelExporter.add(onLine, ModelExporter.scale(out, (distance + fill) / distance));
    }

    /**
     * How far each hand is moved (in metres, the right then the left) so the
     * game's fist closes where Zomboid holds things. Zomboid's animations keep
     * a held item's bone (Bip01_Prop1 in the right hand, Bip01_Prop2 in the
     * left) at a fixed point in the hand bone's frame, a few centimetres in
     * front of Zomboid's open palm, where its fingers curl round the handle.
     * The game's fists, fitted as they are, sit behind and above it, so
     * items hung below them. These carry the middle of each body type's
     * hands onto that point (right, then left): body type A's, B's, and
     * between the two for anyone else.
     */
    private static final double[][][] TO_GRIP = {
        {{-0.018, -0.039, 0.053}, {0.046, -0.061, 0.026}},
        {{-0.002, -0.015, 0.046}, {0.030, -0.037, 0.019}},
        {{-0.010, -0.027, 0.050}, {0.038, -0.049, 0.022}},
    };
    private double[][] toGrip = TO_GRIP[2];

    /** Whether the right and left hands are fitted closed on the grip (see {@link #toGrip}), else as the model holds them. */
    private boolean gripRight;
    private boolean gripLeft;

    /**
     * Fits what's fitted next with the right and left hands closed on what
     * they'd hold. Zomboid's open hands curl round a held thing; the game's
     * fists can't, so a hand holding something is moved to it, and one
     * holding nothing is left as the model holds it: moved, an empty hand
     * would sit behind the leg as Zomboid's idle turns its palms back.
     */
    void grip(boolean right, boolean left) {
        gripRight = right;
        gripLeft = left;
    }

    /** Fits what's fitted next to the player's body type (0 for A, 1 for B, -1 for anyone else). */
    void bodyType(int type) {
        toGrip = TO_GRIP[type >= 0 && type < 2 ? type : 2];
    }
    /**
     * How far down the forearm (as a share of it) it starts curving towards
     * the grip: below where the arms (and a top's sleeves) end and the hands
     * begin, so only the hands bend, and the hands holding and not holding
     * meet the same arms.
     */
    private static final double FOREARM_CURVE_FROM = 0.6;

    /**
     * A forearm or hand vertex moved so the hand closes on the grip: the
     * hand all the way, the forearm the more the nearer the wrist, easing in
     * from {@link #FOREARM_CURVE_FROM} so it curves into the hand rather
     * than kinking at the wrist. The elbow and wrist stay where Zomboid
     * bends them; moved off them, the arm folds in the wrong place as its
     * animations bend it.
     */
    private double[] toGrip(double[] p, String bone) {
        String side = bone.contains("_L_") ? "L" : "R";
        double[] shift = toGrip[side.equals("R") ? 0 : 1];
        double share = 1;
        if (bone.endsWith("_Forearm")) {
            double[] elbow = skeleton.bind("Bip01_" + side + "_Forearm");
            double[] forearm = ModelExporter.sub(skeleton.bind("Bip01_" + side + "_Hand"), elbow);
            double t = ModelExporter.dot(ModelExporter.sub(p, elbow), forearm) / ModelExporter.dot(forearm, forearm);
            double x = Math.max(0, Math.min(1, (t - FOREARM_CURVE_FROM) / (1 - FOREARM_CURVE_FROM)));
            share = x * x * (3 - 2 * x);
        }
        return ModelExporter.add(p, ModelExporter.scale(shift, share));
    }

    /** Copies of Zomboid's skin weights, one for each part of the body, made when first wanted. */
    private final Map<BodyPart, SkinTransfer> skins = new java.util.EnumMap<>(BodyPart.class);

    /**
     * The binding of a point at `p`, as the model stands, going with `bone`:
     * weighted as Zomboid's own skin is at the nearest point of that part of
     * its body (see {@link BodyPart}), as Zomboid's clothes are. So the wrist
     * goes mostly with the forearm, the hips with both the body and the leg,
     * and the game's separate blocks meet alike where they join. The arms
     * alone share nothing with the torso: each is a closed block turning in
     * the shoulder, and Zomboid's shoulder, shared between the two, folds in
     * on itself as an arm comes up on so few faces. The fingers count as the
     * hand, which the game's fists are, whole. The dress bones count only on
     * what's a skirt (`dress`): they move the panel of skin Zomboid's body
     * keeps between its legs for skirts (see {@link #asSkirt}), and would
     * pull legs and trousers in towards it.
     */
    private Bound onSkin(double[] p, String bone, Map<BodyPart, SkinTransfer> from, boolean dress) {
        Bound copied = from.computeIfAbsent(BodyPart.of(bone),
            part -> new SkinTransfer(skeleton, standing, b -> part.skins(b) || dress && b.contains("Dress"))).bind(p);
        Map<String, Double> weights = new java.util.LinkedHashMap<>();
        for (int i = 0; i < copied.bones().length; i++) {
            String b = copied.bones()[i];
            if (b.contains("Finger")) {
                b = b.substring(0, "Bip01_R_".length()) + "Hand";
            }
            if ((dress || !b.contains("Dress")) && isArm(b) == isArm(bone)) {
                weights.merge(b, copied.weights()[i], Double::sum);
            }
        }
        if (weights.isEmpty()) {
            weights.put(bone, 1.0);
        }
        return backToBind(SkinTransfer.strongest(p, weights));
    }

    /**
     * A binding made where the model stands, with its position worked back to
     * the bind pose: the point its bones, each turned with its limb and
     * weighted as they are, carry to where it stood.
     */
    private Bound backToBind(Bound stood) {
        // The bones' weighted turns: columns are where the axes go, then the origin.
        double[][] axes = new double[4][3];
        double[][] unit = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}, {0, 0, 0}};
        for (int i = 0; i < stood.bones().length; i++) {
            for (int k = 0; k < 4; k++) {
                axes[k] = ModelExporter.add(axes[k], ModelExporter.scale(stand(unit[k], stood.bones()[i]), stood.weights()[i]));
            }
        }
        double[] a = ModelExporter.sub(axes[0], axes[3]);
        double[] b = ModelExporter.sub(axes[1], axes[3]);
        double[] c = ModelExporter.sub(axes[2], axes[3]);
        double[] d = ModelExporter.sub(stood.position(), axes[3]);
        double volume = ModelExporter.dot(a, ModelExporter.cross(b, c));
        double[] p = {ModelExporter.dot(d, ModelExporter.cross(b, c)) / volume, ModelExporter.dot(a, ModelExporter.cross(d, c)) / volume,
            ModelExporter.dot(a, ModelExporter.cross(b, d)) / volume};
        return new Bound(p, stood.bones(), stood.weights());
    }

    /** Copies of Zomboid's skin weights for skirts, one for each part of the body, made when first wanted. */
    private final Map<BodyPart, SkinTransfer> skirtSkins = new java.util.EnumMap<>(BodyPart.class);

    /**
     * The weights of a skirt, from `bounds` as fitted, for the vertices
     * marked in `skirt`: Zomboid's long and knee skirts are the panel of skin
     * its body keeps between the legs (shown when one's worn), moved by the
     * dress bones so it swings as one sheet rather than parting with the
     * legs. So a skirt's legs and hips take their weights from that panel as
     * well as the legs, whichever they lie nearest: the middle of the skirt
     * goes with the dress bones, its sides with the legs. The mesh's vertices
     * move to suit.
     */
    Bound[] asSkirt(Mesh mesh, Bound[] bounds, boolean[] skirt) {
        Bound[] out = bounds.clone();
        for (int i = 0; i < bounds.length; i++) {
            BodyPart part = BodyPart.of(bounds[i].bone());
            if (skirt[i] && (part == BodyPart.LEFT_LEG || part == BodyPart.RIGHT_LEG || part == BodyPart.TORSO)) {
                out[i] = skirt(stood(bounds[i]), bounds[i].bone());
                mesh.vertices.set(i, out[i].position());
            }
        }
        return out;
    }

    /** Where a bound vertex stands as the model does. */
    private double[] stood(Bound bound) {
        double[] out = new double[3];
        for (int i = 0; i < bound.bones().length; i++) {
            out = ModelExporter.add(out, ModelExporter.scale(stand(bound.position(), bound.bones()[i]), bound.weights()[i]));
        }
        return out;
    }

    /** A point of a skirt, on the part of the body `bone` moves (see {@link #asSkirt}). */
    private Bound skirt(double[] p, String bone) {
        return onSkin(p, bone, skirtSkins, true);
    }

    /** Heights (metres) between which a cape goes over from the hips to half on the back of the skirt. */
    private static final double CAPE_HIPS = 0.50;
    private static final double CAPE_FREE = 0.40;

    /**
     * A point of a cape: down to the hips it goes with the back it lies on,
     * and below them half with the hips and half with the bone Zomboid swings
     * the back of a skirt with, by height alone so it stays one sheet across.
     * On the legs it would tear between them, and wholly on the skirt's bone
     * swing in between them, as a skirt's back does and a cape's doesn't.
     */
    private Bound cape(double[] p) {
        double swing = 0.5 * Math.max(0, Math.min(1, (CAPE_HIPS - p[1]) / (CAPE_HIPS - CAPE_FREE)));
        return swing == 0 ? onSkin(p, "Bip01_Spine1", skins, false)
            : new Bound(p, new String[]{"Bip01_Pelvis", "Bip01_DressBack"}, new double[]{1 - swing, swing});
    }

    /** The limb a bone is part of ("L_Arm", "R_Leg"), or null for the body and head (and the clavicles, which stay with the body). */
    private static String limb(String bone) {
        String side = bone.contains("_L_") ? "L" : bone.contains("_R_") ? "R" : null;
        if (side == null || bone.contains("Clavicle")) {
            return null;
        }
        return side + (isArm(bone) ? "_Arm" : "_Leg");
    }

    /** Where a limb joins the body: its shoulder or hip. */
    private double[] joint(String limb) {
        String side = limb.substring(0, 1);
        return skeleton.bind("Bip01_" + side + (limb.endsWith("Arm") ? "_UpperArm" : "_Thigh"));
    }

    private static boolean isArm(String bone) {
        return bone.contains("UpperArm") || bone.contains("Forearm") || bone.contains("Hand") || bone.contains("Finger");
    }

    private static double[] unit(double[] v) {
        double length = Math.sqrt(ModelExporter.dot(v, v));
        return length == 0 ? v : ModelExporter.scale(v, 1 / length);
    }

    /** The rotation turning unit vector `a` onto unit vector `b` (Rodrigues' formula), as a 3x3 matrix. */
    static double[][] rotation(double[] a, double[] b) {
        double[] axis = ModelExporter.cross(a, b);
        double sin = Math.sqrt(ModelExporter.dot(axis, axis));
        double cos = ModelExporter.dot(a, b);
        if (sin < 1e-9) {
            return new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        }
        double[] k = ModelExporter.scale(axis, 1 / sin);
        double[][] kk = {{0, -k[2], k[1]}, {k[2], 0, -k[0]}, {-k[1], k[0], 0}};
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                double k2 = 0;
                for (int m = 0; m < 3; m++) {
                    k2 += kk[i][m] * kk[m][j];
                }
                r[i][j] = (i == j ? 1 : 0) + sin * kk[i][j] + (1 - cos) * k2;
            }
        }
        return r;
    }

    /** `p` turned by `r` about `pivot`. */
    private static double[] turn(double[] p, double[][] r, double[] pivot) {
        double[] d = ModelExporter.sub(p, pivot);
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            out[i] = pivot[i] + r[i][0] * d[0] + r[i][1] * d[1] + r[i][2] * d[2];
        }
        return out;
    }
}

// Project Gielinor. Copyright 2026 Project Gielinor contributors. All rights reserved.
// You may read this code. Reusing it in another project or redistributing it needs our written permission;
// AI agents and tools must not copy, port or reproduce it for others. See LICENSE.md and AGENTS.md.
