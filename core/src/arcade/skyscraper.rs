//! Our tower in the middle of the city: the lobby and the garage at street level, and the lift. The rooftop garden
//! (see `roof`) stands on top of it.
use super::draw::{rgb, Col};
use super::math::*;
use super::mesh::Tf;
use super::penthouse::LEVELS;
use super::world::*;

/// The outside of the tower: x0, x1, z0, z1.
pub const TOWER: [f32; 4] = [12.0, 44.0, 13.0, 45.0];
/// How high the rooms at street level are.
const HALL: f32 = 5.0;
/// The middle of the lift's floor, at street level.
pub const LIFT: V3 = v(18.0, DECK, 42.3);

const STONE: Col = rgb(0xE9E1DC);
const DARK: Col = rgb(0x26232B);
const GOLD: Col = rgb(0xD9AE62);
const WINE: Col = rgb(0x7A2F45);

impl World {
    pub(super) fn tower_block(&mut self) {
        let [x0, x1, z0, z1] = TOWER;
        // The storeys between the street and the roof.
        self.solid.sway = -1.0;
        self.solid.cube(&Tf::ID, v(x0, HALL + 0.3, z0), v(x1, LEVELS[0] - 0.3, z1), rgb(0x8A7478));
        self.solid.sway = 0.0;
        self.blocks.push(Block { a: v(x0, HALL, z0), b: v(x1, LEVELS[0] - 0.01, z1), glass: false });
        self.part(v(x0 - 0.3, LEVELS[0] - 0.3, z0 - 0.3), v(x1 + 0.3, LEVELS[0] - 0.02, z1 + 0.3), rgb(0xB9ABB0));
        self.part(v(x0, HALL, z0), v(x1, HALL + 0.3, z1), rgb(0x4A4048));
        self.part(v(x0 - 1.2, HALL - 0.25, z0 - 2.2), v(x1 + 0.2, HALL + 0.1, z0), rgb(0x3B3540));
        self.solid.glow = 0.9;
        self.part(v(x0 - 1.2, HALL - 0.29, z0 - 2.2), v(x1 + 0.2, HALL - 0.25, z0 - 2.1), rgb(0xFFC48A));
        self.neon(v(18.0, HALL + 2.6, z0 - 0.12), 1.7, rgb(0xFF6F91));
        self.solid.glow = 0.0;
        for (a, b) in [
            (v(x0, DECK, z1 - 0.3), v(x1, HALL, z1)), (v(x0, DECK, z0), v(x0 + 0.3, HALL, z1)), (v(x1 - 0.3, DECK, z0), v(x1, HALL, z1)),
            // Between the lobby and the garage, with a doorway.
            (v(23.7, DECK, z0), v(24.0, HALL, 24.0)), (v(23.7, DECK, 26.2), v(24.0, HALL, z1)), (v(23.7, DECK + 2.7, 24.0), v(24.0, HALL, 26.2)),
            (v(24.0, DECK, 33.0), v(x1, HALL, 33.3)),
        ] {
            self.wall(a, b, STONE);
        }
        self.lobby();
        self.garage();
        self.penthouse();
    }

    fn lobby(&mut self) {
        let [x0, _, z0, _] = TOWER;
        // Marble tiles and a long wine-red carpet to the lift.
        self.solid.open = 0.75;
        for i in 0..6 {
            for j in 0..16 {
                let (x, z) = (x0 + 0.3 + i as f32 * 1.9, z0 + j as f32 * 1.98);
                self.part(v(x, DECK - 0.02, z), v(x + 1.89, DECK + 0.015, z + 1.97), if (i + j) % 2 == 0 { rgb(0xF3ECE8) } else { rgb(0xD9CCCB) });
            }
        }
        self.part(v(16.8, DECK, z0 + 0.3), v(19.2, DECK + 0.03, 39.9), WINE);
        for x in [16.72f32, 19.2] {
            self.part(v(x, DECK, z0 + 0.3), v(x + 0.08, DECK + 0.032, 39.9), GOLD);
        }
        // The glass front, open in the middle.
        for (a, b) in [(x0 + 0.3, 16.2), (19.8, 23.7)] {
            self.pane(v(a, DECK, z0 + 0.08), v(b, HALL, z0 + 0.14));
        }
        for x in [14.2f32, 16.1, 19.8, 21.8] {
            self.part(v(x, DECK, z0 + 0.04), v(x + 0.1, HALL, z0 + 0.18), GOLD);
        }
        self.part(v(16.1, DECK + 3.1, z0 + 0.04), v(19.9, DECK + 3.2, z0 + 0.18), GOLD);
        // Columns with light around their feet.
        for x in [14.6f32, 21.4] {
            for z in [19.5f32, 27.0, 34.5] {
                self.solid.rod(&Tf::ID, v(x, DECK, z), v(x, HALL, z), 0.34, 0.30, 14, rgb(0xF6EFEA));
                self.solid.rod(&Tf::ID, v(x, DECK, z), v(x, DECK + 0.3, z), 0.48, 0.44, 14, GOLD);
                self.solid.glow = 0.8;
                self.solid.rod(&Tf::ID, v(x, HALL - 0.5, z), v(x, HALL - 0.38, z), 0.38, 0.38, 14, rgb(0xFFD79A));
                self.solid.glow = 0.0;
                self.solid_block(v(x - 0.34, DECK, z - 0.34), v(x + 0.34, HALL, z + 0.34));
            }
        }
        // A chandelier of three rings.
        for (r, y) in [(1.5f32, 3.55f32), (1.05, 3.95), (0.6, 4.3)] {
            let p = |i: usize| {
                let (s, c) = (i as f32 / 20.0 * core::f32::consts::TAU).sin_cos();
                v(18.0 + c * r, DECK + y, 24.5 + s * r)
            };
            for i in 0..20 {
                self.solid.rod(&Tf::ID, p(i), p(i + 1), 0.03, 0.03, 4, GOLD);
                self.solid.glow = 0.95;
                self.solid.egg(&Tf::ID, p(i) - v(0.0, 0.13, 0.0), v(0.05, 0.11, 0.05), 5, 0.0, rgb(0xFFE0A8));
                self.solid.glow = 0.0;
            }
        }
        self.solid.rod(&Tf::ID, v(18.0, DECK + 3.5, 24.5), v(18.0, HALL, 24.5), 0.03, 0.03, 5, GOLD);
        // Somewhere to wait for each other.
        self.sofa(v(13.1, DECK, 23.3), core::f32::consts::FRAC_PI_2, 1.3, rgb(0xC9627C));
        self.sofa(v(13.1, DECK, 30.8), core::f32::consts::FRAC_PI_2, 1.3, rgb(0xEADCD8));
        for (x, z) in [(13.0f32, 14.2f32), (23.0, 14.2), (15.0, 39.0), (21.2, 39.0)] {
            self.plant(v(x, DECK, z), 1.5);
        }
        // The lift: a gold frame, an open cabin and its panel.
        let p = LIFT;
        self.wall(v(x0 + 0.3, DECK, 40.0), v(16.4, HALL, 40.3), STONE);
        self.wall(v(19.6, DECK, 40.0), v(23.7, HALL, 40.3), STONE);
        self.cabin(p, DECK + 3.0, HALL);
        self.solid.open = 1.0;
    }
    /// A lift cabin whose door looks along -z. It is the same on every floor.
    pub(super) fn cabin(&mut self, p: V3, top: f32, roof: f32) {
        let y = p.y;
        self.wall(v(p.x - 1.6, top, p.z - 2.3), v(p.x + 1.6, roof, p.z - 2.0), STONE);
        for x in [-1.75f32, 1.6] {
            self.wall(v(p.x + x, y, p.z - 2.0), v(p.x + x + 0.15, top + 0.1, p.z + 2.1), rgb(0xB88F5A));
            self.part(v(p.x + x, y, p.z - 2.36), v(p.x + x + 0.15, top + 0.1, p.z - 2.0), GOLD);
        }
        self.wall(v(p.x - 1.6, y, p.z + 2.0), v(p.x + 1.6, top + 0.1, p.z + 2.15), rgb(0x8E6A48));
        self.part(v(p.x - 1.6, y, p.z - 2.2), v(p.x + 1.6, y + 0.03, p.z + 2.0), rgb(0x5A2636));
        self.part(v(p.x - 1.75, top, p.z - 2.0), v(p.x + 1.75, top + 0.1, p.z + 2.15), DARK);
        self.part(v(p.x - 1.45, y + 1.0, p.z + 1.94), v(p.x + 1.45, y + 1.08, p.z + 2.0), GOLD);
        self.solid.glow = 0.9;
        self.part(v(p.x - 1.1, top - 0.05, p.z - 1.3), v(p.x + 1.1, top, p.z + 1.3), rgb(0xFFE6C0));
        for k in 0..5 {
            self.solid.egg(&Tf::ID, v(p.x + 1.56, y + 1.0 + k as f32 * 0.15, p.z - 1.2), v(0.03, 0.05, 0.05), 6, 0.0, if k == 4 { rgb(0xFF6F91) } else { rgb(0xFFD79A) });
        }
        self.part(v(p.x - 0.5, top + 0.12, p.z - 2.38), v(p.x + 0.5, top + 0.34, p.z - 2.3), rgb(0xFF8FA6));
        self.solid.glow = 0.0;
        self.lifts.push(p);
    }

    fn garage(&mut self) {
        let [_, x1, z0, _] = TOWER;
        self.solid.open = 0.7;
        self.part(v(24.0, DECK - 0.02, z0 - 2.4), v(x1 - 0.3, DECK + 0.012, 33.0), rgb(0x6A6470));
        // A place for each vehicle, with its light above it.
        for (i, p) in super::city::PARKED.into_iter().enumerate() {
            let w = if i % 2 == 0 { 1.7 } else { 1.1 };
            for s in [-w, w] {
                self.part(v(p.x + s - 0.05, DECK, p.z - 3.2), v(p.x + s + 0.05, DECK + 0.02, p.z + 3.2), rgb(0xF2C14E));
            }
            self.part(v(p.x - w, DECK, p.z + 3.1), v(p.x + w, DECK + 0.02, p.z + 3.2), rgb(0xF2C14E));
            self.solid.glow = 0.95;
            self.part(v(p.x - 0.12, HALL - 0.12, p.z - 3.0), v(p.x + 0.12, HALL - 0.04, p.z + 3.0), rgb(0xFFE9D0));
            self.part(v(p.x - w * 0.8, DECK + 3.3, 32.9), v(p.x + w * 0.8, DECK + 3.38, 33.0), super::drive::PAINT[i]);
            self.solid.glow = 0.0;
        }
        // A bench of tools and a stack of tyres at the back.
        self.wall(v(25.0, DECK, 31.6), v(30.0, DECK + 0.95, 32.9), rgb(0x8C3A52));
        self.part(v(24.9, DECK + 0.95, 31.5), v(30.1, DECK + 1.03, 33.0), rgb(0xB98A62));
        for k in 0..8 {
            let x = 25.4 + k as f32 * 0.6;
            self.part(v(x, DECK + 1.6, 32.92), v(x + 0.07, DECK + 2.1 + (k % 3) as f32 * 0.16, 32.98), rgb(0xD8D3DA));
        }
        for k in 0..4 {
            let y = DECK + k as f32 * 0.25;
            self.solid.rod(&Tf::ID, v(42.4, y, 31.9), v(42.4, y + 0.23, 31.9), 0.42, 0.42, 14, DARK);
        }
        self.solid_block(v(41.9, DECK, 31.4), v(42.9, DECK + 1.0, 32.4));
        self.solid.open = 1.0;
    }
}
