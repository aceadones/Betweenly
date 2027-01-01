//! The pets: one small model with a simple rig, and everything they can wear. Used by the Hangout, the pet page, the
//! floating pet and the home-screen widget, so they look the same everywhere. All shapes are worked out here; there are
//! no picture or model files.
use super::draw::{mix, rgb, Col};
use super::math::*;
use super::mesh::{Mesh, Tf};
use core::f32::consts::{PI, TAU};

/// What a pet looks like. `wear` holds one accessory number per place (head, face, neck, back or hand), or -1.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Look {
    pub skin: u8,
    /// 0 baby, 1 teen, 2 grown up, 3 old
    pub stage: u8,
    pub sad: bool,
    pub wear: [i8; 4],
}
impl Default for Look {
    fn default() -> Look {
        Look { skin: 0, stage: 2, sad: false, wear: [-1; 4] }
    }
}
/// How the rig is bent at this moment.
#[derive(Clone, Copy)]
pub struct Pose {
    pub t: f32,
    pub breath: f32,
    /// 1 open, 0 closed
    pub eyes: f32,
    /// Each arm: forward, and out to the side. Left is 0.
    pub arm: [(f32, f32); 2],
    /// Each foot: lifted, and forward
    pub leg: [(f32, f32); 2],
    pub sit: bool,
    pub ears: f32,
    pub nod: f32,
    pub tilt: f32,
}
impl Pose {
    pub fn rest(t: f32, skin: u8) -> Pose {
        let blink = (t * 0.27 + skin as f32 * 0.4).fract() < 0.03;
        Pose {
            t, breath: (t * 2.1 + skin as f32).sin() * 0.012, eyes: if blink { 0.12 } else { 1.0 }, arm: [(0.0, 0.30); 2], leg: [(0.0, 0.0); 2], sit: false,
            ears: (t * 1.1 + skin as f32).sin() * 0.03, nod: 0.0, tilt: 0.0,
        }
    }
}

const GOLD: Col = rgb(0xF2B93B);
const RED: Col = rgb(0xDB3350);
const PINK: Col = rgb(0xF78FAE);
const CREAM: Col = rgb(0xFFF3E6);
const DARK: Col = rgb(0x33222E);

// ------------------------------------------------------------- shapes

/// Any smooth surface. `f` gives a point for u, v in 0..1. Light comes from the side away from `mid`.
fn surf(m: &mut Mesh, t: &Tf, nu: usize, nv: usize, mid: V3, col: &dyn Fn(f32, f32) -> Col, f: &dyn Fn(f32, f32) -> V3) {
    let e = 0.004;
    let pt = |i: usize, j: usize| {
        let (u, w) = (i as f32 / nu as f32, j as f32 / nv as f32);
        let p = f(u, w);
        // Just inside the edge, so a pointed end still has a direction.
        let (a, b) = (u.clamp(e, 1.0 - e), w.clamp(2.0 * e, 1.0 - 2.0 * e));
        let mut n = (f(a + e, b) - f(a - e, b)).cross(f(a, b + e) - f(a, b - e)).norm();
        if n.dot(p - mid) < 0.0 {
            n = -n;
        }
        (t.at(p), t.dir(n).norm())
    };
    let mut row: Vec<_> = (0..=nu).map(|i| pt(i, 0)).collect();
    for j in 1..=nv {
        let next: Vec<_> = (0..=nu).map(|i| pt(i, j)).collect();
        for i in 0..nu {
            let c = col((i as f32 + 0.5) / nu as f32, (j as f32 - 0.5) / nv as f32);
            let q = [row[i], row[i + 1], next[i + 1], next[i]].map(|(p, n)| m.vert(p, n, c));
            m.v.extend([q[0], q[1], q[2], q[0], q[2], q[3]]);
        }
        row = next;
    }
}
fn plain(c: Col) -> impl Fn(f32, f32) -> Col {
    move |_, _| c
}
/// Smooth line through points.
fn curve(p: &[V3], u: f32) -> V3 {
    let n = p.len() - 1;
    let x = (u.clamp(0.0, 1.0) * n as f32).min(n as f32 - 1e-4);
    let (i, k) = (x as usize, x.fract());
    let at = |j: isize| p[j.clamp(0, n as isize) as usize];
    let (a, b, c, d) = (at(i as isize - 1), at(i as isize), at(i as isize + 1), at(i as isize + 2));
    (b * 2.0 + (c - a) * k + (a * 2.0 - b * 5.0 + c * 4.0 - d) * (k * k) + (b * 3.0 - a - c * 3.0 + d) * (k * k * k)) * 0.5
}
/// Something turned on a wheel: pairs of radius and height.
fn lathe(m: &mut Mesh, t: &Tf, prof: &[(f32, f32)], nu: usize, nv: usize, col: &dyn Fn(f32, f32) -> Col) {
    let pts: Vec<V3> = prof.iter().map(|(r, y)| v(*r, *y, 0.0)).collect();
    let mid = v(0.0, prof.iter().map(|p| p.1).sum::<f32>() / prof.len() as f32, 0.0);
    surf(m, t, nu, nv, mid, col, &|u, w| {
        let q = curve(&pts, w);
        let (s, c) = (u * TAU).sin_cos();
        v(q.x.max(0.0) * c, q.y, q.x.max(0.0) * s)
    });
}
/// A round tube along a path. `r` may change along the way.
fn tube(m: &mut Mesh, t: &Tf, n: usize, r: &dyn Fn(f32) -> f32, col: Col, f: &dyn Fn(f32) -> V3) {
    const K: usize = 8;
    let ring = |i: usize| {
        let u = i as f32 / n as f32;
        let p = f(u);
        let d = (f(u + 0.002) - f(u - 0.002)).norm();
        let x = d.cross(if d.z.abs() < 0.9 { v(0.0, 0.0, 1.0) } else { v(0.0, 1.0, 0.0) }).norm();
        let y = d.cross(x);
        let k = r(u);
        core::array::from_fn::<_, { K + 1 }, _>(|j| {
            let (s, c) = (j as f32 / K as f32 * TAU).sin_cos();
            let o = x * c + y * s;
            (t.at(p + o * k), t.dir(o).norm())
        })
    };
    let mut a = ring(0);
    for i in 1..=n {
        let b = ring(i);
        for j in 0..K {
            let q = [a[j], a[j + 1], b[j + 1], b[j]].map(|(p, n)| m.vert(p, n, col));
            m.v.extend([q[0], q[1], q[2], q[0], q[2], q[3]]);
        }
        a = b;
    }
}
fn hoop(m: &mut Mesh, t: &Tf, c: V3, rx: f32, rz: f32, r: f32, col: Col) {
    tube(m, t, 30, &|_| r, col, &|u| c + v((u * TAU).cos() * rx, 0.0, (u * TAU).sin() * rz));
}
fn heart_line(u: f32) -> (f32, f32) {
    let a = u * TAU;
    (a.sin().powi(3) * 0.95, (13.0 * a.cos() - 5.0 * (2.0 * a).cos() - 2.0 * (3.0 * a).cos() - (4.0 * a).cos()) / 17.0 + 0.12)
}
/// A star with soft points.
fn star_line(u: f32) -> (f32, f32) {
    let a = u * TAU;
    let k = 0.72 + 0.28 * (a * 5.0).cos() + 0.05 * (a * 10.0).cos();
    (a.sin() * k, a.cos() * k)
}
/// A puffy flat shape (a heart or a star) that faces -z.
fn puff(m: &mut Mesh, t: &Tf, c: V3, s: f32, deep: f32, line: &dyn Fn(f32) -> (f32, f32), n: usize, col: Col) {
    for k in [-1.0f32, 1.0] {
        surf(m, t, n, 5, c, &plain(col), &|u, w| {
            let (x, y) = line(u);
            let r = (w * PI * 0.5).sin();
            c + v(x * s * r, y * s * r, k * deep * (w * PI * 0.5).cos())
        });
    }
}
/// Two loops, two tails and a knot, facing -z.
fn ribbon(m: &mut Mesh, t: &Tf, c: V3, s: f32, tails: bool, col: Col) {
    let dark = mix(col, rgb(0x3A0A1C), 0.22);
    for k in [-1.0f32, 1.0] {
        surf(m, t, 14, 8, c + v(k * s * 0.55, 0.0, 0.0), &|u, _| if (u * 14.0) as i32 % 7 == 3 { dark } else { col }, &|u, w| {
            let a = u * TAU;
            let l = (w * PI).sin().powf(0.75);
            let open = 0.16 + 0.44 * w * (1.25 - w * 0.5);
            c + v(k * s * (0.06 + w * 0.98), a.sin() * s * open * (0.35 + l * 0.65), a.cos() * s * 0.24 * (0.25 + l * 0.75))
        });
        if tails {
            surf(m, t, 10, 5, c + v(0.0, -s * 0.5, s * 0.5), &plain(dark), &|u, w| {
                let a = u * TAU;
                let wide = s * (0.10 + w * 0.15);
                c + v(k * s * (0.10 + w * 0.42) + a.cos() * wide, -s * (0.05 + w * 0.72) + a.cos() * k * s * 0.05 * w, a.sin() * s * 0.055 + s * 0.02)
            });
        }
    }
    m.egg(t, c + v(0.0, 0.0, -s * 0.10), v(s * 0.20, s * 0.22, s * 0.20), 12, 0.0, mix(col, CREAM, 0.14));
}
fn flower(m: &mut Mesh, t: &Tf, c: V3, face: V3, s: f32, col: Col, mid: Col) {
    let d = face.norm();
    let x = d.cross(v(0.0, 1.0, 0.01)).norm();
    let y = d.cross(x);
    for i in 0..5 {
        let (a, b) = (i as f32 / 5.0 * TAU).sin_cos();
        m.egg(t, c + (x * b + y * a) * (s * 0.62), v(s * 0.48, s * 0.48, s * 0.48) * 0.95, 8, 0.0, col);
    }
    m.egg(t, c + d * (s * 0.42), v(s * 0.36, s * 0.36, s * 0.36), 8, 0.0, mid);
}

// ------------------------------------------------------------- the pet

/// The soft outline of a pet: a big head and a round body melted into one shape. Heights are in pet space.
struct Skin {
    head: (f32, f32, f32),
    body: (f32, f32, f32),
    neck: f32,
    w: Tf,
    h: Tf,
    breath: f32,
}
const DEEP: f32 = 0.888;
fn dome(y: f32, (mid, tall, wide): (f32, f32, f32), e: f32) -> f32 {
    let t = ((y - mid) / tall).abs();
    if t >= 1.0 { 0.0 } else { wide * (1.0 - t.powf(e)).powf(1.0 / e) }
}
impl Skin {
    fn r(&self, y: f32) -> f32 {
        let (a, b) = (dome(y, self.head, 2.0), dome(y, self.body, 2.25) * (1.0 + self.breath));
        let k = 0.24;
        a.max(b) + (k - (a - b).abs()).max(0.0).powi(2) / (4.0 * k)
    }
    /// A point of the surface, `turn` from the front, pushed out by `lift`.
    fn at(&self, turn: f32, y: f32, lift: f32) -> (V3, V3) {
        let (s, c) = turn.sin_cos();
        let (lo, hi) = (self.body.0 - self.body.1, self.head.0 + self.head.1);
        let r = if y <= lo || y >= hi { 0.0 } else { self.r(y) };
        let q = y.clamp(lo + 0.004, hi - 0.004);
        let slope = ((self.r(q + 0.003) - self.r(q - 0.003)) / 0.006).clamp(-12.0, 12.0);
        let n = v(s, -slope, -c / DEEP).norm();
        let p = v(s * r, y, -c * r * DEEP) + n * lift;
        // The neck is soft: what is above it follows the head.
        let k = ((y - self.neck + 0.05) / 0.26).clamp(0.0, 1.0);
        let k = k * k * (3.0 - 2.0 * k);
        (self.w.at(p) * (1.0 - k) + self.h.at(p) * k, (self.w.dir(n).norm() * (1.0 - k) + self.h.dir(n).norm() * k).norm())
    }
    fn draw(&self, m: &mut Mesh, col: Col) {
        let (nu, nv) = (36, 26);
        let (lo, hi) = (self.body.0 - self.body.1, self.head.0 + self.head.1);
        net(m, nu, nv, &|u, k| {
            let (p, n) = self.at(u * TAU, lo + (hi - lo) * (0.5 - 0.5 * (k * PI).cos()), 0.0);
            (p, n, col)
        });
    }
    /// A soft-edged patch of another colour on the skin. `thin` makes its lower end pointed.
    #[allow(clippy::too_many_arguments)]
    fn patch(&self, m: &mut Mesh, (turn, y): (f32, f32), (rx, ry): (f32, f32), tilt: f32, thin: f32, col: Col, edge: Col, soft: f32) {
        let r = self.r(y).max(0.1);
        let (s, c) = tilt.sin_cos();
        let big = rx.max(ry) > 0.2;
        let (nu, nv) = if big { (36, 8) } else { (14, 3) };
        net(m, nu, nv, &|u, k| {
            let (b, a) = (u * TAU).sin_cos();
            let px = a * rx * k * (1.0 + thin * b);
            let py = b * ry * k;
            let (x, yy) = (px * c - py * s, px * s + py * c);
            let (p, n) = self.at(turn + x / r, y + yy, 0.003 + 0.006 * (1.0 - k * k));
            (p, n, mix(col, edge, ((k - 1.0 + soft) / soft).clamp(0.0, 1.0)))
        });
    }
}
/// A sheet with its own colour at every corner.
fn net(m: &mut Mesh, nu: usize, nv: usize, f: &dyn Fn(f32, f32) -> (V3, V3, Col)) {
    let line = |j: usize| (0..=nu).map(|i| f(i as f32 / nu as f32, j as f32 / nv as f32)).collect::<Vec<_>>();
    let mut a = line(0);
    for j in 1..=nv {
        let b = line(j);
        for i in 0..nu {
            let q = [a[i], a[i + 1], b[i + 1], b[i]].map(|(p, n, c)| m.vert(p, n, c));
            m.v.extend([q[0], q[1], q[2], q[0], q[2], q[3]]);
        }
        a = b;
    }
}
/// The head is modelled around a smaller one; this is how much larger it really is. The same for the neck.
const HEAD: f32 = 1.27;
const NECK: f32 = 1.34;

pub fn build(m: &mut Mesh, at: &Tf, look: &Look, p: &Pose, twin: bool) {
    // 2 is our little one in the Hangout: a bunny's ears and a kitten's stripes and tail.
    let (bunny, both) = (look.skin != 1, look.skin == 2);
    let (mut fur, mut belly, mut deep) = if bunny { (rgb(0xFB8E9B), rgb(0xFEDCCB), rgb(0xF0708A)) } else { (rgb(0xFACB9A), rgb(0xFDE6CE), rgb(0xF0994A)) };
    if both {
        (fur, belly, deep) = (rgb(0xFBB09A), rgb(0xFFEBDC), rgb(0xEE8256));
    }
    if look.stage == 3 {
        (fur, belly, deep) = (mix(fur, CREAM, 0.14), mix(belly, CREAM, 0.3), mix(deep, CREAM, 0.15));
    }
    if look.sad {
        let cold = rgb(0xB4BEE4);
        (fur, belly, deep) = (mix(fur, cold, 0.30), mix(belly, cold, 0.25), mix(deep, cold, 0.30));
    }
    // A baby is mostly head. The body grows first, then the whole pet.
    let (size, tall, wide) = [(0.80, 0.72, 0.93), (0.91, 0.90, 0.96), (1.0, 1.0, 1.0), (1.04, 1.02, 1.0)][look.stage.min(3) as usize];
    let w = at.then(&Tf::new(V3::default(), 0.0, 0.0, 0.0).scaled(size));
    let neck = 0.655 * tall;
    let b = p.breath;
    let nod = p.nod - if look.sad { 0.10 } else { 0.0 };
    let h = w.then(&Tf::new(v(0.0, neck + b, 0.0), 0.0, nod, p.tilt)).then(&Tf::new(v(0.0, -neck, 0.0), 0.0, 0.0, 0.0));
    let mid = neck + 0.285;
    let skin = Skin { head: (mid, 0.480, 0.592), body: (0.405 * tall, 0.375 * tall, 0.580 * wide), neck, w, h, breath: b };
    skin.draw(m, fur);
    skin.patch(m, (0.0, 0.350 * tall), (0.375 * wide, 0.285 * tall), 0.0, 0.0, belly, fur, if bunny { 0.14 } else { 0.42 });
    // Everything on the head hangs on this.
    let hh = h.then(&Tf::new(v(0.0, mid - 0.96 * HEAD, 0.0), 0.0, 0.0, 0.0).scaled(HEAD)).squash(1.055, 1.045);
    let blush = rgb(if bunny { 0xF4647F } else { 0xF7948F });
    for k in [-1.0f32, 1.0] {
        skin.patch(m, (k * 0.66, mid - 0.115), (0.118, 0.080), 0.0, 0.0, mix(fur, blush, 0.85), fur, 0.75);
        for d in [-0.022, 0.022] {
            skin.patch(m, (k * 0.66 + d, mid - 0.108), (0.0055, 0.018), -0.25, 0.0, mix(blush, rgb(0xE84A66), 0.5), blush, 0.3);
        }
        if !bunny || both {
            for (y, l) in [(0.115, 0.135), (0.0, 0.115)] {
                skin.patch(m, (k * 1.27, mid + y), (0.034, l), k * 1.45, -0.45, deep, mix(fur, deep, 0.7), 0.3);
            }
            for (y, l) in [(0.34, 0.11), (0.22, 0.09)] {
                skin.patch(m, (k * 1.36, y * tall), (0.034, l), k * 1.5, -0.45, mix(deep, fur, 0.25), fur, 0.4);
            }
        }
    }
    if !bunny || both {
        for (x, l) in [(-0.30f32, 0.075), (0.0, 0.105), (0.30, 0.075)] {
            skin.patch(m, (x, mid + 0.345 - x.abs() * 0.10), (0.046, l), -x * 0.35, 0.45, deep, mix(fur, deep, 0.7), 0.3);
        }
    }
    face(m, &hh, look, p);
    ears(m, &hh, look, p, [fur, belly]);
    if look.stage == 3 {
        silver(m, &hh, look);
    }
    if bunny && !both {
        m.egg(&w, v(0.0, 0.30 * tall, 0.50 * wide), v(0.15, 0.15, 0.13), 14, 0.0, belly);
    } else {
        let wag = (p.t * if look.sad { 0.8 } else { 2.4 }).sin() * 0.16;
        let pts = [v(0.0, 0.20 * tall, 0.42 * wide), v(wag * 0.2, 0.24, 0.62), v(wag * 0.7, 0.40, 0.76), v(wag, 0.66, 0.76)];
        tube(m, &w, 12, &|u| 0.090 - u * 0.010, fur, &|u| curve(&pts, u));
        m.egg(&w, pts[3], v(0.086, 0.105, 0.086), 12, 0.0, deep);
    }
    let holds = matches!(look.wear[3], 8 | 20 | 21 | 27);
    let mut hand = w;
    for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
        let (mut fwd, mut side) = p.arm[i];
        // A busy hand keeps what it holds up, unless the arm is already doing something bigger.
        if holds && i == 1 && side < 1.2 {
            (fwd, side) = (fwd - 0.75, side.max(0.52));
        }
        let a = w.then(&Tf::new(v(k * 0.500 * wide, 0.60 * tall, -0.17), 0.0, fwd, k * side));
        m.egg(&a, v(0.0, -0.135, 0.0), v(0.130, 0.190, 0.135), 16, 0.0, fur);
        if i == 1 {
            hand = Tf { p: a.at(v(0.0, -0.27, -0.06)), ..w }.scaled(1.2);
        }
        let (lift, go) = p.leg[i];
        if p.sit {
            let sway = (p.t * 1.7 + k).sin() * 0.05;
            m.egg(&w, v(k * 0.25, 0.14 + sway, -0.50), v(0.145, 0.14, 0.18), 14, 0.0, fur);
            m.egg(&w, v(k * 0.25, 0.155 + sway, -0.655), v(0.10, 0.10, 0.045), 12, 0.0, belly);
        } else {
            m.egg(&w, v(k * 0.235, 0.085 + lift, -0.17 - go), v(0.165, 0.10, 0.215), 14, 0.0, fur);
        }
    }
    // Things for the neck and the back hang on the soft neck, whatever the age.
    let low = neck - 0.70 * NECK;
    let n = w.then(&Tf::new(v(0.0, low, 0.0), 0.0, 0.0, 0.0).scaled(NECK));
    if twin && look.wear[2] < 0 {
        // When both of you picked the same pet, your partner's wears a blue scarf.
        scarf(m, &n, rgb(0x5FA0E6), rgb(0x3C78BE));
    }
    head_wear(m, &hh, look.wear[0], bunny);
    face_wear(m, &hh, look.wear[1]);
    neck_wear(m, &n, look.wear[2]);
    back_wear(m, &n, &hand, look.wear[3], -low / NECK, p);
}

fn face(m: &mut Mesh, h: &Tf, look: &Look, p: &Pose) {
    let ink = rgb(0x6A241E);
    let open = if look.sad { p.eyes * 0.86 } else { p.eyes };
    let big = if look.stage == 0 { 1.16 } else { 1.0 };
    for k in [-1.0f32, 1.0] {
        let e = v(k * 0.182, 0.985, -0.336);
        if open < 0.3 {
            // Closed: a small happy arch.
            tube(m, h, 8, &|u| 0.014 * (1.0 - (u * 2.0 - 1.0).abs().powi(4) * 0.5), ink, &|u| e + v((u - 0.5) * 0.14, 0.036 * (u * PI).sin() - 0.012, -0.044 + 0.02 * (u * 2.0 - 1.0).powi(2) + (u - 0.5) * k * 0.050));
        } else {
            m.egg(h, e, v(0.096 * big, 0.101 * big * open, 0.053), 18, 0.0, rgb(0x2E1410));
            m.egg(h, e + v(0.0, -0.038 * big * open, -0.015), v(0.071 * big, 0.056 * big * open, 0.042), 12, 0.0, rgb(0x7A3A1C));
            m.glow = 0.55;
            m.egg(h, e + v(-0.028, 0.040, -0.043), v(0.032 * big, 0.034 * big, 0.013), 10, 0.0, rgb(0xFFFFFF));
            m.egg(h, e + v(0.030, -0.040, -0.040), v(0.013, 0.014, 0.008), 7, 0.0, rgb(0xFFDDB8));
            m.glow = 0.0;
        }
        // Half of the mouth: a smile, or the other way round.
        let (a, c) = if look.sad { (-0.020, 0.022) } else { (0.0, -0.026) };
        tube(m, h, 7, &|_| 0.0095, ink, &|u| v(k * u * 0.072, 0.882 + a + c * (u * PI).sin(), -0.392 + u * u * 0.020));
        if look.sad {
            tube(m, h, 6, &|u| 0.011 * (1.0 - (u * 2.0 - 1.0).powi(2) * 0.4), mix(ink, rgb(0xFFFFFF), 0.15), &|u| v(k * (0.12 + u * 0.13), 1.150 - u * 0.055 + 0.012 * (u * PI).sin(), -0.352 + u * 0.055));
        }
    }
    if look.stage == 1 && !look.sad {
        // A teen laughs.
        m.egg(h, v(0.0, 0.846, -0.380), v(0.046, 0.042, 0.022), 12, 0.0, rgb(0x8E2A32));
        m.egg(h, v(0.0, 0.828, -0.391), v(0.031, 0.021, 0.018), 10, 0.0, rgb(0xF77E8C));
    }
    if look.sad {
        m.glow = 0.25;
        m.egg(h, v(0.235, 0.880 - (p.t * 0.35).fract() * 0.05, -0.338), v(0.022, 0.032, 0.018), 10, 0.0, rgb(0x9FD4FF));
        m.glow = 0.0;
    }
    m.egg(h, v(0.0, 0.918, -0.390), v(0.031, 0.022, 0.019), 12, 0.0, rgb(0xEE5E72));
}

/// An old pet has silver brows, a curl on its head and soft whiskers.
fn silver(m: &mut Mesh, h: &Tf, look: &Look) {
    let c = rgb(0xF6F1F3);
    for k in [-1.0f32, 1.0] {
        tube(m, h, 7, &|u| 0.027 * (1.0 - (u * 2.0 - 1.0).powi(2) * 0.55), c, &|u| v(k * (0.105 + u * 0.15), 1.122 - u * 0.018 + 0.018 * (u * PI).sin(), -0.355 + u * 0.058));
        for (i, (y, l)) in [(0.90, 0.056), (0.855, 0.072), (0.81, 0.058)].into_iter().enumerate() {
            let t = h.then(&Tf::new(v(k * (0.375 - i as f32 * 0.012), y, -0.17), 0.0, 0.0, k * (1.25 - i as f32 * 0.25)));
            m.egg(&t, v(0.0, -l * 0.5, 0.0), v(0.034, l, 0.045), 10, 0.0, c);
        }
    }
    if look.wear[0] < 0 || look.wear[0] == 11 {
        for (x, y, r, a) in [(-0.085, 1.320, 0.085, 1.25f32), (-0.010, 1.345, 0.105, 0.95), (0.070, 1.330, 0.095, 0.65), (0.120, 1.300, 0.070, 0.2)] {
            let t = h.then(&Tf::new(v(x, y, -0.07), 0.0, 0.25, a));
            m.egg(&t, V3::default(), v(r * 0.62, r, r * 0.80), 12, 0.0, c);
        }
    }
}

fn ears(m: &mut Mesh, h: &Tf, look: &Look, p: &Pose, [fur, belly]: [Col; 2]) {
    for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
        // Our little one has one ear that will not stand up yet.
        let droop = if look.sad { 1.0 } else if look.skin == 2 && i == 1 { 0.62 } else { 0.0 };
        if look.skin != 1 {
            let wide = match look.wear[0] {
                2 | 3 | 10 | 28 | 29 => 0.11,
                1 => 0.03,
                _ => 0.0,
            };
            let e = h.then(&Tf::new(v(k * (0.158 + wide), 1.250 - wide * 0.5 - droop * 0.04, 0.02), 0.0, 0.06 - p.ears * if i == 0 { 1.0 } else { 0.8 }, -k * (0.17 + wide * 2.4 + droop * 1.55)));
            m.egg(&e, v(0.0, 0.140, 0.0), v(0.142, 0.222, 0.092), 20, 0.0, fur);
            m.egg(&e, v(0.0, 0.135, -0.046), v(0.090, 0.156, 0.060), 16, 0.0, belly);
        } else {
            let e = h.then(&Tf::new(v(k * 0.262, 1.165, 0.0), 0.0, -p.ears * 0.4, -k * (0.44 + droop * 0.65)));
            lathe(m, &Tf { ..e }.squash(1.0, 0.60), &[(0.175, -0.03), (0.150, 0.07), (0.098, 0.165), (0.045, 0.222), (0.0, 0.238)], 18, 8, &plain(fur));
            lathe(m, &e.then(&Tf::new(v(0.0, 0.005, -0.072), 0.0, 0.16, 0.0)).squash(1.0, 0.45), &[(0.120, -0.02), (0.096, 0.07), (0.050, 0.145), (0.0, 0.180)], 14, 6, &plain(rgb(0xF79C96)));
        }
    }
}

// ------------------------------------------------------------- things to wear

/// Every accessory the wardrobe offers: its number and its place (0 head, 1 face, 2 neck, 3 back or hand).
/// The numbers go to the partner's phone, so they never change meaning.
#[cfg(test)]
pub const ITEMS: [(i8, usize); 27] = [
    (1, 0), (9, 0), (13, 0), (14, 0), (10, 0), (28, 0), (29, 0), (11, 0), (3, 0), (2, 0), (15, 1), (5, 1), (24, 1), (4, 1), (7, 2), (6, 2), (26, 2), (18, 2), (30, 2),
    (19, 3), (31, 3), (32, 3), (20, 3), (27, 3), (21, 3), (8, 3), (33, 3),
];

fn head_wear(m: &mut Mesh, h: &Tf, id: i8, bunny: bool) {
    // A little to the side and leaning, like a hat on a cartoon.
    let top = h.then(&Tf::new(v(0.0, 1.30, 0.0), 0.0, 0.10, 0.0));
    match id {
        1 => {
            let r = if bunny { 0.165 } else { 0.18 };
            let t = h.then(&Tf::new(v(0.0, 1.305, -0.05), 0.0, -0.10, 0.0));
            surf(m, &t, 40, 6, v(0.0, 0.1, 0.0), &|_, w| if w < 0.2 { mix(GOLD, rgb(0xFFE08A), 0.5) } else { GOLD }, &|u, w| {
                let peak = (0.5 + 0.5 * (u * TAU * 5.0).cos()).powf(1.5);
                let (s, c) = (u * TAU).sin_cos();
                let (y, q) = (w * (0.115 + 0.12 * peak), r * (1.0 + w * 0.16));
                v(s * q, y, -c * q)
            });
            hoop(m, &t, v(0.0, 0.012, 0.0), r + 0.004, r + 0.004, 0.022, rgb(0xFFD36A));
            for i in 0..5 {
                let a = i as f32 / 5.0 * TAU;
                let d = v(a.sin(), 0.0, -a.cos());
                m.egg(&t, d * (r * 1.17) + v(0.0, 0.25, 0.0), v(0.028, 0.028, 0.028), 9, 0.0, rgb(0xFFE9B0));
                if i == 0 {
                    puff(m, &t, d * (r + 0.02) + v(0.0, 0.075, 0.0), 0.045, 0.03, &heart_line, 20, RED);
                } else {
                    m.egg(&t, d * (r + 0.012) + v(0.0, 0.075, 0.0), v(0.024, 0.024, 0.024), 9, 0.0, [rgb(0x7FC8F8), RED][i % 2]);
                }
            }
        }
        9 => {
            let cols = [PINK, CREAM, rgb(0xE8506E), rgb(0xF9C74F), rgb(0xC9A2F2)];
            let at = |a: f32| v(a.sin() * 0.335, 1.215 + a.cos() * 0.045, -a.cos() * 0.30);
            tube(m, h, 30, &|_| 0.020, rgb(0x5E9C58), &|u| at(u * TAU));
            for i in 0..13 {
                let a = i as f32 / 13.0 * TAU;
                let c = at(a);
                let out = v(a.sin(), 0.55, -a.cos());
                if i % 2 == 0 || i == 12 {
                    flower(m, h, c + out.norm() * 0.02, out, if i == 0 { 0.082 } else { 0.062 }, cols[i / 2 % 5], if i / 2 % 5 == 3 { CREAM } else { rgb(0xFFD15C) });
                } else {
                    for k in [-1.0, 1.0] {
                        m.egg(h, c + v(a.cos() * k * 0.035, 0.02, a.sin() * k * 0.035), v(0.036, 0.018, 0.030), 8, 0.0, rgb(0x79B86A));
                    }
                }
            }
        }
        13 => {
            // Headphones with little cat ears.
            let c = rgb(0xF4A3BE);
            tube(m, h, 22, &|_| 0.036, CREAM, &|u| {
                let a = (u - 0.5) * 2.95;
                v(a.sin() * 0.475, 0.96 + a.cos() * 0.455, 0.03)
            });
            for k in [-1.0f32, 1.0] {
                let e = h.then(&Tf::new(v(k * 0.435, 0.95, 0.03), 0.0, 0.0, -k * PI / 2.0));
                lathe(m, &e, &[(0.0, 0.085), (0.11, 0.080), (0.145, 0.045), (0.15, 0.0), (0.135, -0.03)], 24, 8, &plain(c));
                lathe(m, &e, &[(0.0, 0.10), (0.05, 0.098), (0.075, 0.082)], 18, 3, &plain(CREAM));
                hoop(m, &e, v(0.0, -0.02, 0.0), 0.125, 0.125, 0.036, rgb(0x6B4A5E));
                let a = 0.50 * k;
                let q = h.then(&Tf::new(v(a.sin() * 0.50, 0.965 + a.cos() * 0.47, 0.03), 0.0, 0.0, -a * 0.9));
                if !bunny {
                    continue;
                }
                lathe(m, &q.squash(1.0, 0.5), &[(0.085, 0.0), (0.07, 0.06), (0.03, 0.125), (0.0, 0.138)], 14, 5, &plain(c));
            }
        }
        14 => ribbon(m, &h.then(&Tf::new(v(if bunny { 0.0 } else { 0.25 }, if bunny { 1.335 } else { 1.30 }, -0.13), if bunny { 0.0 } else { 0.35 }, 0.22, if bunny { 0.0 } else { -0.38 })), v(0.0, 0.03, 0.0), 0.20, true, RED),
        10 => {
            let (a, b) = (rgb(0xD9536F), rgb(0xF6C9CF));
            let t = h.then(&Tf::new(v(0.0, 1.13, 0.03), 0.0, 0.12, 0.0));
            let rib = move |u: f32, w: f32| if (w * 7.0) as i32 == 3 { b } else if (u * 30.0) as i32 % 2 == 0 { a } else { mix(a, rgb(0x6B1830), 0.16) };
            lathe(m, &t, &[(0.365, 0.03), (0.345, 0.13), (0.27, 0.245), (0.14, 0.32), (0.0, 0.345)], 30, 9, &rib);
            lathe(m, &t, &[(0.375, 0.10), (0.405, 0.075), (0.41, 0.03), (0.395, -0.015), (0.36, -0.02)], 30, 6, &|u, _| if (u * 30.0) as i32 % 2 == 0 { b } else { mix(b, a, 0.25) });
            m.egg(&t, v(0.0, 0.385, 0.0), v(0.095, 0.09, 0.095), 14, 0.07, CREAM);
        }
        28 => {
            // A wizard hat with a bent tip and stars.
            let c = rgb(0x5B3FA6);
            let t = h.then(&Tf::new(v(0.0, 1.235, 0.02), 0.0, 0.14, 0.0));
            lathe(m, &t, &[(0.20, 0.05), (0.33, 0.012), (0.43, 0.005), (0.445, -0.008), (0.42, -0.022), (0.20, -0.01)], 30, 8, &plain(mix(c, rgb(0x2E1C66), 0.25)));
            let at = |w: f32| v(w * w * 0.17, w * 0.56 - w.powi(4) * 0.06, w * w * 0.10);
            let wide = |w: f32| 0.275 * (1.0 - w).powf(0.85) + 0.012;
            surf(m, &t, 26, 12, v(0.0, 0.2, 0.0), &plain(c), &|u, w| at(w) + v((u * TAU).cos() * wide(w), 0.0, (u * TAU).sin() * wide(w)));
            hoop(m, &t, v(0.0, 0.035, 0.0), 0.262, 0.262, 0.026, GOLD);
            for (a, w, s) in [(0.15f32, 0.30f32, 0.050), (-0.65, 0.20, 0.034), (0.85, 0.22, 0.036), (-0.25, 0.60, 0.030)] {
                let d = v(a.sin(), 0.35, -a.cos());
                let q = t.then(&Tf::new(at(w) + v(d.x, 0.0, d.z) * (wide(w) + 0.008), a, 0.42, 0.0));
                m.glow = 0.12;
                puff(m, &q, V3::default(), s, 0.018, &star_line, 25, rgb(0xFFD766));
                m.glow = 0.0;
            }
            m.egg(&t, at(1.0), v(0.035, 0.035, 0.035), 10, 0.0, GOLD);
        }
        29 => {
            // A strawberry, worn as a hat.
            let t = h.then(&Tf::new(v(0.0, 1.12, 0.02), 0.0, 0.10, 0.0));
            lathe(m, &t, &[(0.385, 0.0), (0.395, 0.06), (0.36, 0.17), (0.26, 0.275), (0.12, 0.325), (0.0, 0.33)], 28, 10, &plain(rgb(0xE8364F)));
            for i in 0..26 {
                let (a, w) = (i as f32 * 2.4, 0.10 + 0.72 * (i as f32 / 26.0));
                let q = curve(&[v(0.398, 0.05, 0.0), v(0.36, 0.17, 0.0), v(0.26, 0.275, 0.0), v(0.12, 0.325, 0.0)], w);
                m.egg(&t, v(a.sin() * q.x, q.y, a.cos() * q.x), v(0.013, 0.018, 0.013), 6, 0.0, rgb(0xFFE08A));
            }
            for i in 0..7 {
                let a = i as f32 / 7.0 * TAU;
                surf(m, &t, 6, 5, v(0.0, 0.0, 0.0), &plain(rgb(0x62A852)), &|u, w| {
                    let side = (u - 0.5) * 0.15 * (w * PI).sin().max(0.0).powf(0.7);
                    let r = w * 0.215;
                    v(a.sin() * r + a.cos() * side, 0.345 - w * w * 0.060 + 0.012 * (w * 6.0).sin(), a.cos() * r - a.sin() * side)
                });
            }
            tube(m, &t, 6, &|u| 0.024 + u * 0.008, rgb(0x4E8C44), &|u| v(u * u * 0.05, 0.33 + u * 0.10, 0.0));
        }
        11 => {
            m.glow = 0.45;
            let y = if bunny { 1.50 } else { 1.52 };
            hoop(m, &h.then(&Tf::new(v(0.0, y, 0.02), 0.0, -0.16, 0.0)), V3::default(), 0.25, 0.25, 0.030, rgb(0xFFDE7A));
            m.glow = 0.0;
        }
        3 => {
            let c = rgb(0x3D78C9);
            let t = h.then(&Tf::new(v(0.0, 1.135, 0.01), 0.0, 0.05, 0.0));
            lathe(m, &t, &[(0.375, 0.0), (0.365, 0.10), (0.29, 0.20), (0.15, 0.255), (0.0, 0.265)], 24, 9, &|u, _| if ((u * 24.0) as i32) % 4 == 0 { mix(c, rgb(0x1D3F78), 0.2) } else { c });
            surf(m, &t, 18, 6, v(0.0, -0.5, 0.0), &plain(rgb(0xF3F0F7)), &|u, w| {
                let a = (u - 0.5) * 2.1;
                let r = 0.36 + w * 0.22 * (a * 1.45).cos().max(0.0).powf(0.6);
                v(a.sin() * r, 0.035 - w * 0.045 - a.sin().powi(2) * 0.03, -a.cos() * r)
            });
            puff(m, &t.then(&Tf::new(v(0.0, 0.118, -0.372), 0.0, 0.34, 0.0)), V3::default(), 0.070, 0.045, &heart_line, 24, rgb(0xFFFFFF));
            m.egg(&t, v(0.0, 0.268, 0.0), v(0.032, 0.018, 0.032), 10, 0.0, rgb(0xF3F0F7));
        }
        2 => {
            let c = rgb(0x3B2E44);
            let t = top.then(&Tf::new(v(0.0, -0.045, -0.02), 0.0, 0.0, -0.10));
            lathe(m, &t, &[(0.15, 0.03), (0.25, 0.012), (0.315, 0.03), (0.325, 0.022), (0.30, -0.004), (0.15, -0.01)], 28, 8, &plain(c));
            lathe(m, &t, &[(0.195, 0.0), (0.185, 0.10), (0.195, 0.24), (0.212, 0.33), (0.205, 0.348), (0.10, 0.350), (0.0, 0.350)], 28, 14, &plain(mix(c, CREAM, 0.05)));
            lathe(m, &t, &[(0.198, 0.02), (0.199, 0.05), (0.196, 0.09)], 28, 3, &plain(RED));
            ribbon(m, &t, v(0.10, 0.055, -0.185), 0.075, false, RED);
        }
        _ => {}
    }
}

/// Glasses sit on the two eyes: one frame for each, turned with the roundness of the face.
fn face_wear(m: &mut Mesh, h: &Tf, id: i8) {
    let (line, size, r, col): (&dyn Fn(f32) -> (f32, f32), f32, f32, Col) = match id {
        15 => (&|u| ((u * TAU).sin(), (u * TAU).cos()), 0.128, 0.0145, rgb(0xB9783A)),
        5 => (&heart_line, 0.150, 0.0175, rgb(0xE23A5E)),
        24 => (&star_line, 0.172, 0.0170, rgb(0xF2B93B)),
        4 => (&|u| {
            let (s, c) = (u * TAU).sin_cos();
            let k = |x: f32| x.signum() * x.abs().powf(0.72);
            (k(s) * 1.05, k(c) * 0.78 + 0.05)
        }, 0.135, 0.017, rgb(0x8A2D48)),
        _ => return,
    };
    for k in [-1.0f32, 1.0] {
        let t = h.then(&Tf::new(v(k * 0.192, 0.988, -0.402), k * 0.40, 0.0, 0.0));
        tube(m, &t, 40, &|_| r, col, &|u| {
            let (x, y) = line(u);
            v(x * size, y * size, 0.0)
        });
        if id == 4 {
            surf(m, &t, 30, 4, v(0.0, 0.0, 0.4), &|u, w| if w > 0.35 && (u * 30.0) as i32 % 30 >= 25 { rgb(0x8E7C98) } else { rgb(0x241A28) }, &|u, w| {
                let (x, y) = line(u);
                v(x * size * w, y * size * w, -0.024 * (1.0 - w * w))
            });
        }
        // The arm goes back along the head and disappears by the ear.
        tube(m, h, 8, &|_| r * 0.85, col, &|u| curve(&[v(k * 0.312, 1.0, -0.350), v(k * 0.395, 1.005, -0.24), v(k * 0.445, 1.01, -0.06), v(k * 0.44, 1.0, 0.06)], u));
    }
    tube(m, h, 6, &|_| r * 0.95, col, &|u| v((u - 0.5) * 0.15, 1.005 + 0.018 * (u * PI).sin(), -0.432 - 0.008 * (u * PI).sin()));
}

fn scarf(m: &mut Mesh, w: &Tf, col: Col, dark: Col) {
    let y = 0.705;
    surf(m, w, 40, 10, v(0.0, y, 0.0), &|u, _| if (u * 40.0) as i32 % 8 < 2 { dark } else { col }, &|u, k| {
        let (a, b) = (u * TAU, k * TAU);
        let (rx, rz) = (0.335, 0.300);
        let o = b.cos() * 0.095;
        v(a.sin() * (rx + o), y + b.sin() * 0.078 + 0.012 * (a * 3.0).sin(), -a.cos() * (rz + o))
    });
    let knot = v(0.16, y - 0.02, -0.345);
    m.egg(w, knot, v(0.085, 0.075, 0.07), 14, 0.0, col);
    let t = w.then(&Tf::new(knot, 0.0, -0.16, 0.10));
    surf(m, &t, 12, 8, v(0.0, -0.15, 0.3), &|_, k| if (k * 8.0) as i32 % 3 == 1 { dark } else { col }, &|u, k| {
        let a = u * TAU;
        v(a.cos() * (0.058 + k * 0.028), -k * 0.27, a.sin() * 0.026 - 0.015)
    });
    for i in 0..5 {
        let x = (i as f32 - 2.0) * 0.032;
        m.rod(&t, v(x, -0.26, -0.015), v(x * 1.1, -0.315, -0.015), 0.012, 0.010, 6, dark);
    }
}

fn neck_wear(m: &mut Mesh, w: &Tf, id: i8) {
    let y = 0.70;
    let (rx, rz) = (0.385, 0.345);
    let front = -rz - 0.035;
    match id {
        7 => scarf(m, w, rgb(0xD8405C), rgb(0xF6D9DC)),
        6 => ribbon(m, w, v(0.0, y - 0.015, front - 0.02), 0.155, false, RED),
        26 => {
            // Pearls with a small heart.
            for i in 0..26 {
                let a = (i as f32 + 0.5) / 26.0 * TAU;
                let dip = (a.cos().max(0.0)).powi(2) * 0.055;
                m.egg(w, v(a.sin() * (rx - 0.005), y - 0.005 - dip, -a.cos() * (rz + 0.012)), v(0.034, 0.034, 0.034), 10, 0.0, rgb(0xFFF6F0));
            }
            puff(m, w, v(0.0, y - 0.125, front - 0.008), 0.062, 0.035, &heart_line, 26, RED);
        }
        18 => {
            hoop(m, w, v(0.0, y, 0.0), rx - 0.012, rz - 0.005, 0.034, rgb(0xC93350));
            let c = v(0.0, y - 0.075, front - 0.025);
            m.egg(w, c, v(0.072, 0.072, 0.068), 16, 0.0, GOLD);
            hoop(m, w, c, 0.072, 0.070, 0.010, rgb(0xC98A1E));
            m.egg(w, c + v(0.0, -0.028, -0.055), v(0.016, 0.020, 0.014), 8, 0.0, DARK);
        }
        30 => {
            // A bandana: a band and a soft triangle with dots.
            let c = rgb(0x3E8FC9);
            hoop(m, w, v(0.0, y + 0.005, 0.0), rx - 0.01, rz - 0.005, 0.030, c);
            let at = |x: f32, k: f32| {
                let drop = k * 0.25;
                let half = 0.27 * (1.0 - k).powf(0.8);
                let px = x * half;
                let bulge = (1.0 - (px / 0.42).powi(2)).max(0.0).sqrt();
                v(px, y - 0.01 - drop, -(rz * bulge + 0.052 + k * 0.030 * (1.0 - k)) + (px * px) * 0.2)
            };
            surf(m, w, 16, 10, v(0.0, y, 0.2), &plain(c), &|u, k| at(u * 2.0 - 1.0, k));
            for (x, k) in [(-0.6, 0.15), (0.0, 0.18), (0.6, 0.15), (-0.45, 0.45), (0.45, 0.45), (0.0, 0.62)] {
                m.egg(w, at(x, k) + v(0.0, 0.0, -0.002), v(0.019, 0.019, 0.008), 9, 0.0, CREAM);
            }
        }
        _ => {}
    }
}

fn wing(m: &mut Mesh, t: &Tf, k: f32, feathers: &[(f32, f32, f32)], col: Col, tip: Col) {
    // Each feather is a long soft drop: angle, length, width.
    for (i, &(a, l, r)) in feathers.iter().enumerate() {
        let d = v(a.cos() * k, a.sin(), 0.0);
        let s = v(-d.y, d.x, 0.0);
        let z = 0.02 * i as f32;
        surf(m, t, 12, 8, d * (l * 0.5) + v(0.0, 0.0, z), &|_, w| mix(col, tip, w * w), &|u, w| {
            let q = (u * TAU).sin_cos();
            let fat = (w * PI).sin().max(0.0).powf(0.55) * (0.55 + 0.45 * w);
            d * (w * l) + s * (q.0 * r * fat) + v(0.0, 0.0, z + q.1 * 0.035 * fat)
        });
    }
}

fn back_wear(m: &mut Mesh, w: &Tf, hand: &Tf, id: i8, floor: f32, p: &Pose) {
    let back = w.then(&Tf::new(v(0.0, 0.60, 0.335), 0.0, 0.0, 0.0));
    match id {
        19 => {
            let (a, b) = (rgb(0xC9284A), rgb(0xF0B95A));
            let y = 0.735;
            let wave = |u: f32, k: f32| (u * 17.0 + p.t * 2.0).sin() * 0.024 * k;
            surf(m, w, 34, 12, v(0.0, 0.45, 0.0), &|_, k| if k > 0.90 { b } else { a }, &|u, k| {
                let q = (u - 0.5) * 2.0 * (1.95 - 0.10 * k);
                let r = 0.330 + 0.055 + k * (0.17 + 0.02 * (q * 6.0).cos()) + wave(u, k);
                v(q.sin() * r * 1.06, y + 0.015 - k * (y - floor - 0.045) + 0.05 * k * (q * 0.5).sin().powi(2), q.cos() * r)
            });
            // A soft collar and a heart clasp.
            tube(m, w, 30, &|u| 0.034 * (u * PI).sin().max(0.35), mix(a, CREAM, 0.16), &|u| {
                let q = (u - 0.5) * 5.5;
                v(q.sin() * 0.372, y + 0.012, q.cos() * 0.335)
            });
            puff(m, w, v(0.0, y - 0.02, -0.375), 0.055, 0.034, &heart_line, 24, b);
        }
        31 => {
            let flap = (p.t * 2.6).sin() * 0.16;
            for k in [-1.0f32, 1.0] {
                let t = back.then(&Tf::new(v(k * 0.07, 0.10, 0.04), k * (0.38 + flap), 0.0, 0.0));
                wing(m, &t, k, &[(0.95, 0.52, 0.105), (0.62, 0.60, 0.105), (0.28, 0.56, 0.10), (-0.08, 0.46, 0.09), (-0.46, 0.34, 0.075)], rgb(0xFFF9F4), rgb(0xFBD9E2));
                m.egg(&t, v(k * 0.06, 0.03, 0.0), v(0.095, 0.11, 0.07), 14, 0.0, rgb(0xFFF9F4));
            }
        }
        32 => {
            let flap = (p.t * 4.2).sin() * 0.30;
            for k in [-1.0f32, 1.0] {
                let t = back.then(&Tf::new(v(k * 0.03, 0.10, 0.05), k * (0.30 + flap), 0.0, 0.0));
                for (c, rx, ry, a, b) in [(v(k * 0.34, 0.22, 0.0), 0.30, 0.25, rgb(0x8E6BE8), rgb(0xF6A9D4)), (v(k * 0.25, -0.16, 0.01), 0.21, 0.18, rgb(0xE56BB0), rgb(0xFFD0E4))] {
                    surf(m, &t, 26, 6, c + v(0.0, 0.0, if c.y > 0.0 { 0.0 } else { 0.0 }), &|_, q| if q > 0.80 { rgb(0x4B2A7A) } else { mix(b, a, q) }, &|u, q| {
                        let a = u * TAU;
                        let lobe = 1.0 + 0.10 * (a * 2.0 + k * 0.8).cos();
                        c + v(a.cos() * rx * lobe * q, a.sin() * ry * lobe * q + a.cos() * k * 0.07 * q, -0.016 * (1.0 - q * q))
                    });
                    m.egg(&t, c + v(k * rx * 0.58, ry * 0.45, 0.0), v(0.030, 0.030, 0.024), 9, 0.0, CREAM);
                }
            }
            m.egg(&back, v(0.0, 0.10, 0.06), v(0.035, 0.17, 0.035), 12, 0.0, rgb(0x4B2A7A));
        }
        20 => {
            let sway = (p.t * 1.3).sin() * 0.05;
            let c = v(0.12 + sway, 0.98, 0.06);
            tube(m, hand, 14, &|_| 0.0075, CREAM, &|u| curve(&[V3::default(), v(0.05, 0.26, 0.02), v(0.07 + sway * 0.5, 0.52, 0.05), c - v(0.0, 0.27, 0.0)], u));
            puff(m, hand, c, 0.265, 0.155, &heart_line, 34, rgb(0xEE3F62));
            m.egg(hand, c - v(0.0, 0.255, 0.0), v(0.026, 0.022, 0.026), 9, 0.0, rgb(0xC22746));
            m.glow = 0.5;
            m.egg(hand, c + v(-0.125, 0.125, -0.105), v(0.036, 0.022, 0.012), 9, 0.0, rgb(0xFFD3DC));
            m.glow = 0.0;
        }
        27 => {
            // A small bouquet in paper.
            let t = hand.then(&Tf::new(v(0.0, -0.03, -0.05), 0.0, -0.30, -0.10));
            lathe(m, &t, &[(0.030, -0.13), (0.040, -0.05), (0.085, 0.06), (0.150, 0.17), (0.155, 0.19)], 20, 8, &|u, _| if (u * 20.0) as i32 % 5 == 0 { rgb(0xF6BFCB) } else { CREAM });
            ribbon(m, &t, v(0.0, -0.015, -0.055), 0.07, true, RED);
            for (i, (x, z)) in [(0.0, -0.05), (-0.085, 0.01), (0.085, 0.01), (-0.045, 0.085), (0.05, 0.085), (0.0, 0.02)].into_iter().enumerate() {
                let c = v(x, 0.20 + if i == 5 { 0.055 } else { 0.0 }, z);
                let col = [RED, PINK, rgb(0xFBD5DC)][i % 3];
                m.egg(&t, c, v(0.060, 0.056, 0.060), 12, 0.0, col);
                // Two turns of petals make it a rose.
                tube(m, &t, 18, &|u| 0.010 + 0.008 * u, mix(col, rgb(0x7A1230), 0.16), &|u| {
                    let a = u * TAU * 1.8;
                    c + v(a.cos() * (0.012 + u * 0.040), 0.052 - u * 0.034, a.sin() * (0.012 + u * 0.040))
                });
            }
            for a in [0.4f32, 1.9, 3.4, 4.9] {
                m.egg(&t, v(a.cos() * 0.135, 0.185, a.sin() * 0.135), v(0.045, 0.018, 0.045), 8, 0.0, rgb(0x6BAA5E));
            }
        }
        21 => {
            let t = hand.then(&Tf::new(V3::default(), 0.0, -0.22, -0.16));
            m.rod(&t, v(0.0, -0.13, 0.0), v(0.0, 0.33, 0.0), 0.018, 0.016, 10, rgb(0xFFF1F4));
            m.egg(&t, v(0.0, -0.13, 0.0), v(0.028, 0.028, 0.028), 9, 0.0, GOLD);
            m.glow = 0.16;
            puff(m, &t, v(0.0, 0.43, 0.0), 0.145, 0.055, &star_line, 35, rgb(0xFFCF4D));
            m.glow = 0.0;
            ribbon(m, &t, v(0.0, 0.29, -0.015), 0.06, true, PINK);
        }
        8 => {
            // A small guitar held across the belly.
            let t = w.then(&Tf::new(v(0.02, floor + 0.25, -0.445), 0.0, 0.0, -1.02).scaled(0.86));
            let c = rgb(0xD98B45);
            let line = |u: f32| {
                let a = u * TAU;
                let y = -a.cos();
                (a.sin() * (0.80 + 0.20 * (y * 3.1).cos() - 0.10 * y), y * 1.12)
            };
            puff(m, &t, v(0.0, -0.06, 0.0), 0.185, 0.060, &line, 34, c);
            tube(m, &t, 34, &|_| 0.013, rgb(0x7A4320), &|u| {
                let (x, y) = line(u);
                v(x * 0.185, -0.06 + y * 0.185, 0.0)
            });
            m.egg(&t, v(0.0, -0.01, -0.055), v(0.056, 0.056, 0.010), 16, 0.0, rgb(0x4A2614));
            m.cube(&t, v(-0.055, -0.155, -0.072), v(0.055, -0.135, -0.05), rgb(0x5A2E18));
            m.cube(&t, v(-0.026, 0.05, -0.066), v(0.026, 0.43, -0.030), rgb(0x7A4320));
            m.cube(&t, v(-0.040, 0.43, -0.066), v(0.040, 0.53, -0.030), rgb(0x5A2E18));
            for i in 0..3 {
                let x = (i as f32 - 1.0) * 0.014;
                m.rod(&t, v(x, -0.145, -0.078), v(x, 0.46, -0.071), 0.0028, 0.0028, 4, CREAM);
                for k in [-1.0, 1.0] {
                    m.egg(&t, v(k * 0.053, 0.448 + i as f32 * 0.030, -0.048), v(0.015, 0.011, 0.011), 7, 0.0, CREAM);
                }
            }
            puff(m, &t, v(0.095, -0.125, -0.050), 0.030, 0.016, &heart_line, 18, RED);
        }
        33 => {
            // A little backpack with a heart pocket.
            let (c, d) = (rgb(0xF2A03D), rgb(0xC9722A));
            let t = back.then(&Tf::new(v(0.0, -0.08, 0.13), 0.0, 0.0, 0.0));
            surf(m, &t, 26, 14, V3::default(), &plain(c), &|u, w| {
                let (a, b) = (u * TAU, (w - 0.5) * PI);
                let k = |x: f32, e: f32| x.signum() * x.abs().powf(e);
                v(k(a.cos(), 0.6) * k(b.cos(), 0.5) * 0.245, k(b.sin(), 0.7) * 0.25, k(a.sin(), 0.6) * k(b.cos(), 0.5) * 0.135)
            });
            hoop(m, &t, v(0.0, 0.07, 0.0), 0.235, 0.128, 0.013, d);
            surf(m, &t, 20, 8, v(0.0, -0.09, 0.0), &plain(mix(c, CREAM, 0.2)), &|u, w| {
                let (a, b) = (u * TAU, (w - 0.5) * PI);
                v(a.cos() * b.cos().powf(0.5) * 0.155, -0.09 + b.sin() * 0.105, 0.105 + a.sin() * b.cos().powf(0.5) * 0.075)
            });
            puff(m, &t, v(0.0, -0.085, 0.172), 0.050, 0.025, &heart_line, 22, RED);
            tube(m, &t, 10, &|_| 0.016, d, &|u| v((u - 0.5) * 0.14, 0.235 + 0.06 * (u * PI).sin(), 0.0));
            for k in [-1.0f32, 1.0] {
                tube(m, w, 16, &|_| 0.027, d, &|u| {
                    curve(&[v(k * 0.17, 0.72, 0.28), v(k * 0.25, 0.80, 0.02), v(k * 0.265, 0.68, -0.262), v(k * 0.30, 0.48, -0.262), v(k * 0.38, 0.30, -0.02), v(k * 0.20, 0.25, 0.28)], u)
                });
            }
        }
        _ => {}
    }
}

/// Only the accessory, for its picture in the wardrobe.
pub fn item(m: &mut Mesh, id: i8) {
    let p = Pose::rest(1.0, 0);
    let w = Tf::ID;
    match id {
        1 | 2 | 3 | 9 | 10 | 11 | 13 | 14 | 28 | 29 => head_wear(m, &w, id, true),
        4 | 5 | 15 | 24 => face_wear(m, &w, id),
        6 | 7 | 18 | 26 | 30 => neck_wear(m, &w, id),
        _ => back_wear(m, &w, &w, id, 0.20, &p),
    }
}

// ------------------------------------------------------------- little animations

pub const IDLE: u8 = 0;
pub const HI: u8 = 1;
pub const HOP: u8 = 2;
pub const DANCE: u8 = 3;
pub const CUDDLE: u8 = 4;
pub const SPIN: u8 = 5;
pub const SLEEP: u8 = 6;

/// One or two pets side by side, the first one on the viewer's left. `who` is the one that moves, or -1 for both.
pub fn together(m: &mut Mesh, looks: &[Look], kind: u8, t: f32, who: i32) {
    m.v.clear();
    m.open = 1.0;
    for (i, l) in looks.iter().take(2).enumerate() {
        let side = if looks.len() > 1 { 1.0 - i as f32 * 2.0 } else { 0.0 };
        let kind = if who < 0 || who == i as i32 { kind } else { IDLE };
        // The second pet is a touch behind the beat, so they don't move like one.
        let (mut at, pose) = act(kind, (t - i as f32 * 0.12).max(0.0), side, l);
        at.p.x += side * 0.68;
        build(m, &at, l, &pose, false);
    }
}
/// How many pixels one unit gets in a picture of this size, and what is in its middle.
pub fn frame(pets: usize, w: f32, h: f32) -> (f32, V3) {
    let k = (w / if pets > 1 { 3.20 } else { 1.90 }).min(h / 2.16);
    (k, v(0.0, h / k * 0.5 - 0.10, 0.0))
}
/// The pets are seen from slightly above.
pub const TILT: f32 = 0.10;

/// Where the pet stands and how it is bent, `t` seconds into a movement. `side` is -1 or 1 for two pets and 0 for one.
pub fn act(kind: u8, t: f32, side: f32, look: &Look) -> (Tf, Pose) {
    let mut p = Pose::rest(t, look.skin);
    // Every movement starts and ends at rest.
    let on = |len: f32| ((t * 3.5).min((len - t) * 3.5)).clamp(0.0, 1.0);
    let (mut pos, mut yaw, mut roll) = (v(0.0, 0.0, 0.0), 0.0, 0.0);
    if look.sad {
        pos.x = (t * 34.0).sin() * 0.006;
        p.arm = [(-0.25, 0.10); 2];
        return (Tf::new(pos, 0.0, 0.0, 0.0), p);
    }
    match kind {
        HI => {
            let k = on(2.4);
            p.arm[0] = (-0.2 * k, 0.30 + k * (2.15 + (t * 11.0).sin() * 0.34));
            p.tilt = 0.10 * k;
            roll = 0.05 * k;
            p.ears = -0.10 * k * (t * 11.0).sin();
            p.eyes = if (1.2..1.9).contains(&t) { 0.1 } else { 1.0 };
        }
        HOP => {
            let k = on(1.8);
            let j = (t * 5.2).sin();
            pos.y = j.abs() * 0.24 * k;
            let squash = (1.0 - j.abs()) * 0.10 * k;
            p.breath -= squash * 0.4;
            p.arm = [(0.0, 0.3 + k * (1.3 + j * 0.3)); 2];
            p.leg = [(0.0, 0.0), (0.0, 0.0)];
            p.ears = (t * 5.2).cos() * 0.35 * k;
            p.eyes = if k > 0.5 { 0.1 } else { 1.0 };
        }
        DANCE => {
            let k = on(6.0);
            let b = t * 6.6;
            let s = b.sin();
            pos.x = s * 0.07 * k;
            pos.y = (b * 2.0).sin().abs() * 0.055 * k;
            roll = s * 0.15 * k;
            yaw = (b * 0.5).sin() * 0.45 * k + if side == 0.0 { 0.0 } else { side * 0.25 * k };
            p.tilt = -s * 0.12 * k;
            let up = (b * 0.25).sin() > 0.0;
            for i in 0..2 {
                let q = if i == 0 { s } else { -s };
                p.arm[i] = if up { (-0.3 * k, 0.3 + k * (1.75 + q * 0.5)) } else { (-k * (0.75 + q * 0.6), 0.3 + 0.25 * k) };
                p.leg[i] = ((q * 0.10 * k).max(0.0), 0.0);
            }
            p.ears = -s * 0.22 * k;
            p.eyes = if (b * 0.125).sin() > 0.3 { 0.1 } else { 1.0 };
        }
        CUDDLE => {
            let k = on(3.2);
            pos.x = -side * 0.20 * k;
            roll = -side * 0.13 * k;
            yaw = -side * 0.62 * k;
            p.arm = [(-1.1 * k, 0.3 - 0.1 * k); 2];
            p.tilt = -side * 0.12 * k;
            p.eyes = if k > 0.7 { 0.1 } else { 1.0 };
        }
        SPIN => {
            let k = (t / 1.5).clamp(0.0, 1.0);
            yaw = TAU * k * k * (3.0 - 2.0 * k);
            pos.y = (k * PI).sin() * 0.14;
            p.arm = [(0.0, 0.3 + (k * PI).sin() * 1.1); 2];
            p.ears = (k * PI).sin() * 0.25;
        }
        SLEEP => {
            p.eyes = 0.1;
            p.breath = (t * 1.3).sin() * 0.022;
            p.nod = -0.10;
            p.tilt = 0.14;
            p.sit = true;
            pos.y = 0.03;
            p.arm = [(-0.45, 0.16); 2];
        }
        _ => {
            p.tilt = (t * 0.8).sin() * 0.02;
        }
    }
    // The rig's arm 0 is at -x; roll leans the whole pet on its feet.
    (Tf::new(pos, yaw, 0.0, roll), p)
}
