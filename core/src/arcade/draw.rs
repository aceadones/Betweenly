//! Low-poly shapes, built as coloured triangles on the processor and sent to the graphics chip in one go.
//! No model files and no textures, so the games add almost nothing to the app's size.
use super::math::*;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct Vtx {
    pub p: [f32; 3],
    pub c: [u8; 4],
}

pub type Col = [f32; 3];
pub const fn rgb(h: u32) -> Col {
    [((h >> 16) & 255) as f32 / 255.0, ((h >> 8) & 255) as f32 / 255.0, (h & 255) as f32 / 255.0]
}
pub const RED: Col = rgb(0xD62448);
pub const ROSE: Col = rgb(0xF2728C);
pub const WINE: Col = rgb(0x5A1C38);
pub const GOLD: Col = rgb(0xF0B95A);
pub const CREAM: Col = rgb(0xF8E3D0);
pub const DARK: Col = rgb(0x2A1220);
pub const SNOW: Col = rgb(0xEFE8F6);
pub const FUR: Col = rgb(0xB9784F);
pub const FUR2: Col = rgb(0xF0C9A2);
pub fn mix(a: Col, b: Col, k: f32) -> Col {
    [lerp(a[0], b[0], k), lerp(a[1], b[1], k), lerp(a[2], b[2], k)]
}

/// Where a shape sits: turned by `yaw`, then leaned by `pitch` and `roll`, scaled by `s`, moved to `p`.
#[derive(Clone, Copy)]
pub struct At {
    p: V3,
    x: V3,
    y: V3,
    z: V3,
}
impl At {
    pub fn new(p: V3, yaw: f32) -> At {
        At::full(p, yaw, 0.0, 0.0, 1.0)
    }
    /// The model looks down -z, so its nose points along `dir(yaw)`.
    pub fn full(p: V3, yaw: f32, pitch: f32, roll: f32, s: f32) -> At {
        let (sy, cy) = yaw.sin_cos();
        let (sp, cp) = pitch.sin_cos();
        let (sr, cr) = roll.sin_cos();
        let r = |q: V3| {
            let a = v(q.x * cr - q.y * sr, q.x * sr + q.y * cr, q.z);
            let b = v(a.x, a.y * cp - a.z * sp, a.y * sp + a.z * cp);
            v(b.x * cy - b.z * sy, b.y, b.x * sy + b.z * cy) * s
        };
        At { p, x: r(v(1.0, 0.0, 0.0)), y: r(v(0.0, 1.0, 0.0)), z: r(v(0.0, 0.0, 1.0)) }
    }
    pub fn at(&self, q: V3) -> V3 {
        self.p + self.x * q.x + self.y * q.y + self.z * q.z
    }
}

pub struct Draw {
    pub solid: Vec<Vtx>,
    /// See-through shapes (shadows, glows). Drawn last.
    pub clear: Vec<Vtx>,
    ico: Vec<[V3; 3]>,
}

const LIGHT: V3 = v(0.42, 0.80, 0.43);

impl Default for Draw {
    fn default() -> Self {
        Self::new()
    }
}

impl Draw {
    pub fn new() -> Draw {
        let g = 1.618_034;
        let p: Vec<V3> = [
            (-1.0, g, 0.0), (1.0, g, 0.0), (-1.0, -g, 0.0), (1.0, -g, 0.0), (0.0, -1.0, g), (0.0, 1.0, g),
            (0.0, -1.0, -g), (0.0, 1.0, -g), (g, 0.0, -1.0), (g, 0.0, 1.0), (-g, 0.0, -1.0), (-g, 0.0, 1.0),
        ]
        .iter()
        .map(|&(x, y, z)| v(x, y, z).norm())
        .collect();
        let f: [[usize; 3]; 20] = [
            [0, 11, 5], [0, 5, 1], [0, 1, 7], [0, 7, 10], [0, 10, 11], [1, 5, 9], [5, 11, 4], [11, 10, 2], [10, 7, 6], [7, 1, 8],
            [3, 9, 4], [3, 4, 2], [3, 2, 6], [3, 6, 8], [3, 8, 9], [4, 9, 5], [2, 4, 11], [6, 2, 10], [8, 6, 7], [9, 8, 1],
        ];
        let mut ico = Vec::with_capacity(80);
        for t in f {
            let (a, b, c) = (p[t[0]], p[t[1]], p[t[2]]);
            let (ab, bc, ca) = ((a + b).norm(), (b + c).norm(), (c + a).norm());
            ico.extend([[a, ab, ca], [ab, b, bc], [ca, bc, c], [ab, bc, ca]]);
        }
        Draw { solid: Vec::with_capacity(24_000), clear: Vec::with_capacity(2_000), ico }
    }
    pub fn clear_all(&mut self) {
        self.solid.clear();
        self.clear.clear();
    }
    /// One flat-lit triangle. `mid` is a point inside the shape, so the light always falls on the outside.
    pub fn tri(&mut self, a: V3, b: V3, c: V3, mid: V3, col: Col) {
        let mut n = (b - a).cross(c - a).norm();
        if n.dot((a + b + c) * (1.0 / 3.0) - mid) < 0.0 {
            n = -n;
        }
        let k = 0.58 + 0.46 * n.dot(LIGHT).max(0.0) + 0.08 * n.y;
        let q = |x: f32, cool: f32| ((x * k + cool * (1.0 - k).max(0.0) * 0.18).clamp(0.0, 1.0) * 255.0) as u8;
        let c4 = [q(col[0], 0.35), q(col[1], 0.12), q(col[2], 0.5), 255];
        for p in [a, b, c] {
            self.solid.push(Vtx { p: [p.x, p.y, p.z], c: c4 });
        }
    }
    pub fn quad(&mut self, a: V3, b: V3, c: V3, d: V3, mid: V3, col: Col) {
        self.tri(a, b, c, mid, col);
        self.tri(a, c, d, mid, col);
    }
    pub fn boxy(&mut self, at: &At, c: V3, h: V3, col: Col) {
        let q = |x: f32, y: f32, z: f32| at.at(c + v(h.x * x, h.y * y, h.z * z));
        let m = at.at(c);
        for s in [-1.0, 1.0] {
            self.quad(q(s, -1.0, -1.0), q(s, 1.0, -1.0), q(s, 1.0, 1.0), q(s, -1.0, 1.0), m, col);
            self.quad(q(-1.0, s, -1.0), q(1.0, s, -1.0), q(1.0, s, 1.0), q(-1.0, s, 1.0), m, col);
            self.quad(q(-1.0, -1.0, s), q(1.0, -1.0, s), q(1.0, 1.0, s), q(-1.0, 1.0, s), m, col);
        }
    }
    pub fn ball(&mut self, at: &At, c: V3, r: V3, col: Col) {
        let m = at.at(c);
        for i in 0..self.ico.len() {
            let t = self.ico[i];
            let q = |p: V3| at.at(c + v(p.x * r.x, p.y * r.y, p.z * r.z));
            self.tri(q(t[0]), q(t[1]), q(t[2]), m, col);
        }
    }
    /// A drum or cone. Its axis is y, or x when `side` is set (wheels).
    pub fn drum(&mut self, at: &At, c: V3, r0: f32, r1: f32, h: f32, n: usize, side: bool, col: Col) {
        let m = at.at(c);
        let q = |a: f32, r: f32, y: f32| {
            let (s, k) = a.sin_cos();
            at.at(c + if side { v(y, s * r, k * r) } else { v(k * r, y, s * r) })
        };
        let step = core::f32::consts::TAU / n as f32;
        for i in 0..n {
            let (a, b) = (i as f32 * step, (i + 1) as f32 * step);
            self.quad(q(a, r0, -h), q(b, r0, -h), q(b, r1, h), q(a, r1, h), m, col);
            self.tri(q(0.0, 0.0, h), q(a, r1, h), q(b, r1, h), m, col);
            self.tri(q(0.0, 0.0, -h), q(a, r0, -h), q(b, r0, -h), m, col);
        }
    }
    /// A chunky heart that faces the viewer (z), `s` tall-ish and `d` deep.
    pub fn heart(&mut self, at: &At, c: V3, s: f32, d: f32, col: Col) {
        const N: usize = 18;
        let pt = |i: usize, k: f32, z: f32| {
            let t = i as f32 / N as f32 * core::f32::consts::TAU;
            let x = t.sin().powi(3) * 16.0 / 17.0;
            let y = (13.0 * t.cos() - 5.0 * (2.0 * t).cos() - 2.0 * (3.0 * t).cos() - (4.0 * t).cos()) / 17.0;
            at.at(c + v(x * s * k, y * s * k, z))
        };
        let m = at.at(c);
        for i in 0..N {
            let j = i + 1;
            self.quad(pt(i, 1.0, -d * 0.4), pt(j, 1.0, -d * 0.4), pt(j, 1.0, d * 0.4), pt(i, 1.0, d * 0.4), m, col);
            for z in [-1.0, 1.0] {
                self.quad(pt(i, 1.0, z * d * 0.4), pt(j, 1.0, z * d * 0.4), pt(j, 0.7, z * d), pt(i, 0.7, z * d), m, col);
                self.tri(pt(i, 0.7, z * d), pt(j, 0.7, z * d), at.at(c + v(0.0, 0.0, z * d)), m, col);
            }
        }
    }
    /// A soft round shadow or glow lying on the ground.
    pub fn blob(&mut self, p: V3, r: f32, col: Col, alpha: f32) {
        let q = |x: f32| (x * 255.0) as u8;
        let mid = [q(col[0]), q(col[1]), q(col[2]), q(alpha)];
        let edge = [mid[0], mid[1], mid[2], 0];
        for i in 0..14 {
            let a = i as f32 / 14.0 * core::f32::consts::TAU;
            let b = (i + 1) as f32 / 14.0 * core::f32::consts::TAU;
            self.clear.push(Vtx { p: [p.x, p.y, p.z], c: mid });
            self.clear.push(Vtx { p: [p.x + a.cos() * r, p.y, p.z + a.sin() * r], c: edge });
            self.clear.push(Vtx { p: [p.x + b.cos() * r, p.y, p.z + b.sin() * r], c: edge });
        }
    }
    pub fn shadow(&mut self, p: V3, r: f32) {
        self.blob(p, r, rgb(0x14060E), 0.55);
    }
    /// The little bear every game uses. `coat` is the scarf colour, so you can tell the two apart.
    pub fn bear(&mut self, at: &At, coat: Col, wave: f32) {
        self.ball(at, v(0.0, 0.42, 0.0), v(0.40, 0.42, 0.36), FUR);
        self.ball(at, v(0.0, 0.40, -0.17), v(0.27, 0.30, 0.24), FUR2);
        self.drum(at, v(0.0, 0.80, 0.0), 0.36, 0.30, 0.09, 10, false, coat);
        self.ball(at, v(0.0, 1.14, 0.0), v(0.42, 0.38, 0.38), FUR);
        self.ball(at, v(0.0, 1.05, -0.32), v(0.17, 0.13, 0.12), FUR2);
        self.ball(at, v(0.0, 1.11, -0.43), v(0.06, 0.045, 0.04), DARK);
        for s in [-1.0, 1.0] {
            self.ball(at, v(s * 0.31, 1.45, 0.0), v(0.15, 0.15, 0.09), FUR);
            self.boxy(at, v(s * 0.16, 1.20, -0.36), v(0.035, 0.05, 0.03), DARK);
            self.ball(at, v(s * 0.42, 0.52 + wave * 0.24, -0.08), v(0.13, 0.22, 0.13), FUR);
            self.ball(at, v(s * 0.22, 0.09, -0.08 + wave * s * 0.12), v(0.16, 0.12, 0.2), FUR);
        }
    }
}
