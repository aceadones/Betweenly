//! Draws the pets without the graphics chip: straight into a picture with a clear background. Small, the same on every
//! phone, and it costs nothing while the pet stands still, because then nobody calls it.
use super::math::*;
use super::mesh::Mesh;
use super::pet::{self, Look};

/// Pictures are worked out at twice the size in each direction and averaged, for smooth edges.
const FINE: usize = 2;

#[derive(Default)]
pub struct Soft {
    mesh: Mesh,
    depth: Vec<f32>,
    /// colour and glow, and the direction the surface faces
    col: Vec<[u8; 4]>,
    norm: Vec<[i8; 4]>,
}

impl Soft {
    /// One or two pets, doing `act`, `t` seconds in. `out` is RGBA with the colours already multiplied by alpha.
    pub fn pets(&mut self, out: &mut [u8], w: usize, h: usize, looks: &[Look], act: u8, t: f32) {
        pet::together(&mut self.mesh, looks, act, t, -1);
        let (k, mid) = pet::frame(looks.len(), w as f32, h as f32);
        self.view(out, w, h, k, mid, pet::TILT, 0.0);
    }
    /// One accessory by itself, as large as fits.
    pub fn item(&mut self, out: &mut [u8], w: usize, h: usize, id: i8) {
        self.mesh.v.clear();
        self.mesh.open = 1.0;
        pet::item(&mut self.mesh, id);
        // Things worn on the back are shown from behind.
        let (tilt, turn) = if matches!(id, 19 | 31 | 32 | 33) { (0.12, core::f32::consts::PI - 0.35) } else if matches!(id, 4 | 5 | 15 | 24) { (0.0, 0.0) } else { (0.24, 0.22) };
        let (mut lo, mut hi) = (v(9.0, 9.0, 9.0), v(-9.0, -9.0, -9.0));
        for q in &self.mesh.v {
            let p = eye(v(q.p[0], q.p[1], q.p[2]), tilt, turn);
            lo = v(lo.x.min(p.x), lo.y.min(p.y), lo.z.min(p.z));
            hi = v(hi.x.max(p.x), hi.y.max(p.y), hi.z.max(p.z));
        }
        let size = hi - lo;
        let k = (w as f32 / (size.x * 1.08).max(0.01)).min(h as f32 / (size.y * 1.08).max(0.01));
        self.view(out, w, h, k, (lo + hi) * 0.5, tilt, turn);
    }
    fn view(&mut self, out: &mut [u8], w: usize, h: usize, k: f32, mid: V3, tilt: f32, turn: f32) {
        let (ww, hh) = (w * FINE, h * FINE);
        if out.len() < w * h * 4 || w == 0 || h == 0 || w > 2048 || h > 2048 {
            return;
        }
        self.depth.clear();
        self.depth.resize(ww * hh, f32::MAX);
        self.col.resize(ww * hh, [0; 4]);
        self.norm.resize(ww * hh, [0; 4]);
        let k = k * FINE as f32;
        let (cx, cy) = (ww as f32 * 0.5, hh as f32 * 0.5);
        for tri in self.mesh.v.chunks_exact(3) {
            let p = [0, 1, 2].map(|i| {
                let e = eye(v(tri[i].p[0], tri[i].p[1], tri[i].p[2]), tilt, turn) - mid;
                // A little perspective: nearer parts are slightly larger.
                let s = k / (1.0 + e.z * 0.10);
                v(cx + e.x * s, cy - e.y * s, e.z)
            });
            let area = (p[1].x - p[0].x) * (p[2].y - p[0].y) - (p[2].x - p[0].x) * (p[1].y - p[0].y);
            if area.abs() < 1e-3 {
                continue;
            }
            let min = |f: fn(&V3) -> f32| f(&p[0]).min(f(&p[1])).min(f(&p[2]));
            let max = |f: fn(&V3) -> f32| f(&p[0]).max(f(&p[1])).max(f(&p[2]));
            let (x0, x1) = ((min(|q| q.x) - 0.5).ceil().max(0.0) as usize, (max(|q| q.x) - 0.5).floor().min(ww as f32 - 1.0));
            let (y0, y1) = ((min(|q| q.y) - 0.5).ceil().max(0.0) as usize, (max(|q| q.y) - 0.5).floor().min(hh as f32 - 1.0));
            if x1 < x0 as f32 || y1 < y0 as f32 {
                continue;
            }
            let flat = tri[0].c == tri[1].c && tri[0].c == tri[2].c;
            let inv = 1.0 / area;
            let n = [0, 1, 2].map(|i| eye(v(tri[i].n[0] as f32, tri[i].n[1] as f32, tri[i].n[2] as f32), tilt, turn));
            // Weights of corners 1 and 2 grow evenly along a row.
            let (ax, ay) = ((p[2].y - p[0].y) * inv, -(p[2].x - p[0].x) * inv);
            let (bx, by) = (-(p[1].y - p[0].y) * inv, (p[1].x - p[0].x) * inv);
            for y in y0..=y1 as usize {
                let dy = y as f32 + 0.5 - p[0].y;
                let dx = x0 as f32 + 0.5 - p[0].x;
                let (mut a, mut b) = (dx * ax + dy * ay, dx * bx + dy * by);
                let mut inside = false;
                for x in x0..=x1 as usize {
                    if a >= 0.0 && b >= 0.0 && a + b <= 1.0 {
                        inside = true;
                        let z = p[0].z + (p[1].z - p[0].z) * a + (p[2].z - p[0].z) * b;
                        let i = y * ww + x;
                        if z < self.depth[i] {
                            self.depth[i] = z;
                            let c = 1.0 - a - b;
                            self.col[i] = if flat { tri[0].c } else { core::array::from_fn(|j| (tri[0].c[j] as f32 * c + tri[1].c[j] as f32 * a + tri[2].c[j] as f32 * b) as u8) };
                            let q = n[0] + (n[1] - n[0]) * a + (n[2] - n[0]) * b;
                            self.norm[i] = [q.x as i8, q.y as i8, q.z as i8, 0];
                        }
                    } else if inside {
                        break;
                    }
                    a += ax;
                    b += bx;
                }
            }
        }
        // Only what can be seen gets light. Neighbouring samples of the same smooth surface share one calculation.
        for y in 0..h {
            for x in 0..w {
                let at = [0, 1, ww, ww + 1].map(|k| y * FINE * ww + x * FINE + k);
                let on = at.map(|i| self.depth[i] != f32::MAX);
                let o = &mut out[(y * w + x) * 4..][..4];
                let n = on.iter().filter(|b| **b).count();
                if n == 0 {
                    o.fill(0);
                    continue;
                }
                let (c, q) = (self.col[at[0]], self.norm[at[0]]);
                let same = n == 4
                    && at[1..].iter().all(|&i| {
                        (0..4).all(|j| self.col[i][j].abs_diff(c[j]) < 6) && (0..3).all(|j| (self.norm[i][j] as i32 - q[j] as i32).abs() < 9)
                    });
                let mut sum = [0.0f32; 3];
                if same {
                    sum = light(c, self.norm[at[3]]).map(|l| l * 4.0);
                } else {
                    for k in 0..4 {
                        if on[k] {
                            let l = light(self.col[at[k]], self.norm[at[k]]);
                            (0..3).for_each(|j| sum[j] += l[j]);
                        }
                    }
                }
                let a = n as f32 * 0.25;
                for j in 0..3 {
                    o[j] = ((sum[j] / n as f32).sqrt().min(1.0) * a * 255.0 + 0.5) as u8;
                }
                o[3] = (a * 255.0 + 0.5) as u8;
            }
        }
    }
}
/// Warm light from the upper left, a soft sky and a bright rim. `pet_gl` does the same on the graphics chip.
#[inline]
fn light(c: [u8; 4], q: [i8; 4]) -> [f32; 3] {
    const KEY: V3 = v(-0.4210, 0.6616, -0.6215);
    const HALF: V3 = v(-0.2338, 0.3674, -0.9002);
    let n = v(q[0] as f32, q[1] as f32, q[2] as f32);
    let mut n = n * (1.0 / n.dot(n).max(1.0).sqrt());
    if n.z > 0.0 {
        n = -n;
    }
    let d = ((n.dot(KEY) + 0.35) / 1.35).max(0.0);
    let up = n.y * 0.5 + 0.5;
    let edge = 1.0 + n.z;
    let rim = edge * edge * edge * (0.25 + 0.75 * up) * 0.62;
    let s = n.dot(HALF).max(0.0);
    let s4 = (s * s) * (s * s);
    let s16 = (s4 * s4) * (s4 * s4);
    let shine = s16 * s4 * 0.035 + (s16 * s16) * (s16 * s16) * 0.20;
    let glow = if c[3] >= 128 { (c[3] - 128) as f32 / 127.0 * 1.4 } else { 0.0 };
    core::array::from_fn(|j| {
        let b = c[j] as f32 / 255.0;
        let amb = [0.40, 0.33, 0.35][j] + up * [0.16, 0.17, 0.22][j];
        (b * b * (d * [0.92, 0.87, 0.83][j] + amb * 0.92 + rim + glow) + shine).min(1.0)
    })
}
fn eye(p: V3, tilt: f32, turn: f32) -> V3 {
    let (s, c) = turn.sin_cos();
    let q = v(p.x * c - p.z * s, p.y, p.x * s + p.z * c);
    let (s, c) = tilt.sin_cos();
    // Seen from the front and slightly above. The front of a pet is -z, and +x is then on the viewer's left.
    v(-q.x, q.y * c - q.z * -s, q.z * c + q.y * -s)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Draws everything into PPM pictures when PET_OUT names a folder. Without it, it only checks that all of it draws.
    #[test]
    fn everything_draws() {
        let mut s = Soft::default();
        let dir = std::env::var("PET_OUT").ok();
        let save = |name: &str, px: &[u8], w: usize, h: usize| {
            let Some(d) = &dir else { return };
            let mut b = format!("P6 {w} {h} 255\n").into_bytes();
            for p in px.chunks_exact(4) {
                b.extend((0..3).map(|i| p[i].saturating_add(([46u16, 20, 34][i] * (255 - p[3] as u16) / 255) as u8)));
            }
            std::fs::write(format!("{d}/{name}.ppm"), b).unwrap();
        };
        let (w, h) = (300, 380);
        let mut px = vec![0u8; w * h * 4];
        let mut small = vec![0u8; 160 * 160 * 4];
        for (i, (id, slot)) in pet::ITEMS.into_iter().enumerate() {
            let mut l = Look { skin: (i % 2) as u8, ..Look::default() };
            l.wear[slot] = id;
            s.pets(&mut px, w, h, &[l], 0, 0.5);
            assert!(px.chunks_exact(4).filter(|p| p[3] > 0).count() > 12_000, "{id}");
            save(&format!("wear_{i:02}"), &px, w, h);
            s.item(&mut small, 160, 160, id);
            assert!(small.chunks_exact(4).filter(|p| p[3] > 0).count() > 900, "{id} has no picture");
            save(&format!("item_{i:02}"), &small, 160, 160);
        }
        for stage in 0..4 {
            for skin in 0..2 {
                for sad in [false, true] {
                    s.pets(&mut px, w, h, &[Look { skin, stage, sad, wear: [-1; 4] }], 0, 0.5);
                    save(&format!("age_{}_{stage}_{}", skin, sad as u8), &px, w, h);
                }
            }
        }
        let mut two = vec![0u8; 540 * 440 * 4];
        let pair = [Look { wear: [1, 15, -1, 19], ..Look::default() }, Look { skin: 1, wear: [9, -1, 26, 31], ..Look::default() }];
        for (i, (a, t)) in [(1, 0.9), (2, 0.9), (3, 1.3), (3, 3.1), (4, 1.5), (5, 0.8), (6, 2.0)].into_iter().enumerate() {
            s.pets(&mut two, 540, 440, &pair, a, t);
            save(&format!("act_{i}"), &two, 540, 440);
        }
        if let Some(d) = &dir {
            // The picture the widget chooser shows.
            let mut px = vec![0u8; 360 * 360 * 4];
            s.pets(&mut px, 360, 360, &[Look { wear: [9, -1, 26, -1], ..Look::default() }], 1, 0.95);
            std::fs::write(format!("{d}/widget.rgba"), &px).unwrap();
        }
        let t = std::time::Instant::now();
        for i in 0..40 {
            s.pets(&mut two, 540, 440, &pair, 3, i as f32 * 0.03);
        }
        let t2 = std::time::Instant::now();
        for i in 0..40 {
            s.mesh.v.clear();
            pet::build(&mut s.mesh, &super::super::mesh::Tf::ID, &pair[0], &pet::Pose::rest(i as f32, 0), false);
        }
        println!("moving: one model {:?}", t2.elapsed() / 40);
        println!("pair {:?}, {} triangles", t.elapsed() / 40, s.mesh.v.len() / 3);
        let mut tiny = vec![0u8; 190 * 245 * 4];
        let t = std::time::Instant::now();
        for i in 0..40 {
            s.pets(&mut tiny, 190, 245, &pair[..1], 1, i as f32 * 0.03);
        }
        println!("floating {:?}", t.elapsed() / 40);
    }
}
