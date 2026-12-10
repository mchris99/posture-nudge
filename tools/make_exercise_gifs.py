"""Draws the exercise animations in app/src/main/assets/anim/ as looping GIFs.

Every animation is an original stick figure posed with simple forward/inverse kinematics,
so the art is ours to ship. Run from the repo root:

    python3 tools/make_exercise_gifs.py            # all exercises
    python3 tools/make_exercise_gifs.py chin_tuck  # just one

Needs Pillow. Each exercise has keyframes (dicts of numbers), a pose function that turns one
blended keyframe into drawing commands, and a camera (center x, center y, zoom) that frames it.
"""
import math
import os
import sys

from PIL import Image, ImageDraw

W, H = 400, 320          # output size in pixels
SS = 3                   # supersampling for smooth edges
FPS = 15
FLOOR = 306              # floor height in world units

BG = (246, 243, 236)
INK = (38, 98, 104)        # near side of the body
INK_FAR = (148, 184, 186)  # far side (side views)
INK_SOFT = (96, 146, 150)  # details drawn on the body (shoulder blades)
PROP = (200, 192, 178)     # chair, floor
PROP_DARK = (172, 162, 147)
WALL = (232, 227, 216)
EYE = (246, 243, 236)
HINT = (226, 140, 74)      # guide marks that point out the movement

# Body proportions (world units)
TORSO, NECK, HEAD_R = 72, 12, 15
UPPER_ARM, FOREARM, HAND = 44, 40, 11
THIGH, SHIN, FOOT = 64, 60, 16
SHOULDER_W, HIP_W = 21, 12     # half widths, front view
SEAT_Y = FLOOR - SHIN - 6      # top of the chair seat
HIP_SEATED = SEAT_Y - 4        # hip joint height when sitting
HIP_STANDING = FLOOR - THIGH - SHIN - 4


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


def lerp(a, b, t):
    return a + (b - a) * t


def lerp_pt(p, q, t):
    return (lerp(p[0], q[0], t), lerp(p[1], q[1], t))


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
    """Draws in world units through a camera: (cx, cy) lands at the image center, scaled by zoom."""

    def __init__(self, camera=(200, 160, 1.0)):
        self.cx, self.cy, self.z = camera
        self.img = Image.new("RGB", (W * SS, H * SS), BG)
        self.d = ImageDraw.Draw(self.img)

    def t(self, p):
        return ((p[0] - self.cx) * self.z * SS + W * SS / 2, (p[1] - self.cy) * self.z * SS + H * SS / 2)

    def s(self, v):
        return v * self.z * SS

    def line(self, pts, width, color, outline=0):
        if outline:
            self.line(pts, width + outline * 2, BG)
        pts = [self.t(p) for p in pts]
        w = self.s(width)
        self.d.line(pts, fill=color, width=max(1, int(w)), joint="curve")
        r = w / 2
        for x, y in (pts[0], pts[-1]):
            self.d.ellipse((x - r, y - r, x + r, y + r), fill=color)

    def dot(self, p, r, color):
        x, y = self.t(p)
        r = self.s(r)
        self.d.ellipse((x - r, y - r, x + r, y + r), fill=color)

    def ring(self, p, r, width, color):
        x, y = self.t(p)
        r = self.s(r)
        self.d.ellipse((x - r, y - r, x + r, y + r), outline=color, width=max(1, int(self.s(width))))

    def poly(self, pts, color, round_by=0):
        tp = [self.t(p) for p in pts]
        self.d.polygon(tp, fill=color)
        if round_by:
            self.line(list(pts) + [pts[0]], round_by, color)

    def rect(self, box, color, radius=0):
        x0, y0 = self.t((box[0], box[1]))
        x1, y1 = self.t((box[2], box[3]))
        self.d.rounded_rectangle((x0, y0, x1, y1), radius=self.s(radius), fill=color)

    def arrow(self, pts, color=HINT, width=3.2):
        """A guide arrow along pts, head at the last point."""
        self.line(pts, width, color)
        (x0, y0), (x1, y1) = pts[-2], pts[-1]
        a = math.atan2(y1 - y0, x1 - x0)
        size = 7
        wing = [(x1 - size * math.cos(a - s * 0.5), y1 - size * math.sin(a - s * 0.5)) for s in (1, -1)]
        self.poly([(x1 + math.cos(a) * 2, y1 + math.sin(a) * 2), wing[0], wing[1]], color)

    def dashed(self, a, b, color=HINT, width=2, dash=6):
        n = max(1, int(math.hypot(b[0] - a[0], b[1] - a[1]) / dash))
        for i in range(0, n, 2):
            self.line([lerp_pt(a, b, i / n), lerp_pt(a, b, min(1, (i + 1) / n))], width, color)

    def frame(self):
        return self.img.resize((W, H), Image.LANCZOS)


def curve(a, b, bulge, n=12):
    """Points from a to b bowed sideways by bulge (positive bows to the left of a->b)."""
    mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
    dx, dy = b[0] - a[0], b[1] - a[1]
    length = math.hypot(dx, dy) or 1
    c = (mx + dy / length * bulge, my - dx / length * bulge)
    return [((1 - t) ** 2 * a[0] + 2 * (1 - t) * t * c[0] + t * t * b[0],
             (1 - t) ** 2 * a[1] + 2 * (1 - t) * t * c[1] + t * t * b[1]) for t in (i / n for i in range(n + 1))]


def arc(center, r, start_deg, end_deg, n=16):
    """Points on a circle; 0 degrees is +x, angles grow clockwise on screen."""
    return [(center[0] + r * math.cos(math.radians(lerp(start_deg, end_deg, i / n))),
             center[1] + r * math.sin(math.radians(lerp(start_deg, end_deg, i / n)))) for i in range(n + 1)]


# ---------- props ----------

def floor(cv):
    cv.rect((-600, FLOOR + 2, 1000, FLOOR + 7), PROP, 2)


def chair_side(cv, x, back_h=78):
    """Chair seen from the side, figure facing +x. x is where the hip sits."""
    if back_h:
        cv.rect((x - 21, SEAT_Y - back_h, x - 13, SEAT_Y + 4), PROP_DARK, 3)
    cv.rect((x - 16, SEAT_Y, x + 52, SEAT_Y + 7), PROP_DARK, 3)
    cv.rect((x - 12, SEAT_Y + 4, x - 6, FLOOR + 2), PROP, 2)
    cv.rect((x + 40, SEAT_Y + 4, x + 46, FLOOR + 2), PROP, 2)


def chair_front(cv, x):
    cv.rect((x - 30, SEAT_Y - 86, x + 30, SEAT_Y - 34), WALL, 6)  # backrest, behind the body
    cv.rect((x - 36, SEAT_Y - 2, x + 36, SEAT_Y + 6), PROP_DARK, 3)
    cv.rect((x - 33, SEAT_Y + 4, x - 27, FLOOR + 2), PROP, 2)
    cv.rect((x + 27, SEAT_Y + 4, x + 33, FLOOR + 2), PROP, 2)


# ---------- heads ----------

def head_side(cv, neck_top, neck_angle, tilt=0.0, shift=(0, 0)):
    """Neck from neck_top plus a head facing +x, rotated by neck_angle + tilt. Returns its center."""
    base = add(neck_top, shift)
    center = add(base, up(neck_angle, NECK + HEAD_R - 6))
    cv.line([neck_top, add(base, up(neck_angle, NECK - 2))], 8, INK)
    face = math.radians(neck_angle + tilt)
    fx, fy = math.cos(face), math.sin(face)       # facing direction (+x rotated)
    ux, uy = math.sin(face), -math.cos(face)      # head's up direction
    cv.dot(center, HEAD_R, INK)
    cv.dot((center[0] + fx * (HEAD_R - 1) - ux * 2, center[1] + fy * (HEAD_R - 1) - uy * 2), 3.6, INK)  # nose
    cv.dot((center[0] + fx * HEAD_R * 0.48 + ux * HEAD_R * 0.22, center[1] + fy * HEAD_R * 0.48 + uy * HEAD_R * 0.22), 2.3, EYE)
    return center


def head_front(cv, neck_top, tilt=0.0, turn=0.0, face=True):
    """Front-view head. tilt leans it sideways (degrees), turn -1..1 looks left/right."""
    center = add(neck_top, up(tilt, NECK + HEAD_R - 5))
    cv.line([neck_top, add(neck_top, up(tilt, NECK))], 10, INK)
    cv.dot(center, HEAD_R, INK)
    if not face:
        return center
    a = math.radians(tilt)
    ax, ay = math.cos(a), math.sin(a)           # head's sideways axis
    ux, uy = math.sin(a), -math.cos(a)          # head's up axis

    def on_face(across, upward):
        return (center[0] + ax * across * HEAD_R + ux * upward * HEAD_R,
                center[1] + ay * across * HEAD_R + uy * upward * HEAD_R)
    for side in (-1, 1):
        off = side * 0.36 + turn * 0.5
        if abs(off) < 0.8:
            cv.dot(on_face(off, 0.15), 2.2, EYE)
    nose = turn * 0.78
    cv.line([on_face(nose * 0.9, 0.02), on_face(nose + turn * 0.25, -0.3)], 3, EYE)
    return center


# ---------- bodies ----------

def arm_fk(shoulder, upper, fore, hand=None):
    e = add(shoulder, vec(upper, UPPER_ARM))
    w = add(e, vec(fore, FOREARM))
    return [shoulder, e, w, add(w, vec(fore if hand is None else hand, HAND))]


def leg_ik(hip, ankle, bend=1, foot=90):
    k = ik(hip, ankle, THIGH, SHIN, bend)
    return [hip, k, ankle, add(ankle, vec(foot, FOOT))]


def torso_front(cv, hip, top, shoulders, color=INK):
    """Solid torso for front and back views: shoulders down to a narrower waist."""
    dx, dy = top[0] - hip[0], top[1] - hip[1]
    n = math.hypot(dx, dy) or 1
    px, py = -dy / n, dx / n  # sideways, perpendicular to the spine
    waist = [(hip[0] + px * s * (HIP_W + 3), hip[1] + py * s * (HIP_W + 3) - 4) for s in (-1, 1)]
    cv.poly([shoulders[0], shoulders[1], waist[1], waist[0]], color, round_by=10)


def seated_side(cv, p, arms=None, x=170, back_h=78, arms_behind=False, draw_chair=True):
    """Seated, side view. p: lean, lean_hi, neck, tilt, shift, shrug, sh_fwd, root_dx, curve."""
    if draw_chair:
        chair_side(cv, x, back_h)
    floor(cv)
    hip = (x + p.get("root_dx", 0), HIP_SEATED)
    legs = leg_ik(hip, (x + 70, FLOOR - 4))
    cv.line([add(q, (-5, 0)) for q in legs], 10, INK_FAR)
    mid = add(hip, up(p.get("lean", 0), TORSO * 0.5))
    top = add(mid, up(p.get("lean_hi", p.get("lean", 0)), TORSO * 0.5))
    shoulder = add(top, (p.get("sh_fwd", 0), 8 - p.get("shrug", 0)))
    a_far, a_near = arms(shoulder, top, p)
    cv.line(a_far, 10, INK_FAR)
    cv.line([hip] + curve(hip, top, -p.get("curve", 0))[1:], 16, INK)
    cv.line(legs, 11, INK)
    if arms_behind:
        cv.line(a_near, 10, INK)
    head = head_side(cv, top, p.get("neck", 0), p.get("tilt", 0), (p.get("shift", 0), 0))
    if not arms_behind:
        cv.line(a_near, 10, INK)
    return {"hip": hip, "top": top, "shoulder": shoulder, "head": head}


def seated_front(cv, p, arms, x=200, knees_out=0, face=True, before_torso=None, after_head=None):
    chair_front(cv, x)
    floor(cv)
    hip = (x, HIP_SEATED)
    for s in (-1, 1):
        h = (hip[0] + s * HIP_W, hip[1])
        k = (h[0] + s * (10 + knees_out), h[1] + 14)
        f = (k[0] + s * 2, FLOOR - 4)
        cv.line([h, k, f, (f[0] + s * 10, f[1] + 2)], 12, INK)
        cv.dot(k, 9, INK)
    top = add(hip, up(p.get("bend", 0), TORSO))
    width = SHOULDER_W * (1 - 0.32 * abs(p.get("twist", 0)))
    shift = p.get("twist", 0) * 4
    shoulders = [(top[0] + s * width + shift, top[1] + 6 - p.get("shrug", 0)) for s in (-1, 1)]
    if before_torso:
        before_torso(shoulders, top, p)
    torso_front(cv, hip, top, shoulders)
    head = head_front(cv, (top[0], top[1] - p.get("shrug", 0) * 0.3), p.get("tilt", 0), p.get("turn", 0), face)
    for i, s in enumerate((-1, 1)):
        a = arms(shoulders[i], s, p)
        if a:
            cv.line(a, 10, INK, outline=2)
    if after_head:
        after_head(shoulders, top, head, p)
    return {"hip": hip, "top": top, "shoulders": shoulders, "head": head}


def standing_front(cv, p, arms, x=200):
    floor(cv)
    hip = (x + p.get("hip_dx", 0), HIP_STANDING)
    for s in (-1, 1):
        h = (hip[0] + s * HIP_W, hip[1])
        f = (x + s * (HIP_W + 4), FLOOR - 4)
        cv.line([h, lerp_pt(h, f, 0.5), f, (f[0] + s * 12, f[1] + 2)], 12, INK)
    mid = add(hip, up(p.get("bend", 0) * 0.3, TORSO * 0.45))
    top = add(mid, up(p.get("bend", 0), TORSO * 0.55))
    a = math.radians(p.get("bend", 0))
    side = (math.cos(a), math.sin(a))
    shoulders = [(top[0] + s * SHOULDER_W * side[0], top[1] + s * SHOULDER_W * side[1] + 6 - p.get("shrug", 0)) for s in (-1, 1)]
    torso_front(cv, hip, top, shoulders)
    head_front(cv, top, p.get("tilt", 0) + p.get("bend", 0) * 1.2, p.get("turn", 0))
    for i, s in enumerate((-1, 1)):
        cv.line(arms(shoulders[i], s, p), 10, INK, outline=2)
    return {"hip": hip, "top": top, "shoulders": shoulders}


def hang(sh, s, p):
    return arm_fk(sh, s * p.get("arm_out", 7), s * p.get("fore_out", 4))


def lap_arms(sh, top, p):
    """Side view: forearms resting on the thighs."""
    return arm_fk(sh, 6, 82), arm_fk(sh, 10, 86)


# ---------- exercises ----------

def chin_tuck(cv, p):
    b = seated_side(cv, p, arms=lap_arms)
    # A guide line up from the shoulder: the ear should come back over it.
    sh = b["shoulder"]
    cv.dashed((sh[0], sh[1] - 4), (sh[0], sh[1] - 62))
    c = b["head"]
    if p["shift"] > -2:
        cv.arrow([(c[0] + 34, c[1] + 10), (c[0] + 24, c[1] + 10)])


def neck_side_stretch(cv, p):
    seated_front(cv, p, arms=hang)


def neck_rotation(cv, p):
    b = seated_front(cv, p, arms=hang)
    c = b["head"]
    if abs(p["turn"]) > 0.15:
        d = 1 if p["turn"] > 0 else -1
        cv.arrow(arc(c, HEAD_R + 9, -90 - d * 20, -90 + d * 50, 8))


def scap_squeeze(cv, p):
    """Back view, so the shoulder blades can be seen moving toward the spine."""
    sq = p["squeeze"]

    def blades(shoulders, top, head, p):
        for s in (-1, 1):
            cx = top[0] + s * (15 - 7 * sq)
            cy = top[1] + 22 + 3 * sq
            cv.poly([(cx - s * 2, cy - 10), (cx + s * 8, cy - 7), (cx + s * 1, cy + 13)], INK_SOFT, round_by=6)
        cv.dashed((top[0], top[1] + 6), (top[0], top[1] + 52), INK_SOFT, 2, 4)
        if sq > 0.3:
            for s in (-1, 1):
                x = top[0] + s * 34
                cv.arrow([(x, top[1] + 22), (x - s * 9, top[1] + 25)])

    def arms(sh, s, p):
        return arm_fk(sh, s * (8 - 5 * sq), s * (4 - 2 * sq))
    seated_front(cv, dict(p, shrug=-2 * sq), arms=arms, face=False, after_head=blades)


def shoulder_rolls(cv, p):
    b = seated_side(cv, p, arms=lap_arms)
    # The path the shoulder traces: up, back, down. Drawn beside the body so it doesn't hide it.
    c = add(b["top"], (-26, 2))
    cv.arrow(arc(c, 10, 60, 330, 16), width=2.6)
    cv.dot(b["shoulder"], 7.5, INK)


def brueggers(cv, p):
    def arms(sh, s, p):
        pts = arm_fk(sh, s * p["arm_out"], s * p["arm_out"] * 1.3)
        wrist = pts[2]
        return pts[:3] + [add(wrist, vec(s * p["thumb"], 9))]
    seated_front(cv, p, arms=arms, knees_out=16)


def wall_angel(cv, p):
    cv.rect((70, 12, 330, FLOOR), WALL, 8)
    standing_front(cv, p, arms=lambda sh, s, p: arm_fk(sh, s * p["upper"], s * p["fore"]))


DOOR_X = 214


def doorway_stretch(cv, p):
    """Side view. The forearms rest on the door frame, so the elbows stay at the frame while the body
    leans through; the upper arm (pointing sideways) shows as a short line back to the frame."""
    cv.rect((DOOR_X - 5, 14, DOOR_X + 5, FLOOR + 2), PROP_DARK, 3)
    floor(cv)
    hip = (p["hip_x"], HIP_STANDING + p.get("drop", 0))
    back = leg_ik(hip, (DOOR_X - 8, FLOOR - 4))
    front = leg_ik(hip, (p["front_foot"], FLOOR - 4))
    top = add(hip, up(p["lean"], TORSO))
    shoulder = add(top, up(p["lean"], -8))
    elbow = (DOOR_X, shoulder[1] + 2)
    arm = [shoulder, elbow, add(elbow, (0, -FOREARM)), add(elbow, (0, -FOREARM - HAND))]
    cv.line([add(q, (-4, 0)) for q in arm], 10, INK_FAR)
    cv.line(back, 11, INK_FAR)
    cv.line([hip, top], 16, INK)
    cv.line(front, 11, INK)
    head_side(cv, top, p["lean"] * 0.5)
    cv.line(arm, 10, INK)


def hands_behind_head(cv, p):
    """Front view: elbows swing from in front of the face out wide as the chest opens."""
    o = p["open"]

    def forearms(shoulders, top, p):
        head_c = (top[0], top[1] - NECK - HEAD_R + 5)
        for i, s in enumerate((-1, 1)):
            elbow = (head_c[0] + s * lerp(10, 46, o), head_c[1] + lerp(16, 2, o))
            cv.line([elbow, (head_c[0] + s * 4, head_c[1] - 2)], 10, INK_FAR)

    def arms(sh, s, p):
        return None

    def upper_arms(shoulders, top, head, p):
        for i, s in enumerate((-1, 1)):
            elbow = (head[0] + s * lerp(10, 46, o), head[1] + lerp(16, 2, o))
            cv.line([shoulders[i], elbow], 11, INK, outline=2)
    seated_front(cv, dict(p, shrug=-2 + 3 * o), arms=arms, before_torso=forearms, after_head=upper_arms)


def thoracic_extension(cv, p):
    """Hands behind the head with the elbows pointing forward; the forearms are hidden by the head."""
    def arms(sh, top, p):
        return [sh], [sh]
    b = seated_side(cv, p, arms=arms, back_h=46)
    head_c = b["head"]
    elbow = add(head_c, up(p["neck"] + 88, 26))
    cv.line([add(b["shoulder"], (-3, 0)), add(elbow, (-3, -3))], 10, INK_FAR)
    cv.line([b["shoulder"], elbow], 10, INK, outline=2)


def seated_twist(cv, p):
    t = p["twist"]
    d = 1 if t >= 0 else -1  # which way we're turning (+1 = toward the viewer's right)

    def back_arm(shoulders, top, p):
        # The arm on the side we turn toward goes behind to the chair back.
        i = 1 if d > 0 else 0
        sh = shoulders[i]
        hand = lerp_pt(add(sh, (d * 6, 82)), (top[0] + d * 30, top[1] + 30), abs(t))
        el = lerp_pt(add(sh, (d * 5, UPPER_ARM)), (sh[0] + d * 22, sh[1] + 26), abs(t))
        cv.line([sh, el, hand], 10, INK_FAR if abs(t) > 0.4 else INK)

    def arms(sh, s, p):
        if s == d:
            return None
        knee = (200 + d * (HIP_W + 12), HIP_SEATED + 10)
        el = lerp_pt(add(sh, (s * 5, UPPER_ARM)), (sh[0] + d * 6, sh[1] + 36), abs(t))
        hand = lerp_pt(add(sh, (s * 6, 82)), knee, abs(t))
        return [sh, el, hand]
    seated_front(cv, dict(p, turn=t * 0.9), arms=arms, before_torso=back_arm)


def side_bend(cv, p):
    bend = p["bend"]

    def arms(sh, s, p):
        r = p["raise_r"] if s > 0 else p["raise_l"]
        hang_up = s * 8 + bend * 0.4
        hang_fore = s * 4 + bend * 0.5
        up_up = s * (168 - s * bend * 1.3)
        up_fore = s * (172 - s * bend * 2.4)
        return arm_fk(sh, lerp(hang_up, up_up, r), lerp(hang_fore, up_fore, r))
    standing_front(cv, dict(p, hip_dx=-bend * 0.25), arms=arms)


def cat_cow(cv, p):
    floor(cv)
    knee = (132, FLOOR - 6)
    hand = (238, FLOOR - 3)
    hip = (knee[0], knee[1] - THIGH)
    shoulder = (hand[0] - 2, hand[1] - UPPER_ARM - FOREARM - 2)
    for dx, col in ((-5, INK_FAR), (0, INK)):
        if col == INK:
            cv.line(curve(hip, shoulder, p["arch"]), 17, INK)
        cv.line([add(hip, (dx, 0)), add(knee, (dx, 0)), add(knee, (dx - SHIN, 1)), add(knee, (dx - SHIN - 6, -5))], 11, col)
        cv.line([add(shoulder, (dx, 0)), add(shoulder, (dx + 1, UPPER_ARM)), add(hand, (dx, 0)), add(hand, (dx + HAND, 0))], 10, col)
    head_side(cv, add(shoulder, (5, -3)), p["neck"])
    mid = curve(hip, shoulder, p["arch"])[6]
    if abs(p["arch"]) > 12:
        d = -1 if p["arch"] > 0 else 1
        cv.arrow([(mid[0], mid[1] + d * 16 - (6 if d < 0 else -6)), (mid[0], mid[1] + d * 30)])


def hip_flexor(cv, p):
    floor(cv)
    cushion_x = 150
    cv.rect((cushion_x - 22, FLOOR - 10, cushion_x + 20, FLOOR + 3), PROP, 6)
    back_knee = (cushion_x, FLOOR - 15)
    hx = p["hip_x"]
    hip = (hx, back_knee[1] - math.sqrt(max(0.0, THIGH ** 2 - (back_knee[0] - hx) ** 2)))
    cv.line([hip, back_knee, (back_knee[0] - SHIN, FLOOR - 4), (back_knee[0] - SHIN - 10, FLOOR - 1)], 11, INK_FAR)
    front = leg_ik(hip, (236, FLOOR - 4))
    top = add(hip, up(p["lean"], TORSO))
    shoulder = add(top, (0, 8))
    cv.line(curve(hip, top, p.get("curve", 0)), 16, INK)
    cv.line(front, 11, INK)
    head_side(cv, top, p["lean"])
    k = front[1]
    cv.line([shoulder, lerp_pt(shoulder, k, 0.55), add(k, (-4, -6))], 10, INK)


def glute_bridge(cv, p):
    floor(cv)
    shoulder = (118, FLOOR - 10)
    foot = (288, FLOOR - 4)
    hip = (p["hip_x"], FLOOR - 12 - p["lift"])
    knee = ik(hip, foot, THIGH, SHIN, bend=1)
    cv.line([add(hip, (3, -3)), add(knee, (3, -3)), add(foot, (3, 0)), add(foot, (FOOT + 3, 2))], 11, INK_FAR)
    cv.line([hip, shoulder], 16, INK)
    cv.line([hip, knee, foot, add(foot, (FOOT, 2))], 11, INK)
    head_side(cv, shoulder, -90)
    cv.line([add(shoulder, (6, 3)), (166, FLOOR - 3), (206, FLOOR - 2)], 9, INK_SOFT)
    if p["lift"] > 20:
        cv.arrow([(hip[0], hip[1] + 26), (hip[0], hip[1] + 10)])


def stand_reach(cv, p):
    x = 150
    chair_side(cv, x)
    floor(cv)
    hip = (p["hip_x"], p["hip_y"])
    legs = leg_ik(hip, (x + 78, FLOOR - 4))
    top = add(hip, up(p["lean"], TORSO))
    shoulder = add(top, up(p["lean"], -8))
    arm = arm_fk(shoulder, p["arm"], p["arm"] + p.get("fore", 4))
    cv.line([add(q, (-4, 0)) for q in legs], 10, INK_FAR)
    cv.line([add(q, (-4, 0)) for q in arm], 10, INK_FAR)
    cv.line([hip, top], 16, INK)
    cv.line(legs, 11, INK)
    head_side(cv, top, p["lean"] * 0.6 + p.get("look", 0))
    cv.line(arm, 10, INK)


def seated_reset(cv, p):
    # Desk and monitor; the top edge of the screen is at eye level when sitting upright.
    cv.rect((262, 188, 360, 195), PROP_DARK, 3)
    cv.rect((340, 194, 346, FLOOR + 2), PROP, 2)
    cv.rect((314, 110, 324, 178), (95, 110, 115), 3)
    cv.rect((317, 178, 321, 190), PROP_DARK, 1)

    def arms(sh, top, p):
        return arm_fk(sh, 40 + p["slouch"] * 10, 92), arm_fk(sh, 44 + p["slouch"] * 10, 96)
    b = seated_side(cv, p, arms=arms, x=150)
    if p["slouch"] < 0.2:
        cv.dashed((b["hip"][0], b["hip"][1] - 4), (b["hip"][0], b["hip"][1] - 118))


def wrist_stretch(cv, p):
    """Close-up from the side: arm straight out palm up; the other hand bends the fingers down."""
    hip = (150, HIP_SEATED)
    top = add(hip, (0, -TORSO))
    shoulder = add(top, (0, 8))
    cv.line([hip, top], 16, INK)
    head_side(cv, top, 0)
    elbow = add(shoulder, (UPPER_ARM, 0))
    wrist = add(elbow, (FOREARM, 0))
    f = p["fingers"]                                   # 90 = straight out, 0 = pointing down
    palm_dir = lerp(90, 40, (90 - f) / 90)
    knuckles = add(wrist, vec(palm_dir, 13))
    tips = add(knuckles, vec(f, 15))
    cv.line([shoulder, elbow, wrist], 10, INK)
    cv.line([wrist, knuckles], 15, INK)
    cv.line([knuckles, tips], 10, INK)
    # The helper hand presses on the palm side of the fingers.
    fd = vec(f, 1)
    normal = (fd[1], -fd[0])
    mid = lerp_pt(knuckles, tips, 0.55)
    contact = add(mid, (normal[0] * 11, normal[1] * 11))
    reach = min(1.0, (90 - f) / 45)
    rest_hand = (shoulder[0] + 46, shoulder[1] + 58)
    contact = lerp_pt(rest_hand, contact, reach)
    helper_wrist = lerp_pt(add(rest_hand, (-12, 4)), add(contact, (normal[0] * 14 + 4, normal[1] * 14 + 6)), reach)
    helper_elbow = (shoulder[0] + 30, shoulder[1] + 44)
    cv.line([shoulder, helper_elbow, helper_wrist], 10, INK_SOFT, outline=2)
    cv.line([helper_wrist, contact], 14, INK_SOFT, outline=2)
    if f < 60:
        cv.arrow(arc(wrist, 30, -14, 30, 8))


# ---------- keyframes ----------
# Each step is (keyframe, seconds to move into it, seconds to hold it).

SEATED_SIDE = (200, 205, 1.55)
SEATED_FRONT = (200, 208, 1.55)

EXERCISES = {
    "chin_tuck": (chin_tuck, (205, 182, 1.8), [
        ({"neck": 16, "shift": 6, "lean": 3}, 0, 0.7),
        ({"neck": 0, "shift": -5, "lean": 0}, 1.0, 1.3),
        ({"neck": 16, "shift": 6, "lean": 3}, 1.0, 0.2),
    ]),
    "neck_side_stretch": (neck_side_stretch, (200, 175, 2.0), [
        ({"tilt": 0}, 0, 0.5),
        ({"tilt": -40, "shrug": -2}, 1.1, 1.3),
        ({"tilt": 0}, 1.0, 0.4),
        ({"tilt": 40, "shrug": -2}, 1.1, 1.3),
        ({"tilt": 0}, 1.0, 0.3),
    ]),
    "neck_rotation": (neck_rotation, (200, 175, 2.0), [
        ({"turn": 0}, 0, 0.5),
        ({"turn": -1}, 1.2, 0.9),
        ({"turn": 0}, 1.1, 0.4),
        ({"turn": 1}, 1.2, 0.9),
        ({"turn": 0}, 1.1, 0.2),
    ]),
    "scap_squeeze": (scap_squeeze, (200, 190, 1.9), [
        ({"squeeze": 0}, 0, 0.6),
        ({"squeeze": 1}, 0.9, 1.4),
        ({"squeeze": 0}, 0.9, 0.2),
    ]),
    "wall_angel": (wall_angel, (200, 158, 0.98), [
        ({"upper": 82, "fore": 180}, 0, 0.4),
        ({"upper": 142, "fore": 170}, 1.5, 0.4),
        ({"upper": 82, "fore": 180}, 1.5, 0.3),
    ]),
    "shoulder_rolls": (shoulder_rolls, (200, 192, 1.9), [
        ({"shrug": 0, "sh_fwd": 0, "arm": 0}, 0, 0.3),
        ({"shrug": 12, "sh_fwd": 3, "arm": 3}, 0.6, 0.1),
        ({"shrug": 8, "sh_fwd": -9, "arm": -6}, 0.5, 0),
        ({"shrug": -2, "sh_fwd": -6, "arm": -4}, 0.5, 0.2),
        ({"shrug": 0, "sh_fwd": 0, "arm": 0}, 0.5, 0.3),
    ]),
    "brueggers": (brueggers, SEATED_FRONT, [
        ({"arm_out": 6, "thumb": 20, "shrug": 0}, 0, 0.6),
        ({"arm_out": 24, "thumb": 130, "shrug": -3}, 1.1, 1.6),
        ({"arm_out": 6, "thumb": 20, "shrug": 0}, 1.0, 0.2),
    ]),
    "doorway_stretch": (doorway_stretch, (228, 186, 1.25), [
        ({"hip_x": DOOR_X - 2, "lean": 0, "front_foot": DOOR_X + 8, "drop": 0}, 0, 0.6),
        ({"hip_x": DOOR_X + 18, "lean": 12, "front_foot": DOOR_X + 62, "drop": 6}, 1.3, 1.5),
        ({"hip_x": DOOR_X - 2, "lean": 0, "front_foot": DOOR_X + 8, "drop": 0}, 1.2, 0.2),
    ]),
    "hands_behind_head": (hands_behind_head, (200, 190, 1.7), [
        ({"open": 0}, 0, 0.6),
        ({"open": 1}, 1.1, 1.4),
        ({"open": 0}, 1.0, 0.2),
    ]),
    "thoracic_extension": (thoracic_extension, (192, 200, 1.5), [
        ({"lean": 0, "lean_hi": 6, "neck": 6}, 0, 0.6),
        ({"lean": -3, "lean_hi": -34, "neck": -30}, 1.3, 1.3),
        ({"lean": 0, "lean_hi": 6, "neck": 6}, 1.2, 0.2),
    ]),
    "seated_twist": (seated_twist, SEATED_FRONT, [
        ({"twist": 0}, 0, 0.4),
        ({"twist": 1}, 1.2, 1.3),
        ({"twist": 0}, 1.1, 0.3),
        ({"twist": -1}, 1.2, 1.3),
        ({"twist": 0}, 1.1, 0.2),
    ]),
    "side_bend": (side_bend, (200, 165, 1.0), [
        ({"bend": 0, "raise_r": 0, "raise_l": 0}, 0, 0.3),
        ({"bend": 0, "raise_r": 1, "raise_l": 0}, 0.8, 0),
        ({"bend": -22, "raise_r": 1, "raise_l": 0}, 1.0, 1.1),
        ({"bend": 0, "raise_r": 1, "raise_l": 0}, 1.0, 0),
        ({"bend": 0, "raise_r": 0, "raise_l": 0}, 0.8, 0.3),
        ({"bend": 0, "raise_r": 0, "raise_l": 1}, 0.8, 0),
        ({"bend": 22, "raise_r": 0, "raise_l": 1}, 1.0, 1.1),
        ({"bend": 0, "raise_r": 0, "raise_l": 1}, 1.0, 0),
        ({"bend": 0, "raise_r": 0, "raise_l": 0}, 0.8, 0.2),
    ]),
    "cat_cow": (cat_cow, (166, 250, 1.5), [
        ({"arch": -20, "neck": 62}, 0, 1.0),
        ({"arch": 24, "neck": 158}, 1.5, 1.0),
        ({"arch": -20, "neck": 62}, 1.5, 0),
    ]),
    "hip_flexor": (hip_flexor, (170, 222, 1.55), [
        ({"hip_x": 166, "lean": 0}, 0, 0.6),
        ({"hip_x": 190, "lean": -3, "curve": 3}, 1.3, 1.5),
        ({"hip_x": 166, "lean": 0}, 1.2, 0.2),
    ]),
    "glute_bridge": (glute_bridge, (205, 262, 1.6), [
        ({"hip_x": 196, "lift": 0}, 0, 0.6),
        ({"hip_x": 206, "lift": 46}, 1.2, 1.1),
        ({"hip_x": 196, "lift": 0}, 1.4, 0.2),
    ]),
    "stand_reach": (stand_reach, (195, 160, 1.0), [
        ({"hip_x": 150, "hip_y": HIP_SEATED, "lean": 0, "arm": 6}, 0, 0.6),
        ({"hip_x": 168, "hip_y": HIP_SEATED - 8, "lean": 36, "arm": 70, "fore": 4}, 0.9, 0),
        ({"hip_x": 224, "hip_y": HIP_STANDING - 2, "lean": 0, "arm": 6}, 1.0, 0.2),
        ({"hip_x": 224, "hip_y": HIP_STANDING - 2, "lean": -2, "arm": 168, "fore": 6, "look": -14}, 1.1, 1.3),
        ({"hip_x": 224, "hip_y": HIP_STANDING - 2, "lean": 0, "arm": 6}, 1.1, 0.5),
        ({"hip_x": 168, "hip_y": HIP_SEATED - 8, "lean": 36, "arm": 70, "fore": 4}, 1.0, 0),
        ({"hip_x": 150, "hip_y": HIP_SEATED, "lean": 0, "arm": 6}, 0.9, 0.2),
    ]),
    "seated_reset": (seated_reset, (240, 210, 1.4), [
        ({"slouch": 1, "root_dx": 16, "lean": -14, "lean_hi": 22, "neck": 34, "shift": 4, "curve": 10}, 0, 0.9),
        ({"slouch": 0, "root_dx": 0, "lean": 0, "lean_hi": 0, "neck": 0, "shift": 0, "curve": 0}, 1.6, 1.8),
    ]),
    "wrist_stretch": (wrist_stretch, (222, 186, 2.3), [
        ({"fingers": 90}, 0, 0.7),
        ({"fingers": 4}, 1.1, 1.5),
        ({"fingers": 90}, 1.0, 0.2),
    ]),
}


def ease(t):
    return 0.5 - 0.5 * math.cos(math.pi * t)


def blend(a, b, t):
    keys = set(a) | set(b)
    return {k: lerp(a.get(k, b.get(k, 0)), b.get(k, a.get(k, 0)), t) for k in keys}


def frames_for(steps):
    """(params, duration_ms) for the whole loop; holds become single long frames."""
    out = []
    prev = steps[0][0]
    for key, move, hold in steps:
        n = int(round(move * FPS))
        for f in range(1, n + 1):
            out.append((blend(prev, key, ease(f / n)), 1000 // FPS))
        if hold:
            out.append((dict(key), int(hold * 1000)))
        prev = key
    first = steps[0][0]
    if any(abs(prev.get(k, 0) - first.get(k, 0)) > 1e-6 for k in set(prev) | set(first)):
        n = int(round(0.8 * FPS))
        for f in range(1, n + 1):
            out.append((blend(prev, first, ease(f / n)), 1000 // FPS))
    return out


def draw(name, params):
    fn, camera, _ = EXERCISES[name]
    cv = Canvas(camera)
    fn(cv, params)
    return cv.frame()


def render(name, out_dir):
    _, _, steps = EXERCISES[name]
    images, durations = [], []
    for params, ms in frames_for(steps):
        images.append(draw(name, params).convert("P", palette=Image.ADAPTIVE, colors=64))
        durations.append(max(ms, 40))
    path = os.path.join(out_dir, f"{name}.gif")
    images[0].save(path, save_all=True, append_images=images[1:], duration=durations, loop=0, optimize=True, disposal=1)
    return path, len(images), sum(durations)


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out_dir = os.path.join(root, "app", "src", "main", "assets", "anim")
    os.makedirs(out_dir, exist_ok=True)
    for name in sys.argv[1:] or list(EXERCISES):
        path, n, ms = render(name, out_dir)
        print(f"{name}: {n} frames, {ms / 1000:.1f} s, {os.path.getsize(path) // 1024} KB")


if __name__ == "__main__":
    main()
