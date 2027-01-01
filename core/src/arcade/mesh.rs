//! Shapes for the Hangout. Unlike [super::draw] the light is worked out on the graphics chip, because the sun moves.
use super::draw::Col;
use super::math::*;

/// `c.a` below 128 is how open the spot is (0 dark corner, 127 open air), above 128 how much it glows by itself.
/// `n.w` is how far the wind may bend it.
#[repr(C)]
#[derive(Clone, Copy)]
pub struct Vx {
    pub p: [f32; 3],
    pub c: [u8; 4],
    pub n: [i8; 4],
}

/// A place and a turn for a shape made of parts.
#[derive(Clone, Copy)]
pub struct Tf {
    pub p: V3,
    pub(super) x: V3,
    pub(super) y: V3,
    pub(super) z: V3,
}
impl Default for Tf {
    fn default() -> Tf {
        Tf::ID
    }
}
impl Tf {
    pub const ID: Tf = Tf { p: v(0.0, 0.0, 0.0), x: v(1.0, 0.0, 0.0), y: v(0.0, 1.0, 0.0), z: v(0.0, 0.0, 1.0) };
    /// The model looks down -z. Positive pitch leans it back.
    pub fn new(p: V3, yaw: f32, pitch: f32, roll: f32) -> Tf {
        let (sy, cy) = yaw.sin_cos();
        let (sp, cp) = pitch.sin_cos();
        let (sr, cr) = roll.sin_cos();
        let r = |q: V3| {
            let a = v(q.x * cr - q.y * sr, q.x * sr + q.y * cr, q.z);
            let b = v(a.x, a.y * cp - a.z * sp, a.y * sp + a.z * cp);
            v(b.x * cy - b.z * sy, b.y, b.x * sy + b.z * cy)
        };
        Tf { p, x: r(v(1.0, 0.0, 0.0)), y: r(v(0.0, 1.0, 0.0)), z: r(v(0.0, 0.0, 1.0)) }
    }
    pub fn scaled(mut self, k: f32) -> Tf {
        (self.x, self.y, self.z) = (self.x * k, self.y * k, self.z * k);
        self
    }
    /// Flatter from side to side or from front to back.
    pub fn squash(mut self, x: f32, z: f32) -> Tf {
        (self.x, self.z) = (self.x * x, self.z * z);
        self
    }
    pub fn dir(&self, q: V3) -> V3 {
        self.x * q.x + self.y * q.y + self.z * q.z
    }
    pub fn at(&self, q: V3) -> V3 {
        self.p + self.dir(q)
    }
    pub fn then(&self, o: &Tf) -> Tf {
        Tf { p: self.at(o.p), x: self.dir(o.x), y: self.dir(o.y), z: self.dir(o.z) }
    }
}

#[derive(Default)]
pub struct Mesh {
    pub v: Vec<Vx>,
    pub open: f32,
    pub glow: f32,
    pub sway: f32,
}
impl Mesh {
    pub fn new() -> Mesh {
        Mesh { v: Vec::new(), open: 1.0, glow: 0.0, sway: 0.0 }
    }
    pub fn vert(&self, p: V3, n: V3, col: Col) -> Vx {
        let q = |x: f32| (x.clamp(0.0, 1.0) * 255.0) as u8;
        let s = |x: f32| (x.clamp(-1.0, 1.0) * 127.0) as i8;
        let a = if self.glow > 0.0 { 128 + (self.glow.min(1.0) * 127.0) as u8 } else { (self.open.clamp(0.0, 1.0) * 127.0) as u8 };
        Vx { p: [p.x, p.y, p.z], c: [q(col[0]), q(col[1]), q(col[2]), a], n: [s(n.x), s(n.y), s(n.z), s(self.sway)] }
    }
    pub fn tri(&mut self, a: V3, b: V3, c: V3, n: V3, col: Col) {
        for p in [a, b, c] {
            let q = self.vert(p, n, col);
            self.v.push(q);
        }
    }
    pub fn quad(&mut self, a: V3, b: V3, c: V3, d: V3, n: V3, col: Col) {
        self.tri(a, b, c, n, col);
        self.tri(a, c, d, n, col);
    }
    /// A box from corner to corner, turned by `t`.
    pub fn cube(&mut self, t: &Tf, a: V3, b: V3, col: Col) {
        let q = |x: bool, y: bool, z: bool| t.at(v(if x { b.x } else { a.x }, if y { b.y } else { a.y }, if z { b.z } else { a.z }));
        let (f, o) = (false, true);
        for s in [f, o] {
            let k = if s { 1.0 } else { -1.0 };
            self.quad(q(s, f, f), q(s, o, f), q(s, o, o), q(s, f, o), t.dir(v(k, 0.0, 0.0)), col);
            self.quad(q(f, s, f), q(o, s, f), q(o, s, o), q(f, s, o), t.dir(v(0.0, k, 0.0)), col);
            self.quad(q(f, f, s), q(o, f, s), q(o, o, s), q(f, o, s), t.dir(v(0.0, 0.0, k)), col);
        }
    }
    /// A smooth egg shape. `lump` roughens it, for leaves and clouds.
    pub fn egg(&mut self, t: &Tf, c: V3, r: V3, n: usize, lump: f32, col: Col) {
        let m = (n * 2 / 3).max(4);
        let ring = |j: usize, out: &mut Vec<Vx>| {
            let (sb, cb) = (j as f32 / m as f32 * core::f32::consts::PI).sin_cos();
            out.clear();
            out.extend((0..n).map(|i| {
                let (sa, ca) = (i as f32 / n as f32 * core::f32::consts::TAU).sin_cos();
                let d = v(sb * ca, cb, sb * sa);
                let k = if lump == 0.0 { 1.0 } else { 1.0 + lump * ((d.x * 5.1 + c.x * 3.0).sin() * (d.y * 4.3 + c.y).sin() + (d.z * 5.7 + c.z * 2.0).sin() * 0.6) };
                self.vert(t.at(c + v(d.x * r.x, d.y * r.y, d.z * r.z) * k), t.dir(v(d.x / r.x, d.y / r.y, d.z / r.z)).norm(), col)
            }));
        };
        let (mut a, mut b, mut out) = (Vec::with_capacity(n), Vec::with_capacity(n), Vec::with_capacity(n * m * 6));
        ring(0, &mut a);
        for j in 0..m {
            ring(j + 1, &mut b);
            for i in 0..n {
                let o = (i + 1) % n;
                if j > 0 {
                    out.extend([a[i], a[o], b[o]]);
                }
                if j < m - 1 {
                    out.extend([a[i], b[o], b[i]]);
                }
            }
            core::mem::swap(&mut a, &mut b);
        }
        self.v.extend(out);
    }
    /// A round bar from `a` to `b`, thick `r0` at the start and `r1` at the end.
    pub fn rod(&mut self, t: &Tf, a: V3, b: V3, r0: f32, r1: f32, n: usize, col: Col) {
        let (a, b) = (t.at(a), t.at(b));
        let d = (b - a).norm();
        let x = d.cross(if d.y.abs() > 0.9 { v(1.0, 0.0, 0.0) } else { v(0.0, 1.0, 0.0) }).norm();
        let z = d.cross(x);
        let ring = |i: usize| {
            let (s, c) = (i as f32 / n as f32 * core::f32::consts::TAU).sin_cos();
            x * c + z * s
        };
        for i in 0..n {
            let (p, q) = (ring(i), ring(i + 1));
            let e = [(a + p * r0, p), (a + q * r0, q), (b + q * r1, q), (b + p * r1, p)].map(|(w, n)| self.vert(w, n, col));
            self.v.extend([e[0], e[1], e[2], e[0], e[2], e[3]]);
            self.tri(a, a + p * r0, a + q * r0, -d, col);
            self.tri(b, b + p * r1, b + q * r1, d, col);
        }
    }
    /// A flat coloured shape without light, for petals, rain and glows. `a` is how solid it is.
    pub fn flat(&mut self, p: [V3; 3], col: Col, a: [f32; 3]) {
        for i in 0..3 {
            let mut q = self.vert(p[i], v(0.0, 1.0, 0.0), col);
            q.c[3] = (a[i].clamp(0.0, 1.0) * 255.0) as u8;
            self.v.push(q);
        }
    }
}
