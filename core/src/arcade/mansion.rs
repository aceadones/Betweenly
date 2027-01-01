//! Our big house by the sea. Half of it comes from Kerala: the steep tiled roofs, the pillared veranda with its bench and
//! swing, and the courtyard open to the sky with a lotus pond. The other half is a Philippine stone house: a stone ground
//! floor, a wooden one above it with sliding windows of capiz shell, patterned tiles and a star lantern over the door.
use super::draw::{mix, rgb, Col};
use super::math::*;
use super::mesh::Tf;
use super::penthouse::SWITCHED;
use super::world::*;
use core::f32::consts::{FRAC_PI_2, PI, TAU};

/// The walls (x0, x1, z0, z1), the courtyard, and how far the veranda reaches out in front of x1.
pub const HOUSE: [f32; 4] = [-20.5, -4.0, -9.0, 15.0];
pub const COURT: [f32; 4] = [-15.0, -9.5, 0.0, 6.0];
pub const FRONT: f32 = -1.0;
/// The hinge of the bedroom door; it is as wide as the one in the penthouse.
pub const HINGE: V3 = v(-8.8, UPPER, -0.12);
/// Where the ceiling of the upper floor is.
const CEIL: f32 = 6.9;
/// The steps go up between these, from x1 to x0.
const STEPS: [f32; 4] = [-19.3, -13.6, 12.3, 14.75];

const STONE: Col = rgb(0xE3D6C2);
const TRIM: Col = rgb(0xF6EFE4);
const TEAK: Col = rgb(0x8A5234);
const DARK: Col = rgb(0x4E2C1E);
const BRASS: Col = rgb(0xDDB05C);
const CAPIZ: Col = rgb(0xFFE3B4);
const ROSE: Col = rgb(0xD9788F);
const LEAF: Col = rgb(0x4F8F4C);

/// An opening in a wall: its middle, its width, and what it is.
#[derive(Clone, Copy, PartialEq)]
enum Hole {
    Door,
    Glass,
    Capiz,
}

/// Under the roof, but not in the courtyard.
pub fn covered(x: f32, z: f32) -> bool {
    x > HOUSE[0] - 1.0 && x < FRONT + 0.8 && z > HOUSE[2] - 1.0 && z < HOUSE[3] + 1.0 && !(x > COURT[0] && x < COURT[1] && z > COURT[2] && z < COURT[3])
}

impl World {
    pub(super) fn mansion(&mut self) {
        self.shell();
        self.steps();
        self.roofs();
        self.veranda();
        self.courtyard();
        self.sala();
        self.dining();
        // The kitchen is built for a wall at -15, and this one is further back.
        let (n, b, s, f) = (self.solid.v.len(), self.blocks.len(), self.seats.len(), self.fridges.len());
        self.kitchen();
        let by = v(HOUSE[0] + 0.25 + 15.0, 0.0, -5.0);
        for q in &mut self.solid.v[n..] {
            (q.p[0], q.p[2]) = (q.p[0] + by.x, q.p[2] + by.z);
        }
        for q in &mut self.blocks[b..] {
            (q.a, q.b) = (q.a + by, q.b + by);
        }
        for q in &mut self.seats[s..] {
            q.p = q.p + by;
        }
        for q in &mut self.fridges[f..] {
            *q = *q + by;
        }
        self.upper_rooms();
        self.solid.open = 1.0;
        let mut all = Vec::new();
        for y in [DECK, UPPER] {
            for (x, z) in [(-8.2f32, -4.6f32), (-16.4, -4.6), (-6.6, 3.0), (-8.2, 10.4), (-16.4, 9.4), (-17.7, 3.0)] {
                // The last number is how far forward its light reaches.
                all.push([x, y + 2.8, z, FRONT + 0.1]);
                if (x + 6.6).abs() < 0.1 && y < 1.0 {
                    continue;
                }
                let top = if y < 1.0 { 3.45 } else { CEIL };
                self.solid.glow = SWITCHED;
                self.solid.rod(&Tf::ID, v(x, top - 0.5, z), v(x, top - 0.24, z), 0.12, 0.3, 8, CAPIZ);
                self.solid.rod(&Tf::ID, v(x, top - 0.24, z), v(x, top - 0.1, z), 0.3, 0.16, 8, CAPIZ);
                self.solid.glow = 0.0;
                self.solid.rod(&Tf::ID, v(x, top - 0.1, z), v(x, top, z), 0.03, 0.03, 5, BRASS);
            }
        }
        self.lamps[0] = all;
    }

    /// A wall along x or along z at `at`, a quarter thick, with openings. `out` is the side the weather is on.
    fn side(&mut self, along_x: bool, at: f32, out: f32, span: [f32; 2], y: [f32; 2], holes: &[(f32, f32, Hole)], col: Col) {
        let deep = 0.125f32;
        let q = |a: f32, b: f32, y0: f32, y1: f32, d0: f32, d1: f32| {
            let (d0, d1) = (at + d0.min(d1), at + d0.max(d1));
            if along_x { (v(a, y0, d0), v(b, y1, d1)) } else { (v(d0, y0, a), v(d1, y1, b)) }
        };
        let timber = y[0] > 2.0;
        let mut from = span[0];
        for &(mid, wide, kind) in holes {
            let (a, b) = (mid - wide * 0.5, mid + wide * 0.5);
            let (low, high) = (y[0] + if kind == Hole::Door { 0.0 } else { 0.8 }, y[0] + if kind == Hole::Door { 2.65 } else { 2.5 });
            let (p, r) = q(from, a, y[0], y[1], -deep, deep);
            self.wall(p, r, col);
            let (p, r) = q(a, b, high, y[1], -deep, deep);
            self.wall(p, r, col);
            // A frame that stands out a little.
            let frame = if timber { DARK } else { TRIM };
            for (a0, b0, y0, y1) in [(a - 0.14, a, y[0].max(low - 0.1), high), (b, b + 0.14, y[0].max(low - 0.1), high), (a - 0.14, b + 0.14, high, high + 0.16)] {
                let (p, r) = q(a0, b0, y0, y1, -deep - 0.05, deep + 0.05);
                self.part(p, r, frame);
            }
            if kind != Hole::Door {
                let (p, r) = q(a, b, y[0], low, -deep, deep);
                self.wall(p, r, col);
                let (p, r) = q(a - 0.14, b + 0.14, low - 0.1, low, -deep - 0.08, deep + 0.08);
                self.part(p, r, frame);
                let (p, r) = q(a, b, low, high, -0.03, 0.03);
                self.pane(p, r);
            }
            if kind == Hole::Capiz {
                // Two sliding screens of shell, pushed to the sides, with a lattice that holds the small panes.
                for (c0, c1) in [(a, a + wide * 0.30), (b - wide * 0.30, b)] {
                    self.solid.glow = SWITCHED;
                    let (p, r) = q(c0, c1, low, high, 0.05 * out, 0.08 * out);
                    self.part(p, r, CAPIZ);
                    self.solid.glow = 0.0;
                    for i in 0..=3 {
                        let x = lerp(c0, c1, i as f32 / 3.0);
                        let (p, r) = q(x - 0.018, x + 0.018, low, high, 0.03 * out, 0.10 * out);
                        self.part(p, r, TEAK);
                    }
                    for i in 0..=6 {
                        let h = lerp(low, high, i as f32 / 6.0);
                        let (p, r) = q(c0, c1, h - 0.018, h + 0.018, 0.03 * out, 0.10 * out);
                        self.part(p, r, TEAK);
                    }
                }
                // Small turned bars under the sill.
                let n = (wide / 0.24) as usize;
                for i in 0..n {
                    let x = a + (i as f32 + 0.5) * wide / n as f32;
                    let (p, r) = q(x - 0.035, x + 0.035, y[0] + 0.14, low - 0.16, (deep + 0.01) * out, (deep + 0.05) * out);
                    self.part(p, r, DARK);
                }
            } else if kind == Hole::Glass {
                let n = (wide / 0.3) as usize;
                for i in 1..n {
                    let x = a + i as f32 * wide / n as f32;
                    let (p, r) = q(x - 0.014, x + 0.014, low, high, 0.06 * out, 0.09 * out);
                    self.part(p, r, rgb(0x2E2A30));
                }
            }
            from = b;
        }
        let (p, r) = q(from, span[1], y[0], y[1], -deep, deep);
        self.wall(p, r, col);
        if timber {
            // Battens, so the wood reads as panels.
            let n = ((span[1] - span[0]) / 0.9) as usize;
            for i in 0..=n {
                let x = lerp(span[0], span[1], i as f32 / n as f32);
                if holes.iter().all(|h| (h.0 - x).abs() > h.1 * 0.5 + 0.16) {
                    let (p, r) = q(x - 0.035, x + 0.035, y[0], y[1], deep * out, (deep + 0.03) * out);
                    self.part(p, r, DARK);
                }
            }
        }
    }

    fn shell(&mut self) {
        let [x0, x1, z0, z1] = HOUSE;
        let [c0, c1, c2, c3] = COURT;
        // The ground floor lies round the sunken courtyard. North of the deck the veranda has a floor of its own.
        for (a, b) in [(v(x0, -1.8, z0), v(x1, DECK, c2)), (v(x0, -1.8, c3), v(x1, DECK, z1)), (v(x0, -1.8, c2), v(c0, DECK, c3)), (v(c1, -1.8, c2), v(x1, DECK, c3)), (v(x1, -1.8, 6.0), v(FRONT, DECK, z1))] {
            self.wall(a, b, rgb(0xB5533F));
        }
        self.wall(v(c0, -1.8, c2), v(c1, DECK - 0.3, c3), rgb(0xC9BBA6));
        self.solid.open = 0.66;
        // Patterned cement tiles: cream and brick with a teal flower in every other one.
        let (nx, nz) = (18, 26);
        for i in 0..nx {
            for j in 0..nz {
                let (x, z) = (lerp(x0, FRONT, i as f32 / nx as f32), lerp(z0, z1, j as f32 / nz as f32));
                let (w, d) = ((FRONT - x0) / nx as f32, (z1 - z0) / nz as f32);
                let (mx, mz) = (x + w * 0.5, z + d * 0.5);
                if mx > c0 && mx < c1 && mz > c2 && mz < c3 || mx > x1 && mz < 6.0 {
                    continue;
                }
                let (w, d) = (w.min(if mx < c0 { c0 - x } else { w }), d.min(if mz < c2 { c2 - z } else { d }));
                let light = (i + j) % 2 == 0;
                self.plate(x + 0.012, x + w - 0.012, z + 0.012, z + d - 0.012, DECK + 0.006, if light { rgb(0xEFE2CF) } else { rgb(0xB9634C) });
                let (k, up) = (0.3f32, DECK + 0.01);
                let c = v(mx, up, mz);
                self.solid.quad(c - v(k, 0.0, 0.0), c - v(0.0, 0.0, k), c + v(k, 0.0, 0.0), c + v(0.0, 0.0, k), v(0.0, 1.0, 0.0), if light { rgb(0x2F7C78) } else { rgb(0xF2D9A8) });
            }
        }
        self.solid.open = 0.78;
        // Stone below.
        use Hole::*;
        let y = [DECK, 3.45];
        self.side(false, x1, 1.0, [z0, z1], y, &[(-6.9, 2.6, Glass), (-2.6, 2.2, Door), (3.0, 2.4, Door), (8.2, 2.4, Glass), (12.2, 2.4, Glass)], STONE);
        self.side(true, z0, -1.0, [x0, x1], y, &[(-17.6, 2.2, Glass), (-14.0, 2.2, Glass), (-9.6, 2.4, Glass), (-6.2, 2.4, Glass)], STONE);
        self.side(false, x0, -1.0, [z0, z1], y, &[(3.0, 2.6, Glass), (9.0, 2.4, Glass)], STONE);
        self.side(true, z1, 1.0, [x0, x1], y, &[(-10.0, 2.4, Glass), (-6.6, 2.4, Glass)], STONE);
        // Between the big room and the kitchen.
        self.side(false, -12.4, 1.0, [z0 + 0.1, 0.0], y, &[(-3.2, 3.0, Door)], rgb(0xF1E3D2));
        // The floor between, with its holes for the courtyard and the steps. In front it carries the balcony.
        let [s0, s1, s2, s3] = STEPS;
        for (a, b, c, d) in [(x0, FRONT, z0, c2), (x0, c0, c2, c3), (c1, FRONT, c2, c3), (x0, FRONT, c3, s2), (x0, s0, s2, z1), (s1, FRONT, s2, z1), (s0, s1, s3, z1)] {
            self.wall(v(a, 3.45, c), v(b, UPPER - 0.02, d), rgb(0xF0E4D4));
            let n = ((b - a) / 0.7).ceil() as usize;
            for i in 0..n {
                let (p, q) = (lerp(a, b, i as f32 / n as f32), lerp(a, b, (i + 1) as f32 / n as f32));
                self.plate(p + 0.012, q - 0.012, c, d, UPPER, mix(rgb(0x7A4630), rgb(0x9C6142), ((i * 7) % 5) as f32 / 4.0));
            }
        }
        // Dark beams under it.
        for i in 0..13 {
            let z = z0 + 1.0 + i as f32 * 1.83;
            if z > c2 - 0.2 && z < c3 + 0.2 {
                self.part(v(x0, 3.27, z - 0.08), v(c0, 3.45, z + 0.08), DARK);
                self.part(v(c1, 3.27, z - 0.08), v(FRONT, 3.45, z + 0.08), DARK);
            } else if z < s2 {
                self.part(v(x0, 3.27, z - 0.08), v(FRONT, 3.45, z + 0.08), DARK);
            }
        }
        // Wood above, with the shell windows.
        let y = [UPPER, CEIL];
        self.side(false, x1, 1.0, [z0, z1], y, &[(-7.0, 2.2, Capiz), (-4.0, 1.8, Door), (-1.6, 1.5, Capiz), (3.0, 2.6, Door), (8.6, 2.8, Capiz), (12.4, 2.4, Capiz)], TEAK);
        self.side(true, z0, -1.0, [x0, x1], y, &[(-17.6, 2.6, Capiz), (-14.2, 2.2, Capiz), (-10.0, 2.6, Capiz), (-6.4, 2.6, Capiz)], TEAK);
        self.side(false, x0, -1.0, [z0, z1], y, &[(-4.5, 2.6, Capiz), (3.0, 3.0, Capiz), (9.0, 2.6, Capiz)], TEAK);
        self.side(true, z1, 1.0, [x0, x1], y, &[(-16.5, 2.6, Capiz), (-10.2, 2.6, Capiz), (-6.6, 2.6, Capiz)], TEAK);
        let pale = rgb(0xF3E4D6);
        self.side(true, -0.12, 1.0, [x0, x1], y, &[(-17.6, 1.6, Door), (-8.0, 1.6, Door)], pale);
        self.side(false, -12.4, 1.0, [z0 + 0.1, -0.2], y, &[], pale);
        self.side(true, 7.8, -1.0, [-12.4, x1], y, &[(-8.0, 1.6, Door)], pale);
        self.side(false, -12.4, -1.0, [7.8, z1], y, &[], pale);
        // A line of carved wood where stone becomes timber.
        for (a, b) in [(v(x0 - 0.22, 3.45, z0 - 0.22), v(FRONT + 0.06, UPPER, z0 + 0.02)), (v(x0 - 0.22, 3.45, z1 - 0.02), v(FRONT + 0.06, UPPER, z1 + 0.22)), (v(x0 - 0.22, 3.45, z0), v(x0 + 0.02, UPPER, z1)), (v(FRONT - 0.02, 3.45, z0 - 0.2), v(FRONT + 0.08, UPPER, z1 + 0.2))] {
            self.part(a, b, DARK);
        }
        // The ceiling.
        for (a, b, c, d) in [(x0, FRONT, z0, c2), (x0, c0, c2, c3), (c1, FRONT, c2, c3), (x0, FRONT, c3, z1)] {
            self.wall(v(a, CEIL, c), v(b, CEIL + 0.15, d), rgb(0xE9D6BF));
        }
    }

    fn steps(&mut self) {
        let [x0, x1, z0, z1] = STEPS;
        let w = (x1 - x0) / 14.0;
        for i in 0..14 {
            let (x, y) = (x1 - i as f32 * w, DECK + (i + 1) as f32 * 0.25);
            self.blocks.push(Block { a: v(x - w, DECK, z0), b: v(x, y, z1), glass: false });
            self.part(v(x - w - 0.03, y - 0.06, z0), v(x, y, z1), TEAK);
            self.part(v(x - w, y - 0.25, z0 + 0.05), v(x - w + 0.05, y - 0.06, z1), TRIM);
            self.part(v(x - w, (y - 0.5).max(DECK), z0), v(x, y - 0.06, z0 + 0.06), DARK);
            self.part(v(x - w * 0.5 - 0.03, y, z0 + 0.04), v(x - w * 0.5 + 0.03, y + 0.9, z0 + 0.1), DARK);
        }
        self.solid.rod(&Tf::ID, v(x1, DECK + 1.1, z0 + 0.07), v(x0, UPPER + 1.0, z0 + 0.07), 0.05, 0.05, 8, TEAK);
        self.pillar(v(x1 + 0.14, DECK, z0 + 0.07), 1.3, 0.5);
        self.railing(v(x0, UPPER, z0), v(x1, UPPER, z0));
        self.railing(v(x1, UPPER, z0), v(x1, UPPER, z1 + 0.1));
    }

    /// Turned bars with a rail on them.
    fn railing(&mut self, a: V3, b: V3) {
        let d = b - a;
        let n = (d.flat() / 0.27).ceil().max(1.0) as usize;
        for i in 0..=n {
            let p = a.lerp(b, i as f32 / n as f32);
            self.solid.cube(&Tf::new(p, PI / 4.0, 0.0, 0.0), v(-0.03, 0.0, -0.03), v(0.03, 0.92, 0.03), if i % 2 == 0 { DARK } else { TEAK });
        }
        let (lo, hi) = (v(a.x.min(b.x) - 0.05, a.y, a.z.min(b.z) - 0.05), v(a.x.max(b.x) + 0.05, a.y, a.z.max(b.z) + 0.05));
        self.part(lo + v(0.0, 0.92, 0.0), hi + v(0.0, 1.0, 0.0), TEAK);
        self.part(lo + v(0.0, 0.10, 0.0), hi + v(0.0, 0.16, 0.0), DARK);
        self.blocks.push(Block { a: lo, b: hi + v(0.0, 1.0, 0.0), glass: true });
    }
    /// A carved pillar on a stone foot. `k` is how thick it is.
    fn pillar(&mut self, p: V3, h: f32, k: f32) {
        let s = &mut self.solid;
        let r = 0.17 * k;
        s.cube(&Tf::ID, p - v(r * 1.9, 0.0, r * 1.9), p + v(r * 1.9, 0.32 * k, r * 1.9), TRIM);
        s.rod(&Tf::ID, p + v(0.0, 0.3 * k, 0.0), p + v(0.0, h * 0.34, 0.0), r * 0.8, r * 1.25, 8, TEAK);
        s.egg(&Tf::ID, p + v(0.0, h * 0.36, 0.0), v(r * 1.5, r * 0.8, r * 1.5), 8, 0.0, BRASS);
        s.rod(&Tf::ID, p + v(0.0, h * 0.38, 0.0), p + v(0.0, h * 0.88, 0.0), r * 1.15, r * 0.8, 8, TEAK);
        s.cube(&Tf::ID, p + v(-r * 1.5, h * 0.88, -r * 1.5), p + v(r * 1.5, h * 0.94, r * 1.5), DARK);
        s.cube(&Tf::ID, p + v(-r * 2.1, h * 0.94, -r * 2.1), p + v(r * 2.1, h, r * 2.1), TEAK);
        self.blocks.push(Block { a: p - v(r, 0.0, r), b: p + v(r, h, r), glass: false });
    }

    /// Four wings of clay tiles round the courtyard, and a carved gable over the door.
    fn roofs(&mut self) {
        let (out, inn) = ([HOUSE[0] - 1.5, FRONT + 1.0, HOUSE[2] - 1.3, HOUSE[3] + 1.3], [COURT[0] + 0.7, COURT[1] - 0.7, COURT[2] + 0.7, COURT[3] - 0.7]);
        let top = [(out[0] + inn[0]) * 0.5, (out[1] + inn[1]) * 0.5, (out[2] + inn[2]) * 0.5, (out[3] + inn[3]) * 0.5];
        let at = |r: &[f32; 4], i: usize, y: f32| v(r[[0, 1, 1, 0][i % 4]], y, r[[2, 2, 3, 3][i % 4]]);
        let (eave, ridge) = (6.72, 10.3);
        let mut r = Rng::new(61);
        for (from, low) in [(out, eave), (inn, eave + 0.15)] {
            for i in 0..4 {
                let (a, b, c, d) = (at(&from, i, low), at(&from, i + 1, low), at(&top, i + 1, ridge), at(&top, i, ridge));
                let n = ((b - a).flat() / 0.62).ceil() as usize;
                // It bends up a little towards the eaves.
                let p = |u: f32, t: f32| a.lerp(b, u).lerp(d.lerp(c, u), t) - v(0.0, (t * PI).sin() * 0.28, 0.0);
                let mut up = (b - a).cross(d - a).norm();
                if up.y < 0.0 {
                    up = -up;
                }
                const ROWS: usize = 6;
                for k in 0..ROWS {
                    let (t0, t1) = (k as f32 / ROWS as f32, (k + 1) as f32 / ROWS as f32);
                    for j in 0..n {
                        let (u0, u1) = (j as f32 / n as f32, (j + 1) as f32 / n as f32);
                        let col = mix(rgb(0xB4523A), rgb(0xD9805A), r.f() * 0.8);
                        let lip = up * 0.07;
                        // Each row lies on the one below it.
                        self.solid.quad(p(u0, t0) + lip, p(u1, t0) + lip, p(u1, t1), p(u0, t1), up, if j % 2 == 0 { col } else { mix(col, DARK, 0.22) });
                        self.solid.quad(p(u0, t0) + lip, p(u1, t0) + lip, p(u1, t0) - lip, p(u0, t0) - lip, v(up.x, 0.1, up.z).norm(), mix(col, DARK, 0.4));
                    }
                }
                self.solid.rod(&Tf::ID, d + v(0.0, 0.06, 0.0), c + v(0.0, 0.06, 0.0), 0.15, 0.15, 7, rgb(0x9C4431));
                self.solid.rod(&Tf::ID, a, d + v(0.0, 0.03, 0.0), 0.11, 0.13, 6, rgb(0x9C4431));
                // The board along the eaves, with little teeth.
                let (e, f) = (a - v(0.0, 0.1, 0.0), b - v(0.0, 0.1, 0.0));
                self.solid.rod(&Tf::ID, e, f, 0.07, 0.07, 5, DARK);
                let m = ((b - a).flat() / 0.5) as usize;
                let side = (b - a).norm() * 0.16;
                for j in 0..m {
                    let q = e.lerp(f, (j as f32 + 0.5) / m as f32);
                    self.solid.tri(q - side, q + side, q - v(0.0, 0.3, 0.0), v(up.x, 0.0, up.z).norm(), TEAK);
                }
            }
        }
        for i in 0..4 {
            let q = at(&top, i, ridge);
            self.solid.rod(&Tf::ID, q, q + v(0.0, 0.5, 0.0), 0.12, 0.05, 7, BRASS);
            self.solid.egg(&Tf::ID, q + v(0.0, 0.62, 0.0), v(0.12, 0.17, 0.12), 8, 0.0, BRASS);
        }
        // So that somebody who comes down on it stands on it.
        for k in 0..3 {
            let t = (k as f32 + 0.5) / 3.0;
            let m = |a: f32, b: f32| lerp(a, b, t);
            let (o, n, y) = ([0, 1, 2, 3].map(|i| m(out[i], top[i])), [0, 1, 2, 3].map(|i| m(inn[i], top[i])), lerp(eave, ridge, t));
            for (a, b, c, d) in [(o[0], o[1], o[2], n[2]), (o[0], o[1], n[3], o[3]), (o[0], n[0], n[2], n[3]), (n[1], o[1], n[2], n[3])] {
                self.solid_block(v(a, CEIL + 0.15, c), v(b, y, d));
            }
        }
        // The gable: two slopes, a wooden face with slats, and light behind it.
        let (x, z, half, y0, y1) = (out[1] + 0.25, 3.0, 3.6, 6.9, 10.0);
        for s in [-1.0f32, 1.0] {
            for j in 0..10 {
                let (u0, u1) = (j as f32 / 10.0, (j + 1) as f32 / 10.0);
                let back = top[1];
                let p = |u: f32, t: f32| v(lerp(x, back, u), lerp(y0, y1, t), z + s * half * (1.0 - t));
                let col = mix(rgb(0xB4523A), rgb(0xD9805A), ((j * 3) % 5) as f32 / 6.0);
                for k in 0..4 {
                    let (t0, t1) = (k as f32 / 4.0, (k + 1) as f32 / 4.0);
                    self.solid.quad(p(u0, t0), p(u1, t0), p(u1, t1), p(u0, t1), v(0.0, 0.75, s * 0.66), if (j + k) % 2 == 0 { col } else { mix(col, DARK, 0.2) });
                }
            }
            self.solid.rod(&Tf::ID, v(x + 0.02, y0 - 0.1, z + s * (half + 0.15)), v(x + 0.02, y1 + 0.15, z), 0.12, 0.12, 6, DARK);
        }
        self.solid.rod(&Tf::ID, v(x, y1 + 0.1, z), v(top[1], y1 + 0.1, z), 0.14, 0.14, 7, rgb(0x9C4431));
        let f = x - 0.3;
        self.solid.glow = 0.3;
        self.solid.tri(v(f, y0, z - half + 0.3), v(f, y0, z + half - 0.3), v(f, y1 - 0.25, z), v(1.0, 0.0, 0.0), rgb(0xE9A95E));
        self.solid.glow = 0.0;
        for i in 0..11 {
            let h = y0 + 0.1 + i as f32 * 0.25;
            let w = (half - 0.25) * (1.0 - (h - y0) / (y1 - y0));
            self.part(v(f + 0.02, h, z - w), v(f + 0.10, h + 0.14, z + w), TEAK);
        }
        self.part(v(f, y0 - 0.22, z - half), v(f + 0.16, y0 + 0.05, z + half), DARK);
        self.solid.glow = 0.9;
        self.solid.heart(v(f + 0.14, y0 + 1.0, z), 0.42, rgb(0xFF7F9A));
        self.solid.glow = 0.0;
    }

    /// The pillars in front, the bench between them, the swing, and the balcony above.
    fn veranda(&mut self) {
        let x = FRONT - 0.35;
        let posts = [-8.7f32, -5.8, -2.9, 0.8, 5.2, 8.5, 11.6, 14.7];
        for z in posts {
            self.pillar(v(x, DECK, z), 3.02, 1.0);
            self.pillar(v(x + 0.1, UPPER, z), CEIL - UPPER, 0.72);
        }
        for w in posts.windows(2) {
            self.railing(v(x + 0.1, UPPER, w[0] + 0.15), v(x + 0.1, UPPER, w[1] - 0.15));
        }
        for z in [HOUSE[2] + 0.05, HOUSE[3] - 0.05] {
            self.railing(v(HOUSE[1] + 0.2, UPPER, z), v(x, UPPER, z));
        }
        // The long bench with a back that leans out, where the evening air comes in.
        for (a, b) in [(-8.7f32, -5.8f32), (-5.8, -2.9), (8.5, 11.6), (11.6, 14.7)] {
            let (a, b) = (a + 0.3, b - 0.3);
            self.wall(v(x - 0.5, DECK + 0.34, a), v(x + 0.12, DECK + 0.44, b), TEAK);
            self.part(v(x - 0.4, DECK, a + 0.2), v(x - 0.3, DECK + 0.34, a + 0.3), DARK);
            self.part(v(x - 0.4, DECK, b - 0.3), v(x - 0.3, DECK + 0.34, b - 0.2), DARK);
            for i in 0..8 {
                let z = lerp(a + 0.08, b - 0.08, i as f32 / 7.0);
                self.solid.rod(&Tf::ID, v(x + 0.08, DECK + 0.42, z), v(x + 0.38, DECK + 0.98, z), 0.024, 0.024, 5, DARK);
            }
            self.solid.rod(&Tf::ID, v(x + 0.38, DECK + 1.0, a), v(x + 0.38, DECK + 1.0, b), 0.05, 0.05, 7, TEAK);
            self.solid_block(v(x + 0.06, DECK, a), v(x + 0.34, DECK + 1.0, b));
            self.seat(v(x - 0.2, DECK + 0.44, (a + b) * 0.5), -FRAC_PI_2, 0.14);
        }
        // The swing bed on brass chains, looking at the pink tree.
        let c = v(-2.75, DECK, 7.3);
        self.wall(c + v(-0.45, 0.4, -1.05), c + v(0.45, 0.5, 1.05), TEAK);
        self.part(c + v(-0.42, 0.5, -1.0), c + v(0.42, 0.6, 1.0), rgb(0xF6E3CF));
        self.part(c + v(-0.45, 0.5, -1.05), c + v(-0.38, 1.0, 1.05), DARK);
        for k in [-0.7f32, 0.0, 0.7] {
            self.solid.egg(&Tf::ID, c + v(-0.28, 0.78, k), v(0.11, 0.2, 0.25), 9, 0.0, [ROSE, rgb(0xF0B95A), rgb(0x2F7C78)][((k + 0.7) / 0.7) as usize]);
        }
        for (dx, dz) in [(-0.4f32, -1.0f32), (0.4, -1.0), (-0.4, 1.0), (0.4, 1.0)] {
            self.solid.rod(&Tf::ID, c + v(dx, 0.5, dz), v(c.x + dx * 0.5, 3.45, c.z + dz), 0.018, 0.018, 5, BRASS);
        }
        for k in [-0.48f32, 0.48] {
            self.seat(c + v(0.08, 0.6, k), FRAC_PI_2, 0.10);
        }
        // Flowers on the balcony, two armchairs, and a lantern shaped like a star over the door.
        for (i, z) in [-7.2f32, -4.3, -1.0, 7.0, 10.0, 13.1].into_iter().enumerate() {
            self.part(v(x + 0.2, UPPER + 0.55, z - 0.7), v(x + 0.5, UPPER + 0.85, z + 0.7), DARK);
            for k in 0..7 {
                let q = v(x + 0.36, UPPER + 0.95 + (k % 2) as f32 * 0.08, z - 0.6 + k as f32 * 0.2);
                self.solid.egg(&Tf::ID, q, v(0.15, 0.14, 0.15), 6, 0.12, if k % 2 == 0 { LEAF } else { [rgb(0xE84A7A), rgb(0xF58FB0), rgb(0xF6B44A)][i % 3] });
            }
        }
        for z in [-6.6f32, -2.0] {
            self.chair(v(-3.45, UPPER, z), FRAC_PI_2, rgb(0xE9DCD0));
            self.tables.pop();
        }
        let c = v(x + 0.55, 5.55, 3.0);
        for i in 0..5 {
            let p = |a: f32, r: f32| {
                let (s, k) = (a * TAU / 5.0).sin_cos();
                c + v(0.0, k * r, s * r)
            };
            let f = i as f32;
            for side in [-1.0f32, 1.0] {
                let mid = c + v(0.22 * side, 0.0, 0.0);
                self.solid.glow = 0.85;
                self.solid.tri(mid, p(f, 0.85), p(f + 0.5, 0.36), v(side, 0.0, 0.0), rgb(0xFF6F7F));
                self.solid.tri(mid, p(f, 0.85), p(f - 0.5, 0.36), v(side, 0.0, 0.0), rgb(0xFFC65E));
                self.solid.glow = 0.0;
            }
            self.solid.rod(&Tf::ID, p(f, 0.85), p(f + 0.5, 0.36), 0.025, 0.025, 4, BRASS);
            self.solid.rod(&Tf::ID, p(f, 0.85), p(f - 0.5, 0.36), 0.025, 0.025, 4, BRASS);
        }
        for s in [-0.6f32, 0.6] {
            self.solid.rod(&Tf::ID, c + v(0.0, -0.6, s), c + v(0.0, -1.15, s), 0.07, 0.01, 6, rgb(0xFFE3B4));
        }
        self.solid.rod(&Tf::ID, c + v(0.0, 0.85, 0.0), v(c.x, 6.7, c.z), 0.014, 0.014, 4, BRASS);
        // Two wooden doors, always open, and steps to the garden.
        for (z, s) in [(1.8f32, -1.0f32), (4.2, 1.0)] {
            let t = Tf::new(v(-3.86, DECK, z), FRAC_PI_2, 0.0, 0.0);
            self.solid.cube(&t, v(-0.04 + s * 0.02, 0.0, -1.1), v(0.04 + s * 0.02, 2.6, 0.0), TEAK);
            for y in [0.25f32, 1.45] {
                self.solid.cube(&t, v(-0.07 + s * 0.02, y, -0.95), v(0.07 + s * 0.02, y + 0.95, -0.15), DARK);
            }
        }
        for i in 0..3 {
            self.wall(v(FRONT + i as f32 * 0.34, -0.6, 9.0), v(FRONT + 0.34 + i as f32 * 0.34, DECK - 0.06 - i as f32 * 0.08, 11.2), TRIM);
        }
        for (x, z, h) in [(-3.4f32, 1.1f32, 1.5f32), (-3.4, 5.1, 1.5), (-3.3, 14.2, 1.8), (-3.3, -8.3, 1.6)] {
            self.plant(v(x, DECK, z), h);
        }
    }

    /// Open to the sky: pillars, a pond with a lotus, a tall brass lamp and a small flowering tree.
    fn courtyard(&mut self) {
        let [x0, x1, z0, z1] = COURT;
        let y = DECK - 0.3;
        self.solid.open = 0.9;
        for (x, z) in [(x0, z0), (x1, z0), (x0, z1), (x1, z1), ((x0 + x1) * 0.5, z0), ((x0 + x1) * 0.5, z1), (x0, 3.0), (x1, 3.0)] {
            let p = v(x + if x < -12.4 { -0.28 } else if x > -12.1 { 0.28 } else { 0.0 }, 0.0, z + if z < 2.0 { -0.28 } else if z > 4.0 { 0.28 } else { 0.0 });
            self.pillar(v(p.x, DECK, p.z), 3.02, 0.95);
            self.pillar(v(p.x, UPPER, p.z), CEIL - UPPER, 0.72);
        }
        let (a, b) = (0.12, UPPER);
        for (p, q) in [(v(x0 - a, b, z0 - a), v(x1 + a, b, z0 - a)), (v(x0 - a, b, z1 + a), v(x1 + a, b, z1 + a)), (v(x0 - a, b, z0 - a), v(x0 - a, b, z1 + a)), (v(x1 + a, b, z0 - a), v(x1 + a, b, z1 + a))] {
            self.railing(p, q);
        }
        for (a, b) in [(v(x0, 0.0, z0), v(x1, 0.0, z0 + 0.5)), (v(x0, 0.0, z1 - 0.5), v(x1, 0.0, z1)), (v(x0, 0.0, z0), v(x0 + 0.5, 0.0, z1)), (v(x1 - 0.5, 0.0, z0), v(x1, 0.0, z1))] {
            self.part(a + v(0.0, y, 0.0), b + v(0.0, y + 0.02, 0.0), rgb(0x8F8272));
        }
        let c = v((x0 + x1) * 0.5, y, 3.0);
        for (a, b) in [(v(-1.25, 0.0, -1.25), v(1.25, 0.42, -1.0)), (v(-1.25, 0.0, 1.0), v(1.25, 0.42, 1.25)), (v(-1.25, 0.0, -1.0), v(-1.0, 0.42, 1.0)), (v(1.0, 0.0, -1.0), v(1.25, 0.42, 1.0))] {
            self.part(c + a, c + b, TRIM);
        }
        self.solid_block(c - v(1.25, 0.0, 1.25), c + v(1.25, 0.42, 1.25));
        self.part(c + v(-1.0, 0.0, -1.0), c + v(1.0, 0.1, 1.0), rgb(0x1F5E6E));
        self.sheet(c.x - 1.0, c.x + 1.0, c.z - 1.0, c.z + 1.0, y + 0.3, 0.5, rgb(0x2B8C96), 0.7);
        for (i, (dx, dz)) in [(-0.55f32, -0.4f32), (0.5, -0.55), (0.35, 0.45), (-0.4, 0.55), (0.0, 0.0)].into_iter().enumerate() {
            let q = c + v(dx, 0.32, dz);
            self.solid.rod(&Tf::ID, q, q + v(0.0, 0.015, 0.0), 0.26, 0.27, 12, LEAF);
            if i % 2 == 0 {
                for k in 0..7 {
                    let a = k as f32 * TAU / 7.0;
                    self.solid.egg(&Tf::new(q + v(a.cos() * 0.07, 0.08, a.sin() * 0.07), -a, 0.0, -0.5), V3::default(), v(0.04, 0.11, 0.05), 6, 0.0, if k % 2 == 0 { rgb(0xF58FB0) } else { rgb(0xFFD3E0) });
                }
            }
        }
        // The brass lamp, five small flames on each of its rings.
        let p = v(x0 + 1.0, y, 1.0);
        for (h, r) in [(0.0f32, 0.3f32), (0.75, 0.2), (1.05, 0.16)] {
            self.solid.rod(&Tf::ID, p + v(0.0, h, 0.0), p + v(0.0, h + 0.06, 0.0), r, r * 1.15, 12, BRASS);
            if h > 0.0 {
                self.solid.glow = 1.0;
                for k in 0..5 {
                    let a = k as f32 * TAU / 5.0;
                    self.solid.egg(&Tf::ID, p + v(a.cos() * r, h + 0.12, a.sin() * r), v(0.022, 0.055, 0.022), 5, 0.0, rgb(0xFFC35E));
                }
                self.solid.glow = 0.0;
            }
        }
        self.solid.rod(&Tf::ID, p, p + v(0.0, 1.3, 0.0), 0.05, 0.03, 8, BRASS);
        self.solid.egg(&Tf::ID, p + v(0.0, 1.36, 0.0), v(0.06, 0.11, 0.06), 8, 0.0, BRASS);
        self.solid_block(p - v(0.2, 0.0, 0.2), p + v(0.2, 1.3, 0.2));
        // Frangipani.
        let t = v(x1 - 1.0, y, z1 - 1.0);
        self.solid.rod(&Tf::ID, t, t + v(0.1, 1.5, 0.0), 0.13, 0.09, 7, rgb(0x8C7A6C));
        self.solid_block(t - v(0.15, 0.0, 0.15), t + v(0.15, 1.5, 0.15));
        for k in 0..6 {
            let a = k as f32 * 1.05;
            let q = t + v(0.1 + a.cos() * 0.8, 2.3 + (k % 2) as f32 * 0.35, a.sin() * 0.8);
            self.solid.rod(&Tf::ID, t + v(0.1, 1.4, 0.0), q, 0.07, 0.04, 5, rgb(0x8C7A6C));
            self.solid.sway = 0.05;
            self.solid.egg(&Tf::ID, q, v(0.48, 0.3, 0.48), 8, 0.14, LEAF);
            for j in 0..6 {
                let b = j as f32 * 1.1 + a;
                self.solid.egg(&Tf::ID, q + v(b.cos() * 0.36, 0.2, b.sin() * 0.36), v(0.08, 0.05, 0.08), 5, 0.0, if j % 2 == 0 { rgb(0xFFF6EC) } else { rgb(0xFBD0DA) });
            }
            self.solid.sway = 0.0;
        }
    }

    /// The big room towards the sea, and the corner for music and books on the other side of the courtyard.
    fn sala(&mut self) {
        self.solid.open = 0.72;
        let y = DECK;
        let c = v(-8.3, y, -5.0);
        for (k, col) in [(2.5f32, rgb(0x8C2F45)), (2.25, rgb(0xE9C78F)), (2.1, rgb(0xA83C55)), (0.9, rgb(0xE9C78F)), (0.75, rgb(0x8C2F45))] {
            self.solid.rod(&Tf::ID, c, c + v(0.0, 0.045 - k * 0.01, 0.0), k, k, 30, col);
        }
        self.sofa(c + v(-2.5, 0.0, 0.0), FRAC_PI_2, 2.4, rgb(0xB84A64));
        self.sofa(c + v(0.0, 0.0, 2.5), 0.0, 2.2, rgb(0xEADCC8));
        self.wall(c + v(-0.6, 0.26, -0.5), c + v(0.6, 0.38, 0.5), TEAK);
        for (dx, dz) in [(-0.5f32, -0.4f32), (0.5, -0.4), (-0.5, 0.4), (0.5, 0.4)] {
            self.solid.rod(&Tf::ID, c + v(dx, 0.0, dz), c + v(dx, 0.3, dz), 0.05, 0.07, 6, DARK);
        }
        // A wide brass bowl with floating flowers.
        self.solid.rod(&Tf::ID, c + v(0.0, 0.38, 0.0), c + v(0.0, 0.48, 0.0), 0.16, 0.3, 16, BRASS);
        for k in 0..9 {
            let a = k as f32 * 2.4;
            let r = 0.05 + (k % 3) as f32 * 0.08;
            self.solid.egg(&Tf::ID, c + v(a.cos() * r, 0.5, a.sin() * r), v(0.06, 0.035, 0.06), 6, 0.0, [rgb(0xE84A7A), rgb(0xFFB84A), rgb(0xFFF1E0)][k % 3]);
        }
        // The television stands on a carved chest by the sea side.
        self.wall(c + v(-1.3, 0.0, -3.8), c + v(1.3, 0.55, -3.3), TEAK);
        for k in 0..4 {
            self.part(c + v(-1.2 + k as f32 * 0.62, 0.08, -3.3), c + v(-0.66 + k as f32 * 0.62, 0.47, -3.27), DARK);
        }
        self.part(c + v(-1.0, 0.62, -3.62), c + v(1.0, 1.8, -3.54), rgb(0x16151C));
        self.solid.glow = 0.3;
        self.part(c + v(-0.94, 0.68, -3.54), c + v(0.94, 1.74, -3.52), rgb(0x8F4A78));
        self.solid.heart_z(c + v(0.0, 1.22, -3.5), 0.28, rgb(0xF7A8B8));
        self.solid.glow = 0.0;
        self.plant(v(-11.7, y, -8.3), 1.9);
        self.plant(v(-4.7, y, -8.3), 1.7);
        self.plant(v(-11.7, y, -0.7), 1.6);
        // Books, an upright piano and an armchair.
        let mut r = Rng::new(9);
        self.wall(v(-16.1, y, 6.5), v(-15.7, y + 2.5, 10.9), DARK);
        for s in 0..5 {
            let h = y + 0.12 + s as f32 * 0.48;
            self.part(v(-16.4, h - 0.05, 6.5), v(-16.1, h, 10.9), TEAK);
            let mut z = 6.6;
            while z < 10.7 {
                let w = r.range(0.11, 0.24);
                self.part(v(-16.36, h, z), v(-16.1, h + r.range(0.26, 0.40), z + w - 0.015), [rgb(0x7A2F45), rgb(0x2F5D50), rgb(0xD9AE62), rgb(0x2B3A67), rgb(0xE9DCD0)][(r.next() % 5) as usize]);
                z += w;
            }
        }
        self.solid_block(v(-16.4, y, 6.5), v(-16.1, y + 2.5, 10.9));
        self.sofa(v(-18.9, y, 8.8), -FRAC_PI_2, 2.0, rgb(0x2F7C78));
        self.wall(v(-19.0, y, 0.6), v(-18.0, y + 0.8, 1.9), rgb(0x1E1A20));
        self.wall(v(-20.3, y, 2.0), v(-19.4, y + 1.25, 4.2), rgb(0x1E1A20));
        self.part(v(-19.4, y + 0.72, 2.1), v(-19.05, y + 0.8, 4.1), rgb(0xFBF8F5));
        for i in 0..14 {
            if i % 7 != 2 && i % 7 != 6 {
                self.part(v(-19.4, y + 0.8, 2.2 + i as f32 * 0.135), v(-19.2, y + 0.83, 2.27 + i as f32 * 0.135), rgb(0x1E1A20));
            }
        }
        self.wall(v(-18.5, y, 2.7), v(-18.0, y + 0.48, 3.5), TEAK);
        self.seat(v(-18.25, y + 0.48, 3.1), -FRAC_PI_2, 0.0);
        self.plant(v(-20.0, y, 5.3), 1.5);
    }

    /// A long table for everybody who will ever visit, under a fan of woven leaves.
    fn dining(&mut self) {
        let d = v(-7.9, DECK, 10.2);
        self.part(d + v(-0.8, 0.72, -2.6), d + v(0.8, 0.82, 2.6), TEAK);
        self.part(d + v(-0.3, 0.82, -2.5), d + v(0.3, 0.83, 2.5), rgb(0xA83C55));
        self.solid_block(d + v(-0.7, 0.0, -2.5), d + v(0.7, 0.82, 2.5));
        for z in [-1.9f32, 1.9] {
            self.solid.rod(&Tf::ID, d + v(0.0, 0.0, z), d + v(0.0, 0.72, z), 0.32, 0.18, 10, DARK);
        }
        for i in 0..3 {
            let z = -1.7 + i as f32 * 1.7;
            self.chair(d + v(-1.3, 0.0, z), FRAC_PI_2, ROSE);
            self.chair(d + v(1.3, 0.0, z), -FRAC_PI_2, ROSE);
            for x in [-0.5f32, 0.5] {
                // Plates on banana leaves.
                self.solid.egg(&Tf::ID, d + v(x, 0.825, z), v(0.2, 0.006, 0.36), 10, 0.0, LEAF);
            }
            let q = d + v(0.0, 0.83, z + if i == 2 { -0.85 } else { 0.85 });
            self.solid.rod(&Tf::ID, q, q + v(0.0, 0.2, 0.0), 0.04, 0.03, 6, BRASS);
            self.solid.glow = 0.95;
            self.solid.egg(&Tf::ID, q + v(0.0, 0.26, 0.0), v(0.025, 0.055, 0.025), 5, 0.0, rgb(0xFFC35E));
            self.solid.glow = 0.0;
        }
        self.wall(v(-9.6, DECK, 14.1), v(-5.4, DECK + 0.95, 14.8), TEAK);
        for i in 0..5 {
            self.part(v(-9.5 + i as f32 * 0.82, DECK + 0.1, 14.07), v(-8.78 + i as f32 * 0.82, DECK + 0.85, 14.1), DARK);
            let q = v(-9.1 + i as f32 * 0.82, DECK + 0.95, 14.45);
            self.solid.rod(&Tf::ID, q, q + v(0.0, 0.28, 0.0), 0.12, 0.07, 9, [rgb(0x2F7C78), BRASS, rgb(0xF4EFEA)][i % 3]);
        }
        self.plant(v(-11.6, DECK, 14.2), 1.9);
        self.plant(v(-4.7, DECK, 14.2), 1.6);
    }

    /// Our bedroom with its four posts, the bath, the little one's room and the landing.
    fn upper_rooms(&mut self) {
        self.solid.open = 0.74;
        let y = UPPER;
        let b = v(-12.2, y, -4.6);
        self.bed(b, FRAC_PI_2, 2.4, ROSE);
        for (dx, dz) in [(0.1f32, -1.32f32), (0.1, 1.32), (2.42, -1.32), (2.42, 1.32)] {
            self.pillar(b + v(dx, 0.0, dz), 2.5, 0.42);
        }
        for (p, q) in [(v(0.04, 2.5, -1.4), v(2.5, 2.6, -1.26)), (v(0.04, 2.5, 1.26), v(2.5, 2.6, 1.4)), (v(0.04, 2.5, -1.4), v(0.16, 2.6, 1.4)), (v(2.36, 2.5, -1.4), v(2.5, 2.6, 1.4))] {
            self.part(b + p, b + q, TEAK);
        }
        // Light cloth over the posts and gathered at the corners.
        self.part(b + v(0.04, 2.6, -1.4), b + v(2.5, 2.63, 1.4), rgb(0xFFF6EE));
        for (dx, dz) in [(0.25f32, -1.3f32), (0.25, 1.3), (2.3, -1.3), (2.3, 1.3)] {
            self.solid.rod(&Tf::ID, b + v(dx, 0.5, dz), b + v(dx, 2.5, dz), 0.05, 0.16, 7, rgb(0xFFF1E8));
        }
        let c = v(-7.9, y, -4.6);
        for (k, col) in [(1.7f32, rgb(0xE9C78F)), (1.5, rgb(0xF6DEDA))] {
            self.solid.rod(&Tf::ID, c, c + v(0.0, 0.04 - k * 0.01, 0.0), k, k, 26, col);
        }
        self.wall(v(-12.2, y, -8.8), v(-10.2, y + 2.3, -8.2), TEAK);
        self.part(v(-11.22, y + 0.1, -8.2), v(-11.18, y + 2.2, -8.17), BRASS);
        self.wall(v(-7.0, y, -8.8), v(-5.0, y + 0.75, -8.3), TEAK);
        self.solid.egg(&Tf::ID, v(-6.0, y + 1.35, -8.78), v(0.5, 0.65, 0.03), 20, 0.0, rgb(0xBFD3DE));
        self.plant(v(-4.6, y, -0.7), 1.4);
        self.solid.glow = SWITCHED;
        self.neon(v(-10.4, y + 2.2, -0.32), 0.42, rgb(0xFF8FA6));
        self.solid.glow = 0.0;
        // The bath looks at the sea through shell windows.
        let t = v(-17.4, y, -6.3);
        for i in 0..22 {
            let p = |i: usize, r: f32| {
                let (s, k) = (i as f32 / 22.0 * TAU).sin_cos();
                t + v(k * r, 0.0, s * r)
            };
            let o = v(0.0, 0.65, 0.0);
            self.solid.quad(p(i, 1.45), p(i + 1, 1.45), p(i + 1, 1.5) + o, p(i, 1.5) + o, (p(i, 1.0) - t).norm(), rgb(0xC98A5A));
            self.solid.quad(p(i, 1.5) + o, p(i + 1, 1.5) + o, p(i + 1, 1.28) + o, p(i, 1.28) + o, v(0.0, 1.0, 0.0), BRASS);
            if i % 4 == 0 {
                self.solid.egg(&Tf::ID, p(i, 0.95) + v(0.0, 0.6, 0.0), v(0.1, 0.03, 0.1), 6, 0.0, if i % 8 == 0 { rgb(0xE84A7A) } else { rgb(0xFFF1E0) });
            }
        }
        self.solid.glow = 0.2;
        self.solid.rod(&Tf::ID, t, t + v(0.0, 0.55, 0.0), 1.3, 1.3, 22, rgb(0x66C3D8));
        self.solid.glow = 0.0;
        self.solid_block(t - v(1.1, 0.0, 1.1), t + v(1.1, 0.3, 1.1));
        for (k, yaw) in [(-0.65f32, FRAC_PI_2), (0.65, -FRAC_PI_2)] {
            self.seat(t + v(k, 0.34, 0.0), yaw, 0.12);
        }
        self.wall(v(-20.3, y, -3.4), v(-19.6, y + 0.85, -0.7), TEAK);
        self.part(v(-20.3, y + 0.85, -3.5), v(-19.5, y + 0.93, -0.6), TRIM);
        for z in [-2.8f32, -1.4] {
            self.solid.rod(&Tf::ID, v(-19.9, y + 0.93, z), v(-19.9, y + 1.06, z), 0.2, 0.32, 14, rgb(0xFFFFFF));
            self.solid.egg(&Tf::ID, v(-20.34, y + 1.95, z), v(0.03, 0.6, 0.45), 18, 0.0, rgb(0xBFD3DE));
        }
        self.plant(v(-13.0, y, -8.3), 1.7);
        // The little one's room.
        self.bed(v(-5.9, y, 14.7), 0.0, 1.4, rgb(0x8FB8E0));
        let c = v(-8.4, y, 10.4);
        for (k, col) in [(1.7f32, rgb(0xF0C95A)), (1.45, rgb(0xFFF1D6))] {
            self.solid.rod(&Tf::ID, c, c + v(0.0, 0.04 - k * 0.01, 0.0), k, k, 24, col);
        }
        // A rocking horse.
        let h = Tf::new(v(-10.9, y, 11.4), 1.0, 0.0, 0.0);
        for s in [-0.2f32, 0.2] {
            for i in 0..6 {
                let p = |i: usize| {
                    let a = (i as f32 - 3.0) * 0.2;
                    v(s, 0.06 + a * a * 0.5, a)
                };
                self.solid.rod(&h, p(i), p(i + 1), 0.03, 0.03, 5, TEAK);
            }
            for z in [-0.28f32, 0.28] {
                self.solid.rod(&h, v(s, 0.1, z), v(s * 0.6, 0.5, z * 0.8), 0.035, 0.05, 6, TRIM);
            }
        }
        self.solid.egg(&h, v(0.0, 0.58, 0.0), v(0.17, 0.17, 0.38), 10, 0.0, TRIM);
        self.solid.rod(&h, v(0.0, 0.62, -0.28), v(0.0, 0.98, -0.46), 0.11, 0.08, 8, TRIM);
        self.solid.egg(&h, v(0.0, 1.0, -0.56), v(0.08, 0.09, 0.17), 8, 0.0, TRIM);
        self.solid.cube(&h, v(-0.18, 0.7, -0.14), v(0.18, 0.78, 0.16), ROSE);
        self.solid_block(v(-11.3, y, 11.0), v(-10.5, y + 0.9, 11.8));
        for i in 0..5 {
            let (x, z, up) = [(-11.7f32, 9.0f32, 0.0f32), (-11.7, 9.4, 0.0), (-11.7, 9.2, 0.34), (-11.3, 8.7, 0.0), (-11.0, 9.6, 0.0)][i];
            self.part(v(x - 0.17, y + up, z - 0.17), v(x + 0.17, y + up + 0.34, z + 0.17), [rgb(0xE2506E), rgb(0xF0B95A), rgb(0x6FBF8F), rgb(0x7FB6F0), rgb(0xB78CFF)][i]);
        }
        self.solid.glow = SWITCHED;
        for k in 0..10 {
            let a = k as f32 * 2.4;
            self.solid.egg(&Tf::ID, v(-8.4 + a.cos() * 2.8, CEIL - 0.03, 10.6 + a.sin() * 3.0), v(0.08, 0.03, 0.08), 5, 0.0, rgb(0xFFF1C0));
        }
        self.solid.glow = 0.0;
        // The landing.
        self.sofa(v(-13.4, y, 9.6), -FRAC_PI_2, 2.0, rgb(0xEADCC8));
        self.plant(v(-13.0, y, 11.5), 1.6);
        self.plant(v(-19.9, y, 0.5), 1.6);
        self.plant(v(-19.9, y, 5.6), 1.6);
    }
}
