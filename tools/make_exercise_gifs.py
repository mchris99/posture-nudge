"""Draws the exercise animations in app/src/main/assets/anim/ as looping GIFs.

Every animation is an original stick figure posed with simple forward/inverse kinematics,
so the art is ours to ship. Run from the repo root:

    python3 tools/make_exercise_gifs.py            # all exercises
    python3 tools/make_exercise_gifs.py chin_tuck  # just one

Needs Pillow. Each exercise is a list of keyframes (dicts of numbers) plus a pose function
that turns one blended keyframe into drawing commands.
"""
import math
import os
import sys

from PIL import Image, ImageDraw

W, H = 400, 320          # output size in pixels; also the drawing units
SS = 3                   # supersampling for smooth edges
FPS = 15
FLOOR = 306

BG = (246, 243, 236)
INK = (38, 98, 104)       # near side of the body
INK_FAR = (150, 186, 188) # far side (side views)
PROP = (196, 188, 174)    # chair, wall, floor
PROP_DARK = (170, 160, 145)
EYE = (246, 243, 236)

# Body proportions (drawing units)
TORSO, NECK, HEAD_R = 72, 12, 15
UPPER_ARM, FOREARM, HAND = 44, 40, 11
THIGH, SHIN, FOOT = 64, 60, 16
SHOULDER_W, HIP_W = 22, 12     # half widths, front view
SEAT_Y = FLOOR - SHIN - 6      # top of the chair seat
HIP_SEATED = SEAT_Y - 4        # hip joint height when sitting


def vec(angle_deg, length):
    """Angle measured from straight DOWN, positive turning toward +x (the figure's front)."""
    a = math.radians(angle_deg)
    return (math.sin(a) * length, math.cos(a) * length)


def up(angle_deg, length):
    """Angle measured from straight UP, positive leaning toward +x."""
    a = math.radians(angle_deg)
    return (math.sin(a) * length, -math.cos(a) * length)


def add(p, q):
    return (p[0] + q[0], p[1] + q[1])


def lerp_pt(p, q, t):
    return (p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)


def ik(root, target, l1, l2, bend=1):
    """Middle joint of a two-bone limb reaching from root toward target. bend picks the side."""
    dx, dy = target[0] - root[0], target[1] - root[1]
    d = max(1e-6, min(math.hypot(dx, dy), l1 + l2 - 1e-3))
    a = math.atan2(dy, dx)
    cos_b = (l1 * l1 + d * d - l2 * l2) / (2 * l1 * d)
    b = math.acos(max(-1, min(1, cos_b)))
    ang = a - bend * b
    return (root[0] + math.cos(ang) * l1, root[1] + math.sin(ang) * l1)


class Canvas:
    def __init__(self):
        self.img = Image.new("RGB", (W * SS, H * SS), BG)
        self.d = ImageDraw.Draw(self.img)

    def line(self, pts, width, color):
        pts = [(x * SS, y * SS) for x, y in pts]
        w = width * SS
        self.d.line(pts, fill=color, width=int(w), joint="curve")
        r = w / 2
        for x, y in (pts[0], pts[-1]):
            self.d.ellipse((x - r, y - r, x + r, y + r), fill=color)

    def dot(self, p, r, color):
        x, y = p[0] * SS, p[1] * SS
        self.d.ellipse((x - r * SS, y - r * SS, x + r * SS, y + r * SS), fill=color)

    def rect(self, box, color, radius=0):
        x0, y0, x1, y1 = (v * SS for v in box)
        self.d.rounded_rectangle((x0, y0, x1, y1), radius=radius * SS, fill=color)

    def frame(self):
        return self.img.resize((W, H), Image.LANCZOS)


def curve(a, b, bulge, n=10):
    """Points from a to b bowed sideways by bulge (positive bows to the left of a->b)."""
    mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
    dx, dy = b[0] - a[0], b[1] - a[1]
    length = math.hypot(dx, dy) or 1
    c = (mx + dy / length * bulge, my - dx / length * bulge)
    pts = []
    for i in range(n + 1):
        t = i / n
        pts.append(((1 - t) ** 2 * a[0] + 2 * (1 - t) * t * c[0] + t * t * b[0],
                    (1 - t) ** 2 * a[1] + 2 * (1 - t) * t * c[1] + t * t * b[1]))
    return pts


# ---------- figure pieces ----------

def head_side(cv, neck_top, neck_angle, tilt=0.0, shift=(0, 0)):
    """Neck from neck_top plus a head facing +x (rotated by neck_angle + tilt)."""
    base = add(neck_top, shift)
    center = add(base, up(neck_angle, NECK + HEAD_R - 6))
    cv.line([neck_top, base], 8, INK)
    cv.dot(center, HEAD_R, INK)
    face = math.radians(neck_angle + tilt)
    fx, fy = math.cos(face), math.sin(face)       # facing direction (+x rotated)
    ux, uy = math.sin(face), -math.cos(face)      # head's up direction
    eye = (center[0] + fx * HEAD_R * 0.5 + ux * HEAD_R * 0.2, center[1] + fy * HEAD_R * 0.5 + uy * HEAD_R * 0.2)
    cv.dot(eye, 2.4, EYE)
    return center


def head_front(cv, neck_top, tilt=0.0, turn=0.0):
    """Front-view head. tilt leans it sideways (degrees), turn -1..1 looks left/right."""
    center = add(neck_top, up(tilt, NECK + HEAD_R - 4))
    cv.line([neck_top, add(neck_top, up(tilt, NECK))], 9, INK)
    cv.dot(center, HEAD_R, INK)
    a = math.radians(tilt)
    ax, ay = math.cos(a), math.sin(a)           # head's sideways axis
    ux, uy = math.sin(a), -math.cos(a)
    for side in (-1, 1):
        off = side * 0.36 + turn * 0.55
        if abs(off) > 0.78:
            continue
        p = (center[0] + ax * off * HEAD_R + ux * 0.12 * HEAD_R, center[1] + ay * off * HEAD_R + uy * 0.12 * HEAD_R)
        cv.dot(p, 2.2, EYE)
    return center


def limb(cv, pts, color, width=10):
    cv.line(pts, width, color)


def arm_fk(shoulder, upper, fore, hand=None):
    e = add(shoulder, vec(upper, UPPER_ARM))
    w = add(e, vec(fore, FOREARM))
    h = add(w, vec(fore if hand is None else hand, HAND))
    return [shoulder, e, w, h]


def leg_fk(hip, thigh, shin, foot=90):
    k = add(hip, vec(thigh, THIGH))
    a = add(k, vec(shin, SHIN))
    return [hip, k, a, add(a, vec(foot, FOOT))]


def leg_ik(hip, ankle, bend=1, foot=90):
    k = ik(hip, ankle, THIGH, SHIN, bend)
    return [hip, k, ankle, add(ankle, vec(foot, FOOT))]


def floor(cv):
    cv.rect((0, FLOOR + 2, W, FLOOR + 6), PROP, 2)


def chair_side(cv, x, back_h=78):
    """Chair seen from the side, figure facing +x. x is where the hip sits."""
    cv.rect((x - 16, SEAT_Y, x + 52, SEAT_Y + 7), PROP_DARK, 3)
    cv.rect((x - 12, SEAT_Y + 4, x - 6, FLOOR + 2), PROP, 2)
    cv.rect((x + 40, SEAT_Y + 4, x + 46, FLOOR + 2), PROP, 2)
    if back_h:
        cv.rect((x - 20, SEAT_Y - back_h, x - 13, SEAT_Y + 4), PROP_DARK, 3)


def chair_front(cv, x):
    cv.rect((x - 34, SEAT_Y - 2, x + 34, SEAT_Y + 6), PROP_DARK, 3)
    cv.rect((x - 32, SEAT_Y + 4, x - 26, FLOOR + 2), PROP, 2)
    cv.rect((x + 26, SEAT_Y + 4, x + 32, FLOOR + 2), PROP, 2)
    cv.rect((x - 30, SEAT_Y - 80, x + 30, SEAT_Y - 30), (230, 225, 214), 6)  # backrest behind


# ---------- generic bodies ----------

def seated_side(cv, p, arms=None, x=170, back_h=78, draw_chair=True, arms_behind=False):
    """Seated, side view. p: lean (deg), lean_hi, neck, tilt, shift, shrug, sh_fwd, root_dx."""
    if draw_chair:
        chair_side(cv, x, back_h)
    floor(cv)
    hip = (x + p.get("root_dx", 0), HIP_SEATED)
    ankle = (x + 70, FLOOR - 4)
    legs = leg_ik(hip, ankle, bend=1)
    limb(cv, [add(q, (-4, 0)) for q in legs], INK_FAR)
    mid = add(hip, up(p.get("lean", 0), TORSO * 0.5))
    top = add(mid, up(p.get("lean_hi", p.get("lean", 0)), TORSO * 0.5))
    shoulder = add(top, (p.get("sh_fwd", 0), 8 - p.get("shrug", 0)))
    a_far, a_near = arms(shoulder, top, p) if arms else (arm_fk(shoulder, p.get("arm", 0), p.get("fore", 0)),) * 2
    limb(cv, a_far, INK_FAR)
    cv.line(curve(hip, top, -p.get("curve", 0)), 15, INK)
    limb(cv, legs, INK)
    if arms_behind:
        limb(cv, a_near, INK)
    head = head_side(cv, top, p.get("neck", 0), p.get("tilt", 0), (p.get("shift", 0), 0))
    if not arms_behind:
        limb(cv, a_near, INK)
    return head


def standing_front(cv, p, x=200, arms=None):
    floor(cv)
    hip = (x, FLOOR - THIGH - SHIN - 4)
    for s in (-1, 1):
        h = (hip[0] + s * HIP_W, hip[1])
        limb(cv, [h, add(h, (s * 4, THIGH)), add(h, (s * 6, THIGH + SHIN)), add(h, (s * 16, THIGH + SHIN + 2))], INK, 11)
    mid = add(hip, up(p.get("bend_lo", 0), TORSO * 0.5))
    top = add(mid, up(p.get("bend", 0), TORSO * 0.5))
    a = math.radians(p.get("bend", 0))
    side = (math.cos(a), math.sin(a))
    shoulders = [(top[0] + s * SHOULDER_W * side[0], top[1] + s * SHOULDER_W * side[1] + 6 - p.get("shrug", 0)) for s in (-1, 1)]
    cv.line([(hip[0] - HIP_W, hip[1]), (hip[0] + HIP_W, hip[1])], 14, INK)
    cv.line(curve(hip, top, 0) , 17, INK)
    cv.line(shoulders, 13, INK)
    head_front(cv, top, p.get("tilt", 0) + p.get("bend", 0), p.get("turn", 0))
    for i, s in enumerate((-1, 1)):
        limb(cv, arms(shoulders[i], s, p), INK)
    return top


def seated_front(cv, p, x=200, arms=None, knees_out=0):
    chair_front(cv, x)
    floor(cv)
    hip = (x, HIP_SEATED)
    for s in (-1, 1):
        h = (hip[0] + s * HIP_W, hip[1])
        k = (h[0] + s * (10 + knees_out), h[1] + 14)
        f = (k[0] + s * 2, FLOOR - 4)
        limb(cv, [h, k, f, (f[0] + s * 10, f[1] + 2)], INK, 12)
        cv.dot(k, 9, INK)
    mid = add(hip, up(p.get("bend_lo", 0), TORSO * 0.5))
    top = add(mid, up(p.get("bend", 0), TORSO * 0.5))
    width = SHOULDER_W * math.cos(math.radians(p.get("twist", 0) * 50))
    shoulders = [(top[0] + s * width, top[1] + 6 - p.get("shrug", 0)) for s in (-1, 1)]
    cv.line([(hip[0] - HIP_W, hip[1]), (hip[0] + HIP_W, hip[1])], 14, INK)
    cv.line([hip, top], 17, INK)
    cv.line(shoulders, 13, INK)
    head_front(cv, top, p.get("tilt", 0), p.get("turn", 0))
    for i, s in enumerate((-1, 1)):
        limb(cv, arms(shoulders[i], s, p), INK)
    return top


def hang(sh, s, p):
    return arm_fk(sh, s * p.get("arm_out", 6), s * p.get("fore_out", 4))


# ---------- exercises ----------

def chin_tuck(cv, p):
    seated_side(cv, p, arms=lambda sh, top, p: (arm_fk(sh, 8, 84), arm_fk(sh, 12, 88)))


def neck_side_stretch(cv, p):
    seated_front(cv, p, arms=hang)


def neck_rotation(cv, p):
    seated_front(cv, p, arms=hang)


def scap_squeeze(cv, p):
    seated_side(cv, p, arms=lambda sh, top, p: (arm_fk(sh, p["arm"], p["arm"] + 6),) * 2)


def wall_angel(cv, p):
    cv.rect((60, 20, 340, FLOOR), (233, 228, 217), 8)

    def arms(sh, s, p):
        return arm_fk(sh, s * p["upper"], s * p["fore"])
    standing_front(cv, p, arms=arms)


def shoulder_rolls(cv, p):
    seated_side(cv, p, arms=lambda sh, top, p: (arm_fk(sh, p.get("arm", 0), 2),) * 2)


def brueggers(cv, p):
    def arms(sh, s, p):
        pts = arm_fk(sh, s * p["arm_out"], s * p["arm_out"] * 1.2)
        wrist = pts[2]
        thumb = add(wrist, vec(s * p["thumb"], 9))
        return pts[:3] + [thumb]
    seated_front(cv, p, arms=arms, knees_out=16)


DOOR_X = 236


def doorway_stretch(cv, p):
    cv.rect((DOOR_X - 2, 16, DOOR_X + 10, FLOOR + 2), (225, 218, 204), 3)
    floor(cv)
    hip = (p["hip_x"], FLOOR - THIGH - SHIN - 4 + p.get("drop", 0))
    back = leg_ik(hip, (p["back_foot"], FLOOR - 4), bend=1)
    front = leg_ik(hip, (p["front_foot"], FLOOR - 4), bend=1)
    limb(cv, back, INK_FAR)
    mid = add(hip, up(p["lean"], TORSO * 0.5))
    top = add(mid, up(p["lean"], TORSO * 0.5))
    shoulder = add(top, (0, 8))
    elbow = (DOOR_X - 2, top[1] + 10)
    arm = [shoulder, elbow, add(elbow, (0, -FOREARM)), add(elbow, (0, -FOREARM - HAND))]
    limb(cv, arm, INK_FAR)
    cv.line([hip, mid, top], 15, INK)
    limb(cv, front, INK)
    head_side(cv, top, p["lean"] * 0.6)
    limb(cv, arm, INK)


def hands_behind_head(cv, p):
    def arms(sh, top, p):
        head_c = add(top, up(p["neck"], NECK + HEAD_R - 6))
        hand = add(head_c, (-HEAD_R + 4, 3))
        elbow = (head_c[0] + p["elbow_x"], head_c[1] + 8)
        return [sh, elbow, hand], [sh, add(elbow, (3, 2)), hand]
    seated_side(cv, p, arms=arms, arms_behind=True)


def thoracic_extension(cv, p):
    def arms(sh, top, p):
        head_c = add(top, up(p["neck"], NECK + HEAD_R - 6))
        hand = add(head_c, up(p["lean_hi"] - 90, HEAD_R - 4))
        elbow = add(head_c, up(p["lean_hi"] + 70, 24))
        return [sh, elbow, hand], [sh, add(elbow, (3, 3)), hand]
    seated_side(cv, p, arms=arms, back_h=44, arms_behind=True)


def seated_twist(cv, p):
    t = p["twist"]

    def arms(sh, s, p):
        # The arm on the side we turn toward reaches back to the chair; the other crosses to the knee.
        if s * t > 0:
            el = add(sh, (s * 18 * abs(t) + s * 4, 28))
            return [sh, el, add(el, (s * 10 * abs(t), 30))]
        knee = (200 - s * 4 + (-s) * 0, HIP_SEATED + 12)
        el = lerp_pt(add(sh, (s * 4, 40)), add(sh, (-s * 10, 32)), abs(t))
        hand = lerp_pt(add(sh, (s * 6, 82)), (200 + (-s) * 26, HIP_SEATED + 6), abs(t))
        return [sh, el, hand]
    seated_front(cv, dict(p, turn=t), arms=arms)


def side_bend(cv, p):
    b = p["bend"]

    def arms(sh, s, p):
        reach = max(0.0, -s * b / 22.0)  # the arm on the outside of the bend goes overhead
        if reach > 0 or (b == 0 and s == p.get("lead", 1)):
            r = max(reach, p.get("raise", 0) if s == p.get("lead", 1) else 0)
            return arm_fk(sh, s * (8 + 165 * r) + b * 0.6, s * (6 + 170 * r) + b * 1.4)
        return arm_fk(sh, s * 8 + b * 0.2, s * 4 + b * 0.3)
    standing_front(cv, dict(p, bend_lo=b * 0.25), arms=arms)


def cat_cow(cv, p):
    floor(cv)
    knee = (138, FLOOR - 6)
    hand = (236, FLOOR - 3)
    hip = (knee[0], knee[1] - THIGH)
    shoulder = (hand[0], hand[1] - UPPER_ARM - FOREARM - 4)
    for dx, col in ((-5, INK_FAR), (0, INK)):
        if col == INK:
            cv.line(curve(hip, shoulder, p["arch"]), 16, INK)
        limb(cv, [add(hip, (dx, 0)), add(knee, (dx, 0)), add(knee, (dx - SHIN, 2)), add(knee, (dx - SHIN - 6, -6))], col, 11)
        elbow = add(shoulder, (dx + 2, UPPER_ARM))
        limb(cv, [add(shoulder, (dx, 0)), elbow, add(hand, (dx, 0)), add(hand, (dx + HAND, 0))], col, 10)
    head_side(cv, add(shoulder, (6, -2)), p["neck"])


def hip_flexor(cv, p):
    floor(cv)
    cushion = (150, FLOOR - 10)
    cv.rect((cushion[0] - 22, FLOOR - 10, cushion[0] + 20, FLOOR + 3), PROP, 6)
    back_knee = (cushion[0], FLOOR - 15)
    hx = p["hip_x"]
    hy = back_knee[1] - math.sqrt(max(0.0, THIGH ** 2 - (back_knee[0] - hx) ** 2))
    hip = (hx, hy)
    limb(cv, [hip, back_knee, (back_knee[0] - SHIN, FLOOR - 4), (back_knee[0] - SHIN - 10, FLOOR - 1)], INK_FAR, 11)
    front = leg_ik(hip, (236, FLOOR - 4), bend=1)
    top = add(hip, up(p["lean"], TORSO))
    shoulder = add(top, (0, 8))
    cv.line(curve(hip, top, p.get("curve", 0)), 15, INK)
    limb(cv, front, INK)
    head_side(cv, top, p["lean"])
    knee_front = front[1]
    limb(cv, [shoulder, lerp_pt(shoulder, knee_front, 0.55), add(knee_front, (-4, -6))], INK)


def glute_bridge(cv, p):
    floor(cv)
    shoulder = (118, FLOOR - 10)
    foot = (288, FLOOR - 4)
    hip = (p["hip_x"], FLOOR - 12 - p["lift"])
    knee = ik(hip, foot, THIGH, SHIN, bend=1)
    limb(cv, [add(hip, (3, -3)), add(knee, (3, -3)), add(foot, (3, 0)), add(foot, (FOOT + 3, 2))], INK_FAR, 11)
    cv.line([hip, shoulder], 15, INK)
    limb(cv, [hip, knee, foot, add(foot, (FOOT, 2))], INK)
    head_side(cv, shoulder, -90)
    limb(cv, [add(shoulder, (6, 2)), (170, FLOOR - 4), (212, FLOOR - 3)], INK, 9)


def stand_reach(cv, p):
    x = 150
    chair_side(cv, x)
    floor(cv)
    ankle = (x + 78, FLOOR - 4)
    hip = (p["hip_x"], p["hip_y"])
    legs = leg_ik(hip, ankle, bend=1)
    limb(cv, [add(q, (-4, 0)) for q in legs], INK_FAR)
    top = add(hip, up(p["lean"], TORSO))
    shoulder = add(top, up(p["lean"], -8))
    arm = arm_fk(shoulder, p["arm"], p["arm"] + 4)
    limb(cv, [add(q, (-3, 0)) for q in arm], INK_FAR)
    cv.line([hip, top], 15, INK)
    limb(cv, legs, INK)
    head_side(cv, top, p["lean"] * 0.7 + p.get("look", 0))
    limb(cv, arm, INK)


def seated_reset(cv, p):
    # Desk and monitor; the top edge of the screen sits near eye level when upright.
    cv.rect((262, 186, 360, 193), PROP_DARK, 3)
    cv.rect((340, 192, 346, FLOOR + 2), PROP, 2)
    cv.rect((314, 108, 324, 176), (95, 110, 115), 3)
    cv.rect((317, 176, 321, 188), PROP_DARK, 1)

    def arms(sh, top, p):
        return (arm_fk(sh, 40 + p["slouch"] * 10, 92), arm_fk(sh, 44 + p["slouch"] * 10, 96))
    seated_side(cv, p, arms=arms, x=150)


def wrist_stretch(cv, p):
    def arms(sh, top, p):
        reach = arm_fk(sh, 88, 90, p["fingers"])
        hand_tip = reach[3]
        helper_hand = add(hand_tip, (3, 4))
        helper_el = add(sh, (24, 30))
        return [sh, helper_el, helper_hand], reach
    seated_side(cv, p, arms=arms)


# ---------- keyframes ----------
# Each step is (keyframe, seconds to move into it, seconds to hold it).

EXERCISES = {
    "chin_tuck": (chin_tuck, [
        ({"neck": 18, "shift": 5, "lean": 4}, 0, 0.6),
        ({"neck": 0, "shift": -6, "lean": 0}, 0.9, 1.2),
        ({"neck": 18, "shift": 5, "lean": 4}, 0.9, 0.4),
    ]),
    "neck_side_stretch": (neck_side_stretch, [
        ({"tilt": 0}, 0, 0.5),
        ({"tilt": -38}, 1.0, 1.2),
        ({"tilt": 0}, 0.9, 0.4),
        ({"tilt": 38}, 1.0, 1.2),
        ({"tilt": 0}, 0.9, 0.3),
    ]),
    "neck_rotation": (neck_rotation, [
        ({"turn": 0}, 0, 0.4),
        ({"turn": -1}, 1.1, 0.8),
        ({"turn": 0}, 1.0, 0.3),
        ({"turn": 1}, 1.1, 0.8),
        ({"turn": 0}, 1.0, 0.2),
    ]),
    "scap_squeeze": (scap_squeeze, [
        ({"sh_fwd": 4, "shrug": 0, "arm": 4, "lean": 4, "neck": 8}, 0, 0.5),
        ({"sh_fwd": -8, "shrug": -2, "arm": -10, "lean": -2, "neck": 0}, 0.8, 1.3),
        ({"sh_fwd": 4, "shrug": 0, "arm": 4, "lean": 4, "neck": 8}, 0.8, 0.3),
    ]),
    "wall_angel": (wall_angel, [
        ({"upper": 80, "fore": 180}, 0, 0.4),
        ({"upper": 140, "fore": 172}, 1.4, 0.4),
        ({"upper": 80, "fore": 180}, 1.4, 0.3),
    ]),
    "shoulder_rolls": (shoulder_rolls, [
        ({"shrug": 0, "sh_fwd": 0, "arm": 0}, 0, 0.2),
        ({"shrug": 10, "sh_fwd": 3, "arm": 4}, 0.6, 0),
        ({"shrug": 7, "sh_fwd": -7, "arm": -8}, 0.5, 0),
        ({"shrug": -2, "sh_fwd": -5, "arm": -6}, 0.5, 0),
        ({"shrug": 0, "sh_fwd": 0, "arm": 0}, 0.5, 0.3),
    ]),
    "brueggers": (brueggers, [
        ({"arm_out": 6, "thumb": 30, "shrug": 0}, 0, 0.5),
        ({"arm_out": 22, "thumb": 120, "shrug": -3}, 1.0, 1.6),
        ({"arm_out": 6, "thumb": 30, "shrug": 0}, 0.9, 0.3),
    ]),
    "doorway_stretch": (doorway_stretch, [
        ({"hip_x": 196, "lean": 0, "back_foot": 186, "front_foot": 206, "drop": 0}, 0, 0.5),
        ({"hip_x": 222, "lean": 10, "back_foot": 186, "front_foot": 262, "drop": 6}, 1.2, 1.4),
        ({"hip_x": 196, "lean": 0, "back_foot": 186, "front_foot": 206, "drop": 0}, 1.1, 0.3),
    ]),
    "hands_behind_head": (hands_behind_head, [
        ({"elbow_x": 26, "lean": 2, "lean_hi": 4, "neck": 6}, 0, 0.5),
        ({"elbow_x": -8, "lean": -2, "lean_hi": -10, "neck": -8}, 1.1, 1.2),
        ({"elbow_x": 26, "lean": 2, "lean_hi": 4, "neck": 6}, 1.0, 0.3),
    ]),
    "thoracic_extension": (thoracic_extension, [
        ({"lean": 0, "lean_hi": 4, "neck": 4}, 0, 0.5),
        ({"lean": -4, "lean_hi": -30, "neck": -6}, 1.2, 1.2),
        ({"lean": 0, "lean_hi": 4, "neck": 4}, 1.1, 0.3),
    ]),
    "seated_twist": (seated_twist, [
        ({"twist": 0}, 0, 0.4),
        ({"twist": 1}, 1.1, 1.2),
        ({"twist": 0}, 1.0, 0.3),
        ({"twist": -1}, 1.1, 1.2),
        ({"twist": 0}, 1.0, 0.2),
    ]),
    "side_bend": (side_bend, [
        ({"bend": 0, "raise": 0}, 0, 0.3),
        ({"bend": 0, "raise": 1, "lead": 1}, 0.7, 0),
        ({"bend": -22, "raise": 1, "lead": 1}, 0.9, 1.0),
        ({"bend": 0, "raise": 0, "lead": 1}, 1.0, 0.3),
        ({"bend": 0, "raise": 1, "lead": -1}, 0.7, 0),
        ({"bend": 22, "raise": 1, "lead": -1}, 0.9, 1.0),
        ({"bend": 0, "raise": 0, "lead": -1}, 1.0, 0.2),
    ]),
    "cat_cow": (cat_cow, [
        ({"arch": -18, "neck": 70}, 0, 0.9),
        ({"arch": 22, "neck": 150}, 1.4, 0.9),
        ({"arch": -18, "neck": 70}, 1.4, 0),
    ]),
    "hip_flexor": (hip_flexor, [
        ({"hip_x": 166, "lean": 0}, 0, 0.5),
        ({"hip_x": 190, "lean": -3, "curve": 3}, 1.2, 1.5),
        ({"hip_x": 166, "lean": 0}, 1.1, 0.3),
    ]),
    "glute_bridge": (glute_bridge, [
        ({"hip_x": 196, "lift": 0}, 0, 0.5),
        ({"hip_x": 206, "lift": 46}, 1.1, 1.0),
        ({"hip_x": 196, "lift": 0}, 1.3, 0.3),
    ]),
    "stand_reach": (stand_reach, [
        ({"hip_x": 150, "hip_y": HIP_SEATED, "lean": 0, "arm": 6}, 0, 0.5),
        ({"hip_x": 168, "hip_y": HIP_SEATED - 6, "lean": 34, "arm": 20}, 0.8, 0),
        ({"hip_x": 222, "hip_y": FLOOR - THIGH - SHIN - 6, "lean": 0, "arm": 4}, 1.0, 0.2),
        ({"hip_x": 222, "hip_y": FLOOR - THIGH - SHIN - 6, "lean": -2, "arm": 176, "look": -10}, 1.0, 1.2),
        ({"hip_x": 222, "hip_y": FLOOR - THIGH - SHIN - 6, "lean": 0, "arm": 4}, 1.0, 0.4),
        ({"hip_x": 168, "hip_y": HIP_SEATED - 6, "lean": 34, "arm": 20}, 1.0, 0),
        ({"hip_x": 150, "hip_y": HIP_SEATED, "lean": 0, "arm": 6}, 0.8, 0.2),
    ]),
    "seated_reset": (seated_reset, [
        ({"slouch": 1, "root_dx": 16, "lean": -14, "lean_hi": 22, "neck": 34, "shift": 4, "curve": 10}, 0, 0.8),
        ({"slouch": 0, "root_dx": 0, "lean": 0, "lean_hi": 0, "neck": 0, "shift": 0, "curve": 0}, 1.5, 1.6),
    ]),
    "wrist_stretch": (wrist_stretch, [
        ({"fingers": 90}, 0, 0.5),
        ({"fingers": 10}, 1.0, 1.4),
        ({"fingers": 90}, 0.9, 0.3),
    ]),
}


def ease(t):
    return 0.5 - 0.5 * math.cos(math.pi * t)


def blend(a, b, t):
    keys = set(a) | set(b)
    return {k: a.get(k, b.get(k, 0)) + (b.get(k, a.get(k, 0)) - a.get(k, b.get(k, 0))) * t for k in keys}


def frames_for(steps):
    """Yields (params, duration_ms) for the whole loop, collapsing holds into long frames."""
    out = []
    prev = steps[0][0]
    for i, (key, move, hold) in enumerate(steps):
        n = int(round(move * FPS))
        for f in range(1, n + 1):
            out.append((blend(prev, key, ease(f / n)), 1000 // FPS))
        if hold:
            out.append((dict(key), int(hold * 1000)))
        prev = key
    # Close the loop smoothly back to the first keyframe if the last one differs.
    first = steps[0][0]
    if any(abs(prev.get(k, 0) - first.get(k, 0)) > 1e-6 for k in set(prev) | set(first)):
        n = int(round(0.8 * FPS))
        for f in range(1, n + 1):
            out.append((blend(prev, first, ease(f / n)), 1000 // FPS))
    return out


def render(name, out_dir):
    fn, steps = EXERCISES[name]
    images, durations = [], []
    for params, ms in frames_for(steps):
        cv = Canvas()
        fn(cv, params)
        images.append(cv.frame().convert("P", palette=Image.ADAPTIVE, colors=48))
        durations.append(max(ms, 40))
    path = os.path.join(out_dir, f"{name}.gif")
    images[0].save(path, save_all=True, append_images=images[1:], duration=durations, loop=0, optimize=True, disposal=1)
    return path, len(images), sum(durations)


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out_dir = os.path.join(root, "app", "src", "main", "assets", "anim")
    os.makedirs(out_dir, exist_ok=True)
    names = sys.argv[1:] or list(EXERCISES)
    for name in names:
        path, n, ms = render(name, out_dir)
        print(f"{name}: {n} frames, {ms / 1000:.1f} s, {os.path.getsize(path) // 1024} KB")


if __name__ == "__main__":
    main()
