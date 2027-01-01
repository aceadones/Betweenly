//! What the city has for two: a café with one very special table, a grocery shop, and parks with a fountain to sit at.
//! And the food: what it looks like, whole or half eaten.
use super::draw::{mix, rgb, Col};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::world::*;
use core::f32::consts::{FRAC_PI_2, PI, TAU};

const CREAM: Col = rgb(0xFBF2EA);
const DARK: Col = rgb(0x26232B);
const GOLD: Col = rgb(0xD9AE62);
const WOOD: Col = rgb(0x9A6B49);
const LEAF: Col = rgb(0x5E9A4E);
const RED: Col = rgb(0xE2405A);

/// Where the café and the shop stand: x0, x1, z0, z1. Both face our tower across the street.
pub const CAFE: [f32; 4] = [11.0, 26.0, -26.0, -11.0];
pub const SHOP: [f32; 4] = [30.0, 45.0, -26.0, -11.0];
const TALL: f32 = 4.6;
/// How many bites there are in anything.
pub const BITES: u8 = 6;

impl World {
    /// A house whose ground floor is a room with a glass front towards +z and an open door in the middle.
    fn corner_shop(&mut self, [x0, x1, z0, z1]: [f32; 4], h: f32, col: Col, wall: Col, sign: Col) {
        self.solid.sway = -1.0;
        self.solid.cube(&Tf::ID, v(x0, TALL + 0.3, z0), v(x1, h, z1), col);
        self.solid.sway = 0.0;
        self.solid_block(v(x0, TALL, z0), v(x1, h, z1));
        self.part(v(x0, TALL, z0), v(x1, TALL + 0.3, z1), CREAM);
        self.solid.open = 0.72;
        for (a, b) in [(v(x0, DECK, z0), v(x0 + 0.3, TALL, z1)), (v(x1 - 0.3, DECK, z0), v(x1, TALL, z1)), (v(x0, DECK, z0), v(x1, TALL, z0 + 0.3))] {
            self.wall(a, b, wall);
        }
        let mid = (x0 + x1) * 0.5;
        for (a, b) in [(x0 + 0.3, mid - 1.5), (mid + 1.5, x1 - 0.3)] {
            self.wall(v(a, DECK, z1 - 0.3), v(b, DECK + 0.5, z1), mix(sign, DARK, 0.45));
            self.pane(v(a, DECK + 0.5, z1 - 0.18), v(b, TALL, z1 - 0.12));
            for k in 0..=3 {
                let x = lerp(a, b, k as f32 / 3.0);
                self.part(v(x - 0.05, DECK, z1 - 0.22), v(x + 0.05, TALL, z1 - 0.08), DARK);
            }
        }
        // A striped awning and the sign.
        let n = 15;
        for i in 0..n {
            let (a, b) = (lerp(x0, x1, i as f32 / n as f32), lerp(x0, x1, (i + 1) as f32 / n as f32));
            let (p, q) = (v(a, TALL - 0.1, z1), v(b, TALL - 0.1, z1));
            let o = v(0.0, -0.75, 1.7);
            self.solid.quad(p, q, q + o, p + o, v(0.0, 0.9, 0.42), if i % 2 == 0 { sign } else { CREAM });
            self.solid.quad(p + o, q + o, q + o - v(0.0, 0.25, 0.0), p + o - v(0.0, 0.25, 0.0), v(0.0, 0.0, 1.0), if i % 2 == 0 { sign } else { CREAM });
        }
        self.solid.open = 1.0;
    }
    pub(super) fn shops(&mut self) {
        self.cafe();
        self.grocery();
    }
    fn cafe(&mut self) {
        let [x0, _, z0, z1] = CAFE;
        self.corner_shop(CAFE, 19.0, rgb(0x8A7478), rgb(0xF3D9D6), rgb(0xD65A7A));
        self.solid.glow = 1.0;
        // A cup with a heart over the door.
        let c = v(18.5, TALL + 1.6, z1 + 0.1);
        for (a, b) in [(v(-0.7, 0.5, 0.0), v(-0.5, -0.5, 0.0)), (v(-0.5, -0.5, 0.0), v(0.5, -0.5, 0.0)), (v(0.5, -0.5, 0.0), v(0.7, 0.5, 0.0)), (v(0.7, 0.5, 0.0), v(-0.7, 0.5, 0.0)), (v(0.65, 0.3, 0.0), v(1.0, 0.2, 0.0)), (v(1.0, 0.2, 0.0), v(0.95, -0.15, 0.0)), (v(0.95, -0.15, 0.0), v(0.58, -0.2, 0.0))] {
            self.solid.rod(&Tf::ID, c + a, c + b, 0.05, 0.05, 6, rgb(0xFFE2C4));
        }
        self.neon(c + v(0.0, 1.0, 0.0), 0.3, rgb(0xFF5D86));
        self.solid.glow = 0.0;
        self.solid.open = 0.72;
        for i in 0..15 {
            self.part(v(x0 + i as f32, DECK - 0.02, z0), v(x0 + i as f32 + 0.985, DECK + 0.02, z1), mix(rgb(0x8A5A3E), rgb(0xA9744F), ((i * 5) % 7) as f32 / 6.0));
        }
        // The table: in the middle, on a red carpet, under an arch of roses.
        let t = v(18.5, DECK, -19.6);
        for (r, col) in [(3.0f32, rgb(0x9C2F4A)), (2.7, rgb(0xF3C9CF)), (2.55, rgb(0xB23A56))] {
            self.solid.rod(&Tf::ID, t, t + v(0.0, 0.05 - r * 0.005, 0.0), r, r, 32, col);
        }
        self.solid.rod(&Tf::ID, t, t + v(0.0, 0.05, 0.0), 0.42, 0.34, 16, GOLD);
        self.solid.rod(&Tf::ID, t, t + v(0.0, 0.78, 0.0), 0.07, 0.07, 10, GOLD);
        self.solid.rod(&Tf::ID, t + v(0.0, 0.42, 0.0), t + v(0.0, 0.8, 0.0), 0.86, 0.8, 24, rgb(0xFFF8F4));
        self.solid.rod(&Tf::ID, t + v(0.0, 0.79, 0.0), t + v(0.0, 0.82, 0.0), 0.8, 0.8, 24, rgb(0xFFF8F4));
        self.solid_block(t - v(0.6, 0.0, 0.6), t + v(0.6, 0.82, 0.6));
        for (k, yaw) in [(-1.25f32, FRAC_PI_2), (1.25, -FRAC_PI_2)] {
            self.date.push(self.seats.len());
            self.chair(t + v(k, 0.0, 0.0), yaw, rgb(0xD65A7A));
        }
        // Three candles and a small vase, out of the way of the plates.
        for (i, x) in [-0.16f32, 0.0, 0.16].into_iter().enumerate() {
            let p = t + v(x, 0.82, -0.46);
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.14 + (i % 2) as f32 * 0.07, 0.0), 0.03, 0.028, 7, CREAM);
            self.solid.glow = 1.0;
            self.solid.egg(&Tf::ID, p + v(0.0, 0.19 + (i % 2) as f32 * 0.07, 0.0), v(0.018, 0.045, 0.018), 6, 0.0, rgb(0xFFC35E));
            self.solid.glow = 0.0;
        }
        let p = t + v(0.0, 0.82, 0.5);
        self.solid.rod(&Tf::ID, p, p + v(0.0, 0.16, 0.0), 0.04, 0.055, 8, rgb(0xCFE6EE));
        for k in 0..5 {
            let a = k as f32 * TAU / 5.0;
            self.solid.egg(&Tf::ID, p + v(a.cos() * 0.06, 0.24 + (k % 2) as f32 * 0.04, a.sin() * 0.06), v(0.05, 0.05, 0.05), 7, 0.12, RED);
        }
        let mut r = Rng::new(12);
        for i in 0..64 {
            let a = (i as f32 + 0.5) / 64.0 * PI;
            let c = t + v(a.cos() * 2.35, a.sin() * 3.4, -1.5);
            let q = c + v(r.range(-0.14, 0.14), r.range(-0.12, 0.12), r.range(-0.16, 0.16));
            let s = r.range(0.13, 0.22);
            self.solid.egg(&Tf::ID, q, v(s, s, s), 7, 0.13, [LEAF, rgb(0xF58FB0), rgb(0xFFE3E8), RED][i % 4]);
            if i % 4 == 0 {
                self.solid.glow = 0.95;
                self.solid.egg(&Tf::ID, q + v(0.0, 0.0, 0.24), v(0.05, 0.05, 0.05), 5, 0.0, rgb(0xFFE0A0));
                self.solid.glow = 0.0;
            }
        }
        for k in [-2.35f32, 2.35] {
            self.solid_block(t + v(k - 0.2, 0.0, -1.7), t + v(k + 0.2, 2.0, -1.3));
        }
        // The counter with cakes behind glass, and shelves of cups.
        self.wall(v(13.0, DECK, -24.0), v(24.0, DECK + 0.6, -23.2), rgb(0x8C3A52));
        self.pane(v(13.1, DECK + 0.6, -23.95), v(23.9, DECK + 1.2, -23.25));
        self.part(v(13.0, DECK + 1.2, -24.0), v(24.0, DECK + 1.28, -23.2), WOOD);
        for i in 0..8 {
            let q = Tf::new(v(13.9 + i as f32 * 1.3, DECK + 0.62, -23.6), 0.3, 0.0, 0.0).scaled(1.3);
            food(&mut self.solid, &q, [1, 9, 5, 15, 1, 6, 9, 1][i], 1.0);
        }
        for s in 0..3 {
            let y = DECK + 1.7 + s as f32 * 0.7;
            self.part(v(13.4, y, -25.68), v(23.6, y + 0.05, -25.3), WOOD);
            for i in 0..14 {
                let p = v(13.8 + i as f32 * 0.72, y + 0.05, -25.5);
                self.solid.rod(&Tf::ID, p, p + v(0.0, 0.2, 0.0), 0.07, 0.1, 8, [CREAM, rgb(0xF2A3B3), rgb(0x8FB8E0), GOLD][(i + s) % 4]);
            }
        }
        self.solid.glow = 0.9;
        for (x, z) in [(14.0f32, -14.5f32), (23.0, -14.5), (14.0, -21.0), (23.0, -21.0)] {
            self.solid.egg(&Tf::ID, v(x, 3.3, z), v(0.3, 0.26, 0.3), 12, 0.0, rgb(0xFFD7A0));
        }
        self.solid.glow = 0.0;
        for (x, z) in [(14.0f32, -14.5f32), (23.0, -14.5), (14.0, -21.0), (23.0, -21.0)] {
            self.solid.rod(&Tf::ID, v(x, 3.5, z), v(x, TALL, z), 0.015, 0.015, 4, DARK);
        }
        for (x, z) in [(12.0f32, -12.2f32), (25.0, -12.2), (12.0, -21.5), (25.0, -21.5)] {
            self.plant(v(x, DECK, z), 1.7);
        }
        self.sofa(v(12.2, DECK, -16.8), FRAC_PI_2, 1.8, rgb(0xB23A56));
        self.sofa(v(24.8, DECK, -16.8), -FRAC_PI_2, 1.8, rgb(0xB23A56));
        self.lamps[2].push([18.5, DECK + 3.2, -18.6, 1.0]);
        self.solid.open = 1.0;
    }
    fn grocery(&mut self) {
        let [x0, x1, z0, z1] = SHOP;
        self.corner_shop(SHOP, 15.0, rgb(0x566078), rgb(0xEAF0E2), rgb(0x4FA36C));
        self.solid.glow = 1.0;
        self.solid.egg(&Tf::ID, v(37.5, TALL + 1.6, z1 + 0.1), v(0.75, 0.72, 0.1), 16, 0.0, rgb(0xFF6A5E));
        self.solid.egg(&Tf::ID, v(37.8, TALL + 2.45, z1 + 0.1), v(0.32, 0.14, 0.06), 10, 0.0, rgb(0x8FE38A));
        self.solid.glow = 0.0;
        self.solid.open = 0.78;
        for i in 0..8 {
            for j in 0..8 {
                let (x, z) = (x0 + i as f32 * 1.875, z0 + j as f32 * 1.875);
                self.part(v(x, DECK - 0.02, z), v(x + 1.86, DECK + 0.02, z + 1.86), if (i + j) % 2 == 0 { CREAM } else { rgb(0xCFE0CB) });
            }
        }
        // Two rows of shelves and a long one on the back wall.
        let mut r = Rng::new(88);
        let cols = [rgb(0xE2506E), rgb(0xF0B95A), rgb(0x7FB6F0), rgb(0x6FBF8F), rgb(0xB78CFF), rgb(0xFF8A4A), CREAM];
        for (x, z, w, face) in [(37.5f32, -25.2f32, 13.6f32, 1.0f32), (33.6, -20.4, 4.6, 1.0), (41.4, -20.4, 4.6, 1.0)] {
            self.wall(v(x - w * 0.5, DECK, z - 0.42), v(x + w * 0.5, DECK + 2.2, z - 0.3), rgb(0x8C7A6C));
            self.solid_block(v(x - w * 0.5, DECK, z - 0.3), v(x + w * 0.5, DECK + 2.2, z + 0.4));
            for s in 0..4 {
                let y = DECK + 0.1 + s as f32 * 0.55;
                self.part(v(x - w * 0.5, y, z - 0.3), v(x + w * 0.5, y + 0.05, z + 0.4 * face), WOOD);
                let mut q = x - w * 0.5 + 0.2;
                while q < x + w * 0.5 - 0.2 {
                    let (k, c) = (r.range(0.11, 0.17), cols[(r.next() % 7) as usize]);
                    let p = v(q, y + 0.05, z + 0.12);
                    match (s + (q * 0.4) as usize) % 3 {
                        0 => self.solid.egg(&Tf::ID, p + v(0.0, k, 0.0), v(k, k, k), 7, 0.0, c),
                        1 => self.part(p + v(-k, 0.0, -k), p + v(k, k * 2.4, k), c),
                        _ => self.solid.rod(&Tf::ID, p, p + v(0.0, k * 2.3, 0.0), k * 0.8, k * 0.6, 7, c),
                    }
                    q += k * 2.0 + 0.09;
                }
            }
            self.shelves.push(v(x, DECK, z + 1.2));
        }
        // Crates of fruit by the window and the till.
        for (i, x) in [31.6f32, 33.4, 41.6, 43.4].into_iter().enumerate() {
            self.wall(v(x - 0.75, DECK, -13.0), v(x + 0.75, DECK + 0.62, -12.0), WOOD);
            for k in 0..15 {
                let p = v(x - 0.56 + (k % 5) as f32 * 0.28, DECK + 0.68, -12.8 + (k / 5) as f32 * 0.3);
                self.solid.egg(&Tf::ID, p, v(0.14, 0.13, 0.14), 7, 0.0, [RED, rgb(0xFFA23C), rgb(0xF6D94A), rgb(0x8FC45A)][i]);
            }
            self.shelves.push(v(x, DECK, -14.0));
        }
        self.wall(v(42.6, DECK, -17.6), v(44.2, DECK + 0.95, -15.4), rgb(0x4FA36C));
        self.part(v(42.5, DECK + 0.95, -17.7), v(44.3, DECK + 1.02, -15.3), CREAM);
        self.part(v(43.1, DECK + 1.02, -16.7), v(43.7, DECK + 1.4, -16.2), DARK);
        self.solid.glow = 0.9;
        for z in [-22.5f32, -17.5, -13.5] {
            self.part(v(x0 + 1.0, TALL - 0.1, z), v(x1 - 1.0, TALL - 0.03, z + 0.22), rgb(0xFFF6E8));
        }
        self.solid.glow = 0.0;
        self.lamps[2].push([37.5, DECK + 3.8, -18.6, 1.0]);
        self.solid.open = 1.0;
    }

    /// Paths, a round fountain, benches that look at it, lamps and flower beds. The trees come after.
    pub(super) fn square(&mut self, mid: V3, r: &mut Rng) {
        let y = DECK + 0.045;
        let stone = rgb(0xB9A79E);
        for (a, b) in [(v(-17.5, 0.0, -1.5), v(17.5, 0.0, 1.5)), (v(-1.5, 0.0, -17.5), v(1.5, 0.0, 17.5))] {
            self.plate(mid.x + a.x, mid.x + b.x, mid.z + a.z, mid.z + b.z, y, stone);
        }
        let c = v(mid.x, DECK, mid.z);
        self.solid.rod(&Tf::ID, c, c + v(0.0, 0.055, 0.0), 7.6, 7.6, 40, stone);
        self.solid.rod(&Tf::ID, c, c + v(0.0, 0.065, 0.0), 5.2, 5.2, 36, mix(stone, CREAM, 0.35));
        // The fountain: three bowls, the lowest wide enough to sit on.
        let marble = rgb(0xEFE6E2);
        for i in 0..28 {
            let p = |i: usize, r: f32| {
                let (s, k) = (i as f32 / 28.0 * TAU).sin_cos();
                c + v(k * r, 0.0, s * r)
            };
            let h = v(0.0, 0.55, 0.0);
            self.solid.quad(p(i, 3.3), p(i + 1, 3.3), p(i + 1, 3.3) + h, p(i, 3.3) + h, (p(i, 1.0) - c).norm(), marble);
            self.solid.quad(p(i, 3.3) + h, p(i + 1, 3.3) + h, p(i + 1, 2.8) + h, p(i, 2.8) + h, v(0.0, 1.0, 0.0), CREAM);
            self.solid.quad(p(i, 2.8) + h, p(i + 1, 2.8) + h, p(i + 1, 2.8), p(i, 2.8), (c - p(i, 1.0)).norm(), marble);
        }
        self.solid.glow = 0.25;
        self.solid.rod(&Tf::ID, c, c + v(0.0, 0.36, 0.0), 2.8, 2.8, 28, rgb(0x3E9CB8));
        self.solid.glow = 0.0;
        self.solid.rod(&Tf::ID, c, c + v(0.0, 1.3, 0.0), 0.5, 0.3, 14, marble);
        self.solid.rod(&Tf::ID, c + v(0.0, 1.2, 0.0), c + v(0.0, 1.5, 0.0), 0.4, 1.5, 22, marble);
        self.solid.rod(&Tf::ID, c + v(0.0, 1.5, 0.0), c + v(0.0, 2.3, 0.0), 0.26, 0.18, 12, marble);
        self.solid.rod(&Tf::ID, c + v(0.0, 2.2, 0.0), c + v(0.0, 2.42, 0.0), 0.25, 0.75, 18, marble);
        self.solid_block(c - v(2.9, 0.0, 2.9), c + v(2.9, 0.55, 2.9));
        self.solid_block(c - v(0.9, 0.0, 0.9), c + v(0.9, 2.4, 0.9));
        self.fountains.push(c);
        for k in 0..4 {
            let a = k as f32 * FRAC_PI_2 + PI / 4.0;
            let (s, co) = a.sin_cos();
            let p = c + v(co * 6.3, 0.0, s * 6.3);
            let yaw = heading(c - p);
            let t = Tf::new(p, yaw, 0.0, 0.0);
            for i in 0..3 {
                self.solid.cube(&t, v(-1.1, 0.42, -0.3 + i as f32 * 0.2), v(1.1, 0.47, -0.13 + i as f32 * 0.2), WOOD);
                self.solid.cube(&t, v(-1.1, 0.6 + i as f32 * 0.17, 0.32), v(1.1, 0.73 + i as f32 * 0.17, 0.37), WOOD);
            }
            for x in [-0.95f32, 0.95] {
                self.solid.cube(&t, v(x - 0.04, 0.0, -0.28), v(x + 0.04, 1.1, 0.4), DARK);
            }
            self.solid_block(p - v(0.75, 0.0, 0.75), p + v(0.75, 0.42, 0.75));
            for x in [-0.5f32, 0.5] {
                self.seat(t.at(v(x, 0.47, -0.02)), yaw, 0.06);
            }
            // A lamp and a bed of flowers between the benches.
            let q = c + v((a + 0.45).cos() * 6.9, 0.0, (a + 0.45).sin() * 6.9);
            self.solid.rod(&Tf::ID, q, q + v(0.0, 2.9, 0.0), 0.07, 0.05, 7, DARK);
            self.solid.glow = 1.0;
            self.solid.egg(&Tf::ID, q + v(0.0, 3.1, 0.0), v(0.25, 0.28, 0.25), 10, 0.0, rgb(0xFFD79A));
            self.solid.glow = 0.0;
            self.solid_block(q - v(0.1, 0.0, 0.1), q + v(0.1, 3.0, 0.1));
            for i in 0..16 {
                let e = c + v((a - 0.62 + i as f32 * 0.03).cos() * r.range(8.3, 9.6), 0.0, (a - 0.62 + i as f32 * 0.03).sin() * r.range(8.3, 9.6));
                self.solid.egg(&Tf::ID, e + v(0.0, 0.16, 0.0), v(0.2, 0.18, 0.2), 6, 0.1, LEAF);
                self.solid.egg(&Tf::ID, e + v(0.03, 0.34, 0.0), v(0.1, 0.09, 0.1), 5, 0.0, [RED, rgb(0xFFE3E8), rgb(0xF6C94A), rgb(0xF58FB0)][i % 4]);
            }
        }
        self.lamps[2].push([c.x, DECK + 4.2, c.z, 1.0]);
    }
}

/// A dish at `t`, whose top is the plate. `left` is how much of it is still there. The app has the same list of names.
/// 1 strawberry cake, 2 pizza, 3 burger, 4 pasta, 5 sundae, 6 hot chocolate, 7 bubble tea, 8 fries, 9 doughnut, 10 sushi,
/// 11 biryani, 12 dosa, 13 watermelon, 14 apple, 15 milk and cookies.
pub fn food(m: &mut Mesh, t: &Tf, id: u8, left: f32) {
    let (k, f) = (0.45 + 0.55 * left, left.clamp(0.0, 1.0));
    if id == 0 {
        return;
    }
    if !matches!(id, 6 | 7) {
        m.rod(t, v(0.0, 0.0, 0.0), v(0.0, 0.02, 0.0), 0.16, 0.21, 16, rgb(0xFFFFFF));
    }
    if f <= 0.0 {
        return;
    }
    match id {
        1 => {
            for (y, c) in [(0.02f32, rgb(0xF4D9A8)), (0.06, rgb(0xE2506E)), (0.075, rgb(0xF4D9A8)), (0.115, rgb(0xFFF6F2))] {
                m.cube(t, v(-0.13 * k, y, -0.09), v(0.13 * k, y + 0.045, 0.09), c);
            }
            for x in [-0.07f32, 0.07] {
                m.egg(t, v(x * k, 0.19, 0.0), v(0.035, 0.045, 0.035), 7, 0.0, RED);
            }
        }
        2 => {
            let n = (f * 6.0).ceil() as usize;
            for i in 0..n {
                let p = |j: f32, r: f32| {
                    let (s, c) = ((i as f32 + j) / 6.0 * TAU).sin_cos();
                    v(c * r, 0.0, s * r)
                };
                for j in 0..3 {
                    let (a, b) = (0.03 + j as f32 * 0.313, 0.03 + (j + 1) as f32 * 0.313);
                    let u = t.dir(v(0.0, 1.0, 0.0));
                    m.tri(t.at(v(0.0, 0.045, 0.0)), t.at(p(a, 0.2) + v(0.0, 0.045, 0.0)), t.at(p(b, 0.2) + v(0.0, 0.045, 0.0)), u, rgb(0xF2B84A));
                    m.rod(t, p(a, 0.2) + v(0.0, 0.04, 0.0), p(b, 0.2) + v(0.0, 0.04, 0.0), 0.022, 0.022, 5, rgb(0xC98A4A));
                }
                for (a, r) in [(0.35f32, 0.13f32), (0.7, 0.09)] {
                    m.egg(t, p(a, r) + v(0.0, 0.05, 0.0), v(0.028, 0.01, 0.028), 7, 0.0, rgb(0xC4363E));
                }
            }
        }
        3 => {
            for (y, h, r, c) in [(0.05f32, 0.035f32, 0.125f32, rgb(0xC98A4A)), (0.09, 0.02, 0.135, LEAF), (0.115, 0.03, 0.125, rgb(0x6B3B2A)), (0.14, 0.012, 0.135, rgb(0xF6C94A)), (0.155, 0.02, 0.12, RED), (0.19, 0.06, 0.13, rgb(0xD99A55))] {
                m.egg(t, v(0.0, y, 0.0), v(r * k, h, r), 12, 0.0, c);
            }
        }
        4 => {
            for i in 0..9 {
                let a = i as f32 * 2.4;
                m.egg(&t.then(&Tf::new(v(a.cos() * 0.06 * k, 0.05 + (i % 3) as f32 * 0.018, a.sin() * 0.06), a, 0.0, 0.0)), V3::default(), v(0.10 * k, 0.018, 0.045), 8, 0.0, rgb(0xF2D28A));
            }
            m.egg(t, v(0.0, 0.10, 0.0), v(0.075 * k, 0.03, 0.075), 9, 0.15, rgb(0xC4363E));
            m.egg(t, v(0.02, 0.135, 0.0), v(0.025, 0.012, 0.018), 5, 0.0, LEAF);
        }
        5 => {
            m.rod(t, v(0.0, 0.02, 0.0), v(0.0, 0.2, 0.0), 0.05, 0.1, 12, rgb(0xDDEFF4));
            for (i, (x, y, z)) in [(-0.05f32, 0.22f32, 0.0f32), (0.05, 0.22, 0.0), (0.0, 0.30, 0.0)].into_iter().enumerate() {
                if f > i as f32 * 0.33 {
                    m.egg(t, v(x, y, z), v(0.068, 0.062, 0.068), 9, 0.03, [rgb(0xF7A8B8), rgb(0x7A4B35), CREAM][i]);
                }
            }
            if f > 0.66 {
                m.egg(t, v(0.0, 0.375, 0.0), v(0.026, 0.026, 0.026), 7, 0.0, RED);
            }
        }
        6 | 15 => {
            let (x, c) = if id == 6 { (0.0, rgb(0x6B3B2A)) } else { (-0.09, rgb(0xFFFFFF)) };
            m.rod(t, v(x, 0.0, 0.0), v(x, 0.16, 0.0), 0.06, 0.075, 12, if id == 6 { rgb(0xE2506E) } else { rgb(0xCFE6EE) });
            m.rod(t, v(x, 0.1, 0.0), v(x, 0.165, 0.0), 0.06, 0.066, 12, c);
            if id == 6 {
                m.rod(t, v(0.07, 0.12, 0.0), v(0.12, 0.08, 0.0), 0.014, 0.014, 5, rgb(0xE2506E));
                m.rod(t, v(0.12, 0.08, 0.0), v(0.065, 0.04, 0.0), 0.014, 0.014, 5, rgb(0xE2506E));
                for i in 0..(f * 4.0).ceil() as usize {
                    let a = i as f32 * 1.6;
                    m.egg(t, v(a.cos() * 0.03, 0.18, a.sin() * 0.03), v(0.022, 0.018, 0.022), 6, 0.0, CREAM);
                }
            } else {
                for i in 0..(f * 3.0).ceil() as usize {
                    m.rod(t, v(0.08, 0.02 + i as f32 * 0.026, 0.0), v(0.08, 0.044 + i as f32 * 0.026, 0.0), 0.07, 0.066, 11, rgb(0xC98A4A));
                }
            }
        }
        7 => {
            m.rod(t, v(0.0, 0.0, 0.0), v(0.0, 0.04 + 0.2 * f, 0.0), 0.06, 0.078, 12, rgb(0xE0B58C));
            for i in 0..9 {
                let a = i as f32 * 2.1;
                m.egg(t, v(a.cos() * 0.058, 0.025 + (i % 3) as f32 * 0.02, a.sin() * 0.058), v(0.016, 0.016, 0.016), 5, 0.0, DARK);
            }
            m.rod(t, v(0.0, 0.25, 0.0), v(0.0, 0.265, 0.0), 0.084, 0.084, 12, CREAM);
            m.rod(t, v(0.0, 0.1, 0.0), v(0.03, 0.36, 0.0), 0.013, 0.013, 6, rgb(0xF58FB0));
        }
        8 => {
            m.cube(t, v(-0.085, 0.02, -0.05), v(0.085, 0.15, 0.05), RED);
            for i in 0..(f * 12.0).ceil() as usize {
                let (x, z) = (-0.066 + (i % 6) as f32 * 0.026, if i < 6 { -0.02 } else { 0.02 });
                m.cube(t, v(x - 0.01, 0.1, z - 0.01), v(x + 0.01, 0.21 + (i * 7 % 5) as f32 * 0.013, z + 0.01), rgb(0xF6C94A));
            }
        }
        9 => {
            let n = (f * 14.0).ceil() as usize;
            for i in 0..n {
                let p = |i: usize| {
                    let (s, c) = (i as f32 / 14.0 * TAU).sin_cos();
                    v(c * 0.1, 0.0, s * 0.1)
                };
                m.rod(t, p(i) + v(0.0, 0.065, 0.0), p(i + 1) + v(0.0, 0.065, 0.0), 0.047, 0.047, 7, rgb(0xD99A55));
                m.rod(t, p(i) + v(0.0, 0.08, 0.0), p(i + 1) + v(0.0, 0.08, 0.0), 0.042, 0.042, 7, rgb(0xF58FB0));
                m.egg(t, p(i) + v(0.0, 0.122, 0.0), v(0.012, 0.006, 0.006), 4, 0.0, [CREAM, rgb(0x7FB6F0), rgb(0xF6C94A)][i % 3]);
            }
        }
        10 => {
            for i in 0..(f * 6.0).ceil() as usize {
                let p = v(-0.09 + (i % 3) as f32 * 0.09, 0.02, if i < 3 { -0.05 } else { 0.05 });
                m.rod(t, p, p + v(0.0, 0.055, 0.0), 0.037, 0.037, 9, DARK);
                m.rod(t, p, p + v(0.0, 0.058, 0.0), 0.031, 0.031, 9, CREAM);
                m.egg(t, p + v(0.0, 0.06, 0.0), v(0.016, 0.01, 0.016), 6, 0.0, if i % 2 == 0 { rgb(0xFF8A4A) } else { LEAF });
            }
        }
        11 => {
            m.egg(t, v(0.0, 0.03, 0.0), v(0.15 * k, 0.10 * k, 0.15), 12, 0.10, rgb(0xF2C25A));
            for i in 0..7 {
                let a = i as f32 * 2.2;
                m.egg(t, v(a.cos() * 0.08 * k, 0.03 + 0.085 * k, a.sin() * 0.07), v(0.022, 0.014, 0.014), 5, 0.0, [rgb(0x8A4B2C), LEAF, rgb(0xE07B2E)][i % 3]);
            }
            m.egg(t, v(0.0, 0.05 + 0.095 * k, 0.0), v(0.04, 0.03, 0.03), 7, 0.0, CREAM);
        }
        12 => {
            let w = 0.24 * k;
            m.rod(t, v(-w, 0.06, 0.0), v(w, 0.06, 0.0), 0.05, 0.05, 11, rgb(0xD9953F));
            m.rod(t, v(-w - 0.002, 0.06, 0.0), v(w + 0.002, 0.06, 0.0), 0.034, 0.034, 9, rgb(0xF6DF9A));
            m.rod(t, v(-0.07, 0.02, 0.12), v(-0.07, 0.045, 0.12), 0.03, 0.04, 9, CREAM);
            m.rod(t, v(0.05, 0.02, 0.12), v(0.05, 0.045, 0.12), 0.03, 0.04, 9, rgb(0xD96A3A));
        }
        13 => {
            for i in 0..(f * 3.0).ceil() as usize {
                let z = -0.07 + i as f32 * 0.07;
                let p = |j: usize, r: f32| {
                    let (s, c) = (j as f32 / 8.0 * PI).sin_cos();
                    v(c * r, 0.19 - s * r, z)
                };
                for j in 0..8 {
                    for (r0, r1, c) in [(0.0f32, 0.125f32, rgb(0xF0485A)), (0.125, 0.14, CREAM), (0.14, 0.165, rgb(0x3F8A4A))] {
                        for s in [-1.0f32, 1.0] {
                            let o = v(0.0, 0.0, s * 0.016);
                            m.quad(t.at(p(j, r0) + o), t.at(p(j, r1) + o), t.at(p(j + 1, r1) + o), t.at(p(j + 1, r0) + o), t.dir(v(0.0, 0.0, s)), c);
                        }
                    }
                    m.quad(t.at(p(j, 0.165) - v(0.0, 0.0, 0.016)), t.at(p(j + 1, 0.165) - v(0.0, 0.0, 0.016)), t.at(p(j + 1, 0.165) + v(0.0, 0.0, 0.016)), t.at(p(j, 0.165) + v(0.0, 0.0, 0.016)), t.dir(v(0.0, -1.0, 0.0)), rgb(0x3F8A4A));
                }
            }
        }
        _ => {
            m.egg(t, v(0.0, 0.11, 0.0), v(0.09 * k, 0.085, 0.09 * k), 12, 0.0, RED);
            m.rod(t, v(0.0, 0.18, 0.0), v(0.015, 0.235, 0.0), 0.008, 0.008, 4, WOOD);
            m.egg(t, v(0.04, 0.215, 0.0), v(0.035, 0.01, 0.018), 6, 0.0, LEAF);
        }
    }
}
