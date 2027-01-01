//! The city down on the street. Four by four blocks, and a highway all the way round them that never ends, with a tunnel
//! in the south, a lookout over the bay in the north, and a road to the house by the sea in the west.
use super::draw::{mix, rgb, Col};
use super::drive::{rail, GRID, HALF, WIDE};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::world::*;
use core::f32::consts::TAU;

const ROAD: Col = rgb(0x3A3843);
const WALK: Col = rgb(0x77717C);
const LINE: Col = rgb(0xE9E2D8);
const DARK: Col = rgb(0x26232B);
const GAP: f32 = 2.5;
/// The tunnel, in metres along the highway.
pub const TUNNEL: [f32; 2] = [640.0, 790.0];
/// Where the cars and the motorbikes wait: in the garage of our tower.
pub const PARKED: [V3; 5] = [v(27.2, DECK, 24.0), v(31.2, DECK, 24.0), v(35.2, DECK, 24.0), v(39.2, DECK, 24.0), v(34.5, super::world::TOP + DECK + 0.05, 39.7)];

/// The highway as a closed line with points at even distances, starting in the north and going east.
fn loop_line() -> Vec<V3> {
    let at = |i: usize| {
        let a = i as f32 / 4000.0 * TAU;
        let (s, c) = a.sin_cos();
        let r = 212.0 / (s.abs().powi(4) + c.abs().powi(4)).powf(0.25) * (1.0 + 0.022 * (a * 5.0 + 1.1).sin());
        v(s * r, DECK, -c * r)
    };
    let total: f32 = (0..4000).map(|i| (at(i + 1) - at(i)).len()).sum();
    let n = (total / GAP).round() as usize;
    let gap = total / n as f32;
    let (mut out, mut done) = (Vec::with_capacity(n), 0.0);
    for i in 0..4000 {
        let (a, b) = (at(i), at(i + 1));
        let l = (b - a).len();
        while out.len() < n && out.len() as f32 * gap <= done + l {
            out.push(a.lerp(b, (out.len() as f32 * gap - done) / l));
        }
        done += l;
    }
    out
}

impl World {
    pub fn city_drive() -> World {
        let mut w = World {
            solid: Mesh::new(), glass: Mesh::new(), water: Mesh::new(), path: loop_line(), gap: 1.0, ..Default::default()
        };
        w.start[2] = v(18.0, DECK, 9.4);
        let n = w.path.len();
        w.gap = (0..n).map(|i| (w.path[(i + 1) % n] - w.path[i]).len()).sum::<f32>() / n as f32;
        w.lamps[2] = vec![[18.0, DECK + 3.6, 24.5, 1.0], [18.0, DECK + 3.4, 36.0, 1.0], [33.0, DECK + 4.2, 23.0, 1.0], [0.0, DECK + 3.4, -226.0, 1.0]];
        w.place_lamps();
        w.streets();
        w.blocks_of_houses();
        w.tower_block();
        w.spire();
        w.shops();
        w.highway();
        w.tunnel();
        w.lookout();
        w.around();
        w.lane();
        w.posts_drawn();
        w
    }

    /// Every lamp post first: the ground remembers how much of their light it gets.
    fn place_lamps(&mut self) {
        let d = 8.6;
        for i in -2i32..=2 {
            for j in -2i32..2 {
                for (k, side) in [(0.27, 1.0f32), (0.73, -1.0)] {
                    let (a, b) = (i as f32 * GRID, (j as f32 + k) * GRID);
                    self.posts.push(v(a + d * side, DECK, b));
                    self.posts.push(v(b, DECK, a - d * side));
                }
            }
        }
        let long = self.long();
        let n = (long / 34.0) as usize;
        for i in 0..n {
            let s = i as f32 / n as f32 * long;
            if s > TUNNEL[0] - 8.0 && s < TUNNEL[1] + 8.0 {
                continue;
            }
            let (p, t) = self.along(s);
            let out = v(t.z, 0.0, -t.x);
            let side = if i % 2 == 0 { 1.0 } else { -1.0 };
            let far = if side > 0.0 { rail(p).min(RAILED) - 0.9 } else { RAILED - 0.9 };
            self.posts.push(p + out * (side * far));
        }
    }
    fn light(&mut self, p: V3) {
        self.solid.sway = -0.44 * self.lamplit(p);
    }
    /// A flat piece of ground that knows the lamps above it.
    fn ground_quad(&mut self, q: [V3; 4], col: Col) {
        let up = v(0.0, 1.0, 0.0);
        let e = q.map(|p| {
            self.light(p);
            self.solid.vert(p, up, col)
        });
        self.solid.sway = 0.0;
        self.solid.v.extend([e[0], e[1], e[2], e[0], e[2], e[3]]);
    }
    pub(super) fn plate(&mut self, x0: f32, x1: f32, z0: f32, z1: f32, y: f32, col: Col) {
        self.ground_quad([v(x0, y, z0), v(x1, y, z0), v(x1, y, z1), v(x0, y, z1)], col);
    }

    fn streets(&mut self) {
        let c = 3.5;
        let off = |a: f32| (a - (a / GRID).round() * GRID).abs();
        for i in 0..70 {
            for j in 0..70 {
                let (x, z) = (-122.5 + i as f32 * c, -122.5 + j as f32 * c);
                let (a, b) = (off(x + c / 2.0), off(z + c / 2.0));
                let n = 0.94 + 0.06 * ((i * 7 + j * 13) % 5) as f32 / 4.0;
                let col = if a < 7.0 || b < 7.0 { ROAD } else if a < 10.5 || b < 10.5 { WALK } else { rgb(0x5C5864) };
                self.plate(x, x + c, z, z + c, DECK, col.map(|k| k * n));
            }
        }
        // Lines and crossings.
        let y = DECK + 0.025;
        for k in -2i32..=2 {
            let m = k as f32 * GRID;
            for j in -2i32..2 {
                let from = j as f32 * GRID;
                for d in 0..9 {
                    let a = from + 11.0 + d as f32 * 4.0;
                    self.plate(m - 0.09, m + 0.09, a, a + 2.0, y, LINE);
                    self.plate(a, a + 2.0, m - 0.09, m + 0.09, y, LINE);
                }
                for e in [from + 7.3, from + GRID - 9.5] {
                    for s in 0..8 {
                        let a = m - 6.2 + s as f32 * 1.65;
                        self.plate(a, a + 0.85, e, e + 2.2, y, LINE);
                        self.plate(e, e + 2.2, a, a + 0.85, y, LINE);
                    }
                }
            }
        }
        // Four roads out to the highway.
        for (dx, dz) in [(0.0f32, -1.0f32), (1.0, 0.0), (0.0, 1.0), (-1.0, 0.0)] {
            let side = v(-dz, 0.0, dx);
            let end = self.path.iter().filter(|p| p.x * dx + p.z * dz > 0.0 && (p.x * side.x + p.z * side.z).abs() < 3.0).map(|p| p.flat()).fold(0.0, f32::max);
            let n = ((end - 122.5) / 6.0).ceil() as usize;
            for i in 0..n {
                let (a, b) = (lerp(122.5, end, i as f32 / n as f32), lerp(122.5, end, (i + 1) as f32 / n as f32));
                let p = |l: f32, w: f32, y: f32| v(dx * l, y, dz * l) + side * w;
                for w in [-7.0f32, -3.5, 0.0, 3.5] {
                    self.ground_quad([p(a, w, DECK - 0.012), p(b, w, DECK - 0.012), p(b, w + 3.5, DECK - 0.012), p(a, w + 3.5, DECK - 0.012)], ROAD);
                }
                if b < end - WIDE {
                    self.ground_quad([p(a, -0.09, y), p(a + 2.6, -0.09, y), p(a + 2.6, 0.09, y), p(a, 0.09, y)], LINE);
                }
            }
        }
    }

    fn house_at(&mut self, a: V3, b: V3, col: Col) {
        self.solid.sway = -1.0;
        self.solid.cube(&Tf::ID, a, b, col);
        self.solid.sway = 0.0;
        self.solid_block(a, b);
    }
    fn blocks_of_houses(&mut self) {
        let mut r = Rng::new(61);
        let shades = [rgb(0x6B5F70), rgb(0x7A6670), rgb(0x566078), rgb(0x8A7478), rgb(0x5B5470), rgb(0x94807C)];
        let neon = [rgb(0xFF5D86), rgb(0x5EC8FF), rgb(0xFFC35E), rgb(0xB78CFF), rgb(0x6FE3A5)];
        for i in -2i32..2 {
            for j in -2i32..2 {
                if (i, j) == (0, 0) {
                    continue;
                }
                let mid = v((i as f32 + 0.5) * GRID, DECK, (j as f32 + 0.5) * GRID);
                if (i, j) == (-1, -1) || (i, j) == (1, 1) {
                    self.park(mid, &mut r);
                    continue;
                }
                for (qx, qz) in [(-1.0f32, -1.0f32), (1.0, -1.0), (-1.0, 1.0), (1.0, 1.0)] {
                    let (w, d) = (r.range(6.2, 8.2), r.range(6.2, 8.2));
                    let c = mid + v(qx * (17.0 - w), 0.0, qz * (17.0 - d));
                    let h = if r.f() < 0.25 { r.range(34.0, 62.0) } else { r.range(11.0, 28.0) };
                    let col = shades[(r.next() % 6) as usize].map(|k| (k * r.range(0.9, 1.1)).min(1.0));
                    // Here stand the tower you jump from, the café and the shop.
                    if (i, j, qx, qz) == (-1, 0, 1.0, -1.0) || (i, j, qz) == (0, -1, 1.0) {
                        continue;
                    }
                    self.house_at(c - v(w, 0.0, d), c + v(w, h, d), col);
                    if h > 24.0 {
                        let s = r.range(0.5, 0.75);
                        self.solid.sway = -1.0;
                        self.solid.cube(&Tf::ID, c + v(-w * s, h, -d * s), c + v(w * s, h + r.range(4.0, 11.0), d * s), col);
                        self.solid.sway = 0.0;
                    } else {
                        self.part(c + v(-w * 0.3, h, -d * 0.2), c + v(w * 0.1, h + 1.6, d * 0.3), DARK);
                    }
                    // A shop at street level: a warm window, an awning, a sign.
                    let sign = neon[(r.next() % 5) as usize];
                    let awn = mix(sign, rgb(0x5A2F45), 0.45);
                    let face = c.z + qz * d;
                    let (n, f) = (qz * 0.06, qz * 1.5);
                    let box2 = |s: &mut World, x0: f32, x1: f32, y0: f32, y1: f32, z: f32, col: Col| {
                        s.part(v(c.x + x0, DECK + y0, face.min(face + z)), v(c.x + x1, DECK + y1, face.max(face + z)), col);
                    };
                    self.solid.glow = 0.34;
                    box2(self, -w * 0.82, w * 0.82, 0.55, 2.5, n, rgb(0xFFCE8F));
                    self.solid.glow = 0.0;
                    for k in 0..4 {
                        let x = lerp(-w * 0.82, w * 0.82, k as f32 / 3.0);
                        box2(self, x - 0.08, x + 0.08, 0.0, 2.7, n * 2.0, DARK);
                    }
                    box2(self, -w * 0.9, w * 0.9, 2.75, 2.95, f, awn);
                    self.solid.glow = 0.95;
                    box2(self, -w * 0.45, w * 0.45, 3.25, 4.15, n * 3.0, sign);
                    self.solid.glow = 0.0;
                }
            }
        }
    }
    fn park(&mut self, mid: V3, r: &mut Rng) {
        for a in 0..10 {
            for b in 0..10 {
                let (x, z) = (mid.x - 17.5 + a as f32 * 3.5, mid.z - 17.5 + b as f32 * 3.5);
                self.plate(x, x + 3.5, z, z + 3.5, DECK + 0.03, mix(rgb(0x55783A), rgb(0x6E8F45), r.f()));
            }
        }
        self.square(mid, r);
        for _ in 0..22 {
            let p = mid + v(r.range(-16.0, 16.0), 0.0, r.range(-16.0, 16.0));
            // Not on the paths, and not on the square.
            let q = p - mid;
            if q.flat() < 10.6 || q.x.abs() < 2.4 || q.z.abs() < 2.4 {
                continue;
            }
            self.city_tree(p, r);
        }
    }
    fn city_tree(&mut self, p: V3, r: &mut Rng) {
        let h = r.range(2.2, 3.2);
        self.solid.rod(&Tf::ID, p, p + v(0.0, h, 0.0), 0.17, 0.11, 5, rgb(0x6B4B3A));
        let col = if r.f() < 0.3 { rgb(0xE58AA8) } else { mix(rgb(0x3F6B3C), rgb(0x6A9148), r.f()) };
        self.light(p);
        for (d, s) in [(v(0.0, h + 0.7, 0.0), 1.5f32), (v(0.8, h + 0.1, 0.4), 1.0)] {
            self.solid.egg(&Tf::ID, p + d, v(s, s * 0.85, s), 7, 0.12, col);
        }
        self.solid.sway = 0.0;
        self.solid_block(p - v(0.2, 0.0, 0.2), p + v(0.2, 3.0, 0.2));
    }
    fn string_of_lights(&mut self, a: V3, b: V3) {
        let n = ((b - a).len() / 0.95) as usize;
        let p = |i: usize| {
            let k = i as f32 / n as f32;
            a.lerp(b, k) - v(0.0, 4.0 * k * (1.0 - k) * 0.9, 0.0)
        };
        for i in 0..n {
            self.solid.rod(&Tf::ID, p(i), p(i + 1), 0.012, 0.012, 3, DARK);
            self.solid.glow = 0.95;
            self.solid.egg(&Tf::ID, p(i) - v(0.0, 0.09, 0.0), v(0.065, 0.08, 0.065), 5, 0.0, rgb(0xFFD08A));
            self.solid.glow = 0.0;
        }
    }

    /// A band along the highway from `s0`, between two distances from its middle.
    fn band(&mut self, i: usize, step: usize, a: f32, b: f32, y: f32, col: Col) {
        let n = self.path.len();
        let p = |k: usize, w: f32| {
            let (q, t) = (self.path[k % n], (self.path[(k + 1) % n] - self.path[(k + n - 1) % n]).norm());
            v(q.x + t.z * w, y, q.z - t.x * w)
        };
        let q = [p(i, a), p(i + step, a), p(i + step, b), p(i, b)];
        self.ground_quad(q, col);
    }
    fn highway(&mut self) {
        let n = self.path.len();
        let mut i = 0;
        while i < n {
            let step = 2.min(n - i);
            for k in 0..6 {
                let (a, b) = (-WIDE - 0.5 + k as f32 * 3.34, -WIDE - 0.5 + (k + 1) as f32 * 3.34);
                self.band(i, step, a, b, DECK + 0.01, ROAD);
            }
            let y = DECK + 0.035;
            for w in [-WIDE, WIDE, -0.25, 0.25] {
                self.band(i, step, w - 0.07, w + 0.07, y, if w.abs() < 1.0 { rgb(0xF2C14E) } else { LINE });
            }
            if i % 4 == 0 {
                for w in [-4.6, 4.6] {
                    self.band(i, 1, w - 0.08, w + 0.08, y, LINE);
                }
            }
            // The rail outside; towards the city only where no road comes in.
            let p = self.path[i];
            let (q, t) = (self.path[(i + step) % n], (self.path[(i + 1) % n] - p).norm());
            let out = v(t.z, 0.0, -t.x);
            let (wa, wb) = (rail(p) + 0.1, rail(q) + 0.1);
            let gate = p.x < -150.0 && (p.z - LANE[0].z).abs() < LANE_WIDE + 2.2;
            if (wa - wb).abs() < 1.0 && !gate {
                let t2 = (self.path[(i + step + 1) % n] - q).norm();
                let (a, b) = (p + out * wa, q + v(t2.z, 0.0, -t2.x) * wb);
                let up = v(0.0, 0.72, 0.0);
                self.solid.quad(a + up * 0.45, b + up * 0.45, b + up, a + up, -out, rgb(0xC9C3CB));
                self.solid.quad(a + up * 0.45, b + up * 0.45, b + up, a + up, out, rgb(0x8C8792));
                if i % 8 == 0 {
                    self.solid.rod(&Tf::ID, a, a + up, 0.06, 0.06, 4, DARK);
                    self.solid.glow = 0.9;
                    self.solid.egg(&Tf::ID, a + up - out * 0.05, v(0.07, 0.07, 0.07), 4, 0.0, rgb(0xFF8A5E));
                    self.solid.glow = 0.0;
                }
            }
            i += step;
        }
    }
    fn tunnel(&mut self) {
        let n = self.path.len();
        let (a, b) = ((TUNNEL[0] / self.gap) as usize, (TUNNEL[1] / self.gap) as usize);
        let mut i = a;
        while i < b {
            let ring = |k: usize| {
                let (q, t) = (self.path[k % n], (self.path[(k + 1) % n] - self.path[(k + n - 1) % n]).norm());
                [(-12.4f32, 0.0f32), (-12.0, 3.6), (-8.5, 6.2), (8.5, 6.2), (12.0, 3.6), (12.4, 0.0)].map(|(w, h)| v(q.x + t.z * w, DECK + h, q.z - t.x * w))
            };
            let (p, q) = (ring(i), ring(i + 2));
            for k in 0..5 {
                let m = (p[k] + p[k + 1]) * 0.5;
                let inside = (v(self.path[i].x, DECK + 2.0, self.path[i].z) - m).norm();
                self.solid.sway = -0.30;
                self.solid.quad(p[k], p[k + 1], q[k + 1], q[k], inside, rgb(0xA79CA6));
                self.solid.sway = 0.0;
            }
            // Lights that run along both sides, and one rosy line at the height of the eyes.
            self.solid.glow = 1.0;
            for (k, j) in [(2, 1), (3, 4)] {
                let f = |r: &[V3; 6]| r[k].lerp(r[j], 0.16) - v(0.0, 0.07, 0.0);
                if (i - a) % 4 == 0 {
                    self.solid.rod(&Tf::ID, f(&p), f(&q), 0.11, 0.11, 4, rgb(0xFFDCA8));
                }
                let g = |r: &[V3; 6]| r[j].lerp(r[if j == 1 { 0 } else { 5 }], 0.55).lerp(r[if j == 1 { 4 } else { 1 }], 0.012);
                self.solid.rod(&Tf::ID, g(&p), g(&q), 0.05, 0.05, 4, rgb(0xFF6F91));
            }
            self.solid.glow = 0.0;
            i += 2;
        }
        for k in [a, i] {
            let (q, t) = (self.path[k % n], (self.path[(k + 1) % n] - self.path[k % n]).norm());
            let at = Tf::new(q, heading(t), 0.0, 0.0);
            for (x0, x1, y0, y1) in [(-14.0, -12.0, 0.0, 7.6), (12.0, 14.0, 0.0, 7.6), (-14.0, 14.0, 6.1, 7.6)] {
                self.solid.cube(&at, v(x0, y0, -0.7), v(x1, y1, 0.7), rgb(0x8A7F8C));
            }
        }
    }
    /// The bay: a place to stop, sit on the bench and look at the lights on the other side.
    fn lookout(&mut self) {
        let z = self.path[0].z;
        let far = z - 27.0;
        for i in 0..11 {
            for j in 0..5 {
                let x = -22.0 + i as f32 * 4.0;
                let q = z - WIDE - j as f32 * 3.5;
                self.plate(x, x + 4.0, q - 3.5, q, DECK, if (i + j) % 2 == 0 { rgb(0x6A6370) } else { rgb(0x625C69) });
            }
        }
        for x in [-10.0f32, 10.0] {
            let p = v(x, DECK, far + 2.4);
            self.part(p + v(-1.1, 0.0, -0.3), p + v(1.1, 0.42, 0.3), rgb(0xA97B58));
            self.part(p + v(-1.1, 0.42, 0.24), p + v(1.1, 1.0, 0.34), rgb(0xA97B58));
            for s in [-0.5f32, 0.5] {
                self.seat(p + v(s, 0.44, -0.02), 0.0, 0.08);
            }
            self.solid_block(p + v(-1.1, 0.0, -0.3), p + v(1.1, 1.0, 0.34));
        }
        self.part(v(-22.0, DECK + 0.95, far - 0.05), v(22.0, DECK + 1.05, far + 0.05), rgb(0xD9CFD2));
        for i in 0..23 {
            let x = -22.0 + i as f32 * 2.0;
            self.part(v(x - 0.04, DECK, far - 0.04), v(x + 0.04, DECK + 1.0, far + 0.04), rgb(0xD9CFD2));
        }
        for x in [-21.0f32, 0.0, 21.0] {
            self.solid.rod(&Tf::ID, v(x, DECK, far + 0.4), v(x, DECK + 4.2, far + 0.4), 0.06, 0.05, 5, DARK);
        }
        self.string_of_lights(v(-21.0, DECK + 4.2, far + 0.4), v(0.0, DECK + 4.2, far + 0.4));
        self.string_of_lights(v(0.0, DECK + 4.2, far + 0.4), v(21.0, DECK + 4.2, far + 0.4));
        // The big heart.
        self.solid.glow = 1.0;
        self.neon(v(0.0, DECK + 2.3, far + 1.0), 1.5, rgb(0xFF5D86));
        self.solid.glow = 0.0;
        self.part(v(-1.2, DECK, far + 0.8), v(1.2, DECK + 0.5, far + 1.2), rgb(0x8A7F8C));
        self.solid_block(v(-1.2, DECK, far + 0.8), v(1.2, DECK + 1.2, far + 1.2));
    }

    /// Grass between the city and the highway, hills, the bay, and houses further out.
    fn around(&mut self) {
        let mut r = Rng::new(12);
        let c = 13.0;
        for i in 0..58 {
            for j in 0..50 {
                let (x, z) = (-325.0 - 8.0 * c + i as f32 * c, -325.0 + j as f32 * c);
                let m = v(x + c / 2.0, 0.0, z + c / 2.0);
                if m.x.abs() < 115.0 && m.z.abs() < 115.0 {
                    continue;
                }
                let (_, out, _) = self.beside(m);
                // The bay, and the land of the house by the sea.
                if out > 8.0 && (m.z < -150.0 || m.x < -214.0 && m.z < -92.0) {
                    continue;
                }
                let col = mix(rgb(0x4C6A38), rgb(0x62833F), r.f());
                self.plate(x, x + c, z, z + c, DECK - 0.05, col);
                // Trees, away from the roads.
                let p = m + v(r.range(-4.0, 4.0), DECK, r.range(-4.0, 4.0));
                let (_, out, _) = self.beside(p);
                if (out.abs() > 16.0) && out < 60.0 && p.x.abs() > 11.0 && p.z.abs() > 11.0 && (p.x.abs() > 125.0 || p.z.abs() > 125.0) && r.f() < 0.42 {
                    self.city_tree(p, &mut r);
                }
            }
        }
        let shades = [rgb(0x564F66), rgb(0x6B5F70), rgb(0x4A5670), rgb(0x75626A), rgb(0x3F4760)];
        for i in 0..90 {
            let a = -0.62 + i as f32 / 89.0 * (core::f32::consts::PI + 1.24);
            let d = r.range(286.0, 330.0);
            let (x, z) = (a.cos() * d, a.sin() * d);
            let (w, h) = (r.range(6.0, 11.0), r.range(14.0, 66.0));
            // Mountains, not houses, on the side of the sea house.
            if x < -200.0 && z < 70.0 {
                continue;
            }
            self.solid.sway = -1.0;
            self.solid.cube(&Tf::ID, v(x - w, DECK - 1.0, z - w), v(x + w, h, z + w), shades[(r.next() % 5) as usize]);
            self.solid.sway = 0.0;
        }
        // The bay and the other side of it.
        self.sheet(-720.0, 560.0, -392.0, -224.0, SEA, 28.0, rgb(0x12304E), 1.0);
        self.sheet(-240.0, 560.0, -224.0, -144.0, SEA, 20.0, rgb(0x12304E), 1.0);
        self.part(v(-720.0, -3.0, -430.0), v(560.0, 0.6, -390.0), rgb(0x2C2A36));
        for i in 0..100 {
            let x = -470.0 + i as f32 * 9.5 + r.range(-3.0, 3.0);
            let hill = (-(x / 105.0).powi(2)).exp() * 62.0;
            let h = 12.0 + r.range(0.45, 1.0) * (14.0 + hill);
            let w = r.range(3.2, 5.4);
            let z = -398.0 + r.range(-6.0, 4.0);
            self.solid.sway = -1.0;
            self.solid.cube(&Tf::ID, v(x - w, 0.0, z - 4.0), v(x + w, h, z + 4.0), shades[(r.next() % 5) as usize]);
            self.solid.sway = 0.0;
            if h > 54.0 {
                self.solid.glow = 1.0;
                self.solid.egg(&Tf::ID, v(x, h + 1.0, z), v(0.8, 0.8, 0.8), 5, 0.0, rgb(0xFF4F5E));
                self.solid.glow = 0.0;
            }
        }
    }
    /// The road that leaves the highway and ends in front of the house by the sea.
    fn lane(&mut self) {
        let ([a, b], w, y) = (LANE, LANE_WIDE, DECK);
        let n = 20;
        let step = (b.x - a.x) / n as f32;
        for i in 0..n {
            let (x0, x1) = (a.x + (i + 1) as f32 * step, a.x + i as f32 * step);
            for k in [-1.0f32, 0.0] {
                self.plate(x0, x1, a.z + k * w, a.z + (k + 1.0) * w, y - 0.005, ROAD);
            }
            if i > 2 && i < n - 2 {
                self.plate(x0, x0 + 1.8, a.z - 0.07, a.z + 0.07, y + 0.02, LINE);
            }
            // Low lights along both sides.
            if i > 3 && i < n - 1 && i % 2 == 0 {
                for s in [-1.0f32, 1.0] {
                    let p = v(x0, y, a.z + s * (w + 0.5));
                    self.solid.rod(&Tf::ID, p - v(0.0, 0.2, 0.0), p + v(0.0, 0.7, 0.0), 0.05, 0.05, 5, DARK);
                    self.solid.glow = 0.9;
                    self.solid.egg(&Tf::ID, p + v(0.0, 0.78, 0.0), v(0.11, 0.11, 0.11), 6, 0.0, rgb(0xFFD79A));
                    self.solid.glow = 0.0;
                }
            }
        }
        self.solid.rod(&Tf::ID, b - v(0.0, 0.2, 0.0), b + v(0.0, 0.002, 0.0), YARD, YARD, 30, rgb(0x8A7F7C));
        self.solid.rod(&Tf::ID, b - v(0.0, 0.2, 0.0), b + v(0.0, 0.012, 0.0), 3.0, 3.0, 24, rgb(0xB8A79C));
    }
    fn posts_drawn(&mut self) {
        for i in 0..self.posts.len() {
            let p = self.posts[i];
            // The arm reaches over the road.
            let d = if p.x.abs() < HALF + 10.0 && p.z.abs() < HALF + 10.0 {
                let (a, b) = (p.x - (p.x / GRID).round() * GRID, p.z - (p.z / GRID).round() * GRID);
                if a.abs() < b.abs() { v(-a.signum(), 0.0, 0.0) } else { v(0.0, 0.0, -b.signum()) }
            } else {
                let (_, out, n) = self.beside(p);
                n * -out.signum()
            };
            let top = p + v(0.0, 5.6, 0.0);
            self.solid.rod(&Tf::ID, p, top, 0.09, 0.06, 5, DARK);
            self.solid.rod(&Tf::ID, top, top + d * 1.7 + v(0.0, 0.25, 0.0), 0.05, 0.05, 4, DARK);
            self.solid.glow = 1.0;
            self.solid.egg(&Tf::ID, top + d * 1.8 + v(0.0, 0.14, 0.0), v(0.30, 0.13, 0.30), 6, 0.0, rgb(0xFFD79A));
            self.solid.glow = 0.0;
            self.solid_block(p - v(0.12, 0.0, 0.12), p + v(0.12, 5.0, 0.12));
        }
    }
}
/// Lamps stand just inside the ordinary rail, also where there is more room behind it.
const RAILED: f32 = 11.5;
