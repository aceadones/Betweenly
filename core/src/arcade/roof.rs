//! The Hangout's second place: a rooftop garden high over a city by the water.
//!
//! The windows, the streets and their cars are painted by the graphics chip (see `home_gl`), so the whole city is only
//! a few thousand triangles. A shape with `sway` -1 is part of the city.
use super::draw::{mix, rgb, Col};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::world::*;

/// The street, far below.
pub const STREET: f32 = -62.0;
/// The middle of the basketball ring.
pub const HOOP: V3 = v(11.9, DECK + 2.75, 3.4);
pub const RING: f32 = 0.44;
pub const BOARD: f32 = HOOP.x + 0.62;
/// Where you can throw from: x0, x1, z0, z1.
pub const COURT: [f32; 4] = [3.6, 11.4, -0.8, 7.6];
/// A throw from further away than this counts three.
pub const FAR: f32 = 5.4;
pub const ROCKETS: V3 = v(8.6, DECK, -8.3);
/// The arcade machines, in the order of the games.
pub const MACHINES: [V3; 5] = [v(-11.9, DECK, 8.7), v(-10.3, DECK, 8.7), v(-8.7, DECK, 8.7), v(-7.1, DECK, 8.7), v(-5.5, DECK, 8.7)];
pub const EDGE: [f32; 4] = [-12.9, 12.9, -9.7, 9.5];
pub const FIRE: V3 = v(-8.4, DECK, -1.4);

const PALE: Col = rgb(0xD9CFD2);
const WOOD: Col = rgb(0xA97B58);
const DARK: Col = rgb(0x26232B);
const ROSE: Col = rgb(0xE88AA2);

impl World {
    pub fn roof() -> World {
        let mut w = World { solid: Mesh::new(), glass: Mesh::new(), water: Mesh::new(), place: 1, edge: EDGE, start: v(0.6, DECK, 0.6), ..Default::default() };
        w.swings = [v(-1.25, DECK + 5.05, -6.6), v(1.25, DECK + 5.05, -6.6)];
        w.lamps = [[FIRE.x, DECK + 2.0, FIRE.z, 0.0], [7.8, DECK + 3.4, 3.4, 0.0], [-7.0, DECK + 3.0, 6.6, 0.0]];
        w.terrace();
        w.lounge();
        w.swing_frame();
        w.court();
        w.machines();
        w.lights();
        w.city();
        w
    }

    fn terrace(&mut self) {
        // Wooden boards on the open side, pale tiles behind them.
        let mut r = Rng::new(5);
        let mut x = -13.0;
        while x < 12.99 {
            self.part(v(x + 0.012, DECK - 0.12, -10.0), v(x + 0.35, DECK, 0.0), mix(rgb(0x8E6A50), rgb(0xB58C6A), r.f()));
            x += 0.3625;
        }
        for i in 0..13 {
            for j in 0..5 {
                let (a, c) = (-13.0 + i as f32 * 2.0, j as f32 * 2.0);
                self.part(v(a + 0.02, DECK - 0.12, c + 0.02), v(a + 1.98, DECK, c + 1.98), mix(rgb(0x8D8790), rgb(0xA39BA2), r.f()));
            }
        }
        self.part(v(-13.0, DECK - 0.5, -10.0), v(13.0, DECK - 0.11, 10.0), rgb(0x5B5560));
        // A low wall with glass above it, all the way round.
        for (a, b) in [(v(-13.4, DECK - 0.6, -10.4), v(13.4, DECK + 0.3, -10.0)), (v(-13.4, DECK - 0.6, 10.0), v(13.4, DECK + 1.15, 10.4)), (v(-13.4, DECK - 0.6, -10.0), v(-13.0, DECK + 0.3, 10.0)), (v(13.0, DECK - 0.6, -10.0), v(13.4, DECK + 0.3, 10.0))] {
            self.wall(a, b, PALE);
        }
        for (a, b) in [(v(-13.2, DECK + 0.3, -10.22), v(13.2, DECK + 1.05, -10.18)), (v(-13.22, DECK + 0.3, -10.2), v(-13.18, DECK + 1.05, 10.0)), (v(13.18, DECK + 0.3, -10.2), v(13.22, DECK + 1.05, 10.0))] {
            self.pane(a, b);
        }
        for (a, b) in [(v(-13.25, DECK + 1.05, -10.25), v(13.25, DECK + 1.1, -10.15)), (v(-13.25, DECK + 1.05, -10.2), v(-13.15, DECK + 1.1, 10.0)), (v(13.15, DECK + 1.05, -10.2), v(13.25, DECK + 1.1, 10.0))] {
            self.part(a, b, DARK);
        }
        // A strip of light at the foot of the wall.
        self.solid.glow = 0.55;
        for (a, b) in [(v(-12.95, DECK + 0.02, -10.0), v(12.95, DECK + 0.05, -9.96)), (v(-13.0, DECK + 0.02, -9.9), v(-12.96, DECK + 0.05, 6.0)), (v(12.96, DECK + 0.02, -9.9), v(13.0, DECK + 0.05, 9.9))] {
            self.part(a, b, rgb(0xFFC48A));
        }
        self.solid.glow = 0.0;
        // The stairs come up in a small house with a neon heart on it.
        self.wall(v(-3.6, DECK, 7.5), v(1.2, DECK + 3.1, 10.0), rgb(0xC9B7BC));
        self.part(v(-3.8, DECK + 3.1, 7.3), v(1.4, DECK + 3.3, 10.1), PALE);
        self.part(v(-3.0, DECK, 7.42), v(-1.7, DECK + 2.25, 7.5), rgb(0x6E3A48));
        self.part(v(-1.95, DECK + 1.0, 7.36), v(-1.88, DECK + 1.25, 7.42), rgb(0xE8C27A));
        self.solid.glow = 1.0;
        self.neon(v(-0.3, DECK + 1.95, 7.44), 0.62, rgb(0xFF4F7E));
        self.neon(v(-0.3, DECK + 1.95, 7.44), 0.40, rgb(0xFF9DB8));
        self.part(v(-3.0, DECK + 2.42, 7.40), v(-1.7, DECK + 2.47, 7.46), rgb(0xFFD79A));
        self.solid.glow = 0.0;
        // Green boxes along the edges.
        for (i, (x, z, w, d)) in [(-12.3, -8.9, 1.0, 1.5), (-5.2, -9.5, 2.2, 0.7), (5.0, -9.5, 2.2, 0.7), (12.3, -5.6, 1.0, 2.6), (-12.4, 4.6, 0.9, 2.4), (2.4, 9.2, 1.6, 1.0), (12.3, 9.0, 1.0, 1.2)].into_iter().enumerate() {
            let (a, b) = (v(x - w * 0.5, DECK, z - d * 0.5), v(x + w * 0.5, DECK + 0.5, z + d * 0.5));
            self.wall(a, b, if i % 2 == 0 { rgb(0xF0E6E2) } else { WOOD });
            self.solid.sway = 0.08;
            for k in 0..9 {
                let p = v(r.range(a.x + 0.15, b.x - 0.15), DECK + r.range(0.55, 0.95), r.range(a.z + 0.15, b.z - 0.15));
                let s = r.range(0.22, 0.38);
                self.solid.egg(&Tf::ID, p, v(s, s, s), 7, 0.12, mix(rgb(0x3F7A46), rgb(0x86AE55), r.f()));
                if k % 2 == 0 {
                    self.solid.egg(&Tf::ID, p + v(0.05, s * 0.95, 0.03), v(0.08, 0.08, 0.08), 5, 0.0, [ROSE, rgb(0xFFF1EC), rgb(0xE2506E)][(i + k) % 3]);
                }
            }
            self.solid.sway = 0.0;
        }
    }

    /// An outline of a heart on a wall that looks along -z.
    pub(super) fn neon(&mut self, c: V3, s: f32, col: Col) {
        let p = |i: usize| {
            let t = i as f32 / 26.0 * core::f32::consts::TAU;
            c + v(t.sin().powi(3) * s, (13.0 * t.cos() - 5.0 * (2.0 * t).cos() - 2.0 * (3.0 * t).cos() - (4.0 * t).cos()) / 17.0 * s, 0.0)
        };
        for i in 0..26 {
            self.solid.rod(&Tf::ID, p(i), p(i + 1), 0.035, 0.035, 5, col);
        }
    }

    /// A round fire bowl with sofas on three sides.
    fn lounge(&mut self) {
        let c = FIRE;
        self.solid.rod(&Tf::ID, c + v(0.0, 0.005, 0.0), c + v(0.0, 0.03, 0.0), 2.9, 2.9, 28, rgb(0x7A3B4C));
        self.solid.rod(&Tf::ID, c + v(0.0, 0.03, 0.0), c + v(0.0, 0.04, 0.0), 2.6, 2.6, 28, rgb(0xB8677C));
        self.solid.rod(&Tf::ID, c, c + v(0.0, 0.42, 0.0), 0.5, 0.78, 16, rgb(0x4A444C));
        self.solid.glow = 0.9;
        self.solid.rod(&Tf::ID, c + v(0.0, 0.40, 0.0), c + v(0.0, 0.44, 0.0), 0.62, 0.62, 16, rgb(0xFF9A4A));
        self.solid.glow = 0.0;
        self.blocks.push(Block { a: c - v(0.7, 0.0, 0.7), b: c + v(0.7, 0.45, 0.7), glass: false });
        // Each sofa: where it stands and how wide it is.
        for (k, (p, half)) in [(v(c.x - 2.9, DECK, c.z), 1.55f32), (v(c.x, DECK, c.z + 2.9), 1.55), (v(c.x + 2.9, DECK, c.z), 1.0)].into_iter().enumerate() {
            // Towards the fire.
            let f = (c - p).norm();
            let yaw = heading(f);
            let t = Tf::new(p, yaw, 0.0, 0.0);
            let fab = rgb([0xEADCD8, 0xD98CA0, 0xEADCD8][k]);
            self.solid.cube(&t, v(-half, 0.08, -0.45), v(half, 0.42, 0.45), fab);
            self.solid.cube(&t, v(-half, 0.08, 0.3), v(half, 0.98, 0.58), fab);
            for s in [-1.0f32, 1.0] {
                self.solid.cube(&t, v((half + 0.1) * s - 0.1, 0.08, -0.45), v((half + 0.1) * s + 0.1, 0.66, 0.58), mix(fab, DARK, 0.12));
                self.solid.egg(&t, v(s * (half - 0.28), 0.64, 0.16), v(0.27, 0.22, 0.12), 8, 0.0, if k == 1 { rgb(0xFFF1EC) } else { ROSE });
            }
            let (a, b) = (t.at(v(-half - 0.2, 0.0, -0.45)), t.at(v(half + 0.2, 0.42, 0.58)));
            let (a, b) = (v(a.x.min(b.x), DECK, a.z.min(b.z)), v(a.x.max(b.x), DECK + 0.42, a.z.max(b.z)));
            self.blocks.push(Block { a, b, glass: false });
            for s in [-0.5f32, 0.5] {
                self.seat(t.at(v(s * half, 0.42, -0.08)), yaw, 0.08);
            }
        }
    }

    /// Two swings that look out over the water.
    fn swing_frame(&mut self) {
        let (y, z) = (self.swings[0].y, self.swings[0].z);
        for x in [-2.7f32, 2.7] {
            for d in [-1.0f32, 1.0] {
                self.solid.rod(&Tf::ID, v(x, DECK, z + d), v(x, y + 0.06, z), 0.09, 0.07, 8, rgb(0xF2E9E6));
                self.blocks.push(Block { a: v(x - 0.1, DECK, z + d - 0.1), b: v(x + 0.1, DECK + 1.6, z + d + 0.1), glass: false });
            }
        }
        self.solid.rod(&Tf::ID, v(-2.9, y + 0.06, z), v(2.9, y + 0.06, z), 0.09, 0.09, 8, rgb(0xF2E9E6));
        // Roses and little lights wound round the beam.
        let mut r = Rng::new(9);
        for i in 0..34 {
            let p = v(-2.8 + i as f32 * 0.17, y + 0.1 + r.range(-0.08, 0.12), z + r.range(-0.12, 0.12));
            let s = r.range(0.09, 0.17);
            self.solid.egg(&Tf::ID, p, v(s, s, s), 6, 0.1, [rgb(0x5B8E4F), ROSE, rgb(0xFFE3E8), rgb(0x86AE55)][i % 4]);
            if i % 4 == 1 {
                self.solid.glow = 0.9;
                self.solid.egg(&Tf::ID, p + v(0.0, -0.2, 0.0), v(0.05, 0.06, 0.05), 5, 0.0, rgb(0xFFD79A));
                self.solid.glow = 0.0;
            }
        }
        for (i, p) in self.swings.into_iter().enumerate() {
            self.seats.push(Seat { p: p - v(0.0, SWING_LEN, 0.0), yaw: 0.0, rest: Rest::Swing(i), lean: 0.0 });
        }
    }

    fn court(&mut self) {
        let [x0, _, z0, z1] = COURT;
        let y = DECK + 0.012;
        self.part(v(x0, DECK, z0), v(12.6, y, z1), rgb(0x9C4257));
        let line = rgb(0xFFF1EC);
        for (a, b) in [(v(x0, y, z0), v(12.6, y + 0.006, z0 + 0.07)), (v(x0, y, z1 - 0.07), v(12.6, y + 0.006, z1)), (v(x0, y, z0), v(x0 + 0.07, y + 0.006, z1))] {
            self.part(a, b, line);
        }
        // The line behind which a throw counts three.
        for i in 0..30 {
            let p = |i: usize, r: f32| {
                let a = -1.12 + i as f32 / 30.0 * 2.24;
                v(HOOP.x - a.cos() * r, y + 0.006, (HOOP.z + a.sin() * r).clamp(z0, z1))
            };
            self.solid.quad(p(i, FAR), p(i + 1, FAR), p(i + 1, FAR + 0.08), p(i, FAR + 0.08), v(0.0, 1.0, 0.0), line);
        }
        // Post, board, ring and net.
        let c = HOOP;
        self.solid.rod(&Tf::ID, v(12.75, DECK, c.z), v(12.75, c.y + 0.5, c.z), 0.09, 0.08, 10, DARK);
        self.blocks.push(Block { a: v(12.6, DECK, c.z - 0.1), b: v(12.9, c.y, c.z + 0.1), glass: false });
        self.part(v(BOARD, c.y - 0.2, c.z - 0.95), v(BOARD + 0.07, c.y + 1.05, c.z + 0.95), rgb(0xF7EFEC));
        for (a, b) in [(v(-0.95, -0.2, 0.0), v(0.95, -0.14, 0.0)), (v(-0.95, 0.99, 0.0), v(0.95, 1.05, 0.0)), (v(-0.95, -0.2, 0.0), v(-0.89, 1.05, 0.0)), (v(0.89, -0.2, 0.0), v(0.95, 1.05, 0.0)), (v(-0.3, 0.18, 0.0), v(0.3, 0.23, 0.0)), (v(-0.3, 0.55, 0.0), v(0.3, 0.6, 0.0)), (v(-0.3, 0.18, 0.0), v(-0.25, 0.6, 0.0)), (v(0.25, 0.18, 0.0), v(0.3, 0.6, 0.0))] {
            self.part(v(BOARD - 0.012, c.y + a.y, c.z + a.x), v(BOARD, c.y + b.y, c.z + b.x), rgb(0xE0496A));
        }
        self.part(v(c.x + RING, c.y - 0.05, c.z - 0.07), v(BOARD, c.y + 0.02, c.z + 0.07), rgb(0xE0496A));
        self.solid.glow = 0.35;
        for i in 0..20 {
            let p = |i: usize| {
                let (s, k) = (i as f32 / 20.0 * core::f32::consts::TAU).sin_cos();
                c + v(k * RING, 0.0, s * RING)
            };
            self.solid.rod(&Tf::ID, p(i), p(i + 1), 0.028, 0.028, 5, rgb(0xFF6B5A));
        }
        self.solid.glow = 0.0;
        self.solid.sway = 0.05;
        for i in 0..12 {
            let p = |i: usize, r: f32, y: f32| {
                let (s, k) = (i as f32 / 12.0 * core::f32::consts::TAU).sin_cos();
                c + v(k * r, y, s * r)
            };
            for d in [0usize, 2] {
                self.solid.rod(&Tf::ID, p(i, RING, 0.0), p(i + d, RING * 0.62, -0.5), 0.010, 0.010, 3, rgb(0xFFFFFF));
            }
        }
        self.solid.sway = 0.0;
        // The box of rockets.
        let p = ROCKETS;
        self.wall(p - v(0.55, 0.0, 0.35), p + v(0.55, 0.45, 0.35), rgb(0x7C2F45));
        self.part(p + v(-0.58, 0.42, -0.38), p + v(0.58, 0.5, 0.38), rgb(0xE8C27A));
        for i in 0..5 {
            let q = p + v(-0.4 + i as f32 * 0.2, 0.5, if i % 2 == 0 { -0.1 } else { 0.1 });
            self.solid.rod(&Tf::ID, q, q + v(0.0, 0.34, 0.0), 0.06, 0.06, 7, rgb([0xE0496A, 0xFFF1EC, 0x5BA7D6, 0xF7C65B, 0xB77BD8][i]));
            self.solid.rod(&Tf::ID, q + v(0.0, 0.34, 0.0), q + v(0.0, 0.5, 0.0), 0.08, 0.0, 7, rgb(0xF7C65B));
        }
    }

    fn machines(&mut self) {
        // A wooden roof over them.
        for x in [-12.7f32, -4.6] {
            self.solid.rod(&Tf::ID, v(x, DECK, 7.3), v(x, DECK + 2.9, 7.3), 0.07, 0.07, 8, WOOD);
            self.blocks.push(Block { a: v(x - 0.08, DECK, 7.22), b: v(x + 0.08, DECK + 2.9, 7.38), glass: false });
        }
        for i in 0..13 {
            let x = -12.8 + i as f32 * 0.685;
            self.part(v(x, DECK + 2.95, 6.9), v(x + 0.12, DECK + 3.08, 10.0), WOOD);
        }
        self.part(v(-12.9, DECK + 2.82, 7.22), v(-4.4, DECK + 2.95, 7.38), WOOD);
        for (i, p) in MACHINES.into_iter().enumerate() {
            let col = rgb([0xD93A5E, 0x4C9BD6, 0x7FC7D9, 0x6FA05A, 0xA56CC8][i]);
            let lit = rgb([0xFF8FA6, 0x9BD4FF, 0xE8FBFF, 0xC6F08E, 0xE0B2FF][i]);
            let t = Tf::new(p, 0.0, 0.0, 0.0);
            self.solid.cube(&t, v(-0.5, 0.0, -0.35), v(0.5, 0.95, 0.5), col);
            self.solid.cube(&t, v(-0.5, 0.95, 0.1), v(0.5, 2.05, 0.5), col);
            self.solid.cube(&t, v(-0.5, 1.72, -0.28), v(0.5, 2.05, 0.1), col);
            for s in [-0.53f32, 0.47] {
                self.solid.cube(&t, v(s, 0.0, -0.4), v(s + 0.06, 2.1, 0.52), DARK);
            }
            self.solid.cube(&t, v(-0.46, 0.94, -0.42), v(0.46, 1.0, 0.02), DARK);
            self.solid.rod(&t, v(-0.24, 1.0, -0.22), v(-0.24, 1.14, -0.22), 0.02, 0.02, 5, PALE);
            self.solid.egg(&t, v(-0.24, 1.17, -0.22), v(0.055, 0.055, 0.055), 7, 0.0, rgb(0xE0496A));
            self.solid.glow = 0.8;
            self.solid.cube(&t, v(-0.42, 1.78, -0.31), v(0.42, 1.99, -0.27), lit);
            for k in 0..3 {
                self.solid.egg(&t, v(0.04 + k as f32 * 0.15, 1.01, -0.22), v(0.045, 0.03, 0.045), 6, 0.0, rgb([0xFFD25E, 0x7BE0A0, 0xFF7B96][k]));
            }
            self.solid.glow = 0.0;
            self.solid.cube(&t, v(-0.42, 1.05, 0.05), v(0.42, 1.68, 0.1), rgb(0x1B1524));
            // A tiny picture of each game, made of glowing blocks.
            self.solid.glow = 0.7;
            let art: [&str; 5] = [".....|..#..|.###.|#####|.#.#.", "...##|.....|.##..|.....|##...", "..#..|#.#.#|.###.|#.#.#|..#..", "..#..|..#..|#####|#####|#.#.#", "..##.|.##..|..##.|.##..|#####"];
            for (r, row) in art[i].split('|').enumerate() {
                for (k, c) in row.bytes().enumerate() {
                    if c == b'#' {
                        let q = v(-0.27 + k as f32 * 0.11, 1.57 - r as f32 * 0.105, 0.03);
                        self.solid.cube(&t, q, q + v(0.095, 0.09, 0.02), lit);
                    }
                }
            }
            self.solid.glow = 0.0;
            self.blocks.push(Block { a: p - v(0.55, 0.0, 0.42), b: p + v(0.55, 2.1, 0.52), glass: false });
        }
    }

    /// Lights on strings, from pole to pole.
    fn lights(&mut self) {
        let top = DECK + 4.3;
        let poles = [v(-12.7, top, -9.7), v(-4.0, top, -9.7), v(4.0, top, -9.7), v(12.7, top, -9.7), v(12.7, top, -1.2), v(12.7, top, 9.6), v(2.2, top, 9.6), v(-12.7, top, 1.9)];
        for p in poles {
            self.solid.rod(&Tf::ID, v(p.x, DECK, p.z), p, 0.045, 0.04, 6, DARK);
        }
        let mut n = 0;
        for (a, b) in [(0, 1), (2, 3), (3, 4), (4, 5), (5, 6), (7, 0), (7, 1), (4, 2), (7, 6), (4, 6)] {
            let (a, b) = (poles[a], poles[b]);
            let parts = ((b - a).len() / 0.95) as usize;
            let p = |i: usize| {
                let k = i as f32 / parts as f32;
                a.lerp(b, k) - v(0.0, 4.0 * k * (1.0 - k) * (0.045 * (b - a).len() + 0.2), 0.0)
            };
            for i in 0..parts {
                self.solid.rod(&Tf::ID, p(i), p(i + 1), 0.011, 0.011, 3, DARK);
                if i > 0 {
                    self.solid.glow = 0.95;
                    self.solid.egg(&Tf::ID, p(i) - v(0.0, 0.09, 0.0), v(0.062, 0.078, 0.062), 6, 0.0, if n % 5 == 2 { rgb(0xFFA9B9) } else { rgb(0xFFD08A) });
                    self.solid.glow = 0.0;
                }
                n += 1;
            }
        }
    }

    fn tower(&mut self, x: f32, z: f32, w: f32, d: f32, top: f32, col: Col) {
        self.solid.sway = -1.0;
        self.solid.cube(&Tf::ID, v(x - w, STREET, z - d), v(x + w, top, z + d), col);
        self.solid.sway = 0.0;
    }

    fn city(&mut self) {
        let mut r = Rng::new(2027);
        let shades = [rgb(0x564F66), rgb(0x6B5F70), rgb(0x4A5670), rgb(0x75626A), rgb(0x3F4760), rgb(0x8A7478)];
        let up = v(0.0, 1.0, 0.0);
        self.solid.sway = -1.0;
        // The tower we are on, and the streets.
        self.solid.cube(&Tf::ID, v(-13.4, STREET, -10.4), v(13.4, DECK - 0.6, 10.4), rgb(0x6B5F70));
        for i in 0..12 {
            let x = -360.0 + i as f32 * 60.0;
            for j in 0..8 {
                let z = -96.0 + j as f32 * 50.0;
                self.solid.quad(v(x, STREET, z), v(x + 60.0, STREET, z), v(x + 60.0, STREET, z + 50.0), v(x, STREET, z + 50.0), up, rgb(0x2C2A36));
            }
        }
        self.solid.sway = 0.0;
        // Blocks 26 apart, the same grid the chip paints the streets on.
        for i in -12i32..=12 {
            for j in -3i32..=9 {
                if i.abs() <= 1 && j.abs() <= 1 && (i, j) != (1, -1) && (i, j) != (-1, -1) || (i, j) == (0, 0) {
                    continue;
                }
                let (x, z) = (i as f32 * 26.0, j as f32 * 26.0);
                let far = (x * x + z * z).sqrt();
                // Nothing in front stands in the way of the view.
                let front = z < 20.0 && z.abs() * 1.6 + 30.0 > x.abs();
                let most = if front { 30.0 } else { 46.0 + (far - 40.0).max(0.0) * 0.22 };
                let parts = if r.f() < 0.45 { 2 } else { 1 };
                for k in 0..parts {
                    let w = if parts == 2 { 3.9 } else { 8.2 };
                    let q = if parts == 2 { x - 4.2 + k as f32 * 8.4 } else { x };
                    let h = r.range(0.35, 1.0) * most;
                    let col = shades[(r.next() % 6) as usize].map(|c| (c * r.range(0.9, 1.1)).min(1.0));
                    self.tower(q, z, w, r.range(6.0, 8.3), STREET + h, col);
                    if h > 20.0 && r.f() < 0.6 {
                        let s = r.range(0.35, 0.6);
                        self.tower(q, z, w * s, 5.0 * s, STREET + h + r.range(2.0, 7.0), col);
                    }
                    if r.f() < 0.12 {
                        // A few coloured signs.
                        self.solid.glow = 0.8;
                        let c = rgb([0xFF5D86, 0x5EC8FF, 0xFFC35E, 0xB78CFF][(r.next() % 4) as usize]);
                        self.part(v(q - w * 0.6, STREET + h + 0.3, z - 0.2), v(q + w * 0.6, STREET + h + 2.2, z + 0.2), c);
                        self.solid.glow = 0.0;
                    }
                }
            }
        }
        // Across the water: the tall ones.
        for i in 0..74 {
            let x = -330.0 + i as f32 * 9.0 + r.range(-3.0, 3.0);
            let near = i % 2 == 0;
            let z = if near { -252.0 } else { -278.0 } + r.range(-8.0, 8.0);
            let hill = (-(x / 115.0).powi(2)).exp() * 62.0 + (-((x - 190.0) / 50.0).powi(2)).exp() * 30.0;
            let h = 16.0 + r.range(0.45, 1.0) * (16.0 + hill) + if near { 0.0 } else { 10.0 };
            let w = r.range(3.2, 5.4);
            let col = shades[(r.next() % 6) as usize];
            self.tower(x, z, w, 5.0, STREET + h, col);
            if h > 62.0 {
                self.tower(x, z, w * 0.55, 2.6, STREET + h + 7.0, col);
                let tip = v(x, STREET + h + 7.0, z);
                self.solid.rod(&Tf::ID, tip, tip + v(0.0, 13.0, 0.0), 0.5, 0.1, 5, PALE);
                self.solid.glow = 1.0;
                self.solid.egg(&Tf::ID, tip + v(0.0, 13.2, 0.0), v(0.6, 0.6, 0.6), 6, 0.0, rgb(0xFF4F5E));
                self.solid.glow = 0.0;
            }
        }
        self.part(v(-360.0, STREET - 1.0, -330.0), v(360.0, STREET + 1.6, -240.0), rgb(0x2C2A36));
        self.sheet(-360.0, 360.0, -240.0, -96.0, STREET + 0.4, 12.0, rgb(0x12304E), 1.0);
        self.part(v(-360.0, STREET - 0.5, -97.5), v(360.0, STREET + 1.4, -96.0), rgb(0x6B5F70));
        // The bridge, hung with lights.
        let (y, z) = (STREET + 15.0, -172.0);
        self.part(v(-360.0, y - 1.0, z - 2.6), v(360.0, y, z + 2.6), rgb(0x564F66));
        for x in [-78.0f32, 78.0] {
            for d in [-2.6f32, 2.6] {
                self.part(v(x - 1.3, STREET, z + d - 0.9), v(x + 1.3, y + 36.0, z + d + 0.9), rgb(0xA8626E));
            }
            for h in [14.0f32, 25.0, 34.5] {
                self.part(v(x - 1.1, y + h, z - 2.6), v(x + 1.1, y + h + 1.5, z + 2.6), rgb(0xA8626E));
            }
            self.solid.glow = 1.0;
            self.solid.egg(&Tf::ID, v(x, y + 37.0, z), v(0.8, 0.8, 0.8), 6, 0.0, rgb(0xFF4F5E));
            self.solid.glow = 0.0;
        }
        let rope = |x: f32| {
            let a = x.abs();
            y + 2.0 + 34.0 * if a < 78.0 { (a / 78.0).powi(2) } else { (1.0 - (a - 78.0) / 120.0).max(0.0).powi(2) }
        };
        for i in 0..66 {
            let x = -198.0 + i as f32 * 6.0;
            let (p, q) = (v(x, rope(x), z + 2.6), v(x + 6.0, rope(x + 6.0), z + 2.6));
            self.solid.rod(&Tf::ID, p, q, 0.28, 0.28, 4, rgb(0xC98792));
            self.solid.rod(&Tf::ID, p, v(x, y, z + 2.6), 0.09, 0.09, 3, rgb(0xC98792));
            self.solid.glow = 0.9;
            self.solid.egg(&Tf::ID, p + v(0.0, 0.5, 0.3), v(0.5, 0.5, 0.5), 5, 0.0, rgb(0xFFE0A8));
            self.solid.egg(&Tf::ID, v(x + 3.0, y + 1.2, z + 2.8), v(0.36, 0.36, 0.36), 5, 0.0, rgb(0xFFB866));
            self.solid.glow = 0.0;
        }
    }
}
