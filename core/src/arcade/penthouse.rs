//! Our home on the top three floors of the tower, its long terrace and balconies, the helipad on the roof above it,
//! and the high tower across the street that you jump from.
use super::draw::{mix, rgb, Col};
use super::math::*;
use super::mesh::Tf;
use super::skyscraper::{LIFT, TOWER};
use super::world::*;
use core::f32::consts::{FRAC_PI_2, PI, TAU};

/// How high the three floors are.
pub const LEVELS: [f32; 3] = [48.4, 52.9, 57.4];
/// The tower you jump from: its outside (x0, x1, z0, z1), its roof, and its lift.
pub const SPIRE: [f32; 4] = [-27.0, -11.0, 11.0, 27.0];
pub const PEAK: f32 = 92.0;
pub const SPIRE_LIFT: V3 = v(-19.0, DECK, 24.4);
/// Where the edge is open: the spot on our roof, and the one on the tower.
pub const LEAPS: [V3; 2] = [v(13.4, TOP + DECK, 37.4), v(-19.0, PEAK, 12.0)];
pub const PAD: V3 = v(34.5, TOP + DECK, 39.7);
/// Light that goes out with the lights of a home. The shader knows it by this number.
pub const SWITCHED: f32 = 0.61;

const IVORY: Col = rgb(0xF3EBE4);
const DARK: Col = rgb(0x26232B);
const GOLD: Col = rgb(0xD9AE62);
const OAK: Col = rgb(0x9A6B49);
const WALNUT: Col = rgb(0x5E3B2C);
const WINE: Col = rgb(0x7A2F45);
const ROSE: Col = rgb(0xD98CA0);
const WARM: Col = rgb(0xFFDDAA);

impl World {
    pub(super) fn penthouse(&mut self) {
        let [x0, x1, z0, z1] = TOWER;
        let [a, b, c] = LEVELS;
        self.solid.open = 0.62;
        // Floors: the hall is two storeys high, and the stairs need a hole.
        for (y, rects) in [
            (b, vec![[x0, x1, 41.0, z1], [x0, 22.0, 24.0, 41.0], [25.0, x1, 24.0, 41.0], [22.0, 25.0, 24.0, 33.5], [x0, 25.5, z0, 24.0], [40.0, x1, z0, 24.0]]),
            (c, vec![[x0, x1, 41.0, z1], [x0, 22.0, z0, 41.0], [25.0, x1, z0, 41.0], [22.0, 25.0, z0, 33.5]]),
        ] {
            for [p, q, r, s] in rects {
                self.wall(v(p, y - 0.3, r), v(q, y - 0.02, s), IVORY);
                self.boards(p, q, r, s, y);
            }
        }
        // Marble in the hall.
        for i in 0..16 {
            for j in 0..16 {
                let (x, z) = (x0 + i as f32 * 2.0, z0 + j as f32 * 2.0);
                self.part(v(x + 0.01, a - 0.02, z + 0.01), v(x + 1.99, a, z + 1.99), if (i + j) % 2 == 0 { rgb(0xF1EAE6) } else { rgb(0xE2D5D2) });
            }
        }
        // Glass all round, in gold frames. The doors to the outside are gaps in it.
        for (k, y) in LEVELS.into_iter().enumerate() {
            let top = y + 4.2;
            let north: &[(f32, f32)] = if k == 0 { &[(12.0, 30.0), (34.0, 44.0)] } else { &[(12.0, 44.0)] };
            for &(p, q) in north {
                self.pane(v(p, y, z0 + 0.06), v(q, top, z0 + 0.12));
            }
            let west: &[(f32, f32)] = if k == 1 { &[(13.0, 20.0), (22.5, 36.0)] } else { &[(13.0, 36.0)] };
            let east: &[(f32, f32)] = if k == 2 { &[(13.0, 20.0), (22.5, 36.0)] } else { &[(13.0, 36.0)] };
            for &(p, q) in west {
                self.pane(v(x0 + 0.06, y, p), v(x0 + 0.12, top, q));
            }
            for &(p, q) in east {
                self.pane(v(x1 - 0.12, y, p), v(x1 - 0.06, top, q));
            }
            for i in 0..=8 {
                let x = x0 + i as f32 * 4.0;
                self.part(v(x - 0.06, y, z0), v(x + 0.06, top, z0 + 0.2), GOLD);
            }
            for i in 0..=5 {
                let z = 14.0 + i as f32 * 4.4;
                self.part(v(x0, y, z - 0.05), v(x0 + 0.18, top, z + 0.05), GOLD);
                self.part(v(x1 - 0.18, y, z - 0.05), v(x1, top, z + 0.05), GOLD);
            }
            self.wall(v(x0, y, 36.0), v(x0 + 0.3, top, z1), IVORY);
            self.wall(v(x1 - 0.3, y, 36.0), v(x1, top, z1), IVORY);
            self.wall(v(x0, y, z1 - 0.3), v(x1, top, z1), IVORY);
            // The edge of each floor, seen from the street.
            self.part(v(x0 - 0.25, top - 0.02, z0 - 0.25), v(x1 + 0.25, top + 0.28, z0 + 0.02), rgb(0xB9ABB0));
            self.part(v(x0 - 0.25, top - 0.02, z0), v(x0 + 0.02, top + 0.28, z1), rgb(0xB9ABB0));
            self.part(v(x1 - 0.02, top - 0.02, z0), v(x1 + 0.25, top + 0.28, z1), rgb(0xB9ABB0));
            self.cabin(v(LIFT.x, y, LIFT.z), y + 3.0, y + 4.2);
            self.wall(v(LIFT.x + 1.75, y, 40.0), v(LIFT.x + 1.95, top, z1), IVORY);
            self.wall(v(x0, y, 40.0), v(LIFT.x - 1.6, top, 40.3), IVORY);
        }
        self.part(v(x0, TOP - 0.3, z0), v(x1, TOP - 0.28, z1), IVORY);
        self.stairs(a, b);
        self.stairs(b, c);
        self.ceiling_lights();
        self.hall(a);
        self.rooms(b);
        self.leisure(c);
        self.outside();
        self.solid.open = 1.0;
        self.start[3] = v(20.8, a, 37.4);
    }
    /// Long oak boards.
    fn boards(&mut self, x0: f32, x1: f32, z0: f32, z1: f32, y: f32) {
        let n = ((x1 - x0) / 0.9).ceil() as usize;
        for i in 0..n {
            let (p, q) = (lerp(x0, x1, i as f32 / n as f32), lerp(x0, x1, (i + 1) as f32 / n as f32));
            self.part(v(p + 0.01, y - 0.02, z0), v(q - 0.01, y, z1), mix(rgb(0xA27250), rgb(0xBE8F68), ((i * 7) % 5) as f32 / 4.0));
        }
    }
    fn stairs(&mut self, y0: f32, y1: f32) {
        let n = 18;
        for i in 0..n {
            let (y, z) = (lerp(y0, y1, (i + 1) as f32 / n as f32), 41.0 - i as f32 * 7.5 / n as f32);
            self.wall(v(22.1, y - 0.28, z - 7.5 / n as f32), v(24.9, y - 0.03, z), IVORY);
            self.part(v(22.7, y - 0.03, z - 7.5 / n as f32), v(24.3, y, z), WINE);
            self.solid.glow = SWITCHED;
            self.part(v(22.1, y - 0.24, z), v(24.9, y - 0.2, z + 0.015), WARM);
            self.solid.glow = 0.0;
        }
        // Gold rails beside the steps, and glass round the hole above.
        for x in [22.05f32, 24.95] {
            self.solid.rod(&Tf::ID, v(x, y0 + 1.0, 41.0), v(x, y1 + 1.0, 33.5), 0.045, 0.045, 8, GOLD);
            for i in 0..=6 {
                let k = i as f32 / 6.0;
                let p = v(x, lerp(y0, y1, k), lerp(41.0, 33.5, k));
                self.solid.rod(&Tf::ID, p, p + v(0.0, 1.0, 0.0), 0.025, 0.025, 5, GOLD);
            }
            self.pane(v(x - 0.03, y1, 33.5), v(x + 0.03, y1 + 1.0, 41.0));
            self.part(v(x - 0.04, y1 + 1.0, 33.5), v(x + 0.04, y1 + 1.06, 41.0), GOLD);
        }
        self.pane(v(22.0, y1, 40.97), v(25.0, y1 + 1.0, 41.03));
        self.part(v(22.0, y1 + 1.0, 40.96), v(25.0, y1 + 1.06, 41.04), GOLD);
    }
    /// One lamp for each part of each floor. Only the three nearest are lit at a time.
    fn ceiling_lights(&mut self) {
        let mut all = Vec::new();
        for (k, y) in LEVELS.into_iter().enumerate() {
            for (x, z) in [(17.5f32, 18.5f32), (17.5, 29.0), (19.8, 37.5), (30.0, 28.5), (39.0, 28.5), (32.0, 38.5), (40.0, 39.0), (30.0, 18.5), (38.5, 18.5)] {
                let high = k == 0 && x > 26.0 && z < 24.0;
                if k == 1 && x > 26.0 && z < 24.0 {
                    continue;
                }
                all.push([x, y + if high { 4.4 } else { 3.3 }, z, 1.0]);
                if high {
                    continue;
                }
                self.solid.glow = SWITCHED;
                self.solid.rod(&Tf::ID, v(x, y + 4.12, z), v(x, y + 4.2, z), 0.42, 0.42, 18, WARM);
                self.solid.glow = 0.0;
                self.solid.rod(&Tf::ID, v(x, y + 4.14, z), v(x, y + 4.2, z), 0.5, 0.5, 18, GOLD);
            }
        }
        all.push([28.0, LEVELS[0] + 3.0, 9.0, 1.0]);
        self.lamps[3] = all;
    }
    pub(super) fn chair(&mut self, p: V3, yaw: f32, col: Col) {
        let t = Tf::new(p, yaw, 0.0, 0.0);
        for (x, z) in [(-0.24f32, -0.24f32), (0.24, -0.24), (-0.24, 0.24), (0.24, 0.24)] {
            self.solid.rod(&t, v(x, 0.0, z), v(x, 0.42, z), 0.025, 0.03, 5, GOLD);
        }
        self.solid.cube(&t, v(-0.3, 0.4, -0.3), v(0.3, 0.5, 0.3), col);
        self.solid.cube(&t, v(-0.3, 0.5, 0.22), v(0.3, 1.15, 0.31), col);
        self.blocks.push(Block { a: p - v(0.3, 0.0, 0.3), b: p + v(0.3, 0.5, 0.3), glass: false });
        self.tables.push(self.seats.len());
        self.seat(p + v(0.0, 0.5, 0.0), yaw, 0.02);
    }
    fn round_rug(&mut self, p: V3, r: f32, col: Col) {
        for (k, c) in [(1.0f32, col), (0.86, mix(col, IVORY, 0.55)), (0.8, col)] {
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.03 - k * 0.01, 0.0), r * k, r * k, 30, c);
        }
    }
    /// A picture in a gold frame on a wall that looks along `s` (-1 or 1) in z.
    fn picture(&mut self, c: V3, w: f32, h: f32, s: f32, i: usize) {
        let col = [[0x2B3A67, 0xF2A25C], [0x7A2F45, 0xF7C6D0], [0x2F5D50, 0xF1D9A0], [0x4A2F6B, 0xE88AA2]][i % 4];
        let slab = |me: &mut World, w: f32, h: f32, d: f32, c2: Col| me.part(v(c.x - w, c.y - h, c.z.min(c.z + s * d)), v(c.x + w, c.y + h, c.z.max(c.z + s * d)), c2);
        slab(self, w + 0.07, h + 0.07, 0.04, GOLD);
        slab(self, w, h, 0.05, rgb(col[0]));
        let t = Tf::new(v(c.x, c.y - h * 0.1, c.z + s * 0.05), 0.0, 0.0, 0.0);
        self.solid.egg(&t, v(w * 0.25, h * 0.3, 0.0), v(h * 0.3, h * 0.3, 0.015), 12, 0.0, rgb(col[1]));
        self.solid.egg(&t, v(-w * 0.2, -h * 0.55, 0.0), v(w * 0.7, h * 0.3, 0.012), 12, 0.0, mix(rgb(col[0]), rgb(col[1]), 0.45));
    }
    /// A bed for two with its head at `p`, its foot towards `yaw`.
    pub(super) fn bed(&mut self, p: V3, yaw: f32, wide: f32, col: Col) {
        let t = Tf::new(p, yaw, 0.0, 0.0);
        let w = wide * 0.5;
        self.solid.cube(&t, v(-w - 0.15, 0.0, 0.0), v(w + 0.15, 1.5, 0.16), mix(col, DARK, 0.25));
        for i in 0..6 {
            let x = -w + (i as f32 + 0.5) * wide / 6.0;
            self.solid.egg(&t, v(x, 0.95, 0.0), v(wide / 13.0, 0.42, 0.07), 8, 0.0, col);
        }
        self.solid.cube(&t, v(-w, 0.08, -2.3), v(w, 0.34, 0.0), WALNUT);
        self.solid.cube(&t, v(-w + 0.04, 0.34, -2.26), v(w - 0.04, 0.55, 0.0), rgb(0xFBF6F1));
        for k in [-0.5f32, 0.5] {
            self.solid.egg(&t, v(k * w, 0.64, -0.32), v(w * 0.42, 0.12, 0.24), 12, 0.0, rgb(0xFFFFFF));
            self.solid.egg(&t, v(k * w, 0.70, -0.12), v(w * 0.3, 0.16, 0.12), 10, 0.0, col);
        }
        let (a, b) = (t.at(v(-w, 0.0, -2.3)), t.at(v(w, 0.55, 0.16)));
        self.blocks.push(Block { a: v(a.x.min(b.x), a.y, a.z.min(b.z)), b: v(a.x.max(b.x), b.y, a.z.max(b.z)), glass: false });
        for k in [-0.5f32, 0.5] {
            let p = t.at(v(k * w, 0.72, -1.95));
            self.seats.push(Seat { p, yaw, rest: Rest::Bed, lean: FRAC_PI_2 });
        }
        for k in [-1.0f32, 1.0] {
            let q = t.at(v(k * (w + 0.5), 0.0, -0.35));
            self.wall(q - v(0.25, 0.0, 0.25), q + v(0.25, 0.55, 0.25), WALNUT);
            self.solid.rod(&Tf::ID, q + v(0.0, 0.55, 0.0), q + v(0.0, 0.85, 0.0), 0.04, 0.04, 6, GOLD);
            self.solid.glow = SWITCHED;
            self.solid.rod(&Tf::ID, q + v(0.0, 0.8, 0.0), q + v(0.0, 1.12, 0.0), 0.2, 0.13, 12, WARM);
            self.solid.glow = 0.0;
        }
    }

    /// The lowest floor: the hall with its chandelier, the fire, the piano, the long table and the kitchen.
    fn hall(&mut self, y: f32) {
        let c = v(32.8, y, 18.4);
        self.round_rug(c, 4.3, rgb(0xB8677C));
        self.sofa(v(29.4, y, 18.4), FRAC_PI_2, 2.6, rgb(0xEADCD8));
        self.sofa(v(36.2, y, 18.4), -FRAC_PI_2, 2.6, rgb(0xEADCD8));
        self.sofa(v(32.8, y, 21.6), 0.0, 2.8, rgb(0xB84A64));
        self.solid.rod(&Tf::ID, c, c + v(0.0, 0.4, 0.0), 0.5, 0.7, 20, GOLD);
        self.solid.rod(&Tf::ID, c + v(0.0, 0.4, 0.0), c + v(0.0, 0.46, 0.0), 1.05, 1.05, 24, rgb(0xFBF6F4));
        self.solid_block(c - v(0.9, 0.0, 0.9), c + v(0.9, 0.46, 0.9));
        for k in 0..7 {
            let a = k as f32 * 0.9;
            self.solid.egg(&Tf::ID, c + v(a.cos() * 0.13, 0.66 + (k % 3) as f32 * 0.05, a.sin() * 0.13), v(0.08, 0.08, 0.08), 7, 0.1, if k % 3 == 0 { rgb(0xFFF1EC) } else { rgb(0xE2506E) });
        }
        self.solid.rod(&Tf::ID, c + v(0.0, 0.46, 0.0), c + v(0.0, 0.62, 0.0), 0.07, 0.1, 10, rgb(0xCFE6EE));
        // A chandelier through both storeys.
        for (r, h) in [(2.1f32, 5.0f32), (1.6, 5.5), (1.1, 6.0), (0.6, 6.5)] {
            let p = |i: usize| {
                let (s, k) = (i as f32 / 22.0 * TAU).sin_cos();
                v(c.x + k * r, y + h, c.z + s * r)
            };
            for i in 0..22 {
                self.solid.rod(&Tf::ID, p(i), p(i + 1), 0.035, 0.035, 4, GOLD);
                self.solid.glow = SWITCHED;
                self.solid.egg(&Tf::ID, p(i) - v(0.0, 0.2, 0.0), v(0.06, 0.18, 0.06), 5, 0.0, rgb(0xFFE6BC));
                self.solid.glow = 0.0;
            }
        }
        self.solid.rod(&Tf::ID, v(c.x, y + 5.0, c.z), v(c.x, y + 8.7, c.z), 0.03, 0.03, 5, GOLD);
        // A long fire in a wall of dark stone.
        self.wall(v(40.9, y, 16.2), v(43.6, y + 8.6, 20.6), rgb(0x3A343D));
        self.part(v(40.84, y + 0.5, 16.9), v(40.9, y + 1.3, 19.9), rgb(0x120F14));
        self.solid.glow = 0.95;
        for k in 0..9 {
            self.solid.egg(&Tf::ID, v(40.84, y + 0.68 + (k % 3) as f32 * 0.07, 17.1 + k as f32 * 0.32), v(0.05, 0.16 + (k % 2) as f32 * 0.08, 0.13), 6, 0.0, if k % 2 == 0 { rgb(0xFF9A4A) } else { rgb(0xFFC35E) });
        }
        self.neon(v(33.0, y + 7.0, 24.0 - 0.06), 0.9, rgb(0xFF6F91));
        self.solid.glow = 0.0;
        // The grand piano by the window.
        let t = Tf::new(v(16.6, y, 17.6), 0.5, 0.0, 0.0);
        for i in 0..14 {
            let k = i as f32 / 13.0;
            let w = lerp(0.95, 0.35, k * k);
            self.solid.cube(&t, v(-0.95, 0.72, -0.9 - k * 1.5), v(-0.95 + w * 2.0, 1.02, -0.78 - k * 1.5), rgb(0x17141B));
        }
        self.solid.cube(&t, v(-0.95, 0.66, -0.85), v(0.95, 0.95, 0.0), rgb(0x17141B));
        self.solid.cube(&t, v(-0.85, 0.9, -0.3), v(0.85, 0.97, -0.02), rgb(0xFBF8F5));
        for i in 0..18 {
            if i % 7 != 2 && i % 7 != 6 {
                let x = -0.8 + i as f32 * 0.094;
                self.solid.cube(&t, v(x, 0.97, -0.3), v(x + 0.045, 0.99, -0.14), DARK);
            }
        }
        self.solid.cube(&t.then(&Tf::new(v(-0.95, 1.02, -1.5), 0.0, 0.0, -0.75)), v(0.0, 0.0, -0.8), v(1.7, 0.05, 0.7), rgb(0x17141B));
        for (x, z) in [(-0.8f32, -0.3f32), (0.8, -0.3), (-0.5, -2.0)] {
            self.solid.rod(&t, v(x, 0.0, z), v(x, 0.7, z), 0.06, 0.09, 8, rgb(0x17141B));
        }
        self.solid_block(v(15.3, y, 15.2), v(17.4, y + 1.0, 17.6));
        let s = t.at(v(0.0, 0.0, 0.75));
        self.solid.cube(&Tf::new(s, 0.5, 0.0, 0.0), v(-0.6, 0.36, -0.2), v(0.6, 0.48, 0.2), WINE);
        self.solid_block(s - v(0.35, 0.0, 0.25), s + v(0.35, 0.48, 0.25));
        self.seat(s + v(0.0, 0.48, 0.0), 0.5, 0.0);
        // A living wall of water and fish between the hall and the kitchen.
        self.wall(v(26.4, y, 34.2), v(35.6, y + 0.8, 34.9), WALNUT);
        self.wall(v(26.4, y + 2.6, 34.2), v(35.6, y + 4.2, 34.9), WALNUT);
        self.solid.glow = 0.12;
        self.wall(v(26.5, y + 0.8, 34.35), v(35.5, y + 2.6, 34.75), rgb(0x1F6A98));
        self.solid.glow = 0.5;
        let mut r = Rng::new(77);
        for k in 0..26 {
            let (p, s) = (v(r.range(26.9, 35.1), y + r.range(1.1, 2.4), if k % 2 == 0 { 34.34 } else { 34.76 }), r.range(0.07, 0.13));
            let col = [rgb(0xFF8A4A), rgb(0xFFD15E), rgb(0xFF6F91), rgb(0xF4F0FF)][k % 4];
            self.solid.egg(&Tf::ID, p, v(s * 1.5, s * 0.8, 0.02), 7, 0.0, col);
            self.solid.tri(p + v(s * 1.3, 0.0, 0.0), p + v(s * 2.3, s * 0.8, 0.0), p + v(s * 2.3, -s * 0.8, 0.0), v(0.0, 0.0, if k % 2 == 0 { -1.0 } else { 1.0 }), col);
        }
        self.solid.glow = 0.0;
        // The dining table: eight chairs, candles down the middle.
        let d = v(36.0, y, 29.0);
        self.part(d + v(-3.2, 0.72, -0.75), d + v(3.2, 0.82, 0.75), WALNUT);
        self.solid_block(d + v(-3.1, 0.0, -0.65), d + v(3.1, 0.82, 0.65));
        for x in [-2.2f32, 2.2] {
            self.solid.rod(&Tf::ID, d + v(x, 0.0, 0.0), d + v(x, 0.72, 0.0), 0.4, 0.16, 12, GOLD);
        }
        for i in 0..4 {
            let x = -2.4 + i as f32 * 1.6;
            self.chair(d + v(x, 0.0, -1.25), PI, ROSE);
            self.chair(d + v(x, 0.0, 1.25), 0.0, ROSE);
            for z in [-0.48f32, 0.48] {
                self.solid.rod(&Tf::ID, d + v(x, 0.82, z), d + v(x, 0.84, z), 0.2, 0.22, 14, rgb(0xFFFFFF));
            }
            if i < 3 {
                let q = d + v(x + 0.8, 0.82, 0.0);
                self.solid.rod(&Tf::ID, q, q + v(0.0, 0.26, 0.0), 0.05, 0.03, 7, GOLD);
                self.solid.rod(&Tf::ID, q + v(0.0, 0.26, 0.0), q + v(0.0, 0.46, 0.0), 0.022, 0.022, 6, rgb(0xFFF6EA));
                self.solid.glow = 0.95;
                self.solid.egg(&Tf::ID, q + v(0.0, 0.51, 0.0), v(0.02, 0.05, 0.02), 5, 0.0, rgb(0xFFC35E));
                self.solid.glow = 0.0;
            }
        }
        // The kitchen: a wall of cupboards, the fridge and a marble island.
        let (cup, stone) = (rgb(0x8C3A52), rgb(0xF0ECE8));
        self.wall(v(27.0, y, 43.8), v(39.6, y + 0.9, 44.7), cup);
        self.part(v(27.0, y + 0.9, 43.75), v(39.6, y + 0.98, 44.7), stone);
        self.part(v(27.0, y + 2.1, 44.1), v(39.6, y + 3.2, 44.7), cup);
        for i in 0..14 {
            let x = 27.05 + i as f32 * 0.9;
            for (p, q, z) in [(0.08f32, 0.84f32, 43.77f32), (2.14, 3.16, 44.07)] {
                self.part(v(x, y + p, z), v(x + 0.82, y + q, z + 0.03), mix(cup, ROSE, 0.22));
                self.part(v(x + 0.36, y + q - 0.1, z - 0.03), v(x + 0.48, y + q - 0.07, z), GOLD);
            }
        }
        self.solid.glow = SWITCHED;
        self.part(v(27.1, y + 2.06, 44.2), v(39.5, y + 2.1, 44.3), WARM);
        self.solid.glow = 0.0;
        self.part(v(32.0, y + 0.98, 43.95), v(33.4, y + 1.0, 44.55), DARK);
        self.fridge(v(40.6, y, 44.1));
        self.wall(v(29.0, y, 39.0), v(36.0, y + 0.92, 40.5), rgb(0xFBF7F4));
        self.part(v(28.8, y + 0.92, 38.8), v(36.2, y + 1.0, 40.7), stone);
        for i in 0..4 {
            let p = v(30.1 + i as f32 * 1.6, y, 38.3);
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.66, 0.0), 0.04, 0.04, 6, GOLD);
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.03, 0.0), 0.24, 0.22, 12, GOLD);
            self.solid.rod(&Tf::ID, p + v(0.0, 0.64, 0.0), p + v(0.0, 0.74, 0.0), 0.25, 0.27, 14, ROSE);
            self.tables.push(self.seats.len());
            self.seat(p + v(0.0, 0.74, 0.0), PI, 0.0);
            self.solid.glow = SWITCHED;
            self.solid.egg(&Tf::ID, v(p.x, y + 2.6, 39.7), v(0.16, 0.2, 0.16), 10, 0.0, rgb(0xFFD9A0));
            self.solid.glow = 0.0;
            self.solid.rod(&Tf::ID, v(p.x, y + 2.75, 39.7), v(p.x, y + 4.2, 39.7), 0.012, 0.012, 4, DARK);
        }
        for (x, z, h) in [(13.2f32, 14.4f32, 2.2f32), (26.6, 14.4, 2.2), (42.9, 14.4, 2.0), (13.2, 30.0, 1.8), (21.3, 24.6, 1.7), (42.8, 25.0, 1.8)] {
            self.plant(v(x, y, z), h);
        }
        self.sofa(v(13.6, y, 26.0), FRAC_PI_2, 2.2, WINE);
        self.round_rug(v(16.2, y, 26.0), 1.9, rgb(0xEAD3CF));
        for (i, x) in [28.0f32, 31.0, 34.0].into_iter().enumerate() {
            self.picture(v(x, y + 3.4, 34.18), 0.9, 0.5, -1.0, i);
        }
    }
    /// A tall fridge that looks along -z. Its food is a list in the app.
    pub(super) fn fridge(&mut self, p: V3) {
        self.wall(p + v(-0.75, 0.0, -0.45), p + v(0.75, 2.5, 0.5), rgb(0xD9DEE2));
        self.part(p + v(-0.01, 0.05, -0.47), p + v(0.01, 2.45, -0.45), DARK);
        for x in [-0.1f32, 0.07] {
            self.part(p + v(x, 0.8, -0.53), p + v(x + 0.04, 1.8, -0.5), GOLD);
        }
        self.solid.heart_z(p + v(0.38, 1.7, -0.47), 0.13, rgb(0xE24A63));
        self.fridges.push(p + v(0.0, 0.0, -1.1));
    }

    /// The middle floor: our bedroom, the little one's room, the bath and the library over the hall.
    fn rooms(&mut self, y: f32) {
        let top = y + 4.2;
        // Our room, in the corner with the most sky. Its door is at x 17..18.6.
        self.wall(v(12.3, y, 24.0), v(17.0, top, 24.25), IVORY);
        self.wall(v(18.6, y, 24.0), v(25.7, top, 24.25), IVORY);
        self.wall(v(17.0, y + 2.7, 24.0), v(18.6, top, 24.25), IVORY);
        self.wall(v(25.45, y, 13.2), v(25.7, top, 24.0), IVORY);
        self.bed(v(21.6, y, 23.8), 0.0, 2.5, ROSE);
        self.solid.rod(&Tf::ID, v(21.6, y, 20.4), v(21.6, y + 0.02, 20.4), 2.9, 2.9, 30, rgb(0xF6DEDA));
        self.solid.glow = SWITCHED;
        self.neon(v(21.6, y + 2.6, 23.95), 0.6, rgb(0xFF8FA6));
        self.solid.glow = 0.0;
        self.sofa(v(15.4, y, 15.6), 0.35, 1.6, rgb(0xEADCD8));
        self.plant(v(24.7, y, 14.2), 1.9);
        self.wall(v(25.0, y, 16.6), v(25.42, y + 0.8, 19.4), WALNUT);
        self.solid.egg(&Tf::ID, v(25.4, y + 1.7, 18.0), v(0.03, 0.75, 0.55), 20, 0.0, rgb(0xBFD3DE));
        // The little one's room: a small bed, a tent, blocks and a moon.
        let pale = rgb(0xCFE0EE);
        self.wall(v(12.3, y, 32.6), v(21.6, top, 32.85), pale);
        self.wall(v(21.4, y, 24.25), v(21.65, top, 27.0), pale);
        self.wall(v(21.4, y, 28.6), v(21.65, top, 32.6), pale);
        self.wall(v(21.4, y + 2.7, 27.0), v(21.65, top, 28.6), pale);
        self.bed(v(14.4, y, 32.4), 0.0, 1.5, rgb(0x8FB8E0));
        self.round_rug(v(17.8, y, 28.4), 1.6, rgb(0xF0C95A));
        let t = v(19.8, y, 31.2);
        for k in 0..5 {
            let p = |k: usize| t + v((k as f32 * TAU / 5.0).cos() * 0.95, 0.0, (k as f32 * TAU / 5.0).sin() * 0.95);
            let (a, b, c) = (p(k), p(k + 1), t + v(0.0, 2.0, 0.0));
            if k != 3 {
                self.solid.tri(a, b, c, (b - a).cross(c - a).norm(), if k % 2 == 0 { rgb(0xF7A8B8) } else { IVORY });
            }
        }
        self.solid_block(t - v(0.7, 0.0, 0.7), t + v(0.7, 1.2, 0.7));
        for (i, (x, z, h)) in [(16.4f32, 30.6f32, 0.0f32), (16.8, 30.6, 0.0), (16.6, 30.6, 0.34), (18.9, 26.4, 0.0), (19.3, 26.0, 0.0)].into_iter().enumerate() {
            self.part(v(x - 0.17, y + h, z - 0.17), v(x + 0.17, y + h + 0.34, z + 0.17), [rgb(0xE2506E), rgb(0xF0B95A), rgb(0x6FBF8F), rgb(0x7FB6F0), rgb(0xB78CFF)][i]);
        }
        self.solid.glow = SWITCHED;
        self.solid.egg(&Tf::ID, v(14.4, y + 2.7, 32.5), v(0.42, 0.42, 0.06), 16, 0.0, rgb(0xFFE9B0));
        for k in 0..12 {
            let a = k as f32 * 2.4;
            self.solid.egg(&Tf::ID, v(17.0 + a.cos() * 3.4, y + 4.17, 28.4 + a.sin() * 2.9), v(0.07, 0.03, 0.07), 5, 0.0, rgb(0xFFF1C0));
        }
        self.solid.glow = 0.0;
        // The library, on the gallery over the hall.
        self.pane(v(25.7, y, 23.97), v(40.0, y + 1.05, 24.03));
        self.part(v(25.7, y + 1.05, 23.95), v(40.0, y + 1.12, 24.05), GOLD);
        self.pane(v(39.97, y, 13.2), v(40.03, y + 1.05, 24.0));
        self.part(v(39.95, y + 1.05, 13.2), v(40.05, y + 1.12, 24.0), GOLD);
        let mut r = Rng::new(31);
        self.wall(v(26.6, y, 32.5), v(43.6, y + 3.4, 33.0), WALNUT);
        for shelf in 0..6 {
            let h = y + 0.25 + shelf as f32 * 0.52;
            self.part(v(26.7, h - 0.05, 32.2), v(43.5, h, 32.5), OAK);
            let mut x = 26.8;
            while x < 43.2 {
                let w = r.range(0.10, 0.22);
                self.part(v(x, h, 32.26), v(x + w - 0.015, h + r.range(0.27, 0.42), 32.5), [rgb(0x7A2F45), rgb(0x2F5D50), rgb(0xD9AE62), rgb(0x2B3A67), rgb(0xE9DCD0), rgb(0xB8677C)][(r.next() % 6) as usize]);
                x += w + if r.f() < 0.08 { 0.35 } else { 0.0 };
            }
        }
        self.solid_block(v(26.6, y, 32.2), v(43.6, y + 3.4, 32.5));
        self.sofa(v(30.6, y, 28.6), 0.0, 2.2, rgb(0x2F5D50));
        self.sofa(v(37.6, y, 28.6), 0.0, 2.2, rgb(0x2F5D50));
        self.round_rug(v(34.1, y, 27.0), 2.0, WINE);
        // The bath: a round tub, two basins and a wall of green tiles.
        self.wall(v(26.4, y, 35.4), v(26.65, top, 44.7), IVORY);
        self.wall(v(26.65, y, 35.4), v(33.0, top, 35.65), IVORY);
        self.wall(v(34.8, y, 35.4), v(43.7, top, 35.65), IVORY);
        self.wall(v(33.0, y + 2.7, 35.4), v(34.8, top, 35.65), IVORY);
        self.part(v(26.66, y, 44.6), v(43.7, y + 2.2, 44.69), rgb(0x3E7468));
        let b = v(39.6, y, 41.0);
        for i in 0..24 {
            let p = |i: usize, r: f32| {
                let (s, c) = (i as f32 / 24.0 * TAU).sin_cos();
                b + v(c * r, 0.0, s * r)
            };
            let (o, h) = (v(0.0, 0.7, 0.0), 1.9);
            self.solid.quad(p(i, h), p(i + 1, h), p(i + 1, h) + o, p(i, h) + o, (p(i, 1.0) - b).norm(), rgb(0xFBF7F4));
            self.solid.quad(p(i, h) + o, p(i + 1, h) + o, p(i + 1, 1.6) + o, p(i, 1.6) + o, v(0.0, 1.0, 0.0), GOLD);
            if i % 3 == 0 {
                let q = p(i, 1.25) + v(0.0, 0.66, 0.0);
                self.solid.egg(&Tf::ID, q, v(0.3, 0.16, 0.3), 8, 0.15, rgb(0xFFFFFF));
            }
        }
        self.solid.glow = 0.22;
        self.solid.rod(&Tf::ID, b, b + v(0.0, 0.6, 0.0), 1.62, 1.62, 24, rgb(0x66C3D8));
        self.solid.glow = 0.0;
        self.solid_block(b - v(1.5, 0.0, 1.5), b + v(1.5, 0.3, 1.5));
        for (k, yaw) in [(-0.9f32, FRAC_PI_2), (0.9, -FRAC_PI_2)] {
            self.seat(b + v(k, 0.34, 0.0), yaw, 0.12);
        }
        self.wall(v(27.6, y, 43.7), v(33.4, y + 0.85, 44.6), WALNUT);
        self.part(v(27.5, y + 0.85, 43.65), v(33.5, y + 0.93, 44.6), IVORY);
        for x in [29.0f32, 32.0] {
            self.solid.rod(&Tf::ID, v(x, y + 0.93, 44.1), v(x, y + 1.06, 44.1), 0.22, 0.34, 16, rgb(0xFFFFFF));
            self.solid.egg(&Tf::ID, v(x, y + 2.1, 44.58), v(0.55, 0.7, 0.03), 22, 0.0, rgb(0xBFD3DE));
        }
        self.plant(v(43.0, y, 36.6), 1.8);
        self.picture(v(15.0, y + 2.1, 24.27), 0.9, 0.6, 1.0, 1);
    }

    /// The upper floor: the cinema, a billiard table, the bar, a place to move and a telescope.
    fn leisure(&mut self, y: f32) {
        let top = y + 4.2;
        let red = rgb(0x4A1F2E);
        self.wall(v(26.4, y, 31.0), v(26.65, top, 44.7), red);
        self.wall(v(26.65, y, 31.0), v(32.0, top, 31.25), red);
        self.wall(v(34.0, y, 31.0), v(43.7, top, 31.25), red);
        self.wall(v(32.0, y + 2.7, 31.0), v(34.0, top, 31.25), red);
        // The screen.
        self.part(v(43.5, y + 0.9, 33.0), v(43.68, y + 3.7, 43.4), DARK);
        // A film: two hills, a moon and its light on the sea.
        self.solid.glow = 0.2;
        for (k, c) in [0x3A2A66, 0x5A3A7A, 0x8A4A7E, 0xC46A7A].into_iter().enumerate() {
            let h = y + 3.6 - k as f32 * 0.42;
            self.part(v(43.46, h - 0.43, 33.2), v(43.5, h, 43.2), rgb(c));
        }
        self.part(v(43.46, y + 1.0, 33.2), v(43.5, y + 1.95, 43.2), rgb(0x2B3A67));
        self.solid.egg(&Tf::ID, v(43.45, y + 1.95, 35.2), v(0.01, 0.5, 1.7), 14, 0.0, rgb(0x1E1A38));
        self.solid.egg(&Tf::ID, v(43.45, y + 1.95, 42.0), v(0.01, 0.75, 1.2), 14, 0.0, rgb(0x1E1A38));
        self.solid.glow = 0.6;
        self.solid.egg(&Tf::ID, v(43.44, y + 2.85, 38.6), v(0.01, 0.34, 0.34), 16, 0.0, rgb(0xFFE9C0));
        for k in 0..6 {
            self.part(v(43.44, y + 1.15 + k as f32 * 0.13, 38.6 - 0.1 - k as f32 * 0.06), v(43.45, y + 1.19 + k as f32 * 0.13, 38.6 + 0.1 + k as f32 * 0.06), rgb(0xFFD79A));
        }
        self.solid.glow = 0.0;
        for (i, x) in [37.6f32, 33.6].into_iter().enumerate() {
            if i == 1 {
                self.wall(v(31.4, y, 33.4), v(34.8, y + 0.3, 43.0), red);
            }
            let h = y + i as f32 * 0.3;
            for z in [35.8f32, 40.4] {
                self.sofa(v(x, h, z), -FRAC_PI_2, 2.6, rgb(0xA83C55));
            }
        }
        // Billiards.
        let c = v(33.5, y, 19.5);
        self.solid_block(c - v(1.6, 0.0, 0.95), c + v(1.6, 0.86, 0.95));
        self.part(c + v(-1.6, 0.55, -0.95), c + v(1.6, 0.8, 0.95), WALNUT);
        self.part(c + v(-1.45, 0.8, -0.8), c + v(1.45, 0.82, 0.8), rgb(0x2E7D5B));
        for (a, b) in [(v(-1.6, 0.8, -0.95), v(1.6, 0.88, -0.8)), (v(-1.6, 0.8, 0.8), v(1.6, 0.88, 0.95)), (v(-1.6, 0.8, -0.8), v(-1.45, 0.88, 0.8)), (v(1.45, 0.8, -0.8), v(1.6, 0.88, 0.8))] {
            self.part(c + a, c + b, WALNUT);
        }
        for (x, z) in [(-1.3f32, -0.7f32), (1.3, -0.7), (-1.3, 0.7), (1.3, 0.7)] {
            self.solid.rod(&Tf::ID, c + v(x, 0.0, z), c + v(x, 0.56, z), 0.08, 0.13, 8, GOLD);
        }
        let balls = [0xE2506E, 0xF0B95A, 0x7FB6F0, 0x6FBF8F, 0xB78CFF, 0xFF8A4A];
        for (i, (a, b)) in [(0, 0), (1, -1), (1, 1), (2, -2), (2, 0), (2, 2)].into_iter().enumerate() {
            self.solid.egg(&Tf::ID, c + v(0.5 + a as f32 * 0.1, 0.87, b as f32 * 0.058), v(0.055, 0.055, 0.055), 8, 0.0, rgb(balls[i]));
        }
        self.solid.egg(&Tf::ID, c + v(-0.8, 0.87, 0.06), v(0.055, 0.055, 0.055), 8, 0.0, rgb(0xFFFFFF));
        // The bar.
        self.wall(v(38.6, y, 25.0), v(39.4, y + 1.05, 30.0), WINE);
        self.part(v(38.4, y + 1.05, 24.8), v(39.6, y + 1.13, 30.2), GOLD);
        self.wall(v(43.2, y, 25.0), v(43.7, y + 2.8, 30.0), WALNUT);
        self.solid.glow = SWITCHED;
        for s in 0..3 {
            self.part(v(43.1, y + 1.0 + s as f32 * 0.6, 25.1), v(43.2, y + 1.03 + s as f32 * 0.6, 29.9), rgb(0xFFB9C8));
        }
        self.solid.glow = 0.0;
        for k in 0..27 {
            let p = v(43.05, y + 1.03 + (k % 3) as f32 * 0.6, 25.3 + (k / 3) as f32 * 0.52);
            let col = [rgb(0x7A2F45), rgb(0xD9AE62), rgb(0x3E7468), rgb(0xCFE6EE)][k % 4];
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.24, 0.0), 0.05, 0.05, 7, col);
            self.solid.rod(&Tf::ID, p + v(0.0, 0.24, 0.0), p + v(0.0, 0.4, 0.0), 0.02, 0.018, 5, col);
        }
        for i in 0..4 {
            let p = v(37.7, y, 25.8 + i as f32 * 1.15);
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.7, 0.0), 0.04, 0.04, 6, GOLD);
            self.solid.rod(&Tf::ID, p + v(0.0, 0.68, 0.0), p + v(0.0, 0.78, 0.0), 0.26, 0.28, 14, ROSE);
            self.seat(p + v(0.0, 0.78, 0.0), FRAC_PI_2, 0.0);
        }
        // A telescope, weights, mats and a mirror wall.
        let p = v(20.0, y, 15.2);
        for k in 0..3 {
            let a = k as f32 * TAU / 3.0;
            self.solid.rod(&Tf::ID, p + v(a.cos() * 0.5, 0.0, a.sin() * 0.5), p + v(0.0, 1.15, 0.0), 0.03, 0.04, 6, OAK);
        }
        self.solid.rod(&Tf::ID, p + v(0.0, 1.05, 0.4), p + v(0.0, 1.75, -0.8), 0.08, 0.14, 12, GOLD);
        self.solid_block(p - v(0.3, 0.0, 0.3), p + v(0.3, 1.2, 0.3));
        for i in 0..3 {
            let z = 25.0 + i as f32 * 2.2;
            self.part(v(13.4, y, z), v(15.4, y + 0.03, z + 0.8), [ROSE, rgb(0x8FB8E0), rgb(0x9CCBA8)][i]);
        }
        self.wall(v(12.5, y, 32.0), v(13.0, y + 0.8, 35.4), DARK);
        for i in 0..8 {
            let z = 32.3 + i as f32 * 0.4;
            for x in [-0.18f32, 0.18] {
                self.solid.rod(&Tf::ID, v(12.75 + x - 0.05, y + 0.9, z), v(12.75 + x + 0.05, y + 0.9, z), 0.11, 0.11, 8, rgb(0x6A6470));
            }
            self.solid.rod(&Tf::ID, v(12.6, y + 0.9, z), v(12.9, y + 0.9, z), 0.03, 0.03, 5, GOLD);
        }
        self.sofa(v(15.2, y, 20.0), FRAC_PI_2, 2.2, rgb(0xEADCD8));
        self.round_rug(v(18.0, y, 20.0), 2.0, rgb(0xB8677C));
        for (x, z) in [(13.2f32, 14.2f32), (27.0, 14.2), (42.9, 14.2), (21.2, 31.4)] {
            self.plant(v(x, y, z), 2.0);
        }
    }

    /// The long terrace, two balconies, and the part of the roof behind the garden with the helipad.
    fn outside(&mut self) {
        self.solid.open = 1.0;
        let [x0, x1, z0, z1] = TOWER;
        let y = LEVELS[0];
        let pale = rgb(0xD9CFD2);
        let ledge = |me: &mut World, x0: f32, x1: f32, z0: f32, z1: f32, y: f32, skip: usize| {
            me.wall(v(x0, y - 0.45, z0), v(x1, y - 0.03, z1), pale);
            let n = ((x1 - x0) / 0.8).ceil() as usize;
            for i in 0..n {
                let (p, q) = (lerp(x0, x1, i as f32 / n as f32), lerp(x0, x1, (i + 1) as f32 / n as f32));
                me.part(v(p + 0.012, y - 0.03, z0), v(q - 0.012, y, z1), mix(rgb(0x8E6A50), rgb(0xB58C6A), ((i * 5) % 7) as f32 / 6.0));
            }
            for (k, (a, b)) in [(v(x0, 0.0, z0), v(x1, 0.0, z0 + 0.06)), (v(x0, 0.0, z0), v(x0 + 0.06, 0.0, z1)), (v(x1 - 0.06, 0.0, z0), v(x1, 0.0, z1)), (v(x0, 0.0, z1 - 0.06), v(x1, 0.0, z1))].into_iter().enumerate() {
                if k == skip {
                    continue;
                }
                me.pane(a + v(0.0, y, 0.0), b + v(0.0, y + 1.05, 0.0));
                me.part(a + v(-0.02, y + 1.05, -0.02), b + v(0.02, y + 1.11, 0.02), GOLD);
                me.solid.glow = SWITCHED;
                me.part(a + v(0.0, y, 0.0), b + v(0.0, y + 0.05, 0.0), WARM);
                me.solid.glow = 0.0;
            }
        };
        ledge(self, x0, x1, 4.6, z0, y, 3);
        ledge(self, 8.0, x0, 16.0, 29.0, LEVELS[1], 2);
        ledge(self, x1, 48.0, 16.0, 29.0, LEVELS[2], 1);
        // A long bright pool along the edge, sun beds, and a table for two.
        self.wall(v(13.0, y, 5.2), v(28.0, y + 0.42, 5.6), rgb(0xFBF7F4));
        self.wall(v(13.0, y, 8.4), v(28.0, y + 0.42, 8.8), rgb(0xFBF7F4));
        self.wall(v(13.0, y, 5.6), v(13.4, y + 0.42, 8.4), rgb(0xFBF7F4));
        self.wall(v(27.6, y, 5.6), v(28.0, y + 0.42, 8.4), rgb(0xFBF7F4));
        self.solid.glow = 0.4;
        self.part(v(13.4, y, 5.6), v(27.6, y + 0.05, 8.4), rgb(0x3FB4D0));
        self.solid.glow = 0.0;
        self.sheet(13.4, 27.6, 5.6, 8.4, y + 0.34, 1.4, rgb(0x49C3DA), 0.55);
        for x in [15.5f32, 18.5, 21.5, 24.5] {
            let t = Tf::new(v(x, y, 11.3), 0.0, 0.0, 0.0);
            self.solid.cube(&t, v(-0.42, 0.18, -1.0), v(0.42, 0.34, 0.4), rgb(0xFBF7F4));
            self.solid.cube(&t.then(&Tf::new(v(0.0, 0.3, 0.4), 0.0, 0.7, 0.0)), v(-0.42, 0.0, -0.06), v(0.42, 0.95, 0.08), ROSE);
            self.solid_block(v(x - 0.42, y, 10.3), v(x + 0.42, y + 0.34, 11.8));
            self.seat(v(x, y + 0.36, 11.45), 0.0, 0.5);
        }
        self.sofa(v(36.5, y, 11.6), 0.0, 2.6, rgb(0xEADCD8));
        self.sofa(v(40.6, y, 8.8), -FRAC_PI_2, 2.6, rgb(0xEADCD8));
        for (x, z) in [(42.9f32, 5.8f32), (29.3, 5.8), (42.9, 12.0), (12.9, 12.0)] {
            self.plant(v(x, y, z), 1.9);
        }
        for (x, z, yaw) in [(9.6f32, 18.5f32, FRAC_PI_2), (9.6, 26.0, FRAC_PI_2)] {
            self.sofa(v(x, LEVELS[1], z), yaw + PI, 1.5, ROSE);
        }
        self.sofa(v(46.2, LEVELS[2], 25.6), FRAC_PI_2, 1.5, ROSE);
        // The roof behind the garden.
        let t = TOP + DECK;
        self.wall(v(x0, TOP - 0.28, z0 + 0.6), v(x1, t - 0.02, z1), rgb(0x6A6470));
        self.part(v(x0 + 0.3, t - 0.02, 34.4), v(x1 - 0.3, t, z1 - 0.3), rgb(0x857D88));
        for (a, b) in [(v(x0, t, z1 - 0.3), v(x1, t + 0.6, z1)), (v(x1 - 0.3, t, 34.4), v(x1, t + 0.6, z1)), (v(x0, t, 38.6), v(x0 + 0.3, t + 0.6, z1)), (v(x0, t, 34.4), v(x0 + 0.3, t + 0.6, 36.2))] {
            self.wall(a, b, pale);
        }
        self.cabin(v(LIFT.x, t, LIFT.z), t + 2.9, t + 3.2);
        self.part(v(LIFT.x - 1.95, t + 3.0, LIFT.z - 2.4), v(LIFT.x + 1.95, t + 3.2, LIFT.z + 2.4), pale);
        // The helipad: a ring, an H made with a heart, lights all round.
        self.solid.rod(&Tf::ID, PAD - v(0.0, 0.02, 0.0), PAD + v(0.0, 0.03, 0.0), 4.5, 4.5, 40, rgb(0x3B3743));
        self.solid.rod(&Tf::ID, PAD, PAD + v(0.0, 0.04, 0.0), 4.1, 4.1, 40, rgb(0xF2C14E));
        self.solid.rod(&Tf::ID, PAD, PAD + v(0.0, 0.05, 0.0), 3.75, 3.75, 40, rgb(0x4A4553));
        for (a, b) in [(v(-1.3, 0.05, -1.5), v(-0.8, 0.065, 1.5)), (v(0.8, 0.05, -1.5), v(1.3, 0.065, 1.5)), (v(-0.8, 0.05, -0.25), v(0.8, 0.065, 0.25))] {
            self.part(PAD + a, PAD + b, rgb(0xFBF7F4));
        }
        self.solid.glow = 0.9;
        for i in 0..14 {
            let (s, c) = (i as f32 / 14.0 * TAU).sin_cos();
            self.solid.egg(&Tf::ID, PAD + v(c * 4.3, 0.07, s * 4.3), v(0.09, 0.06, 0.09), 6, 0.0, if i % 2 == 0 { rgb(0x8FE3B0) } else { rgb(0xFF8FA6) });
        }
        self.solid.glow = 0.0;
        self.springboard(LEAPS[0], FRAC_PI_2 * 3.0);
    }
    /// A board over the edge with an arrow of light. It points towards `yaw`.
    fn springboard(&mut self, p: V3, yaw: f32) {
        let t = Tf::new(p, yaw, 0.0, 0.0);
        self.solid.cube(&t, v(-0.9, 0.0, -2.6), v(0.9, 0.05, 0.9), rgb(0xE2506E));
        self.solid.glow = 0.9;
        for k in 0..3 {
            let z = -0.2 - k as f32 * 0.75;
            for s in [-1.0f32, 1.0] {
                self.solid.quad(t.at(v(0.0, 0.06, z - 0.5)), t.at(v(0.0, 0.06, z - 0.3)), t.at(v(s * 0.55, 0.06, z + 0.1)), t.at(v(s * 0.55, 0.06, z - 0.1)), v(0.0, 1.0, 0.0), rgb(0xFFF1EC));
            }
        }
        self.solid.glow = 0.0;
    }

    /// The tower across the street: a small lobby below, the lift, and an open roof with the board.
    pub(super) fn spire(&mut self) {
        let [x0, x1, z0, z1] = SPIRE;
        let h = 4.8;
        self.solid.sway = -1.0;
        self.solid.cube(&Tf::ID, v(x0, h, z0), v(x1, PEAK - 0.3, z1), rgb(0x566078));
        self.solid.sway = 0.0;
        self.solid_block(v(x0, h, z0), v(x1, PEAK, z1));
        self.part(v(x0 - 0.3, PEAK - 0.3, z0 - 0.3), v(x1 + 0.3, PEAK, z1 + 0.3), rgb(0x857D88));
        self.solid.glow = 0.95;
        for (x, z) in [(x0, z0), (x1, z0), (x0, z1), (x1, z1)] {
            self.part(v(x - 0.14, h, z - 0.14), v(x + 0.14, PEAK - 0.3, z + 0.14), rgb(0xB78CFF));
        }
        self.part(v(x0 - 0.1, h - 0.15, z0 - 0.16), v(x1 + 0.1, h, z0 - 0.02), rgb(0xB78CFF));
        self.solid.glow = 0.0;
        // The lobby.
        self.solid.open = 0.72;
        self.part(v(x0, DECK - 0.02, z0), v(x1, DECK + 0.02, z1), rgb(0x8D86A0));
        for (a, b) in [(v(x0, DECK, z0), v(x0 + 0.3, h, z1)), (v(x1 - 0.3, DECK, z0), v(x1, h, z1)), (v(x0, DECK, z1 - 0.3), v(x1, h, z1)), (v(x0, DECK, z0), v(-21.0, h, z0 + 0.3)), (v(-17.0, DECK, z0), v(x1, h, z0 + 0.3)), (v(-21.0, DECK + 3.0, z0), v(-17.0, h, z0 + 0.3))] {
            self.wall(a, b, rgb(0xCFC6D8));
        }
        self.part(v(-20.0, DECK, z0), v(-18.0, DECK + 0.04, 22.2), rgb(0x5A4A8A));
        self.cabin(SPIRE_LIFT, DECK + 3.0, h);
        self.solid.glow = 0.9;
        for z in [14.0f32, 18.0] {
            self.part(v(x0 + 1.0, h - 0.08, z), v(x1 - 1.0, h - 0.03, z + 0.2), rgb(0xE6DCFF));
        }
        self.solid.glow = 0.0;
        for x in [x0 + 1.2, x1 - 1.2] {
            self.plant(v(x, DECK, z0 + 1.2), 1.7);
            self.sofa(v(x, DECK, 18.0), if x < -19.0 { FRAC_PI_2 } else { -FRAC_PI_2 }, 1.6, rgb(0xB78CFF));
        }
        self.solid.open = 1.0;
        // The roof: glass round it, open only at the board.
        for (a, b) in [(v(x0, PEAK, z0), v(-20.4, PEAK + 1.05, z0 + 0.06)), (v(-17.6, PEAK, z0), v(x1, PEAK + 1.05, z0 + 0.06)), (v(x0, PEAK, z0), v(x0 + 0.06, PEAK + 1.05, z1)), (v(x1 - 0.06, PEAK, z0), v(x1, PEAK + 1.05, z1)), (v(x0, PEAK, z1 - 0.06), v(x1, PEAK + 1.05, z1))] {
            self.pane(a, b);
            self.part(v(a.x - 0.02, PEAK + 1.05, a.z - 0.02), v(b.x + 0.02, PEAK + 1.11, b.z + 0.02), DARK);
        }
        self.cabin(v(SPIRE_LIFT.x, PEAK, SPIRE_LIFT.z), PEAK + 2.9, PEAK + 3.2);
        self.part(v(SPIRE_LIFT.x - 1.95, PEAK + 3.0, SPIRE_LIFT.z - 2.4), v(SPIRE_LIFT.x + 1.95, PEAK + 3.2, SPIRE_LIFT.z + 2.4), rgb(0xCFC6D8));
        self.springboard(LEAPS[1], 0.0);
        self.lamps[2].push([-19.0, PEAK + 3.0, 18.0, 1.0]);
        self.lamps[2].push([-19.0, DECK + 3.6, 17.0, 1.0]);
        self.solid.rod(&Tf::ID, v(-25.5, PEAK, 25.5), v(-25.5, PEAK + 14.0, 25.5), 0.16, 0.05, 7, DARK);
        self.solid.glow = 1.0;
        self.solid.egg(&Tf::ID, v(-25.5, PEAK + 14.1, 25.5), v(0.25, 0.25, 0.25), 8, 0.0, rgb(0xFF4F5E));
        self.solid.glow = 0.0;
    }
}
